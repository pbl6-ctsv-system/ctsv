package pbl6.ctsv.drl.service.signing;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.drl.exception.DrlProblem;
import pbl6.ctsv.drl.fixture.DrlDossierFixture;
import pbl6.ctsv.drl.fixture.DrlTestDatabase;
import pbl6.ctsv.drl.repository.classroom.DrlClassRepository;
import pbl6.ctsv.drl.repository.dossier.DrlDossierRepository;
import pbl6.ctsv.drl.repository.signing.DrlSigningLedger;
import pbl6.ctsv.drl.service.dossier.pdf.DrlDossierPdfRenderer;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.AuthorizationDecision;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.DenialReason;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.UserIdentity;
import pbl6.ctsv.foundation.api.SigningIdentityPort.SigningIdentity;
import pbl6.ctsv.shared.documents.ManagedDocuments;
import pbl6.ctsv.shared.documents.ManagedDocuments.Original;
import pbl6.ctsv.shared.documents.ManagedDocuments.SlotInput;
import pbl6.ctsv.shared.files.ManagedFiles;
import pbl6.ctsv.shared.files.PrivateFileStorage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.spy;
import static org.mockito.Mockito.when;
import static pbl6.ctsv.drl.fixture.DrlDossierFixture.insert;
import static pbl6.ctsv.drl.service.dossier.DrlDossierService.FILE_SCOPE;

/** Real SQL, Spring transactions and Shared files. Synthetic PDF, STUB CA, in-memory storage and Foundation doubles. */
@Tag("drl-sql")
class DrlSigningServiceSqlIT {
    private static JdbcTemplate jdbc;
    private static JdbcTransactionManager manager;
    private final UUID account = UUID.randomUUID();
    private final UUID key = UUID.randomUUID();
    private final List<String> io = new ArrayList<>();
    private final FoundationAuthzPort access = mock(FoundationAuthzPort.class);
    private final StubDrlSigningPort provider = spy(new StubDrlSigningPort());
    private UserIdentity actor;
    private DrlSigningService service;
    private long documentId;
    private long slotId;
    private String tag;

    @BeforeAll
    static void start() throws Exception {
        var source = DrlTestDatabase.migrateFresh();
        jdbc = new JdbcTemplate(source);
        manager = new JdbcTransactionManager(source);
    }

    @BeforeEach
    void prepare() throws Exception {
        var beans = new StaticListableBeanFactory();
        beans.addBean("storage", storage());
        var files = new ManagedFiles(jdbc, beans.getBeanProvider(PrivateFileStorage.class), manager);
        var documents = new ManagedDocuments(jdbc, files);
        var classes = new DrlClassRepository(jdbc);
        doAnswer(call -> {
            outsideTransaction("certificate");
            return call.callRealMethod();
        }).when(provider).certificate(any(), anyString());
        doAnswer(call -> {
            outsideTransaction("sign");
            return call.callRealMethod();
        }).when(provider).sign(any(), anyString(), any(), any(), anyString(), any());
        when(access.checkDynamic(any(), any(), anyString())).thenReturn(AuthorizationDecision.allow());
        service = new DrlSigningService(jdbc, manager, classes, new DrlDossierRepository(jdbc), new DrlSigningLedger(jdbc), access,
                (user, id) -> {
                    assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue();
                    assertThat(user).isEqualTo(actor.userId());
                    assertThat(id).isEqualTo(account);
                    return Optional.of(new SigningIdentity(actor, account, "DRL Test", "test@example.test"));
                }, documents, files, provider, new ObjectMapper(), Clock.systemUTC());

        var tx = new TransactionTemplate(manager);
        var row = tx.execute(status -> {
            var data = DrlDossierFixture.createWithRevision(jdbc);
            long leader = jdbc.queryForObject("SELECT SinhVienID FROM dbo.RLPhieu WHERE ID=?", Long.class, data.first());
            long staff = insert(jdbc, "INSERT dbo.can_bo(ma_cb) VALUES(?)", "D112-" + UUID.randomUUID());
            actor = new UserIdentity(insert(jdbc, "INSERT dbo.nguoi_dung(ho_ten) VALUES(N'DRL Test')"), leader, null);
            jdbc.update("UPDATE dbo.RLLopDot SET LopTruongID=?,GVCNID=? WHERE ID=?", leader, staff, data.root());
            jdbc.update("UPDATE dbo.RLKhoaDot SET DaiDienKhoaID=? WHERE ID=?", staff, data.facultyRound());
            jdbc.update("UPDATE dbo.RLDot SET TrangThai=1 WHERE ID=?", data.round());
            DrlDossierFixture.closeClass(jdbc, data.root());
            return classes.find(data.root()).orElseThrow();
        });
        byte[] pdf;
        try (var doc = new PDDocument(); var bytes = new ByteArrayOutputStream()) {
            doc.addPage(new PDPage());
            doc.save(bytes);
            pdf = bytes.toByteArray();
        }
        var minutes = files.store(FILE_SCOPE, UUID.randomUUID(), actor.userId(), pdf, "minutes.pdf");
        var summary = files.store(FILE_SCOPE, UUID.randomUUID(), actor.userId(), pdf, "summary.pdf");
        var leader = new SlotInput(1, "lop_truong", actor.userId(), null, 1, 10, 30, 100, 40);
        var advisor = new SlotInput(2, "gvcn", null, row.advisorId(), 1, 150, 30, 100, 40);
        var faculty = new SlotInput(3, "khoa", null, row.advisorId(), 1, 300, 30, 100, 40);
        tx.executeWithoutResult(status -> {
            var pair = documents.createPrepared("DRL", FILE_SCOPE, DrlDossierRepository.SIGNING_ADAPTER,
                    "DRL:CLASS_ROUND:" + row.classRoundId(), DrlDossierFixture.HASH, actor.userId(), classes.serverTime(),
                    List.of(new Original("BIEN_BAN", "Minutes", row.facultyId(), minutes.id(), minutes.sha256(),
                                    List.of(leader, advisor)),
                            new Original("BANG_TONG_HOP", "Summary", row.facultyId(), summary.id(), summary.sha256(),
                                    List.of(leader, advisor, faculty))));
            var links = pair.stream().map(doc -> new DrlDossierRepository.Link(
                    doc.type().equals("BIEN_BAN") ? 1 : 2, doc.versionId(), DrlDossierPdfRenderer.VERSION)).toList();
            new DrlDossierRepository(jdbc).complete(row.classRoundId(), actor.userId(), UUID.randomUUID(),
                    links, classes.serverTime());
            var target = pair.stream().filter(doc -> doc.type().equals("BIEN_BAN")).findFirst().orElseThrow();
            documentId = target.documentId();
            slotId = target.slots().getFirst().id();
        });
        tag = service.get(actor, documentId).etag();
        io.clear();
    }

    @Test
    void replayWithOriginalTagReturnsCommittedResultWithoutRepeatingIo() {
        var first = sign(key, tag);
        assertThat(first.status()).isEqualTo(200);
        assertThat(first.result().state()).isEqualTo("SIGNED");
        assertThat(first.replayed()).isFalse();
        assertThat(service.get(actor, documentId).etag()).isNotEqualTo(tag);
        // Shared reads the uploaded file back once to check its hash.
        assertThat(io).containsExactlyInAnyOrder("read", "certificate", "sign", "store", "read");
        io.clear();

        var replay = sign(key, tag);
        assertThat(replay.replayed()).isTrue();
        assertThat(replay.status()).isEqualTo(first.status());
        assertThat(replay.result()).isEqualTo(first.result());
        assertThat(io).isEmpty();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.RLLenhKy WHERE BuocKyID=?", Integer.class, slotId))
                .isOne();
    }

    @Test
    void changingTagOnUsedKeyConflictsButNewKeyWithOldTagIsStale() {
        sign(key, tag);
        var fresh = service.get(actor, documentId).etag();
        assertThat(fresh).isNotEqualTo(tag);
        io.clear();
        rejects(key, fresh, 409, "IDEMPOTENCY_KEY_REUSED");
        rejects(UUID.randomUUID(), tag, 412, "ETAG_MISMATCH");
        assertThat(io).isEmpty();
    }

    @Test
    void inFlightCommandRejectsDuplicatesAndRecordedFailureReplaysWithoutIo() {
        doAnswer(call -> {
            outsideTransaction("certificate");
            rejects(key, tag, 409, "IDEMPOTENCY_IN_PROGRESS");
            throw DrlProblem.conflict("DRL_SIGNING_CERTIFICATE_INVALID", "Invalid certificate");
        }).when(provider).certificate(any(), anyString());

        rejects(key, tag, 409, "DRL_SIGNING_CERTIFICATE_INVALID");
        assertThat(io).containsExactly("read", "certificate");
        assertThat(service.get(actor, documentId).etag()).isNotEqualTo(tag);
        io.clear();
        rejects(key, tag, 409, "DRL_SIGNING_CERTIFICATE_INVALID");
        assertThat(io).isEmpty();
        assertThat(jdbc.queryForList("SELECT TrangThai FROM dbo.RLLenhKy WHERE BuocKyID=?", String.class, slotId))
                .containsExactly("FAILED");
    }

    @Test
    void revokedSignerCannotReplayOrProbeFingerprint() {
        sign(key, tag);
        io.clear();
        when(access.checkDynamic(any(), any(), anyString())).thenReturn(AuthorizationDecision.deny(DenialReason.PERMISSION_DENIED));
        rejects(key, tag, 403, "PERMISSION_DENIED");
        rejects(key, "\"" + "b".repeat(64) + "\"", 403, "PERMISSION_DENIED");
        assertThat(io).isEmpty();
    }

    private DrlSigningService.Outcome sign(UUID idempotency, String ifMatch) {
        return service.sign(actor, account, documentId, slotId, idempotency, ifMatch);
    }

    private void rejects(UUID idempotency, String ifMatch, int status, String code) {
        assertThatThrownBy(() -> sign(idempotency, ifMatch)).isInstanceOfSatisfying(DrlProblem.class, failure -> {
            assertThat(failure.status().value()).isEqualTo(status);
            assertThat(failure.errorCode()).isEqualTo(code);
        });
    }

    private PrivateFileStorage storage() {
        var assets = new HashMap<String, byte[]>();
        var storage = mock(PrivateFileStorage.class);
        when(storage.cloud()).thenReturn("drl-signing-test");
        when(storage.publicId(anyString())).thenCallRealMethod();
        when(storage.upload(anyString(), any(), anyLong())).thenAnswer(call -> {
            outsideTransaction("store");
            var asset = new PrivateFileStorage.Asset(UUID.randomUUID().toString(), 1);
            assets.put(asset.id(), Files.readAllBytes(call.<Path>getArgument(1)));
            return asset;
        });
        doAnswer(call -> {
            outsideTransaction("read");
            Files.write(call.<Path>getArgument(1), assets.get(call.<String>getArgument(0)));
            return null;
        }).when(storage).download(anyString(), any(), anyLong());
        return storage;
    }

    private void outsideTransaction(String operation) {
        assertThat(TransactionSynchronizationManager.isActualTransactionActive()).as(operation).isFalse();
        io.add(operation);
    }
}

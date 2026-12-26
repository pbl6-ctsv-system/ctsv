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
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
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
import pbl6.ctsv.drl.authz.DrlContextualRoleContributor;
import pbl6.ctsv.drl.dto.signing.DrlReconciliationResponse.Filter;
import pbl6.ctsv.drl.dto.signing.DrlReconciliationResponse.Outcome;
import pbl6.ctsv.drl.exception.DrlProblem;
import pbl6.ctsv.drl.fixture.DrlDossierFixture;
import pbl6.ctsv.drl.fixture.DrlTestDatabase;
import pbl6.ctsv.drl.repository.adjustment.DrlAdjustmentRepository;
import pbl6.ctsv.drl.repository.classroom.DrlClassRepository;
import pbl6.ctsv.drl.repository.dossier.DrlDossierRepository;
import pbl6.ctsv.drl.repository.form.DrlFormRepository;
import pbl6.ctsv.drl.repository.publication.DrlPublicationRepository;
import pbl6.ctsv.drl.repository.results.DrlResultRepository;
import pbl6.ctsv.drl.repository.review.DrlReviewRepository;
import pbl6.ctsv.drl.repository.signing.DrlReconciliationLedger.Action;
import pbl6.ctsv.drl.repository.signing.DrlSigningLedger;
import pbl6.ctsv.drl.service.adjustment.DrlAdjustmentService.Command;
import pbl6.ctsv.drl.service.adjustment.DrlAdjustmentService.PdfInput;
import pbl6.ctsv.drl.service.adjustment.DrlAdjustmentService.Target;
import pbl6.ctsv.drl.service.adjustment.DrlAdjustmentService;
import pbl6.ctsv.drl.service.dossier.pdf.DrlDossierPdfRenderer;
import pbl6.ctsv.drl.service.publication.DrlPublicationService;
import pbl6.ctsv.drl.service.results.DrlProgressService;
import pbl6.ctsv.drl.service.results.DrlResultService;
import pbl6.ctsv.drl.service.review.DrlRecordReviewService;
import pbl6.ctsv.drl.service.signing.StubDrlSigningPort.Scenario;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.AuthorizationDecision;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.DenialReason;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.UserIdentity;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.foundation.api.SigningIdentityPort.SigningIdentity;
import pbl6.ctsv.foundation.api.SigningIdentityPort;
import pbl6.ctsv.foundation.api.StudentReferenceSource;
import pbl6.ctsv.shared.documents.ManagedDocuments.Original;
import pbl6.ctsv.shared.documents.ManagedDocuments.SlotInput;
import pbl6.ctsv.shared.documents.ManagedDocuments;
import pbl6.ctsv.shared.files.ManagedFiles;
import pbl6.ctsv.shared.files.PrivateFileStorage;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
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
    private final List<String> io = java.util.Collections.synchronizedList(new ArrayList<>());
    private final FoundationAuthzPort access = mock(FoundationAuthzPort.class);
    @org.junit.jupiter.api.io.TempDir Path directory;
    private StubDrlSigningPort provider;
    private UserIdentity operator;
    private ManagedFiles managed;
    private boolean failStorage;
    private String currentEmail = "test@example.test";
    private boolean corruptDownload;
    private UserIdentity actor;
    private DrlSigningService service;
    private long documentId;
    private long slotId;
    private String tag;
    private DrlClassRepository.Classroom classroom;
    private DrlClassRepository signingClasses;
    private DrlDossierFixture.ClassData roundData;
    private List<ManagedDocuments.Document> originals;

    @BeforeAll
    static void start() throws Exception {
        var source = DrlTestDatabase.migrateFresh();
        jdbc = new JdbcTemplate(source);
        manager = new JdbcTransactionManager(source);
    }

    @BeforeEach
    void prepare() throws Exception {
        prepareClass(null);
    }

    private void prepareClass(DrlSigningServiceSqlIT first) throws Exception {
        var beans = new StaticListableBeanFactory();
        beans.addBean("storage", storage());
        var files = spy(new ManagedFiles(jdbc, beans.getBeanProvider(PrivateFileStorage.class), manager));
        managed = files;
        provider = spy(new StubDrlSigningPort(directory));
        operator = new UserIdentity(insert(jdbc, "INSERT dbo.nguoi_dung(ho_ten) VALUES(N'Operator')"), null, null);
        when(access.checkManagement(anyLong(), any(), anyString())).thenReturn(AuthorizationDecision.allow());
        var documents = new ManagedDocuments(jdbc, files);
        var classes = spy(new DrlClassRepository(jdbc));
        signingClasses = classes;
        doAnswer(call -> {
            outsideTransaction("certificate");
            return call.callRealMethod();
        }).when(provider).certificate(any(), anyString());
        doAnswer(call -> {
            outsideTransaction("sign");
            return call.callRealMethod();
        }).when(provider).sign(any(), any(), any());
        when(access.checkDynamic(any(), any(), anyString())).thenReturn(AuthorizationDecision.allow());
        service = new DrlSigningService(jdbc, manager, classes, new DrlDossierRepository(jdbc), new DrlSigningLedger(jdbc), access,
                new SigningIdentityPort() {
                    @Override public Optional<SigningIdentity> findForSigning(long user, UUID id) {
                        assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue();
                        assertThat(user).isEqualTo(actor.userId());
                        assertThat(id).isEqualTo(account);
                        return Optional.of(new SigningIdentity(actor, account, "DRL Test", currentEmail));
                    }
                    @Override public Optional<SigningIdentity> lockForSigning(long user, UUID id) {
                        return findForSigning(user, id);
                    }
                }, documents, files, provider, new ObjectMapper(), Clock.systemUTC(),
                new DrlReconciliationService(jdbc, manager, classes, new DrlDossierRepository(jdbc), access, files,
                        provider, new ObjectMapper(), Clock.systemUTC(), mock(StudentReferenceSource.class)));

        var tx = new TransactionTemplate(manager);
        var row = tx.execute(status -> {
            roundData = first == null ? DrlDossierFixture.createWithSixRatings(jdbc) : first.roundData;
            long root = first == null ? roundData.root() : DrlDossierFixture.anotherRoot(jdbc, roundData);
            long leader;
            long staff;
            if (first == null) {
                leader = jdbc.queryForObject("SELECT SinhVienID FROM dbo.RLPhieu WHERE ID=?", Long.class, roundData.first());
                staff = insert(jdbc, "INSERT dbo.can_bo(ma_cb) VALUES(?)", "D112-" + UUID.randomUUID());
                jdbc.update("UPDATE dbo.RLKhoaDot SET DaiDienKhoaID=? WHERE ID=?", staff, roundData.facultyRound());
                jdbc.update("UPDATE dbo.RLDot SET TrangThai=1 WHERE ID=?", roundData.round());
            } else {
                staff = first.classroom.advisorId();
                leader = insert(jdbc, """
                        INSERT dbo.sinh_vien(mssv, lop_hien_tai_id)
                        SELECT ?, LopID FROM dbo.RLLopDot WHERE ID=?
                        """, "D114-" + UUID.randomUUID(), root);
                jdbc.update("INSERT dbo.RLPhieu(LopDotID,SinhVienID,HocKyID,ThamDuHop) VALUES(?,?,?,1)",
                        root, leader, roundData.term());
                jdbc.update("INSERT dbo.RLHopLop(LopDotID,NoiDung) VALUES(?,N'Class meeting')", root);
            }
            actor = new UserIdentity(insert(jdbc, "INSERT dbo.nguoi_dung(ho_ten) VALUES(N'DRL Test')"), leader, null);
            jdbc.update("UPDATE dbo.RLLopDot SET LopTruongID=?,GVCNID=? WHERE ID=?", leader, staff, root);
            DrlDossierFixture.closeClass(jdbc, root);
            return classes.find(root).orElseThrow();
        });
        classroom = row;
        byte[] pdf;
        try (var doc = new PDDocument(); var bytes = new ByteArrayOutputStream()) {
            doc.addPage(new PDPage());
            doc.save(bytes);
            pdf = bytes.toByteArray();
        }
        var minutes = files.store(FILE_SCOPE, UUID.randomUUID(), actor.userId(), pdf, "minutes.pdf");
        var summary = files.store(FILE_SCOPE, UUID.randomUUID(), actor.userId(), pdf, "summary.pdf");
        // The renderer numbers visual positions independently of the signing sequence.
        var minutesAdvisor = new SlotInput(1, "gvcn", null, row.advisorId(), 1, 10, 30, 100, 40);
        var minutesLeader = new SlotInput(2, "lop_truong", actor.userId(), null, 1, 150, 30, 100, 40);
        var faculty = new SlotInput(1, "khoa", null, row.advisorId(), 1, 10, 30, 100, 40);
        var advisor = new SlotInput(2, "gvcn", null, row.advisorId(), 1, 150, 30, 100, 40);
        var leader = new SlotInput(3, "lop_truong", actor.userId(), null, 1, 300, 30, 100, 40);
        tx.executeWithoutResult(status -> {
            var pair = documents.createPrepared("DRL", FILE_SCOPE, DrlDossierRepository.SIGNING_ADAPTER,
                    "DRL:CLASS_ROUND:" + row.classRoundId(), DrlDossierFixture.HASH, actor.userId(), classes.serverTime(),
                    List.of(new Original("BIEN_BAN", "Minutes", row.facultyId(), minutes.id(), minutes.sha256(),
                                    List.of(minutesAdvisor, minutesLeader)),
                            new Original("BANG_TONG_HOP", "Summary", row.facultyId(), summary.id(), summary.sha256(),
                                    List.of(faculty, advisor, leader))));
            originals = pair;
            var links = pair.stream().map(doc -> new DrlDossierRepository.Link(
                    doc.type().equals("BIEN_BAN") ? 1 : 2, doc.versionId(), DrlDossierPdfRenderer.VERSION)).toList();
            new DrlDossierRepository(jdbc).complete(row.classRoundId(), actor.userId(), UUID.randomUUID(),
                    links, classes.serverTime());
            var target = pair.stream().filter(doc -> doc.type().equals("BIEN_BAN")).findFirst().orElseThrow();
            documentId = target.documentId();
            slotId = target.slots().getLast().id();
        });
        tag = service.get(actor, account, documentId).etag();
        io.clear();
    }

    @Test
    void dossierOriginalAndSignedOutputCannotBeBoundAsSupportingFilesEvenByTheirOwner() {
        long owner = actor.userId();
        finishSigning();
        long root = classroom.classRoundId();
        var classes = new DrlClassRepository(jdbc);
        var adjust = new DrlAdjustmentService(new DrlAdjustmentRepository(jdbc), new DrlReviewRepository(jdbc),
                classes, new DrlFormRepository(jdbc), access, mock(StudentReferenceSource.class), managed, manager);
        var target = new Target(classroom.roundId(), root, classes.ballots(root).getFirst().ballotId());
        long output = Long.parseLong(service.get(actor, account, documentId).document().file().fileId());
        long original = originals.stream().filter(doc -> doc.documentId() == documentId).findFirst().orElseThrow().fileId();
        assertThat(output).isNotEqualTo(original);
        for (long file : List.of(original, output)) {
            var metadata = managed.describeScoped(file);
            assertThat(metadata.bound()).isTrue();
            assertThat(metadata.file().owner()).isEqualTo(file == original ? owner : actor.userId());
            var command = new Command("75", "Tờ trình", file, false, UUID.randomUUID());
            assertThatThrownBy(() -> adjust.save(metadata.file().owner(), target, command))
                    .isInstanceOfSatisfying(DrlProblem.class, problem -> {
                        assertThat(problem.status().value()).isEqualTo(409);
                        assertThat(problem.errorCode()).isEqualTo("DRL_SUPPORTING_DOCUMENT_SCOPE_CONFLICT");
                    });
        }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.RLDieuChinhDiem WHERE PhieuID=?",
                Integer.class, target.ballot())).isZero();
    }

    @Test
    void approveSeesSignedClassAndPdfsBeforeConfirmationButCannotPublish() {
        finishSigning();
        long root = classroom.classRoundId();
        long round = classroom.roundId();
        long approver = actor.userId();
        var denied = AuthorizationDecision.deny(DenialReason.PERMISSION_DENIED);
        for (String permission : List.of("drl.record.review", "drl.record.adjust", "drl.round.read")) {
            when(access.checkManagement(approver, FoundationAuthzPort.SubsystemCode.DRL, permission)).thenReturn(denied);
        }
        var students = mock(StudentReferenceSource.class);
        long id = classroom.classId();
        when(students.classIdentities(java.util.Set.of(id))).thenReturn(java.util.Map.of(id,
                new StudentReferenceSource.TrainingClass(id, "A", "Lớp A")));
        var reviews = new DrlReviewRepository(jdbc);
        var review = new DrlRecordReviewService(reviews, new DrlClassRepository(jdbc), new DrlDossierRepository(jdbc),
                access, students, new ManagedDocuments(jdbc, managed), managed, manager);
        var publication = new DrlPublicationService(new DrlPublicationRepository(jdbc), reviews, access, students,
                manager, new DrlContextualRoleContributor(jdbc.getDataSource(), Clock.systemUTC()));
        expectHidden(() -> publication.classes(approver, round, 0, 20));
        assertThat(publication.progress(approver, round).allowedActions()).isEmpty();
        assertThat(review.detail(round, root, approver).allowedActions()).isEmpty();
        assertThat(review.list(round, 0, 20, approver).items()).hasSize(1);
        for (int type : List.of(1, 2)) {
            assertThat(review.readPdf(round, root, type, approver).id()).isPositive();
        }

        var confirmation = review.confirm(round, root, operator.userId());
        assertThat(publication.classes(approver, round, 0, 20).items()).singleElement().satisfies(item ->
                assertThat(item.classRoundId()).isEqualTo(Long.toString(root)));
        assertThat(publication.progress(approver, round).confirmedCount()).isOne();
        var detail = review.detail(round, root, approver);
        assertThat(detail.confirmedAt()).isEqualTo(confirmation.confirmedAt());
        assertThat(detail.allowedActions()).isEmpty();
        assertThat(review.readPdf(round, root, 1, approver).id()).isEqualTo(Long.parseLong(detail.minutes().fileId()));
        assertThat(review.readPdf(round, root, 2, approver).id()).isEqualTo(Long.parseLong(detail.summary().fileId()));
    }

    private static void expectHidden(Runnable read) {
        assertThatThrownBy(read::run).isInstanceOfSatisfying(DrlProblem.class, problem -> {
            assertThat(problem.status().value()).isEqualTo(404);
            assertThat(problem.errorCode()).isEqualTo("RESOURCE_NOT_FOUND");
        });
    }

    @Test
    void concurrentConfirmationsKeepOneActorOneTimeAndOneAudit() throws Exception {
        finishSigning();
        long round = classroom.roundId();
        long root = classroom.classRoundId();
        var classes = spy(new DrlClassRepository(jdbc));
        var race = new WriteRace();
        doAnswer(call -> {
            race.meet();
            return call.callRealMethod();
        }).when(classes).lockClass(any(), eq(true));
        var review = new DrlRecordReviewService(new DrlReviewRepository(jdbc), classes, new DrlDossierRepository(jdbc),
                access, mock(StudentReferenceSource.class), new ManagedDocuments(jdbc, managed), managed, manager);
        try (var pool = Executors.newFixedThreadPool(2)) {
            var left = pool.submit(() -> review.confirm(round, root, operator.userId()));
            var right = pool.submit(() -> review.confirm(round, root, actor.userId()));
            var first = left.get(30, TimeUnit.SECONDS);
            var second = right.get(30, TimeUnit.SECONDS);
            race.assertTwoSessions();
            assertThat(first.replayed()).isNotEqualTo(second.replayed());
            assertThat(first.confirmedAt()).isNotNull().isEqualTo(second.confirmedAt());
            assertThat(first.confirmerId()).isEqualTo(second.confirmerId())
                    .isEqualTo(Long.toString(first.replayed() ? actor.userId() : operator.userId()));
            var committed = new DrlReviewRepository(jdbc).require(round, root);
            assertThat(committed.confirmedAt()).isEqualTo(first.confirmedAt());
            assertThat(committed.confirmerId()).isEqualTo(first.confirmerId());
        }
        assertSingleEvent("RL_XAC_NHAN_CTSV", "RLLopDot", root);
    }

    @Test
    void twoFinalFacultySignaturesSubmitTheFacultyExactlyOnce() throws Exception {
        var other = new DrlSigningServiceSqlIT();
        other.directory = Files.createDirectory(directory.resolve("second-class"));
        other.prepareClass(this);
        var race = new WriteRace();
        var advisor = new UserIdentity(insert(jdbc, "INSERT dbo.nguoi_dung(ho_ten) VALUES(N'Advisor')"),
                null, classroom.advisorId());
        for (var fixture : List.of(this, other)) {
            fixture.prepareFacultySignature(race, advisor);
        }
        long faculty = classroom.facultyRoundId();
        assertThat(jdbc.queryForObject("SELECT NgayGuiCTSV FROM dbo.RLKhoaDot WHERE ID=?", Object.class, faculty))
                .isNull();
        try (var pool = Executors.newFixedThreadPool(2)) {
            var left = pool.submit(this::signFacultySummary);
            var right = pool.submit(other::signFacultySummary);
            left.get(45, TimeUnit.SECONDS);
            right.get(45, TimeUnit.SECONDS);
        }
        race.assertTwoSessions();
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM dbo.RLLopDot l JOIN dbo.RLKhoaDot k ON k.ID=l.KhoaDotID
                WHERE k.ID=? AND l.NgayKhoaKy IS NOT NULL AND k.NgayGuiCTSV IS NOT NULL
                """, Integer.class, faculty)).isEqualTo(2);
        assertSingleEvent("RL_KHOA_KY", "RLLopDot", classroom.classRoundId());
        assertSingleEvent("RL_KHOA_KY", "RLLopDot", other.classroom.classRoundId());
        assertSingleEvent("RL_KHOA_GUI_CTSV", "RLKhoaDot", faculty);
    }

    private void prepareFacultySignature(WriteRace race, UserIdentity advisor) {
        for (var document : originals) {
            signAsAssigned(document, "lop_truong");
        }
        var beforeAdvisor = new DrlClassRepository(jdbc).milestones(List.of(classroom.classRoundId()))
                .get(classroom.classRoundId());
        assertThat(beforeAdvisor.leaderMinutes()).isEqualTo("SIGNED");
        assertThat(beforeAdvisor.leaderSummary()).isEqualTo("SIGNED");
        assertThat(beforeAdvisor.minutes()).isEqualTo("PREPARED");
        assertThat(beforeAdvisor.summary()).isEqualTo("PREPARED");
        assertThat(beforeAdvisor.submitted()).isNull();
        actor = advisor;
        for (var document : originals) {
            signAsAssigned(document, "gvcn");
        }
        var state = new DrlClassRepository(jdbc).milestones(List.of(classroom.classRoundId())).get(classroom.classRoundId());
        assertThat(state.minutes()).isEqualTo("SIGNED");
        assertThat(state.summary()).isEqualTo("SIGNED");
        assertThat(state.submitted()).isNotNull();
        long request = summaryForRace().requestId();
        doAnswer(call -> {
            // Only synchronize finalization. The intent transaction precedes the call to the CA.
            if (jdbc.queryForObject("""
                    SELECT COUNT(*) FROM dbo.RLLenhKy
                    WHERE YeuCauKyID=? AND GiaiDoan='SAVE' AND KetThuc IS NULL
                    """, Integer.class, request) == 1) {
                race.meet();
            }
            return call.callRealMethod();
        }).when(signingClasses).lockClass(any(), eq(true), eq(true));
    }

    private ManagedDocuments.Document summaryForRace() {
        return originals.stream().filter(doc -> doc.type().equals("BANG_TONG_HOP")).findFirst().orElseThrow();
    }

    private void signFacultySummary() {
        signAsAssigned(summaryForRace(), "khoa");
    }

    private static void assertSingleEvent(String action, String type, long id) {
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM dbo.nhat_ky_thao_tac
                WHERE hanh_dong=? AND loai_doi_tuong=? AND doi_tuong_id=?
                """, Integer.class, action, type, Long.toString(id))).as(action).isOne();
    }

    private static final class WriteRace {
        private final CyclicBarrier barrier = new CyclicBarrier(2);
        private final java.util.Set<Integer> sessions = ConcurrentHashMap.newKeySet();

        void meet() throws Exception {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isTrue();
            sessions.add(jdbc.queryForObject("SELECT @@SPID", Integer.class));
            barrier.await(15, TimeUnit.SECONDS);
        }

        void assertTwoSessions() {
            assertThat(sessions).hasSize(2);
        }
    }

    @Test
    void reviewUsesLastSignedOutputsAndConfirmsOnlyOnce() {
        var students = mock(StudentReferenceSource.class);
        long classId = classroom.classId();
        when(students.classIdentities(java.util.Set.of(classId))).thenReturn(java.util.Map.of(classId,
                new StudentReferenceSource.TrainingClass(classId, "TEST", "Lớp kiểm thử")));
        var documents = new ManagedDocuments(jdbc, managed);
        var review = new DrlRecordReviewService(new DrlReviewRepository(jdbc), new DrlClassRepository(jdbc),
                new DrlDossierRepository(jdbc), access, students, documents, managed, manager);
        long round = classroom.roundId();
        long root = classroom.classRoundId();
        long reviewer = operator.userId();
        assertThat(review.list(round, 0, 20, reviewer).items()).isEmpty();
        assertThatThrownBy(() -> review.detail(round, root, reviewer)).isInstanceOf(DrlProblem.class);
        finishSigning();
        var detail = review.detail(round, root, reviewer);
        assertThat(detail.allowedActions()).containsExactly("review");
        assertThat(detail.signedCount()).isEqualTo(5);
        var denied = AuthorizationDecision.deny(DenialReason.PERMISSION_DENIED);
        when(access.checkManagement(reviewer, FoundationAuthzPort.SubsystemCode.DRL, "drl.record.review")).thenReturn(denied);
        assertThat(review.detail(round, root, reviewer).allowedActions()).isEmpty();
        assertThatThrownBy(() -> review.confirm(round, root, reviewer))
                .isInstanceOfSatisfying(DrlProblem.class, failure -> assertThat(failure.status().value()).isEqualTo(403));
        when(access.checkManagement(reviewer, FoundationAuthzPort.SubsystemCode.DRL, "drl.record.adjust")).thenReturn(denied);
        assertThat(review.detail(round, root, reviewer).allowedActions()).isEmpty();
        assertThat(review.list(round, 0, 20, reviewer).items()).hasSize(1);
        assertThat(review.readPdf(round, root, 1, reviewer)).isNotNull();
        when(access.checkManagement(reviewer, FoundationAuthzPort.SubsystemCode.DRL, "drl.record.review"))
                .thenReturn(AuthorizationDecision.allow());
        assertThat(review.list(round, 0, 20, reviewer).items()).hasSize(1);
        for (var original : originals) {
            boolean minutes = original.type().equals("BIEN_BAN");
            var evidence = minutes ? detail.minutes() : detail.summary();
            var pdf = review.readPdf(round, root, minutes ? 1 : 2, reviewer);
            assertThat(pdf.id()).isNotEqualTo(original.fileId());
            assertThat(evidence.fileId()).isEqualTo(Long.toString(pdf.id()));
            // STUB copies the bytes. Only the last verified output ID distinguishes it from earlier files.
            long lastOutput = jdbc.queryForObject("""
                    SELECT TOP (1) o.tep_dinh_kem_id
                    FROM dbo.RLLenhKy c JOIN dbo.tep_ket_qua_ky o ON o.id=c.KetQuaTepID
                    WHERE c.YeuCauKyID=? AND c.TrangThai='SIGNED' AND o.trang_thai_toan_ven='verified'
                    ORDER BY c.ThuTuBanKy DESC
                    """, Long.class, original.requestId());
            assertThat(pdf.id()).isEqualTo(lastOutput);
            assertThat(evidence.sha256()).isEqualTo(pdf.sha256());
        }
        assertThatThrownBy(() -> review.readPdf(round + 1, root, 1, reviewer)).isInstanceOf(DrlProblem.class);
        when(access.checkManagement(reviewer, FoundationAuthzPort.SubsystemCode.DRL, "drl.record.review"))
                .thenReturn(AuthorizationDecision.allow(), AuthorizationDecision.allow(), AuthorizationDecision.allow(),
                        AuthorizationDecision.deny(DenialReason.PERMISSION_DENIED));
        assertThatThrownBy(() -> review.confirm(round, root, reviewer))
                .isInstanceOfSatisfying(DrlProblem.class, failure -> assertThat(failure.status().value()).isEqualTo(403));
        when(access.checkManagement(reviewer, FoundationAuthzPort.SubsystemCode.DRL, "drl.record.review"))
                .thenReturn(AuthorizationDecision.allow());
        assertThat(review.detail(round, root, reviewer).confirmedAt()).isNull();
        var corrupt = mock(ManagedFiles.class, org.mockito.AdditionalAnswers.delegatesTo(managed));
        long summaryFile = Long.parseLong(detail.summary().fileId());
        var valid = managed.read(summaryFile);
        byte[] altered = valid.bytes();
        altered[altered.length - 1] ^= 1;
        org.mockito.Mockito.doReturn(new ManagedFiles.Pdf(summaryFile, valid.name(), valid.sha256(), altered))
                .when(corrupt).read(summaryFile);
        var damaged = new DrlRecordReviewService(new DrlReviewRepository(jdbc), new DrlClassRepository(jdbc),
                new DrlDossierRepository(jdbc), access, students, documents, corrupt, manager);
        assertThatThrownBy(() -> damaged.confirm(round, root, reviewer))
                .isInstanceOfSatisfying(DrlProblem.class, failure -> assertThat(failure.status().value()).isEqualTo(409));
        assertUnconfirmed(review, round, root, reviewer);

        var interrupted = spy(new DrlReviewRepository(jdbc));
        doAnswer(call -> {
            call.callRealMethod();
            throw new IllegalStateException("SIMULATED failure after audit");
        }).when(interrupted).confirm(round, root, reviewer);
        var failing = new DrlRecordReviewService(interrupted, new DrlClassRepository(jdbc),
                new DrlDossierRepository(jdbc), access, students, documents, managed, manager);
        assertThatThrownBy(() -> failing.confirm(round, root, reviewer))
                .isInstanceOf(IllegalStateException.class).hasMessage("SIMULATED failure after audit");
        assertUnconfirmed(review, round, root, reviewer);

        var receipt = review.confirm(round, root, reviewer);
        assertThat(receipt.replayed()).isFalse();
        assertThat(receipt.confirmerId()).isEqualTo(Long.toString(reviewer));
        var replay = review.confirm(round, root, actor.userId());
        assertThat(replay.replayed()).isTrue();
        assertThat(replay.confirmedAt()).isEqualTo(receipt.confirmedAt());
        assertThat(replay.confirmerId()).isEqualTo(receipt.confirmerId());
        assertThat(review.detail(round, root, reviewer).allowedActions()).isEmpty();
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM dbo.nhat_ky_thao_tac
                WHERE hanh_dong='RL_XAC_NHAN_CTSV' AND loai_doi_tuong='RLLopDot' AND doi_tuong_id=?
                """, Integer.class, Long.toString(root))).isOne();
    }

    private void assertUnconfirmed(DrlRecordReviewService review, long round, long root, long reviewer) {
        var detail = review.detail(round, root, reviewer);
        assertThat(detail.confirmedAt()).isNull();
        assertThat(detail.confirmerId()).isNull();
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM dbo.nhat_ky_thao_tac
                WHERE hanh_dong='RL_XAC_NHAN_CTSV' AND loai_doi_tuong='RLLopDot' AND doi_tuong_id=?
                """, Integer.class, Long.toString(root))).isZero();
    }

    @Test
    void proposalUploadReplayAndDownloadKeepBothSignedDocumentsIntact() throws Exception {
        var classes = new DrlClassRepository(jdbc);
        var reviews = new DrlReviewRepository(jdbc);
        var store = new DrlDossierRepository(jdbc);
        var documents = new ManagedDocuments(jdbc, managed);
        var adjust = new DrlAdjustmentService(new DrlAdjustmentRepository(jdbc), reviews, classes,
                new DrlFormRepository(jdbc), access, mock(StudentReferenceSource.class), managed, manager);
        long root = classroom.classRoundId();
        long round = classroom.roundId();
        long user = operator.userId();
        var ballots = classes.ballots(root);
        var target = new Target(round, root, ballots.getFirst().ballotId());
        var unrelated = new Target(round, root, ballots.getLast().ballotId());
        UUID uploadKey = UUID.randomUUID();
        assertThatThrownBy(() -> adjust.upload(user, round, root, uploadKey, () -> {
            throw new AssertionError("Read upload before faculty signature");
        })).isInstanceOf(DrlProblem.class);
        finishSigning();
        var tx = new TransactionTemplate(manager);
        java.util.function.Supplier<java.util.List<ManagedDocuments.Document>> readSigned = () -> tx.execute(status -> {
            classes.lockClass(classes.find(root).orElseThrow(), false);
            var versions = store.links(root).stream().map(DrlDossierRepository.Link::versionId).toList();
            return documents.describe("DRL", versions).stream().map(doc -> store.current(documents, doc)).toList();
        });
        var signed = readSigned.get();
        assertThat(signed).hasSize(2);
        byte[] proposal;
        try (var doc = new PDDocument(); var output = new ByteArrayOutputStream()) {
            doc.addPage(new PDPage());
            doc.save(output);
            proposal = output.toByteArray();
        }
        var input = new PdfInput("request.pdf", proposal);
        var uploaded = adjust.upload(user, round, root, uploadKey, () -> input);
        assertThat(uploaded.replayed()).isFalse();
        var replay = adjust.upload(user, round, root, uploadKey, () -> input);
        assertThat(replay.replayed()).isTrue();
        assertThat(replay.file()).isEqualTo(uploaded.file());
        long file = Long.parseLong(uploaded.file().supportingFileId());
        adjust.save(user, target, new Command("75", "Tờ trình", file, false, UUID.randomUUID()));
        assertThat(adjust.download(user, target, file).bytes()).containsExactly(proposal);
        assertThatThrownBy(() -> adjust.download(user, unrelated, file))
                .isInstanceOfSatisfying(DrlProblem.class, failure -> assertThat(failure.status().value()).isEqualTo(404));
        assertThat(readSigned.get()).isEqualTo(signed);
        assertThat(reviews.require(round, root).confirmedAt()).isNull();
    }

    @Test
    void resultsFollowAssignmentAndPublicationWithoutExposingDrafts() throws Exception {
        var students = mock(StudentReferenceSource.class);
        var classes = new DrlClassRepository(jdbc);
        var store = new DrlResultRepository(jdbc);
        var documents = new ManagedDocuments(jdbc, managed);
        var dossiers = new DrlDossierRepository(jdbc);
        var reviews = new DrlReviewRepository(jdbc);
        var results = new DrlResultService(store, classes, dossiers, new DrlFormRepository(jdbc), access, students, manager);
        var progress = new DrlProgressService(store, results, students, documents, manager);
        long root = classroom.classRoundId();
        long round = classroom.roundId();
        long term = classroom.semesterId();
        long user = operator.userId();
        var faculty = new UserIdentity(user, null, classroom.advisorId());
        var wrong = new UserIdentity(user, null, Long.MAX_VALUE);
        var ballots = classes.ballots(root);
        long ballot = ballots.getFirst().ballotId();
        var names = ballots.stream().collect(java.util.stream.Collectors.toMap(b -> b.studentId(),
                b -> new StudentReferenceSource.StudentIdentity(b.studentId(), "TEST", "Demo", null)));
        when(students.studentIdentities(any())).thenReturn(names);
        when(students.classIdentities(any())).thenReturn(java.util.Map.of(classroom.classId(),
                new StudentReferenceSource.TrainingClass(classroom.classId(), "23A", "Demo")));
        when(students.unitIdentities(any())).thenReturn(java.util.Map.of(classroom.facultyId(),
                new StudentReferenceSource.ManagingUnit(classroom.facultyId(), "K", "Khoa", "199")));
        when(students.semesterIdentities(any())).thenReturn(java.util.Map.of(term,
                new StudentReferenceSource.SemesterIdentity(term, "2610", "HK I")));
        assertThat(progress.rounds(faculty).items()).extracting(item -> item.roundId()).contains(Long.toString(round));
        assertThat(progress.rounds(wrong).items()).isEmpty();
        assertThat(progress.unitProgress(wrong, round, null, root, 0, 20).items()).isEmpty();
        var before = progress.unitProgress(faculty, round, null, root, 0, 20).items().getFirst();
        assertThat(before.minutesDocumentId()).isNull();
        assertThat(before.summaryDocumentId()).isNull();
        assertThat(before.signedCount()).isZero();
        assertThat(progress.progress(wrong, null, null, root, 0, 20).items()).isEmpty();
        assertThatThrownBy(() -> results.facultyResults(faculty, root, 0, 20)).isInstanceOf(DrlProblem.class);
        assertThatThrownBy(() -> results.detail(operator, round, root, ballot)).isInstanceOf(DrlProblem.class);
        long failedAttempt = interrupt(Scenario.UPLOAD_NOT_EXECUTED);
        assertThat(decide(failedAttempt, Action.confirmNotExecuted).result().state()).isEqualTo("FAILED");
        org.mockito.Mockito.doCallRealMethod().when(provider).upload(any(), any());
        finishSigning();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.RLLenhKy WHERE BuocKyID=?",
                Integer.class, slotId)).isEqualTo(2);
        var sent = progress.unitProgress(faculty, round, null, root, 0, 20);
        assertThat(sent.items().getFirst().summaryDocumentId()).isNotNull();
        assertThat(sent.items().getFirst().minutesDocumentId()).isNotNull();
        assertThat(sent.meta()).containsEntry("facultySignedClassCount", 1L);
        var summary = progress.progress(operator, round, null, null, 0, 1);
        assertThat(summary.items().getFirst().summaryDocumentId()).isNull();
        assertThat(summary.meta().get("signedCount")).isEqualTo(5);
        assertThat(summary.items().getFirst().signedCount()).isEqualTo(5);
        assertThat(summary.items().getFirst().advisorConfirmed()).isTrue();
        assertThat(summary.items().getFirst().advisorConfirmedAt()).isNotNull();
        var guard = mock(FoundationAuthzPort.class);
        when(guard.checkManagement(anyLong(), any(), anyString()))
                .thenReturn(AuthorizationDecision.deny(DenialReason.PERMISSION_REVOKED_OR_CHANGED));
        var restricted = new DrlResultService(store, classes, dossiers, new DrlFormRepository(jdbc), guard, students, manager);
        for (long target : new long[]{ballot, Long.MAX_VALUE}) {
            assertThatThrownBy(() -> restricted.detail(operator, round, root, target))
                    .isInstanceOfSatisfying(DrlProblem.class, p ->
                            assertThat(p.errorCode()).isEqualTo("PERMISSION_REVOKED_OR_CHANGED"));
        }
        assertThat(results.facultyResults(faculty, root, 0, 1).page().totalElements()).isEqualTo(2);
        assertThatThrownBy(() -> results.detail(wrong, null, root, ballot)).isInstanceOf(DrlProblem.class);
        assertThat(results.detail(faculty, null, root, ballot).scores()).allMatch(cell -> cell.selfScore() == null);
        assertThat(results.detail(operator, round, root, ballot).result().published()).isFalse();
        var empty = results.semester(user, term, 0, 1);
        assertThat(empty.items()).isEmpty();
        assertThat((java.util.List<?>) empty.meta().get("distribution")).hasSize(6).allMatch(value ->
                value instanceof pbl6.ctsv.drl.dto.results.DrlResults.Bucket bucket
                        && bucket.percentage() == null && bucket.denominator() == 0);
        var review = new DrlRecordReviewService(reviews, classes, dossiers, access, students, documents, managed, manager);
        var approver = mock(FoundationAuthzPort.class);
        when(approver.checkManagement(anyLong(), any(), anyString()))
                .thenReturn(AuthorizationDecision.deny(DenialReason.PERMISSION_DENIED));
        when(approver.checkManagement(user, FoundationAuthzPort.SubsystemCode.DRL, "drl.round.approve"))
                .thenReturn(AuthorizationDecision.allow());
        var approvalResults = new DrlResultService(store, classes, dossiers, new DrlFormRepository(jdbc),
                approver, students, manager);
        assertThat(approvalResults.detail(operator, round, root, ballot).result().ballotId())
                .isEqualTo(Long.toString(ballot));
        review.confirm(round, root, user);
        assertThat(approvalResults.detail(operator, round, root, ballot).result().ballotId())
                .isEqualTo(Long.toString(ballot));
        new DrlPublicationService(new DrlPublicationRepository(jdbc), reviews, access, students, manager,
                new DrlContextualRoleContributor(jdbc.getDataSource(), java.time.Clock.systemUTC())).publish(user, round);
        var page = results.semester(user, term, 0, 1);
        assertThat(page.page().totalElements()).isEqualTo(2);
        assertThat((java.util.List<?>) page.meta().get("distribution")).hasSize(6);
        assertThat(page.items().getFirst().published()).isTrue();
        assertThat(page.items().getFirst().finalScore()).isEqualTo("0.0");
        var next = results.semester(user, term, 1, 1);
        assertThat(next.meta()).isEqualTo(page.meta());
        assertThat(next.items().getFirst().studentId()).isNotEqualTo(page.items().getFirst().studentId());
        when(access.checkManagement(user, FoundationAuthzPort.SubsystemCode.DRL, "drl.round.read"))
                .thenReturn(AuthorizationDecision.deny(DenialReason.PERMISSION_DENIED));
        assertThatThrownBy(() -> results.semester(user, term, 0, 1))
                .isInstanceOfSatisfying(DrlProblem.class, p -> assertThat(p.status().value()).isEqualTo(403));
    }

    private void finishSigning() {
        for (var original : originals) {
            signAsAssigned(original, "lop_truong");
        }
        actor = new UserIdentity(insert(jdbc, "INSERT dbo.nguoi_dung(ho_ten) VALUES(N'Advisor')"),
                null, classroom.advisorId());
        for (var original : originals) {
            signAsAssigned(original, "gvcn");
        }
        var summary = originals.stream().filter(doc -> doc.type().equals("BANG_TONG_HOP")).findFirst().orElseThrow();
        signAsAssigned(summary, "khoa");
    }

    private void signAsAssigned(ManagedDocuments.Document original, String role) {
        var view = service.get(actor, account, original.documentId());
        var slot = original.slots().stream().filter(value -> role.equals(value.role())).findFirst().orElseThrow();
        var outcome = service.sign(actor, account, original.documentId(), slot.id(),
                UUID.randomUUID(), view.etag());
        assertThat(outcome.result().state()).isEqualTo("SIGNED");
    }

    @Test
    void replayWithOriginalTagReturnsCommittedResultWithoutRepeatingIo() {
        var first = sign(key, tag);
        assertThat(first.status()).isEqualTo(200);
        assertThat(first.result().state()).isEqualTo("SIGNED");
        assertThat(first.replayed()).isFalse();
        assertThat(service.get(actor, account, documentId).etag()).isNotEqualTo(tag);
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
        var fresh = service.get(actor, account, documentId).etag();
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
        assertThat(service.get(actor, account, documentId).etag()).isNotEqualTo(tag);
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

    @Test
    void restartAfterCommittedIntentKeepsUnknownBlockedAndReleasesOnlyUnfinishedClaim() {
        long id = interrupt(Scenario.SIGN_LOST);
        var saved = new DrlSigningLedger(jdbc).find(actor.userId(), key).orElseThrow();
        jdbc.update("""
                UPDATE dbo.RLLenhKy SET TrangThai='IN_PROGRESS',HttpGoc=NULL,KetQuaGoc=NULL WHERE ID=? AND PhienBan=?
                """, id, saved.fence());
        var recovery = reopen();
        assertThatThrownBy(() -> recovery.get(operator, id)).isInstanceOf(DrlProblem.class);
        recovery.resumeAfterConfirmedStop(id);
        var view = recovery.get(operator, id);
        assertThat(view.detail().state()).isEqualTo("PENDING_RECONCILIATION");
        assertThat(sign(key, tag).status()).isEqualTo(202);
        var journal = new pbl6.ctsv.drl.repository.signing.DrlReconciliationLedger(jdbc);
        var claim = new TransactionTemplate(manager).execute(s -> journal.claim(
                new pbl6.ctsv.drl.repository.signing.DrlReconciliationLedger.Command(operator.userId(),
                        UUID.randomUUID(), new byte[32], id, java.util.Base64.getUrlDecoder().decode(view.detail().fence()),
                        Action.acceptSigningReceipt, "Interrupted claim", reference(id))));
        assertThatThrownBy(() -> recovery.get(operator, id)).isInstanceOf(DrlProblem.class);
        recovery.resumeAfterConfirmedStop(id);
        assertThat(recovery.get(operator, id).etag()).isNotEqualTo(view.etag());
        assertThatThrownBy(() -> new TransactionTemplate(manager).executeWithoutResult(s -> journal.release(claim)))
                .isInstanceOf(org.springframework.dao.OptimisticLockingFailureException.class);
        decide(id, Action.acceptSigningReceipt);
        assertThat(decide(id, Action.retrySave).result().state()).isEqualTo("SIGNED");
    }

    @Test
    void revokedDuringLostResponseCannotSeeTheStoredPendingResult() {
        var lost = new StubDrlSigningPort(Scenario.SIGN_LOST, directory);
        doAnswer(call -> {
            when(access.checkDynamic(any(), any(), anyString())).thenReturn(AuthorizationDecision.deny(DenialReason.PERMISSION_DENIED));
            return lost.sign(call.getArgument(0), call.getArgument(1), call.getArgument(2));
        }).when(provider).sign(any(), any(), any());
        try {
            rejects(key, tag, 403, "PERMISSION_DENIED");
        } finally {
            var attempt = new DrlSigningLedger(jdbc).find(actor.userId(), key).orElseThrow();
            assertThat(attempt.originalResult()).isEqualTo("PENDING_RECONCILIATION");
            decide(attempt.id(), Action.acceptSigningReceipt);
            decide(attempt.id(), Action.retrySave);
            assertThat(jdbc.queryForObject("""
                    SELECT COUNT(*) FROM dbo.RLLenhKy l JOIN dbo.bien_nhan_ky n ON n.id=l.BienNhanKyID
                    JOIN dbo.RLDoiSoatKy d ON d.LenhKyID=l.ID AND d.HanhDong='acceptSigningReceipt'
                    WHERE l.ID=? AND n.thoi_diem_ky=d.ThoiDiemCanCu
                    """, Integer.class, attempt.id())).isOne();
        }
    }

    private DrlReconciliationService reopen() {
        var source = mock(StudentReferenceSource.class);
        when(source.classIdentities(any())).thenAnswer(call -> call.<java.util.Set<Long>>getArgument(0).stream()
                .collect(java.util.stream.Collectors.toMap(i -> i, i -> new StudentReferenceSource.TrainingClass(i, "102", "Lớp thử"))));
        when(source.unitIdentities(any())).thenAnswer(call -> call.<java.util.Set<Long>>getArgument(0).stream()
                .collect(java.util.stream.Collectors.toMap(i -> i, i -> new StudentReferenceSource.ManagingUnit(i, "IT", "CNTT"))));
        return new DrlReconciliationService(jdbc, manager, new DrlClassRepository(jdbc),
                new DrlDossierRepository(jdbc), access, managed, new StubDrlSigningPort(directory),
                new ObjectMapper(), Clock.systemUTC(), source);
    }

    private long interrupt(Scenario scenario) {
        var interrupted = new StubDrlSigningPort(scenario, directory);
        if (scenario.name().startsWith("UPLOAD")) {
            doAnswer(call -> interrupted.upload(call.getArgument(0), call.getArgument(1)))
                    .when(provider).upload(any(), any());
        } else {
            doAnswer(call -> interrupted.sign(call.getArgument(0), call.getArgument(1), call.getArgument(2)))
                    .when(provider).sign(any(), any(), any());
        }
        var first = sign(key, tag);
        assertThat(first.status()).isEqualTo(202);
        assertThat(first.result().state()).isEqualTo("PENDING_RECONCILIATION");
        return Long.parseLong(first.result().attemptId());
    }

    private String reference(long id) {
        return StubDrlSigningPort.reference(UUID.fromString(jdbc.queryForObject("""
                SELECT a.ma_lien_ket_yeu_cau FROM dbo.RLLenhKy l JOIN dbo.lan_goi_dich_vu_ky a
                ON a.id=COALESCE(l.LanKyID,l.LanTaiLenID) WHERE l.ID=?
                """, String.class, id)));
    }

    private Outcome decide(long id, Action action) {
        var current = reopen().get(operator, id);
        return reopen().decide(operator, id, action, UUID.randomUUID(), current.etag(),
                current.detail().fence(), "Checked with STUB", action == Action.retrySave ? null : reference(id));
    }

    @Test
    void lostSignatureDoesNotCloseOrSendAgain() {
        long id = interrupt(Scenario.SIGN_LOST);
        var recovery = reopen();
        var matches = recovery.list(operator, 0, 100, new Filter("SIGN", null, null, null));
        var item = matches.items().stream().filter(r -> r.attemptId().equals("" + id)).findFirst().orElseThrow();
        assertThat(item.context().className()).isEqualTo("Lớp thử");
        assertThat(matches.meta()).containsKeys("rounds", "faculties");
        var filter = new Filter("SIGN", Long.valueOf(item.context().roundId()), "IT", "lop thu");
        assertThat(recovery.list(operator, 0, 100, filter).items()).contains(item);
        assertThat(recovery.list(operator, 0, 1, new Filter(null, null, null, "#" + id)).items()).containsExactly(item);
        assertThat(recovery.list(operator, 0, 1, new Filter(null, null, "OTHER", null)).items()).isEmpty();
        var other = new Filter("SIGN", Long.MAX_VALUE, null, null);
        assertThat(recovery.list(operator, 0, 20, other).items()).isEmpty();
        assertThat(recovery.list(operator, 1, 1, filter).items()).isEmpty();
        var view = recovery.get(operator, id);
        assertThat(view.detail().context()).isEqualTo(item.context());
        var proof = reference(id);
        assertThat(view.detail().evidenceRef()).isEqualTo(proof);
        assertThat(view.detail().allowedActions()).containsExactly("acceptSigningReceipt");
        var decisionKey = UUID.randomUUID();
        assertThatThrownBy(() -> recovery.decide(operator, id, Action.acceptSigningReceipt, decisionKey,
                view.etag(), view.detail().fence(), "Invalid reference", "WRONG"))
                .isInstanceOfSatisfying(DrlProblem.class, p -> assertThat(p.errorCode()).isEqualTo("DRL_RECONCILIATION_EVIDENCE_INVALID"));
        assertThatThrownBy(() -> recovery.decide(operator, id, Action.acceptSigningReceipt, decisionKey,
                view.etag(), view.detail().fence(), "Correct reference", proof))
                .isInstanceOfSatisfying(DrlProblem.class, p -> assertThat(p.status().value()).isEqualTo(412));
        var fresh = recovery.get(operator, id);
        var accepted = recovery.decide(operator, id, Action.acceptSigningReceipt, decisionKey,
                fresh.etag(), fresh.detail().fence(), "Correct reference", proof);
        assertThat(accepted.result().state()).isEqualTo("PENDING_SAVE");
        assertThat(accepted.status()).isEqualTo(200);
        assertThat(decide(id, Action.retrySave).result().state()).isEqualTo("SIGNED");
        assertThatThrownBy(() -> reopen().get(operator, id)).isInstanceOfSatisfying(DrlProblem.class,
                p -> assertThat(p.status().value()).isEqualTo(404));
        io.clear();
        var replay = reopen().decide(operator, id, Action.acceptSigningReceipt, decisionKey,
                fresh.etag(), fresh.detail().fence(), "Correct reference", proof);
        assertThat(replay.replayed()).isTrue();
        assertThat(replay.result()).isEqualTo(accepted.result());
        assertThat(sign(key, tag).result().state()).isEqualTo("PENDING_RECONCILIATION");
        assertThat(io).isEmpty();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.lan_goi_dich_vu_ky WHERE buoc_ky_id=? AND loai_thao_tac='SIGN'",
                Integer.class, slotId)).isOne();
        when(access.checkManagement(anyLong(), any(), anyString())).thenReturn(AuthorizationDecision.deny(DenialReason.PERMISSION_DENIED));
        assertThatThrownBy(() -> recovery.decide(operator, id, Action.acceptSigningReceipt, decisionKey,
                fresh.etag(), fresh.detail().fence(), "Correct reference", proof))
                .isInstanceOfSatisfying(DrlProblem.class, p -> assertThat(p.status().value()).isEqualTo(403));
    }

    @Test
    void uploadRecoveryDoesNotSignAndNextCommandReusesDocument() {
        long id = interrupt(Scenario.UPLOAD_LOST);
        assertThatThrownBy(() -> decide(id, Action.confirmNotExecuted)).isInstanceOfSatisfying(DrlProblem.class,
                p -> assertThat(p.errorCode()).isEqualTo("DRL_RECONCILIATION_EVIDENCE_INVALID"));
        assertThat(decide(id, Action.recordUploadedDocument).result().state()).isEqualTo("UPLOAD_RESOLVED");
        assertThat(io).doesNotContain("sign");
        assertThat(sign(UUID.randomUUID(), service.get(actor, account, documentId).etag()).status()).isEqualTo(200);
        org.mockito.Mockito.verify(provider).upload(any(), any());
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.EnumSource(value=Scenario.class, names={"UPLOAD_NOT_EXECUTED","SIGN_NOT_EXECUTED"})
    void onlyDefinitiveNonExecutionAllowsNewAttempt(Scenario scenario) {
        long id = interrupt(scenario);
        assertThat(decide(id, Action.confirmNotExecuted).result().state()).isEqualTo("FAILED");
        org.mockito.Mockito.doCallRealMethod().when(provider).upload(any(), any());
        org.mockito.Mockito.doCallRealMethod().when(provider).sign(any(), any(), any());
        assertThat(sign(UUID.randomUUID(), service.get(actor, account, documentId).etag()).status()).isEqualTo(200);
    }

    @Test
    void retryDetectsCorruptStorageAfterTemporaryFailureWithoutSigningAgain() {
        failStorage = true;
        var response = sign(key, tag);
        long id = Long.parseLong(response.result().attemptId());
        assertThat(response.result().state()).isEqualTo("PENDING_SAVE");
        assertThat(reopen().get(operator, id).detail().anomaly()).isFalse();

        failStorage = false;
        corruptDownload = true;
        assertThat(decide(id, Action.retrySave).status()).isEqualTo(202);
        var pending = reopen().get(operator, id).detail();
        assertThat(pending.state()).isEqualTo("PENDING_SAVE");
        assertThat(pending.anomaly()).isTrue();

        corruptDownload = false;
        assertThat(decide(id, Action.retrySave).result().state()).isEqualTo("SIGNED");
        assertThat(io.stream().filter("sign"::equals).count()).isOne();
    }

    @Test
    void wrongOutputAndStorageFailureKeepSameReceiptUntilVerifiedSave() {
        doAnswer(call -> new byte[]{1,2,3}).when(provider).download(any(),any(),any());
        var response = sign(key, tag);
        assertThat(response.result().state()).isEqualTo("PENDING_SAVE");
        long id = Long.parseLong(response.result().attemptId());
        assertThat(reopen().get(operator, id).detail().anomaly()).isTrue();
        failStorage = true;
        assertThat(decide(id, Action.retrySave).status()).isEqualTo(202);
        failStorage = false;
        assertThat(decide(id, Action.retrySave).status()).isEqualTo(200);
        assertThat(sign(key, tag).status()).isEqualTo(202);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.bien_nhan_ky WHERE buoc_ky_id=?", Integer.class, slotId)).isOne();
        assertThat(io.stream().filter("sign"::equals).count()).isOne();
    }

    @Test
    void fiveSlotsThroughSharedHttpAndSql() throws Exception {
        DrlSigningHttpJourney.verify(jdbc, manager, signingClasses, access, managed, directory, actor, classroom, originals);
    }

    @Test
    void emailChangeRequiresANewConfirmationBeforeAnyCaCall() {
        currentEmail = "changed@example.test";
        rejects(key, tag, 412, "ETAG_MISMATCH");
        assertThat(service.get(actor, account, documentId).document().signingEmail()).isEqualTo(currentEmail);
        assertThat(io).doesNotContain("certificate", "sign");
    }

    @Test
    void disabledCaKeepsReadAccessAndCannotStartAnAttempt() {
        org.mockito.Mockito.doReturn(false).when(provider).enabled();
        var current = service.get(actor, account, documentId);
        assertThat(current.document().signingEmail()).isNull();
        assertThat(current.document().file().fileId()).isNotBlank();
        assertThat(current.document().signingSlots()).allMatch(slot -> slot.allowedActions().isEmpty());
        rejects(key, current.etag(), 503, "DEPENDENCY_UNAVAILABLE");
        assertThat(io).isEmpty();
    }

    @Test
    void refreshFailureBeforeUploadIsNotAnUnknownWrite() {
        org.mockito.Mockito.doAnswer(call -> {
            pbl6.ctsv.ca.DrlSigningLoopback.failRefreshBeforeWrite(true, 503);
            throw new AssertionError("Expected token failure");
        }).doCallRealMethod().when(provider).upload(any(), any());
        assertTokenFailureBeforePost("UPLOAD");
    }

    @Test
    void refreshFailureBeforeSignIsNotARejectionOfTheSignature() {
        org.mockito.Mockito.doAnswer(call -> {
            pbl6.ctsv.ca.DrlSigningLoopback.failRefreshBeforeWrite(false, 400);
            throw new AssertionError("Expected token failure");
        }).doCallRealMethod().when(provider).sign(any(), any(), any());
        assertTokenFailureBeforePost("SIGN");
    }

    private void assertTokenFailureBeforePost(String phase) {
        rejects(key, tag, 503, "DEPENDENCY_UNAVAILABLE");
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM dbo.RLLenhKy l JOIN dbo.lan_goi_dich_vu_ky a
                    ON a.id=COALESCE(l.LanKyID,l.LanTaiLenID)
                WHERE l.BuocKyID=? AND l.TrangThai='FAILED' AND l.GiaiDoan=?
                    AND a.ket_luan='NOT_EXECUTED' AND a.ma_http IS NULL AND a.co_the_da_thay_doi_ben_ngoai=0
                """, Integer.class, slotId, phase)).isOne();
        io.clear();
        rejects(key, tag, 503, "DEPENDENCY_UNAVAILABLE");
        assertThat(io).isEmpty();
        assertThat(sign(UUID.randomUUID(), service.get(actor, account, documentId).etag()).status()).isEqualTo(200);
    }

    @Test
    void unavailableCheckpointBeforeDispatchDoesNotStrandTheUpload() {
        org.mockito.Mockito.doThrow(new pbl6.ctsv.shared.ca.CaFailure("CA_CHECKPOINT_UNAVAILABLE"))
                .doCallRealMethod().when(provider).upload(any(), any());
        rejects(key, tag, 503, "DEPENDENCY_UNAVAILABLE");
        assertThat(io).doesNotContain("sign");
        assertThat(sign(UUID.randomUUID(), service.get(actor, account, documentId).etag()).status()).isEqualTo(200);
    }

    @Test
    void changedRemoteRevisionFlagsAnomalyWithoutPostingTheNextSignature() {
        var leader = actor;
        actor = new UserIdentity(operator.userId(), null, classroom.advisorId());
        signAsAssigned(originals.stream().filter(doc -> doc.documentId() == documentId).findFirst().orElseThrow(), "gvcn");
        actor = leader;
        org.mockito.Mockito.doThrow(new pbl6.ctsv.shared.ca.CaFailure("CA_REVISION_MISMATCH"))
                .when(provider).checkCurrent(any(), anyString());
        var current = service.get(actor, account, documentId);
        rejects(key, current.etag(), 409, "DRL_SIGNING_INTEGRITY_CONFLICT");
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM dbo.RLLenhKy WHERE BuocKyID=? AND TrangThai='FAILED'
                    AND GiaiDoan='CHECK' AND CoBatThuong=1 AND LanKyID IS NULL
                """, Integer.class, slotId)).isOne();
        assertThat(io.stream().filter("sign"::equals)).hasSize(1);
        assertThat(service.get(actor, account, documentId).document().file()).isEqualTo(current.document().file());
    }

    @Test
    void signerClaimBlocksAnOperatorWithAnOlderViewUntilTheSameFileIsSaved() {
        doAnswer(call -> new byte[]{1}).when(provider).download(any(), any(), any());
        long id = Long.parseLong(sign(key, tag).result().attemptId());
        var operatorView = reopen().get(operator, id);
        var signerView = service.get(actor, account, documentId);
        doAnswer(call -> {
            assertThat(TransactionSynchronizationManager.isActualTransactionActive()).isFalse();
            assertThatThrownBy(() -> reopen().decide(operator, id, Action.retrySave, UUID.randomUUID(),
                    operatorView.etag(), operatorView.detail().fence(), "Kiểm tra đồng thời", null))
                    .isInstanceOfSatisfying(DrlProblem.class, error -> assertThat(error.status().value()).isEqualTo(412));
            return call.callRealMethod();
        }).when(provider).download(any(), any(), any());
        var saved = service.retrySave(actor, documentId, id, UUID.randomUUID(), signerView.etag());
        assertThat(saved.result().state()).isEqualTo("SIGNED");
        assertThat(jdbc.queryForObject("SELECT SoLanTai FROM dbo.RLLenhKy WHERE ID=?", Integer.class, id)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.RLDoiSoatKy WHERE LenhKyID=?", Integer.class, id)).isOne();
        assertThat(io.stream().filter("sign"::equals)).hasSize(1);
    }

    @Test
    void originalSignerCanRecoverLostStorageAcknowledgementWithoutSigningOrUploadingAgain() {
        failStorage = true;
        long id = Long.parseLong(sign(key, tag).result().attemptId());
        failStorage = false;
        var pending = service.get(actor, account, documentId);
        UUID command = UUID.randomUUID();
        var completed = service.retrySave(actor, documentId, id, command, pending.etag());
        assertThat(completed.result().state()).isEqualTo("SIGNED");
        assertThat(completed.status()).isEqualTo(200);
        assertThat(service.retrySave(actor, documentId, id, command, pending.etag()).replayed()).isTrue();
        assertThat(io.stream().filter("sign"::equals)).hasSize(1);
        assertThat(io.stream().filter("store"::equals)).hasSize(1);
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM dbo.RLDoiSoatKy WHERE LenhKyID=? AND NguoiXuLyID=?
                    AND HanhDong='retrySave' AND KetQua='SIGNED' AND NhatKyID IS NOT NULL
                """, Integer.class, id, actor.userId())).isOne();
    }

    @Test
    void viewingOwnPreparedSlotIncludesCurrentSigningEmailWithoutCallingCa() {
        var document = new ObjectMapper().valueToTree(service.get(actor, account, documentId).document());
        assertThat(document.path("signingEmail").asText()).isEqualTo("test@example.test");
        assertThat(io).doesNotContain("certificate", "sign");
    }

    @Test
    void pendingSaveHidesUnselectedReceiptAndBlocksNewCommands() {
        failStorage = true;
        assertThat(sign(key, tag).result().state()).isEqualTo("PENDING_SAVE");
        var current = service.get(actor, account, documentId);
        var slot = current.document().signingSlots().stream().filter(s -> s.slotId().equals(Long.toString(slotId)))
                .findFirst().orElseThrow();
        assertThat(slot.state()).isEqualTo("PENDING_SAVE");
        assertThat(slot.signedBy()).isNull();
        assertThat(slot.signedAt()).isNull();
        assertThat(slot.allowedActions()).containsExactly("retrySave");
        rejects(UUID.randomUUID(), current.etag(), 409, "DRL_SIGNING_BUSY");
    }

    @Test
    void busyDocumentRejectsNewIntentWithFreshTag() {
        interrupt(Scenario.SIGN_LOST);
        rejects(UUID.randomUUID(), service.get(actor, account, documentId).etag(), 409, "DRL_SIGNING_BUSY");
    }

    @Test
    void dualRoleAdvisorCanReadButCannotSignAsFacultyBeforeHandover() {
        actor = new UserIdentity(operator.userId(), null, classroom.advisorId());
        var summary = originals.stream().filter(doc -> doc.type().equals("BANG_TONG_HOP")).findFirst().orElseThrow();
        var view = service.get(actor, account, summary.documentId());
        var faculty = view.document().signingSlots().stream().filter(s -> "khoa".equals(s.signerRole())).findFirst().orElseThrow();
        assertThat(faculty.allowedActions()).isEmpty();
        assertThatThrownBy(() -> service.sign(actor, account, summary.documentId(), Long.parseLong(faculty.slotId()),
                key, view.etag())).isInstanceOfSatisfying(DrlProblem.class, p -> {
                    assertThat(p.status().value()).isEqualTo(409);
                    assertThat(p.errorCode()).isEqualTo("DRL_SIGNING_NOT_READY");
                });
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource({
            "503,DEPENDENCY_UNAVAILABLE", "413,PAYLOAD_TOO_LARGE", "415,UNSUPPORTED_MEDIA_TYPE"
    })
    void checkPhaseRecordsFileFailureAndReplaysIt(int status, String code) {
        var failure = mock(pbl6.ctsv.shared.files.FileProblem.class);
        when(failure.status()).thenReturn(status);
        org.mockito.Mockito.doThrow(failure).when(managed).read(anyLong());
        rejects(key, tag, status, code);
        rejects(key, tag, status, code);
        org.mockito.Mockito.verify(managed).read(anyLong());
        assertThat(io).isEmpty();
    }

    @org.junit.jupiter.params.ParameterizedTest
    @org.junit.jupiter.params.provider.CsvSource({
            "PDF_TOO_LARGE,413,PAYLOAD_TOO_LARGE", "PDF_GEOMETRY_INVALID,409,DRL_SIGNING_INTEGRITY_CONFLICT",
            "PDF_INVALID,409,DRL_SIGNING_INTEGRITY_CONFLICT"
    })
    void checkPhaseRejectsInvalidPdfBeforeCallingProvider(String reason, int status, String code) {
        try (var pdf = org.mockito.Mockito.mockStatic(pbl6.ctsv.shared.ca.CaPdfPreflight.class)) {
            pdf.when(() -> pbl6.ctsv.shared.ca.CaPdfPreflight.sha256(any(byte[].class))).thenCallRealMethod();
            pdf.when(() -> pbl6.ctsv.shared.ca.CaPdfPreflight.inspect(any(), any()))
                    .thenThrow(new pbl6.ctsv.shared.ca.CaFailure(reason));
            rejects(key, tag, status, code);
            assertThat(io).doesNotContain("certificate", "sign");
        }
    }

    @Test
    void missingCoordinatesDisableSigningAndFailClosedOnPdfVerification() {
        jdbc.update("UPDATE dbo.buoc_ky SET so_trang=NULL,toa_do_x=NULL,toa_do_y=NULL,chieu_rong=NULL,chieu_cao=NULL WHERE id=?", slotId);
        var current = service.get(actor, account, documentId);
        assertThat(current.document().signingSlots()).filteredOn(s -> s.slotId().equals(Long.toString(slotId)))
                .singleElement().satisfies(s -> assertThat(s.allowedActions()).isEmpty());
        rejects(key, current.etag(), 409, "DRL_SIGNING_NOT_READY");
    }

    @Test
    void recoveryRejectsMissingCoordinateBeforeUnboxingIt() {
        var slot = new ManagedDocuments.Slot(1, 1, "gvcn", null, 2L, 1, null, 5d, 6d, 7d, "prepared");
        byte[] bytes = {1};
        assertThatThrownBy(() -> DrlSignedOutput.checkPdf(bytes, pbl6.ctsv.shared.ca.CaPdfPreflight.sha256(bytes), slot))
                .isInstanceOfSatisfying(DrlProblem.class,
                        p -> assertThat(p.errorCode()).isEqualTo("DRL_SIGNING_INTEGRITY_CONFLICT"));
    }

    @Test
    void advisorConfirmationDoesNotWaitForPendingLeaderOnOtherPdf() {
        var minutes = originals.stream().filter(doc -> doc.documentId() == documentId).findFirst().orElseThrow();
        var summary = originals.stream().filter(doc -> doc.documentId() != documentId).findFirst().orElseThrow();
        var leader = actor;
        actor = new UserIdentity(operator.userId(), null, classroom.advisorId());
        signAsAssigned(minutes, "gvcn");
        assertAdvisorMilestone(false);
        actor = leader;
        failStorage = true;
        assertThat(sign(key, service.get(actor, account, documentId).etag()).result().state()).isEqualTo("PENDING_SAVE");
        failStorage = false;
        actor = new UserIdentity(operator.userId(), null, classroom.advisorId());
        signAsAssigned(summary, "gvcn");
        assertAdvisorMilestone(true);
    }

    private void assertAdvisorMilestone(boolean confirmed) {
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM dbo.RLLopDot WHERE ID=? AND XacNhanGVCN=1 AND NgayXNGVCN IS NOT NULL
                """, Integer.class, classroom.classRoundId())).isEqualTo(confirmed ? 1 : 0);
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM dbo.nhat_ky_thao_tac WHERE hanh_dong='RL_XAC_NHAN_GVCN'
                AND loai_doi_tuong='RLLopDot' AND doi_tuong_id=?
                """, Integer.class, Long.toString(classroom.classRoundId()))).isEqualTo(confirmed ? 1 : 0);
    }


    @Test
    void publishedRoundAllowsOnlyAnAuthorizedReplayOfCompletedSignerRetry() {
        failStorage = true;
        long id = Long.parseLong(sign(key, tag).result().attemptId());
        failStorage = false;
        var originalTag = service.get(actor, account, documentId).etag();
        UUID command = UUID.randomUUID();
        var completed = service.retrySave(actor, documentId, id, command, originalTag);
        assertThat(completed.status()).isEqualTo(200);
        markRoundPublished();
        io.clear();

        var replay = service.retrySave(actor, documentId, id, command, originalTag);
        assertThat(replay.replayed()).isTrue();
        assertThat(replay.status()).isEqualTo(200);
        assertThat(replay.result()).isEqualTo(completed.result());
        org.mockito.Mockito.doReturn(false).when(provider).enabled();
        assertThat(service.retrySave(actor, documentId, id, command, originalTag).replayed()).isTrue();
        assertThatThrownBy(() -> service.retrySave(actor, documentId, id, UUID.randomUUID(), originalTag))
                .isInstanceOfSatisfying(DrlProblem.class, error -> {
                    assertThat(error.status().value()).isEqualTo(403);
                    assertThat(error.errorCode()).isEqualTo("ROUND_READ_ONLY");
                });
        when(access.checkDynamic(any(), any(), anyString())).thenReturn(AuthorizationDecision.deny(DenialReason.PERMISSION_DENIED));
        assertThatThrownBy(() -> service.retrySave(actor, documentId, id, command, originalTag))
                .isInstanceOfSatisfying(DrlProblem.class, error -> assertThat(error.status().value()).isEqualTo(403));
        assertThat(io).isEmpty();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.RLDoiSoatKy WHERE LenhKyID=?", Integer.class, id)).isOne();
    }

    private void markRoundPublished() {
        jdbc.update("""
                UPDATE dbo.RLLopDot SET NgayGuiKhoa=SYSUTCDATETIME(),NgayKhoaKy=SYSUTCDATETIME(),
                    NguoiXNCTSVID=?,NgayXNCTSV=SYSUTCDATETIME() WHERE ID=?
                """, operator.userId(), classroom.classRoundId());
        jdbc.update("UPDATE dbo.RLKhoaDot SET NgayGuiCTSV=SYSUTCDATETIME() WHERE ID=?", classroom.facultyRoundId());
        jdbc.update("UPDATE dbo.RLDot SET TrangThai=2,PhienBanKetQuaCongBo=0 WHERE ID=?", classroom.roundId());
    }

    @Test
    void publishedRoundRejectsReconciliationWithoutTakingClaim() {
        long id = interrupt(Scenario.UPLOAD_LOST);
        var before = reopen().get(operator, id);
        markRoundPublished();
        assertThatThrownBy(() -> reopen().decide(operator, id, Action.recordUploadedDocument, UUID.randomUUID(),
                before.etag(), before.detail().fence(), "Checked with STUB", reference(id)))
                .isInstanceOfSatisfying(DrlProblem.class, problem -> {
                    assertThat(problem.status().value()).isEqualTo(403);
                    assertThat(problem.errorCode()).isEqualTo("ROUND_READ_ONLY");
                });
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.RLDoiSoatKy WHERE LenhKyID=?", Integer.class, id))
                .isZero();
    }

    @Test
    void retrySaveOfFourthAndFifthSlotsAdvancesEachMilestoneOnce() {
        for (var original : originals) {
            signAsAssigned(original, "lop_truong");
        }
        actor = new UserIdentity(operator.userId(), null, classroom.advisorId());
        var minutes = originals.stream().filter(doc -> doc.documentId() == documentId).findFirst().orElseThrow();
        var summary = originals.stream().filter(doc -> doc.documentId() != documentId).findFirst().orElseThrow();
        signAsAssigned(minutes, "gvcn");
        retryMilestone(summary, "gvcn", "RL_GUI_KHOA");
        assertAdvisorMilestone(true);
        assertThat(new DrlDossierRepository(jdbc).state(classroom.classRoundId()).submittedToFacultyAt()).isNotNull();
        retryMilestone(summary, "khoa", "RL_KHOA_KY");
        assertThat(new DrlDossierRepository(jdbc).state(classroom.classRoundId()).facultySignedAt()).isNotNull();
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM dbo.nhat_ky_thao_tac WHERE hanh_dong='RL_KHOA_GUI_CTSV'
                AND loai_doi_tuong='RLKhoaDot' AND doi_tuong_id=?
                """, Integer.class, Long.toString(classroom.facultyRoundId()))).isOne();
        assertThat(io.stream().filter("sign"::equals)).hasSize(5);
    }

    private void retryMilestone(ManagedDocuments.Document doc, String role, String action) {
        var slot = doc.slots().stream().filter(s -> role.equals(s.role())).findFirst().orElseThrow();
        var view = service.get(actor, account, doc.documentId());
        failStorage = true;
        var command = service.sign(actor, account, doc.documentId(), slot.id(), UUID.randomUUID(), view.etag());
        failStorage = false;
        assertThat(command.result().state()).isEqualTo("PENDING_SAVE");
        String sql = """
                SELECT COUNT(*) FROM dbo.nhat_ky_thao_tac WHERE hanh_dong=? AND loai_doi_tuong='RLLopDot'
                AND doi_tuong_id=?
                """;
        String root = Long.toString(classroom.classRoundId());
        assertThat(jdbc.queryForObject(sql, Integer.class, action, root)).isZero();
        long id = Long.parseLong(command.result().attemptId());
        assertThat(decide(id, Action.retrySave).result().state()).isEqualTo("SIGNED");
        assertThat(jdbc.queryForObject(sql, Integer.class, action, root)).isOne();
        assertThat(service.get(actor, account, doc.documentId()).document().signingSlots())
                .filteredOn(s -> s.slotId().equals(Long.toString(slot.id()))).singleElement().satisfies(s -> {
                    assertThat(s.signedBy()).isNotBlank();
                    assertThat(s.signedAt()).isNotNull();
                });
    }


    @Test
    void recoveryPreservesMissingCoordinatesInsteadOfSubstitutingZero() {
        long id = interrupt(Scenario.UPLOAD_LOST);
        jdbc.update("UPDATE dbo.buoc_ky SET toa_do_x=NULL WHERE id=?", slotId);
        var flow = new pbl6.ctsv.drl.repository.signing.DrlSigningFlowRepository(jdbc);
        assertThat(flow.load(id).request().slot().x()).isNull();
        assertUploadCheckFailure(id, 409, "DRL_SIGNING_INTEGRITY_CONFLICT");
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
        var committed = new HashMap<String, PrivateFileStorage.Asset>();
        var storage = mock(PrivateFileStorage.class);
        when(storage.cloud()).thenReturn("drl-signing-test");
        when(storage.publicId(anyString())).thenCallRealMethod();
        when(storage.upload(anyString(), any(), anyLong())).thenAnswer(call -> {
            outsideTransaction("store");
            var asset = new PrivateFileStorage.Asset(UUID.randomUUID().toString(), 1);
            assets.put(asset.id(), Files.readAllBytes(call.<Path>getArgument(1)));
            committed.put(call.getArgument(0), asset);
            if (failStorage) throw new IllegalStateException("Lost storage acknowledgement");
            return asset;
        });
        when(storage.find(anyString())).thenAnswer(call -> {
            outsideTransaction("find");
            return Optional.ofNullable(committed.get(call.<String>getArgument(0)));
        });
        doAnswer(call -> {
            outsideTransaction("read");
            byte[] bytes = assets.get(call.<String>getArgument(0)).clone();
            if (corruptDownload) bytes[0] ^= 1;
            Files.write(call.<Path>getArgument(1), bytes);
            return null;
        }).when(storage).download(anyString(), any(), anyLong());
        return storage;
    }

    @Test
    void uploadReconciliationRejectsAnUnavailableInputAndReleasesClaim() {
        long id = interrupt(Scenario.UPLOAD_LOST);
        org.mockito.Mockito.doThrow(new IllegalStateException("FILE_NOT_READY")).when(managed).read(anyLong());
        assertUploadCheckFailure(id, 409, "DRL_SIGNING_INTEGRITY_CONFLICT");
        assertThat(reopen().get(operator, id).detail().state()).isEqualTo("PENDING_RECONCILIATION");
    }

    @Test
    void uploadReconciliationReleasesClaimWhenStorageIsUnavailable() {
        long id = interrupt(Scenario.UPLOAD_LOST);
        org.mockito.Mockito.doThrow(pbl6.ctsv.shared.files.FileProblem.unavailable()).when(managed).read(anyLong());

        assertUploadCheckFailure(id, 503, "DEPENDENCY_UNAVAILABLE");
        assertThat(reopen().get(operator, id).detail().state()).isEqualTo("PENDING_RECONCILIATION");
    }

    @Test
    void uploadReconciliationRejectsInvalidPdfGeometryAndKeepsAttemptPending() {
        long id = interrupt(Scenario.UPLOAD_LOST);
        try (var pdf = org.mockito.Mockito.mockStatic(pbl6.ctsv.shared.ca.CaPdfPreflight.class)) {
            pdf.when(() -> pbl6.ctsv.shared.ca.CaPdfPreflight.sha256(any(byte[].class))).thenCallRealMethod();
            pdf.when(() -> pbl6.ctsv.shared.ca.CaPdfPreflight.inspect(any(), any()))
                    .thenThrow(new pbl6.ctsv.shared.ca.CaFailure("PDF_GEOMETRY_INVALID"));

            assertUploadCheckFailure(id, 409, "DRL_SIGNING_INTEGRITY_CONFLICT");
        }
        assertThat(reopen().get(operator, id).detail().state()).isEqualTo("PENDING_RECONCILIATION");
    }

    @Test
    void uploadReconciliationReturns412WhenTheClaimFenceChangesBeforeRelease() {
        long id = interrupt(Scenario.UPLOAD_LOST);
        doAnswer(call -> {
            outsideTransaction("read");
            assertThat(jdbc.update("UPDATE dbo.RLLenhKy SET CapNhat=CapNhat WHERE ID=?", id)).isOne();
            throw pbl6.ctsv.shared.files.FileProblem.unavailable();
        }).when(managed).read(anyLong());

        assertUploadCheckFailure(id, 412, "ETAG_MISMATCH");
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM dbo.RLDoiSoatKy WHERE LenhKyID=? AND QuyetDinhLuc IS NULL AND NhatKyID IS NULL
                """, Integer.class, id)).isOne();
    }

    private void assertUploadCheckFailure(long id, int status, String code) {
        assertThatThrownBy(() -> decide(id, Action.recordUploadedDocument))
                .isInstanceOfSatisfying(DrlProblem.class, problem -> {
                    assertThat(problem.status().value()).isEqualTo(status);
                    assertThat(problem.errorCode()).isEqualTo(code);
                });
    }

    private void outsideTransaction(String operation) {
        assertThat(TransactionSynchronizationManager.isActualTransactionActive()).as(operation).isFalse();
        io.add(operation);
    }
}

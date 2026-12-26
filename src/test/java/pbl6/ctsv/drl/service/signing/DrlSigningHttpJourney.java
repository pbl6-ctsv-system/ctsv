package pbl6.ctsv.drl.service.signing;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Path;
import java.time.Clock;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import pbl6.ctsv.ca.DrlSigningLoopback;
import pbl6.ctsv.drl.repository.classroom.DrlClassRepository;
import pbl6.ctsv.drl.repository.dossier.DrlDossierRepository;
import pbl6.ctsv.drl.repository.signing.DrlSigningLedger;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.UserIdentity;
import pbl6.ctsv.foundation.api.SigningIdentityPort;
import pbl6.ctsv.foundation.api.SigningIdentityPort.SigningIdentity;
import pbl6.ctsv.shared.ca.CaPdfSignatureVerifier;
import pbl6.ctsv.shared.documents.ManagedDocuments;
import pbl6.ctsv.shared.documents.ManagedDocuments.Document;
import pbl6.ctsv.shared.files.ManagedFiles;

import static org.assertj.core.api.Assertions.assertThat;
import static pbl6.ctsv.drl.fixture.DrlDossierFixture.insert;

/** SQL Server and real CA adapter against loopback, with synthetic CMS identities and in-memory file storage. */
final class DrlSigningHttpJourney {
    private DrlSigningHttpJourney() {}

    static void verify(JdbcTemplate jdbc, PlatformTransactionManager manager, DrlClassRepository classes,
                       FoundationAuthzPort access, ManagedFiles files, Path directory, UserIdentity leader,
                       DrlClassRepository.Classroom classroom, List<Document> originals) throws Exception {
        var advisor = new UserIdentity(insert(jdbc, "INSERT dbo.nguoi_dung(ho_ten) VALUES(N'Advisor')"),
                null, classroom.advisorId());
        var e = new SigningIdentity(leader, UUID.randomUUID(), "DRL Test", DrlSigningLoopback.LEADER);
        var c = new SigningIdentity(advisor, UUID.randomUUID(), "Advisor", DrlSigningLoopback.ADVISOR);
        var accounts = Map.of(e.accountId(), e, c.accountId(), c);
        var identities = new SigningIdentityPort() {
            @Override public Optional<SigningIdentity> findForSigning(long userId, UUID accountId) {
                return Optional.ofNullable(accounts.get(accountId)).filter(id -> id.user().userId() == userId);
            }
            @Override public Optional<SigningIdentity> lockForSigning(long userId, UUID accountId) {
                return findForSigning(userId, accountId);
            }
        };
        var minutes = originals.stream().filter(doc -> "BIEN_BAN".equals(doc.type())).findFirst().orElseThrow();
        var summary = originals.stream().filter(doc -> "BANG_TONG_HOP".equals(doc.type())).findFirst().orElseThrow();
        var dossiers = new DrlDossierRepository(jdbc);
        var mapper = new ObjectMapper().findAndRegisterModules();
        var clock = Clock.systemUTC();
        try (var ca = new DrlSigningLoopback(); var client = ca.client()) {
            var adapter = new CaDutDrlSigningAdapter(client, directory, clock);
            var reconciliation = new DrlReconciliationService(jdbc, manager, classes, dossiers, access, files,
                    adapter, mapper, clock, org.mockito.Mockito.mock(pbl6.ctsv.foundation.api.StudentReferenceSource.class));
            var service = new DrlSigningService(jdbc, manager, classes, dossiers, new DrlSigningLedger(jdbc),
                    access, identities, new ManagedDocuments(jdbc, files), files, adapter, mapper, clock, reconciliation);
            sign(service, minutes, c, "gvcn");
            sign(service, summary, e, "lop_truong");
            milestones(jdbc, classroom.classRoundId(), false, false, false);
            sign(service, summary, c, "gvcn");
            milestones(jdbc, classroom.classRoundId(), true, false, false);
            sign(service, minutes, e, "lop_truong");
            milestones(jdbc, classroom.classRoundId(), true, true, false);
            sign(service, summary, c, "khoa");
            milestones(jdbc, classroom.classRoundId(), true, true, true);
            ca.checkRequests();
        }

        var fileIds = new HashSet<Long>();
        var cThenE = revisions(jdbc, files, minutes, fileIds, "ca", "65");
        var eThenCThenC = revisions(jdbc, files, summary, fileIds, "65", "ca", "ca");
        assertThat(fileIds).hasSize(7);
        assertThat(eThenCThenC.signatures()).extracting(CaPdfSignatureVerifier.Proof::fingerprint)
                .containsExactly(cThenE.signatures().get(1).fingerprint(), cThenE.signatures().get(0).fingerprint(),
                        cThenE.signatures().get(0).fingerprint());
    }

    private static void sign(DrlSigningService service, Document doc, SigningIdentity identity, String role) {
        var view = service.get(identity.user(), identity.accountId(), doc.documentId());
        assertThat(view.document().signingEmail()).isEqualTo(identity.email());
        var slot = view.document().signingSlots().stream().filter(s -> role.equals(s.signerRole())).findFirst().orElseThrow();
        assertThat(slot.allowedActions()).containsExactly("sign");
        long slotId = Long.parseLong(slot.slotId());
        var key = UUID.randomUUID();
        var result = service.sign(identity.user(), identity.accountId(), doc.documentId(), slotId, key, view.etag());
        assertThat(result.result().state()).as("%s / %s", doc.type(), role).isEqualTo("SIGNED");
        var replay = service.sign(identity.user(), identity.accountId(), doc.documentId(), slotId, key, view.etag());
        assertThat(replay.replayed()).isTrue();
        assertThat(replay.result()).isEqualTo(result.result());
    }

    private static void milestones(JdbcTemplate jdbc, long root, boolean confirmed, boolean submitted, boolean signed) {
        var values = jdbc.queryForObject("""
                SELECT XacNhanGVCN, NgayXNGVCN, NgayGuiKhoa, NgayKhoaKy
                FROM dbo.RLLopDot WHERE ID=?
                """, (rs, index) -> List.of(rs.getBoolean(1), rs.getObject(2) != null, rs.getObject(3) != null,
                rs.getObject(4) != null), root);
        assertThat(values).containsExactly(confirmed, confirmed, submitted, signed);
    }

    private static CaPdfSignatureVerifier.Verification revisions(JdbcTemplate jdbc, ManagedFiles files, Document doc,
                                                                  Set<Long> ids, String... serials) {
        var outputs = jdbc.queryForList("""
                SELECT o.tep_dinh_kem_id FROM dbo.RLLenhKy l
                JOIN dbo.tep_ket_qua_ky o ON o.id=l.KetQuaTepID
                JOIN dbo.bien_nhan_ky n ON n.id=l.BienNhanKyID AND n.duoc_chon=1 AND n.lan_goi_id=l.LanKyID
                JOIN dbo.lan_goi_dich_vu_ky a ON a.id=l.LanKyID AND a.ma_http=201
                JOIN dbo.yeu_cau_ky r ON r.id=l.YeuCauKyID AND r.van_ban_ben_ngoai_id=n.van_ban_ben_ngoai_id
                WHERE l.YeuCauKyID=? AND l.TrangThai='SIGNED' AND l.SoLanTai=1
                  AND l.KiemTraChungThuID=a.lan_kiem_tra_chung_thu_id AND l.HttpGoc=200 AND l.KetThuc IS NOT NULL
                  AND n.du_lieu_bien_nhan_json IS NOT NULL AND n.du_lieu_bien_nhan_json NOT LIKE '%must-not-persist%'
                  AND o.trang_thai_toan_ven='verified' AND o.trang_thai_kiem_tra_chu_ky='cryptographic_verified'
                ORDER BY l.ThuTuBanKy
                """, Long.class, doc.requestId());
        assertThat(outputs).hasSize(serials.length);
        ids.add(doc.fileId());
        var input = files.read(doc.fileId()).bytes();
        for (long file : outputs) {
            ids.add(file);
            var revision = files.read(file).bytes();
            assertThat(revision).startsWith(input).hasSizeGreaterThan(input.length);
            input = revision;
        }
        var verified = CaPdfSignatureVerifier.verify(input);
        assertThat(verified.cryptoVerified()).isTrue();
        assertThat(verified.signatures()).extracting(CaPdfSignatureVerifier.Proof::serial).containsExactly(serials);
        return verified;
    }
}

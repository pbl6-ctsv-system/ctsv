package pbl6.ctsv.drl.schema;

import java.util.List;
import java.util.UUID;
import java.time.Instant;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.drl.service.signing.DrlSigningEvidence;
import pbl6.ctsv.drl.repository.dossier.DrlDossierRepository;
import pbl6.ctsv.drl.fixture.DrlTestDatabase;
import pbl6.ctsv.drl.repository.signing.DrlSigningLedger;
import pbl6.ctsv.drl.repository.signing.DrlSigningFlowRepository;
import pbl6.ctsv.shared.documents.ManagedDocuments;
import pbl6.ctsv.shared.files.ManagedFiles;
import pbl6.ctsv.drl.service.signing.DrlSigningPort;
import pbl6.ctsv.shared.ca.CaPdfPreflight;
import pbl6.ctsv.shared.ca.CaProviderDtos;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static pbl6.ctsv.drl.fixture.DrlDossierFixture.insert;
import static pbl6.ctsv.drl.fixture.DrlSqlTestSupport.*;

@Tag("drl-sql")
class DrlSigningLedgerIT {
    private static DataSource source;

    @BeforeAll
    static void migrate() throws Exception {
        source = DrlTestDatabase.migrateFresh();
    }

    private static final String HASH = "a".repeat(64);
    record Data(long actor, long version, long request, long slot) {
        long start(JdbcTemplate jdbc, UUID key) {
            return new DrlSigningLedger(jdbc).start(version, request, slot, actor, key, HASH, "test@example.test", "Test");
        }
    }

    static Data fixture(JdbcTemplate jdbc) {
        return fixture(jdbc, "DRL", "ctsv-drl-b5h-v1");
    }

    private static Data fixture(JdbcTemplate jdbc, String module, String adapter) {
        long actor = insert(jdbc, "INSERT dbo.nguoi_dung(ho_ten) VALUES (N'Test')");
        long document = insert(jdbc, "INSERT dbo.van_ban(ma_van_ban,ma_phan_he) VALUES(NEWID(),?)", module);
        long version = insert(jdbc, "INSERT dbo.phien_ban_van_ban(van_ban_id,so_phien_ban) VALUES(?,1)", document);
        long request = insert(jdbc, """
                INSERT dbo.yeu_cau_ky(ma_yeu_cau,phien_ban_van_ban_id,phien_ban_adapter,trang_thai)
                VALUES(NEWID(),?,?,'prepared')
                """, version, adapter);
        return new Data(actor, version, request, slot(jdbc, request, 1));
    }

    @Test
    void refusesForeignRequestsWrongAdaptersAndSlotsFromAnotherPdf() throws Exception {
        inRollback(source, (connection, jdbc) -> {
            var own = fixture(jdbc);
            var other = fixture(jdbc);
            var key = UUID.randomUUID();
            for (var invalid : List.of(
                    fixture(jdbc, "MGHP", "ctsv-p11-v1"),
                    fixture(jdbc, "SHCN", "ctsv-shcn-tk02-v1"),
                    fixture(jdbc, "MGHP", "ctsv-drl-b5h-v1"),
                    fixture(jdbc, "DRL", "ctsv-p11-v1"),
                    new Data(own.actor(), other.version(), own.request(), own.slot()),
                    new Data(own.actor(), own.version(), own.request(), other.slot()))) {
                assertThatThrownBy(() -> invalid.start(jdbc, key))
                        .isInstanceOf(ManagedDocuments.Problem.class)
                        .hasMessage("DOCUMENT_STATE_CONFLICT");
            }
            assertThat(own.start(jdbc, key)).isPositive();
        });
    }

    @Test
    void refusesAmbiguousRequestEvenIfTheExpectedAdapterMatches() throws Exception {
        inRollback(source, (connection, jdbc) -> {
            var data = fixture(jdbc);
            jdbc.update("""
                    INSERT dbo.yeu_cau_ky(ma_yeu_cau,phien_ban_van_ban_id,phien_ban_adapter)
                    VALUES(NEWID(),?,'other')
                    """, data.version());
            assertThatThrownBy(() -> data.start(jdbc, UUID.randomUUID()))
                    .isInstanceOf(ManagedDocuments.Problem.class)
                    .hasMessage("DOCUMENT_STATE_CONFLICT");
        });
    }

    private static long slot(JdbcTemplate jdbc, long request, int position) {
        return insert(jdbc, "INSERT dbo.buoc_ky(yeu_cau_ky_id,thu_tu_ky) VALUES (?,?)", request, position);
    }

    @Test
    void ledgerHasEightTrustedReferencesAndAnAutomaticFence() {
        var jdbc = new JdbcTemplate(source);
        assertThat(jdbc.queryForList("""
                SELECT name FROM sys.columns WHERE object_id=OBJECT_ID('dbo.RLLenhKy') ORDER BY column_id
                """, String.class)).containsExactly("ID", "YeuCauKyID", "BuocKyID", "NguoiDungID", "MaChongTrung",
                "VanTay", "TrangThai", "GiaiDoan", "PhienBan", "BatDau", "CapNhat", "KetThuc", "EmailNguoiKy",
                "HoTenCTSV", "KiemTraChungThuID", "LanTaiLenID", "LanKyID", "MaDanhMuc", "DanhMucCAID",
                "TieuDeGui", "BienNhanKyID", "DuongDanBanKy", "KetQuaTepID", "ThuTuBanKy", "SoLanTai",
                "CoBatThuong", "HttpGoc", "KetQuaGoc");
        assertThat(jdbc.queryForList("""
                SELECT CONCAT(COL_NAME(f.parent_object_id,c.parent_column_id), ' -> ', OBJECT_NAME(f.referenced_object_id))
                FROM sys.foreign_keys f JOIN sys.foreign_key_columns c ON c.constraint_object_id=f.object_id
                WHERE f.parent_object_id=OBJECT_ID('dbo.RLLenhKy') AND f.is_disabled=0
                  AND f.is_not_trusted=0 AND f.delete_referential_action=0
                """, String.class)).containsExactlyInAnyOrder("YeuCauKyID -> yeu_cau_ky", "BuocKyID -> buoc_ky",
                "NguoiDungID -> nguoi_dung", "KiemTraChungThuID -> lan_kiem_tra_chung_thu",
                "LanTaiLenID -> lan_goi_dich_vu_ky", "LanKyID -> lan_goi_dich_vu_ky",
                "BienNhanKyID -> bien_nhan_ky", "KetQuaTepID -> tep_ket_qua_ky");
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM sys.columns WHERE object_id=OBJECT_ID('dbo.RLLenhKy')
                  AND name='PhienBan' AND system_type_id=189 AND is_nullable=0
                """, Integer.class)).isOne();
        assertThat(jdbc.queryForObject("""
                SELECT COUNT(*) FROM sys.check_constraints WHERE parent_object_id=OBJECT_ID('dbo.RLLenhKy')
                  AND is_disabled=0 AND is_not_trusted=0
                """, Integer.class)).isEqualTo(8);
    }

    @Test
    void originalKeySurvivesFailureAndRollbackLeavesNoCommand() throws Exception {
        UUID key = UUID.randomUUID();
        inRollback(source, (connection, jdbc) -> {
            var data = fixture(jdbc);
            var ledger = new DrlSigningLedger(jdbc);
            long id = data.start(jdbc, key);
            var command = ledger.find(data.actor(), key).orElseThrow();
            assertThat(command.id()).isEqualTo(id);
            assertThat(command.requestId()).isEqualTo(data.request());
            assertThat(command.slotId()).isEqualTo(data.slot());
            assertThat(command.fingerprint()).isEqualTo(HASH);
            assertThat(command.originalStatus()).isNull();
            assertThat(command.state()).isEqualTo("IN_PROGRESS");
            assertThat(command.phase()).isEqualTo("CHECK");
            assertThat(command.fence()).hasSize(8);
            assertThat(ledger.find(-1, key)).isEmpty();
            var other = fixture(jdbc);
            long otherId = other.start(jdbc, key);
            assertThat(ledger.find(other.actor(), key).orElseThrow().id()).isEqualTo(otherId);
            assertThat(jdbc.update("""
                    UPDATE dbo.RLLenhKy SET TrangThai='FAILED', KetThuc=CapNhat,
                        HttpGoc=409, KetQuaGoc='DRL_SIGNING_CERTIFICATE_INVALID'
                    WHERE ID=? AND PhienBan=?
                    """, id, command.fence())).isOne();
            assertThat(jdbc.update("UPDATE dbo.RLLenhKy SET CoBatThuong=1 WHERE ID=? AND PhienBan=?",
                    id, command.fence())).isZero();
            var failed = ledger.find(data.actor(), key).orElseThrow();
            assertThat(failed.originalStatus()).isEqualTo(409);
            assertThat(failed.originalResult()).isEqualTo("DRL_SIGNING_CERTIFICATE_INVALID");
            assertSqlError(2627, "UQ_RLLenhKy_MaChongTrung", () -> data.start(jdbc, key));
            assertThat(data.start(jdbc, UUID.randomUUID())).isGreaterThan(id);
        });
        assertThat(new JdbcTemplate(source).queryForObject(
                "SELECT COUNT(*) FROM dbo.RLLenhKy WHERE MaChongTrung=?", Integer.class, key.toString())).isZero();
    }

    @ParameterizedTest
    @ValueSource(strings = {"VanTay='abc'", "SoLanTai=-1", "KetThuc=CapNhat", "CapNhat=DATEADD(second,-1,BatDau)",
            "GiaiDoan='UPLOAD'", "GiaiDoan='SIGN'", "ThuTuBanKy=1", "MaDanhMuc='bao_cao'",
            "TrangThai='SIGNED',GiaiDoan='SAVE',KetThuc=CapNhat,HttpGoc=200,KetQuaGoc='SIGNED'",
            "HttpGoc=202", "KetQuaGoc='PENDING_SAVE'", "GiaiDoan='CHECK',TrangThai='PENDING_SAVE'",
            "TrangThai='FAILED',KetThuc=CapNhat,HttpGoc=202,KetQuaGoc='PENDING_RECONCILIATION'",
            "TrangThai='FAILED',KetThuc=CapNhat,HttpGoc=202,KetQuaGoc='PENDING_SAVE'"})
    void rejectsIncompleteOrContradictoryEvidence(String changes) throws Exception {
        inRollback(source, (connection, jdbc) -> {
            long id = fixture(jdbc).start(jdbc, UUID.randomUUID());
            assertSqlError(547, "CK_RLLenhKy_", () -> jdbc.update("UPDATE dbo.RLLenhKy SET " + changes + " WHERE ID=?", id));
        });
    }

    @Test
    void providerDocumentAndVersionAreUniqueOnlyForDrl() throws Exception {
        inRollback(source, (connection, jdbc) -> {
            long document = insert(jdbc, "INSERT dbo.van_ban(ma_van_ban,ma_phan_he) VALUES(NEWID(),'DRL')");
            long version = insert(jdbc, "INSERT dbo.phien_ban_van_ban(van_ban_id,so_phien_ban) VALUES(?,1)", document);
            long provider = provider(jdbc);
            UUID external = UUID.randomUUID();
            String sql = """
                    INSERT dbo.yeu_cau_ky(ma_yeu_cau,phien_ban_adapter,phien_ban_van_ban_id,
                        he_thong_cung_cap_id,van_ban_ben_ngoai_id) VALUES(NEWID(),?,?,?,?)
                    """;
            jdbc.update(sql, "ctsv-drl-b5h-v1", version, provider, external.toString());
            jdbc.update(sql, "other", version, provider, external.toString());
            assertSqlError(2601, "UQ_DRL_YeuCauKy_PhienBan",
                    () -> jdbc.update(sql, "ctsv-drl-b5h-v1", version, null, null));
            assertSqlError(2601, "UQ_DRL_YeuCauKy_TaiLieuCA",
                    () -> jdbc.update(sql, "ctsv-drl-b5h-v1", null, provider, external.toString()));
            jdbc.update(sql, "ctsv-drl-b5h-v1", null, provider(jdbc), external.toString());
        });
    }

    private static long provider(JdbcTemplate jdbc) {
        return insert(jdbc, "INSERT dbo.he_thong_ngoai(ma) VALUES(CONVERT(nvarchar(36), NEWID()))");
    }

    private static long calling(JdbcTemplate jdbc, Data data, String operation) {
        return insert(jdbc, """
                INSERT dbo.lan_goi_dich_vu_ky(yeu_cau_ky_id,buoc_ky_id,loai_thao_tac,ma_lien_ket_yeu_cau)
                VALUES (?,?,?,NEWID())
                """, data.request(), data.slot(), operation);
    }

    static long startUpload(JdbcTemplate jdbc, Data data) {
        long id = data.start(jdbc, UUID.randomUUID());
        long certificate = insert(jdbc, "INSERT dbo.lan_kiem_tra_chung_thu(buoc_ky_id) VALUES (?)", data.slot());
        long upload = calling(jdbc, data, "UPLOAD");
        jdbc.update("""
                UPDATE dbo.RLLenhKy SET KiemTraChungThuID=?, LanTaiLenID=?, MaDanhMuc='bao_cao',
                    DanhMucCAID=NEWID(), TieuDeGui=N'Test', GiaiDoan='UPLOAD' WHERE ID=?
                """, certificate, upload, id);
        return id;
    }

    @Test
    void confirmedUploadCanReturnToCheckButCannotReplayAnUncertainPost() throws Exception {
        inRollback(source, (connection, jdbc) -> {
            long id = startUpload(jdbc, fixture(jdbc));
            assertThat(jdbc.update("UPDATE dbo.RLLenhKy SET GiaiDoan='CHECK' WHERE ID=?", id)).isOne();
            assertSqlError(547, "CK_RLLenhKy_PhanHoi", () -> jdbc.update("""
                    UPDATE dbo.RLLenhKy SET TrangThai='FAILED',KetThuc=CapNhat,
                        HttpGoc=202,KetQuaGoc='PENDING_RECONCILIATION' WHERE ID=?
                    """, id));
        });
    }

    @Test
    void uploadAndSignHaveSeparateIntentsAndAResolvedUploadDoesNotSign() throws Exception {
        inRollback(source, (connection, jdbc) -> {
            var data = fixture(jdbc);
            long id = startUpload(jdbc, data);
            assertSqlError(547, "CK_RLLenhKy_LanKy", () -> jdbc.update(
                    "UPDATE dbo.RLLenhKy SET GiaiDoan='SIGN', LanKyID=LanTaiLenID WHERE ID=?", id));
            jdbc.update("""
                    UPDATE dbo.RLLenhKy SET TrangThai='PENDING_RECONCILIATION',
                        HttpGoc=202, KetQuaGoc='PENDING_RECONCILIATION' WHERE ID=?
                    """, id);
            assertSqlError(2601, "UQ_RLLenhKy_DangMo", () -> data.start(jdbc, UUID.randomUUID()));
            jdbc.update("UPDATE dbo.RLLenhKy SET TrangThai='UPLOAD_RESOLVED',KetThuc=CapNhat WHERE ID=?", id);
            assertThat(jdbc.queryForObject("SELECT LanKyID FROM dbo.RLLenhKy WHERE ID=?", Long.class, id)).isNull();
            assertThat(data.start(jdbc, UUID.randomUUID())).isGreaterThan(id);
        });
    }

    @Test
    void identityGuardFollowsOnlyTheActorsOpenCommands() throws Exception {
        inRollback(source, (connection, jdbc) -> {
            var ledger = new DrlSigningLedger(jdbc);
            var one = fixture(jdbc);
            var two = fixture(jdbc);
            assertThat(ledger.hasOpenSigningAttempt(one.actor())).isFalse();
            long id = startUpload(jdbc, one);
            assertThat(ledger.hasOpenSigningAttempt(one.actor())).isTrue();
            assertThat(ledger.hasOpenSigningAttempt(two.actor())).isFalse();
            jdbc.update("""
                    UPDATE dbo.RLLenhKy SET TrangThai='PENDING_RECONCILIATION',
                        HttpGoc=202, KetQuaGoc='PENDING_RECONCILIATION' WHERE ID=?
                    """, id);
            assertThat(ledger.hasOpenSigningAttempt(one.actor())).isTrue();
            jdbc.update("UPDATE dbo.RLLenhKy SET TrangThai='UPLOAD_RESOLVED',KetThuc=CapNhat WHERE ID=?", id);
            assertThat(ledger.hasOpenSigningAttempt(one.actor())).isFalse();
            long save = pendingSave(jdbc, two, UUID.randomUUID());
            assertThat(ledger.hasOpenSigningAttempt(two.actor())).isTrue();
            complete(jdbc, save, result(jdbc, save), 1);
            assertThat(ledger.hasOpenSigningAttempt(two.actor())).isFalse();
        });
    }

    @Test
    void signedOrderIsIndependentOfSlotOrderAndDoesNotReplaceTheOriginalResponse() throws Exception {
        inRollback(source, (connection, jdbc) -> {
            var first = fixture(jdbc);
            var second = new Data(first.actor(), first.version(), first.request(), slot(jdbc, first.request(), 2));
            var key = UUID.randomUUID();
            long id = pendingSave(jdbc, second, key);
            jdbc.update("UPDATE dbo.RLLenhKy SET HttpGoc=202, KetQuaGoc='PENDING_SAVE' WHERE ID=?", id);
            assertSqlError(2601, "UQ_RLLenhKy_DangMo", () -> first.start(jdbc, UUID.randomUUID()));
            long output = result(jdbc, id);
            complete(jdbc, id, output, 1);
            var saved = new DrlSigningLedger(jdbc).find(second.actor(), key).orElseThrow();
            assertThat(saved.state()).isEqualTo("SIGNED");
            assertThat(saved.originalStatus()).isEqualTo(202);
            assertThat(saved.originalResult()).isEqualTo("PENDING_SAVE");

            var directKey = UUID.randomUUID();
            long next = pendingSave(jdbc, first, directKey);
            long secondOutput = result(jdbc, next);
            assertSqlError(2601, "UQ_RLLenhKy_ThuTu", () -> complete(jdbc, next, secondOutput, 1));
            complete(jdbc, next, secondOutput, 2);
            var direct = new DrlSigningLedger(jdbc).find(first.actor(), directKey).orElseThrow();
            assertThat(direct.originalStatus()).isEqualTo(200);
            assertThat(direct.originalResult()).isEqualTo("SIGNED");
            long duplicate = pendingSave(jdbc, first, UUID.randomUUID());
            long thirdOutput = result(jdbc, duplicate);
            assertSqlError(2601, "UQ_RLLenhKy_DaKy", () -> complete(jdbc, duplicate, thirdOutput, 3));
        });
    }

    private static ManagedFiles.Info uploadedPdf(JdbcTemplate jdbc, String hash) {
        long file = insert(jdbc, """
                INSERT dbo.tep_dinh_kem(ten_tep,kieu_noi_dung,trang_thai_luu_tru,kich_thuoc_tep,sha256,pham_vi_hien_thi)
                VALUES(N'signed.pdf',N'application/pdf',N'available',100,?,N'module:drl')
                """, hash);
        jdbc.update("""
                INSERT dbo.lan_kiem_tra_tep(tep_dinh_kem_id,so_thu_tu,sha256_mong_doi,sha256_thuc_te,
                    kich_thuoc_thuc_te,so_trang_pdf,pdf_co_mat_khau,kieu_noi_dung_thuc_te,
                    trang_thai_toan_ven,trang_thai_cau_truc_pdf)
                VALUES(?,1,?,?,100,3,0,'application/pdf','verified','valid')
                """, file, hash, hash);
        return new ManagedFiles.Info(file, null, "signed.pdf", 100, hash, true);
    }

    @Test
    void unselectedCertificatesAreRecordedWithoutDispatchingAPost() {
        new TransactionTemplate(new JdbcTransactionManager(source)).executeWithoutResult(status -> {
            status.setRollbackOnly();
            var jdbc = new JdbcTemplate(source);
            var data = fixture(jdbc);
            var flow = new DrlSigningFlowRepository(jdbc);
            long attempt = data.start(jdbc, UUID.randomUUID());
            var step = flow.checkFailed(flow.load(attempt), "CA_CERTIFICATE_AMBIGUOUS");
            flow.failed(step, 409, "DRL_SIGNING_CERTIFICATE_INVALID");
            assertThat(jdbc.queryForObject("""
                    SELECT c.ma_loi FROM dbo.RLLenhKy l JOIN dbo.lan_kiem_tra_chung_thu c
                         ON c.id=l.KiemTraChungThuID AND c.buoc_ky_id=l.BuocKyID
                    WHERE l.ID=? AND l.TrangThai='FAILED' AND l.LanTaiLenID IS NULL AND l.LanKyID IS NULL
                         AND c.chung_thu_ca_id IS NULL AND c.ket_qua='FAILED'
                    """, String.class, attempt)).isEqualTo("CA_CERTIFICATE_AMBIGUOUS");
        });
    }

    // Synthetic API-09 metadata isolates the SQL transitions. The HTTP/CMS test verifies the PDF bytes.
    private static DrlSigningPort.SignedPdf receipt(UUID document, DrlSigningPort.Certificate cert, String input, String output) {
        var core = new CaProviderDtos.Receipt(UUID.randomUUID(), document, cert.id(), cert.serial(), cert.email(),
                cert.name(), input, output, Instant.now().truncatedTo(java.time.temporal.ChronoUnit.MILLIS), "valid");
        var detail = new CaProviderDtos.DetailedReceipt(core, cert.owner(), new CaPdfPreflight.Box(3, 20, 30, 150, 60), "CTSV");
        return new DrlSigningPort.SignedPdf(document, core.id(), cert, input, output,
                "VERIFIED", "NOT_VERIFIED", detail);
    }

    @Test
    void verifiedOutputPersistsSharedEvidenceAndClosesTheRequest() {
        new TransactionTemplate(new JdbcTransactionManager(source)).executeWithoutResult(status -> {
            status.setRollbackOnly();
            var jdbc = new JdbcTemplate(source);
            var ledger = new DrlSigningLedger(jdbc);
            var data = fixture(jdbc);
            var other = new Data(data.actor(), data.version(), data.request(), slot(jdbc, data.request(), 2));
            jdbc.update("""
                    UPDATE dbo.buoc_ky SET trang_thai='prepared',so_trang=3,toa_do_x=20,toa_do_y=30,chieu_rong=150,chieu_cao=60
                    WHERE yeu_cau_ky_id=?
                    """, data.request());
            var original = uploadedPdf(jdbc, HASH);
            var first = uploadedPdf(jdbc, "b".repeat(64));
            var last = uploadedPdf(jdbc, "c".repeat(64));
            jdbc.update("UPDATE dbo.phien_ban_van_ban SET tep_goc_id=?,sha256_tap_du_lieu=? WHERE id=?", original.id(), HASH, data.version());
            var key = UUID.randomUUID();
            long attempt = other.start(jdbc, key);
            var certificate = new DrlSigningPort.Certificate(UUID.randomUUID(), UUID.randomUUID(),
                    "serial-1", "Test signer", "test@example.test", Instant.parse("2020-01-01T00:00:00Z"),
                    Instant.parse("2099-01-01T00:00:00Z"));
            var signed = receipt(UUID.randomUUID(), certificate, HASH, first.sha256());
            var flow = new DrlSigningFlowRepository(jdbc);
            var category = UUID.randomUUID();
            var upload = flow.intent(flow.checked(flow.load(attempt), certificate), UUID.randomUUID(),
                    "UPLOAD", certificate, original.id(), HASH, category);
            assertThat(upload.request().categoryId()).isEqualTo(category);
            assertThat(jdbc.queryForObject("""
                    SELECT CONCAT(h.ma, '/', r.che_do_thuc_hien) FROM dbo.yeu_cau_ky r
                    JOIN dbo.he_thong_ngoai h ON h.id=r.he_thong_cung_cap_id WHERE r.id=?
                    """, String.class, data.request())).isEqualTo("CA_DUT/REAL");
            var checked = flow.uploaded(upload, signed.documentId(), false);
            var signing = flow.intent(checked, UUID.randomUUID(), "SIGN", certificate, original.id(), HASH, null);
            var save = flow.received(signing, signed, signed.detail().receipt().signedAt().atOffset(java.time.ZoneOffset.UTC));
            assertThat(save.receipt().detail()).isEqualTo(signed.detail());
            var firstGet = flow.downloadStarted(save);
            assertThatThrownBy(() -> flow.downloadStarted(save)).isInstanceOf(ManagedDocuments.Problem.class);
            flow.complete(flow.downloadStarted(firstGet), first, Instant.now());
            assertThat(jdbc.queryForObject("SELECT SoLanTai FROM dbo.RLLenhKy WHERE ID=?", Integer.class, attempt)).isEqualTo(2);
            assertThat(jdbc.queryForObject("SELECT trang_thai FROM dbo.yeu_cau_ky WHERE id=?", String.class, data.request()))
                    .isEqualTo("signing");
            long next = data.start(jdbc, UUID.randomUUID());
            var changedOwner = new DrlSigningPort.Certificate(UUID.randomUUID(), UUID.randomUUID(), "serial-2",
                    certificate.name(), certificate.email(), certificate.validFrom(), certificate.validTo());
            assertThatThrownBy(() -> flow.checked(flow.load(next), changedOwner))
                    .isInstanceOf(pbl6.ctsv.drl.exception.DrlProblem.class);
            var replacement = new DrlSigningPort.Certificate(UUID.randomUUID(), certificate.owner(), "serial-3",
                    certificate.name(), certificate.email(), certificate.validFrom(), certificate.validTo());
            var nextChecked = flow.checked(flow.load(next), replacement);
            assertThatThrownBy(() -> flow.intent(nextChecked, UUID.randomUUID(), "SIGN", replacement, original.id(), HASH, null))
                    .isInstanceOf(ManagedDocuments.Problem.class);
            var second = receipt(signed.documentId(), replacement, first.sha256(), last.sha256());
            var nextCall = flow.intent(nextChecked, UUID.randomUUID(), "SIGN", replacement, first.id(), first.sha256(), null);
            var secondSave = flow.received(nextCall, second, second.detail().receipt().signedAt().atOffset(java.time.ZoneOffset.UTC));
            flow.complete(flow.downloadStarted(secondSave), last, Instant.now());
            assertThat(jdbc.queryForList("""
                    SELECT a.tep_dau_vao_id FROM dbo.RLLenhKy l JOIN dbo.lan_goi_dich_vu_ky a ON a.id=l.LanKyID
                    WHERE l.YeuCauKyID=? ORDER BY l.ThuTuBanKy
                    """, Long.class, data.request())).containsExactly(original.id(), first.id());
            assertThat(jdbc.queryForList("""
                    SELECT k.so_trang_pdf FROM dbo.tep_ket_qua_ky o JOIN dbo.lan_kiem_tra_tep k ON k.id=o.lan_kiem_tra_tep_id
                    WHERE o.yeu_cau_ky_id=? AND k.so_thu_tu=2
                    """, Integer.class, data.request())).containsExactly(3, 3);
            var evidence = new DrlSigningEvidence(ledger, List.of(data.request()));
            var documents = new ManagedDocuments(jdbc, null);
            var frozen = documents.describe("DRL", List.of(data.version())).getFirst();
            assertThat(frozen.fileId()).isEqualTo(original.id());
            assertThat(new DrlDossierRepository(jdbc).current(documents, frozen).fileId()).isEqualTo(last.id());
            assertThat(frozen.slots()).hasSize(2);
            for (var slot : frozen.slots()) {
                assertThat(evidence.assess(data.request(), slot).signed()).isTrue();
            }

            assertThat(jdbc.queryForObject("SELECT TrangThai FROM dbo.RLLenhKy WHERE ID=?", String.class, attempt))
                    .isEqualTo("SIGNED");
            assertThat(jdbc.queryForObject("SELECT trang_thai FROM dbo.yeu_cau_ky WHERE id=?", String.class, data.request()))
                    .isEqualTo("completed");
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.lan_kiem_tra_chung_thu WHERE buoc_ky_id=?", Integer.class, data.slot()))
                    .isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.lan_goi_dich_vu_ky WHERE yeu_cau_ky_id=? AND loai_thao_tac='SIGN'", Integer.class, data.request()))
                    .isEqualTo(2);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.tep_ket_qua_ky WHERE yeu_cau_ky_id=?", Integer.class, data.request()))
                    .isEqualTo(2);
            assertThat(jdbc.queryForList("SELECT trang_thai_kiem_tra_chu_ky FROM dbo.tep_ket_qua_ky WHERE yeu_cau_ky_id=?", String.class, data.request()))
                    .containsExactly("cryptographic_verified", "cryptographic_verified");
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.nhat_ky_thao_tac WHERE hanh_dong=N'RL_KY_VAN_BAN' AND doi_tuong_id=?", Integer.class,
                    Long.toString(attempt))).isEqualTo(1);
            jdbc.update("UPDATE dbo.bien_nhan_ky SET du_lieu_bien_nhan_json=N'{}' WHERE chu_ky_ben_ngoai_id=?", signed.signatureId());
            assertThatThrownBy(() -> flow.load(attempt)).isInstanceOf(ManagedDocuments.Problem.class);
        });
    }

    @Test
    void reconciledSignatureKeepsTheOriginal202AfterSave() throws Exception {
        inRollback(source, (connection, jdbc) -> {
            var data = fixture(jdbc);
            var key = UUID.randomUUID();
            long id = startSign(jdbc, data, key);
            jdbc.update("""
                    UPDATE dbo.RLLenhKy SET TrangThai='PENDING_RECONCILIATION',
                        HttpGoc=202, KetQuaGoc='PENDING_RECONCILIATION' WHERE ID=?
                    """, id);
            recordReceipt(jdbc, id);
            complete(jdbc, id, result(jdbc, id), 1);
            var saved = new DrlSigningLedger(jdbc).find(data.actor(), key).orElseThrow();
            assertThat(saved.state()).isEqualTo("SIGNED");
            assertThat(saved.originalStatus()).isEqualTo(202);
            assertThat(saved.originalResult()).isEqualTo("PENDING_RECONCILIATION");
        });
    }

    private static long pendingSave(JdbcTemplate jdbc, Data data, UUID key) {
        long id = startSign(jdbc, data, key);
        recordReceipt(jdbc, id);
        return id;
    }

    static long startSign(JdbcTemplate jdbc, Data data, UUID key) {
        long id = data.start(jdbc, key);
        long check = insert(jdbc, "INSERT dbo.lan_kiem_tra_chung_thu(buoc_ky_id) VALUES (?)", data.slot());
        long sign = calling(jdbc, data, "SIGN");
        jdbc.update("UPDATE dbo.RLLenhKy SET GiaiDoan='SIGN', KiemTraChungThuID=?, LanKyID=? WHERE ID=?", check, sign, id);
        return id;
    }

    static void recordReceipt(JdbcTemplate jdbc, long id) {
        long receipt = insert(jdbc, """
                INSERT dbo.bien_nhan_ky(yeu_cau_ky_id,buoc_ky_id,lan_goi_id,he_thong_cung_cap_id,chu_ky_ben_ngoai_id,duoc_chon)
                SELECT YeuCauKyID,BuocKyID,LanKyID,?,NEWID(),0 FROM dbo.RLLenhKy WHERE ID=?
                """, provider(jdbc), id);
        jdbc.update("""
                UPDATE dbo.RLLenhKy SET TrangThai='PENDING_SAVE',GiaiDoan='SAVE',BienNhanKyID=? WHERE ID=?
                """, receipt, id);
    }

    private static long result(JdbcTemplate jdbc, long id) {
        return insert(jdbc, """
                INSERT dbo.tep_ket_qua_ky(yeu_cau_ky_id,bien_nhan_ky_id)
                SELECT YeuCauKyID,BienNhanKyID FROM dbo.RLLenhKy WHERE ID=?
                """, id);
    }

    private static void complete(JdbcTemplate jdbc, long id, long output, int order) {
        jdbc.update("""
                UPDATE dbo.RLLenhKy SET TrangThai='SIGNED',KetQuaTepID=?,ThuTuBanKy=?,SoLanTai=1,KetThuc=CapNhat,
                    HttpGoc=COALESCE(HttpGoc,200), KetQuaGoc=COALESCE(KetQuaGoc,'SIGNED')
                WHERE ID=?
                """, output, order, id);
        assertThat(jdbc.update("""
                UPDATE dbo.bien_nhan_ky SET duoc_chon=1 WHERE id=(SELECT BienNhanKyID FROM dbo.RLLenhKy WHERE ID=?)
                  AND duoc_chon=0
                """, id)).isOne();
    }

    @Test
    void twoConnectionsCannotStartDifferentSlotsOnOnePdfButAnotherPdfCanProceed() throws Exception {
        try (var holder = source.getConnection(); var waiter = source.getConnection();
             var pool = Executors.newSingleThreadExecutor()) {
            var first = jdbc(holder);
            var second = jdbc(waiter);
            var data = fixture(first);
            var otherSlot = new Data(data.actor(), data.version(), data.request(), slot(first, data.request(), 2));
            int owner = first.queryForObject("SELECT @@SPID", Integer.class);
            int waiting = second.queryForObject("SELECT @@SPID", Integer.class);
            var key = UUID.randomUUID();
            holder.setAutoCommit(false);
            waiter.setAutoCommit(false);
            long command = data.start(first, key);
            try {
                inRollback(source, (connection, independent) -> fixture(independent).start(independent, UUID.randomUUID()));
                var competing = pool.submit(() -> {
                    try {
                        return assertSqlError(2601, "UQ_RLLenhKy_DangMo",
                                () -> otherSlot.start(second, UUID.randomUUID()));
                    } finally {
                        waiter.rollback();
                    }
                });
                awaitSqlBlock(source, waiting, owner);
                holder.commit();
                competing.get(10, TimeUnit.SECONDS);
                var reopened = new DrlSigningLedger(new JdbcTemplate(DrlTestDatabase.verifiedSource()));
                assertThat(reopened.find(data.actor(), key).orElseThrow().state()).isEqualTo("IN_PROGRESS");
            } finally {
                holder.rollback();
                holder.setAutoCommit(true);
                closeSigningCheck(first, data.actor(), command);
            }
            assertThat(new DrlSigningLedger(first).find(data.actor(), key).orElseThrow().state()).isEqualTo("FAILED");
        }
    }
}

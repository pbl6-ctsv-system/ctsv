package pbl6.ctsv.shared.documents;

import java.time.Instant;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.drl.fixture.DrlTestDatabase;
import pbl6.ctsv.shared.files.ManagedFiles;
import pbl6.ctsv.shared.files.PrivateFileStorage;

import static org.assertj.core.api.Assertions.*;

/** Real metadata SQL on the guarded DRL database; no storage or CA network calls. */
@Tag("drl-sql")
class ManagedDocumentsSqlIT {
    private static DataSource source;
    private static final String HASH = "b".repeat(64);

    @BeforeAll
    static void database() throws Exception {
        source = DrlTestDatabase.migrateFresh();
    }

    @Test
    void fileLookupAndPreparedReassignmentKeepTheOriginalAndGeometry() {
        rollback(context -> {
            long actor = user(context.jdbc());
            long replacement = user(context.jdbc());
            long file = file(context.jdbc(), actor, 2, true);
            var original = original(file, 2);
            var document = create(context, actor, List.of(original)).getFirst();
            assertThat(document.pageCount()).isEqualTo(2);
            assertThat(document.requestId()).isPositive();
            assertThat(context.documents().findByFile("DRL", file)).contains(document);
            assertThat(context.documents().findByFile("SHCN", file)).isEmpty();
            var slot = document.slots().getFirst();
            assertThat(context.documents().reassignablePreparedSlots("DRL", List.of(slot.id()))).containsExactly(slot.id());
            context.documents().reassignPrepared("DRL",
                    List.of(new ManagedDocuments.Recipient(slot.id(), replacement, null)));
            var after = context.documents().describe("DRL", List.of(document.versionId())).getFirst();
            assertThat(after.fileId()).isEqualTo(document.fileId());
            assertThat(after.sha256()).isEqualTo(HASH);
            assertThat(after.slots().getFirst().userId()).isEqualTo(replacement);
            assertThat(after.slots().getFirst()).extracting(
                    ManagedDocuments.Slot::page, ManagedDocuments.Slot::x, ManagedDocuments.Slot::y,
                    ManagedDocuments.Slot::width, ManagedDocuments.Slot::height)
                    .containsExactly(2, 40.0, 50.0, 200.0, 80.0);
            context.jdbc().update("UPDATE dbo.yeu_cau_ky SET trang_thai=N'unknown' WHERE id=?", document.requestId());
            assertThat(context.documents().reassignablePreparedSlots("DRL", List.of(slot.id()))).isEmpty();
            assertThatThrownBy(() -> context.documents().reassignPrepared("DRL",
                    List.of(new ManagedDocuments.Recipient(slot.id(), actor, null))))
                    .isInstanceOf(ManagedDocuments.Problem.class).hasMessage("DOCUMENT_STATE_CONFLICT");
            assertThatThrownBy(() -> create(context, actor, List.of(original)))
                    .isInstanceOf(ManagedDocuments.Problem.class).hasMessage("DOCUMENT_STATE_CONFLICT");
        });
    }

    @Test
    void fileWithoutVerifiedMetadataAndSlotBeyondLastPageCannotCreateVersions() {
        rollback(context -> {
            long actor = user(context.jdbc());
            long unverified = file(context.jdbc(), actor, 1, false);
            assertThatThrownBy(() -> create(context, actor, List.of(original(unverified, 1))))
                    .isInstanceOf(ManagedDocuments.Problem.class).hasMessage("DOCUMENT_STATE_CONFLICT");
            long verified = file(context.jdbc(), actor, 1, true);
            assertThatThrownBy(() -> create(context, actor, List.of(original(verified, 2))))
                    .isInstanceOf(ManagedDocuments.Problem.class).hasMessage("DOCUMENT_STATE_CONFLICT");
            assertThat(context.documents().findByFile("DRL", unverified)).isEmpty();
            assertThat(context.documents().findByFile("DRL", verified)).isEmpty();
        });
    }

    @Test
    void legacyVersionWithoutRequestOrVerificationKeepsNullMetadata() {
        rollback(context -> {
            long actor = user(context.jdbc());
            long file = file(context.jdbc(), actor, 1, false);
            long document = insert(context.jdbc(), """
                    INSERT dbo.van_ban(ma_van_ban,ma_phan_he,loai_van_ban)
                    VALUES(NEWID(),N'DRL',N'LEGACY')
                    """);
            long version = insert(context.jdbc(), """
                    INSERT dbo.phien_ban_van_ban(van_ban_id,so_phien_ban,tep_goc_id) VALUES(?,1,?)
                    """, document, file);
            var metadata = context.documents().describe("DRL", List.of(version)).getFirst();
            assertThat(metadata.pageCount()).isNull();
            assertThat(metadata.requestId()).isNull();
            assertThat(metadata.slots()).isEmpty();
        });
    }

    private record Context(JdbcTemplate jdbc, ManagedDocuments documents) {}

    private static List<ManagedDocuments.Document> create(Context context, long actor,
                                                          List<ManagedDocuments.Original> originals) {
        return context.documents().createPrepared("DRL", "module:drl", "ctsv-drl-b5h-v1",
                "SQL-PORT:" + UUID.randomUUID(), "a".repeat(64), actor, Instant.now(), originals);
    }

    private static ManagedDocuments.Original original(long file, int page) {
        return new ManagedDocuments.Original("TEST", "Synthetic original", null, file, HASH,
                List.of(new ManagedDocuments.SlotInput(1, "role", null, null, page, 40, 50, 200, 80)));
    }

    private static void rollback(Consumer<Context> scenario) {
        var manager = new DataSourceTransactionManager(source);
        var jdbc = new JdbcTemplate(source);
        var files = new ManagedFiles(jdbc,
                new StaticListableBeanFactory().getBeanProvider(PrivateFileStorage.class), manager);
        new TransactionTemplate(manager).executeWithoutResult(status -> {
            status.setRollbackOnly();
            scenario.accept(new Context(jdbc, new ManagedDocuments(jdbc, files)));
        });
    }

    private static long user(JdbcTemplate jdbc) {
        return insert(jdbc, "INSERT dbo.nguoi_dung(dia_chi_email,ho_ten,dang_hoat_dong) VALUES(?,N'SQL port synthetic',1)",
                "shared-port-" + UUID.randomUUID() + "@example.invalid");
    }

    private static long file(JdbcTemplate jdbc, long owner, int pages, boolean verified) {
        long id = insert(jdbc, """
                INSERT dbo.tep_dinh_kem(ten_cloud,ma_tai_nguyen,ma_cong_khai,loai_tai_nguyen,kieu_phan_phoi,
                    dinh_dang_tep,ten_tep,kieu_noi_dung,kich_thuoc_tep,sha256,trang_thai_luu_tru,
                    nguoi_so_huu_id,nguoi_tai_len_id,pham_vi_hien_thi)
                VALUES(N'private-stub',?,?,N'raw',N'authenticated',N'pdf',N'synthetic.pdf',N'application/pdf',
                    100,?,N'available',?,?,N'module:drl')
                """, UUID.randomUUID().toString(), UUID.randomUUID().toString(), HASH, owner, owner);
        if (verified) {
            jdbc.update("""
                    INSERT dbo.lan_kiem_tra_tep(tep_dinh_kem_id,so_thu_tu,sha256_mong_doi,sha256_thuc_te,
                        kieu_noi_dung_thuc_te,kich_thuoc_thuc_te,so_trang_pdf,pdf_co_mat_khau,
                        trang_thai_toan_ven,trang_thai_cau_truc_pdf)
                    VALUES(?,1,?,?,N'application/pdf',100,?,0,N'verified',N'valid')
                    """, id, HASH, HASH, pages);
        }
        return id;
    }

    private static long insert(JdbcTemplate jdbc, String sql, Object... arguments) {
        return jdbc.queryForObject("SET NOCOUNT ON; " + sql + "; SELECT CONVERT(bigint,SCOPE_IDENTITY());",
                Long.class, arguments);
    }
}

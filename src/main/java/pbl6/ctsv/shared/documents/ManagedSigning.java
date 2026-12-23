package pbl6.ctsv.shared.documents;

import java.util.List;
import java.util.Objects;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.JdbcTemplate;

/** Validates signing metadata in the caller's transaction. The caller authorizes the business object. */
public final class ManagedSigning {
    // A call or receipt without a matching slot cannot be attributed to just one role.
    private static final String ATTRIBUTED = """
            AND NOT EXISTS (
                SELECT 1 FROM dbo.lan_goi_dich_vu_ky x
                WHERE x.yeu_cau_ky_id=r.id AND NOT EXISTS (
                    SELECT 1 FROM dbo.buoc_ky bx WHERE bx.id=x.buoc_ky_id AND bx.yeu_cau_ky_id=r.id))
            AND NOT EXISTS (
                SELECT 1 FROM dbo.bien_nhan_ky x
                WHERE x.yeu_cau_ky_id=r.id AND NOT EXISTS (
                    SELECT 1 FROM dbo.buoc_ky bx WHERE bx.id=x.buoc_ky_id AND bx.yeu_cau_ky_id=r.id))
            """;

    private final JdbcTemplate jdbc;

    public ManagedSigning(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Only present for a matched receipt and its selected file check. The caller decides which mode is allowed. */
    public record SignedResult(long receiptId, long resultId, long certificateCheckId, String email,
                               String mode, String signatureCheck, String fileScope, long bytes) {}

    /** One row per call, including a null call for a slot with no history. */
    public record SlotHistory(long slotId, long requestId, boolean started, boolean unsigned,
                              Long callId, String operation, boolean uncertain, String role, Long userId, Long staffId,
                              SignedResult result) {
        public boolean sameRecipient(ManagedDocuments.Slot slot) {
            return slotId == slot.id() && Objects.equals(role, slot.role())
                    && Objects.equals(userId, slot.userId()) && Objects.equals(staffId, slot.staffId());
        }
    }

    public List<SlotHistory> slotHistory(String module, String adapter, List<Long> requestIds) {
        ManagedDocuments.requireTransaction();
        if (requestIds.isEmpty()) {
            return List.of();
        }
        return jdbc.query("""
                SELECT b.id AS slotId, r.id AS requestId,
                    CASE WHEN r.trang_thai<>'prepared' OR r.he_thong_cung_cap_id IS NOT NULL
                        OR r.van_ban_ben_ngoai_id IS NOT NULL THEN 1 ELSE 0 END AS started,
                    CASE WHEN b.trang_thai='prepared' AND r.trang_thai<>'completed'
                        AND b.chung_thu_id IS NULL AND b.nguoi_dung_ca_id IS NULL
                        AND NOT EXISTS (SELECT 1 FROM dbo.bien_nhan_ky n WHERE n.buoc_ky_id=b.id)
                        THEN 1 ELSE 0 END AS isUnsigned,
                    a.id AS callId, a.loai_thao_tac, ISNULL(a.co_the_da_thay_doi_ben_ngoai,1) AS uncertain,
                    b.vai_tro_nguoi_ky, b.nguoi_dung_noi_bo_id, b.can_bo_id,
                    n.id AS receiptId, o.id AS resultId, a.lan_kiem_tra_chung_thu_id, n.email_nguoi_ky,
                    r.che_do_thuc_hien, o.trang_thai_kiem_tra_chu_ky, t.pham_vi_hien_thi, t.kich_thuoc_tep
                FROM dbo.buoc_ky b
                JOIN dbo.yeu_cau_ky r ON r.id=b.yeu_cau_ky_id
                JOIN dbo.phien_ban_van_ban p ON p.id=r.phien_ban_van_ban_id
                JOIN dbo.van_ban v ON v.id=p.van_ban_id
                LEFT JOIN dbo.lan_goi_dich_vu_ky a ON a.buoc_ky_id=b.id
                LEFT JOIN dbo.bien_nhan_ky n ON n.lan_goi_id=a.id AND n.buoc_ky_id=b.id
                    AND n.yeu_cau_ky_id=r.id AND n.he_thong_cung_cap_id=r.he_thong_cung_cap_id AND n.duoc_chon=1
                    AND a.ma_http=201 AND n.trang_thai_chu_ky_phia_ca='valid' AND n.thoi_diem_ky IS NOT NULL
                    AND n.van_ban_ben_ngoai_id=r.van_ban_ben_ngoai_id AND n.van_ban_ben_ngoai_id=a.van_ban_ca_luc_goi_id
                    AND n.chu_ky_ben_ngoai_id=a.chu_ky_ca_phan_hoi_id AND n.sha256_pdf_da_ky=a.sha256_pdf_phan_hoi
                    AND n.sha256_van_ban=a.sha256_dau_vao_du_kien
                    AND EXISTS (SELECT 1 FROM dbo.tep_dinh_kem src
                                WHERE src.id=a.tep_dau_vao_id AND src.sha256=n.sha256_van_ban)
                    AND EXISTS (
                        SELECT 1 FROM dbo.lan_kiem_tra_chung_thu c
                        WHERE c.id=a.lan_kiem_tra_chung_thu_id AND c.buoc_ky_id=b.id
                            AND c.trang_thai_ca='active' AND c.hop_le_theo_ca=1 AND c.khoa_rieng_san_sang_theo_ca=1
                            AND c.hieu_luc_tu<=c.thoi_diem_kiem_tra AND c.thoi_diem_kiem_tra<c.hieu_luc_den
                            AND c.nguoi_dung_ca_id=n.nguoi_thao_tac_phia_ca_id AND c.chung_thu_ca_id=n.chung_thu_id
                            AND c.so_seri=n.so_seri_chung_thu COLLATE Latin1_General_100_BIN2
                            AND c.ten_nguoi_so_huu=n.ten_nguoi_ky COLLATE Latin1_General_100_BIN2)
                LEFT JOIN dbo.tep_ket_qua_ky o ON o.bien_nhan_ky_id=n.id AND o.yeu_cau_ky_id=r.id
                    AND o.trang_thai_toan_ven='verified'
                LEFT JOIN dbo.lan_kiem_tra_tep k ON k.id=o.lan_kiem_tra_tep_id
                    AND k.trang_thai_kiem_tra_chu_ky=o.trang_thai_kiem_tra_chu_ky
                LEFT JOIN dbo.tep_dinh_kem t ON t.id=o.tep_dinh_kem_id AND t.trang_thai_luu_tru='available'
                    AND t.sha256=n.sha256_pdf_da_ky AND %s
                WHERE v.ma_phan_he=? AND r.phien_ban_adapter=? AND r.trang_thai IN ('prepared','signing','completed')
                    AND r.id IN (SELECT id FROM OPENJSON(?) WITH(id bigint '$'))
                    AND NOT EXISTS (SELECT 1 FROM dbo.lan_goi_dich_vu_ky x WHERE x.buoc_ky_id=b.id
                                    AND (x.yeu_cau_ky_id IS NULL OR x.yeu_cau_ky_id<>r.id))
                    AND NOT EXISTS (SELECT 1 FROM dbo.yeu_cau_ky other
                                    WHERE other.phien_ban_van_ban_id=p.id AND other.id<>r.id)
                """.formatted(ManagedDocuments.VERIFIED_PDF_CONDITION) + ATTRIBUTED + " ORDER BY b.id,a.id,n.id", (row, index) -> {
            var result = row.getObject("kich_thuoc_tep") == null ? null : new SignedResult(
                    row.getLong("receiptId"), row.getLong("resultId"), row.getLong("lan_kiem_tra_chung_thu_id"),
                    row.getString("email_nguoi_ky"), row.getString("che_do_thuc_hien"),
                    row.getString("trang_thai_kiem_tra_chu_ky"), row.getString("pham_vi_hien_thi"),
                    row.getLong("kich_thuoc_tep"));
            return new SlotHistory(row.getLong("slotId"), row.getLong("requestId"), row.getBoolean("started"),
                    row.getBoolean("isUnsigned"), row.getObject("callId", Long.class), row.getString("loai_thao_tac"),
                    row.getBoolean("uncertain"), row.getString("vai_tro_nguoi_ky"),
                    row.getObject("nguoi_dung_noi_bo_id", Long.class), row.getObject("can_bo_id", Long.class), result);
        }, module, adapter, ManagedDocuments.jsonIds(requestIds));
    }

    public record Replacement(long requestId, ManagedDocuments.Slot before, Long userId, Long staffId,
                              int previousCalls) {}

    /** The owner has locked the business scope and ruled out open commands for these slots. */
    public void reassignUnsigned(String module, String adapter, List<Replacement> changes) {
        ManagedDocuments.requireTransaction();
        if (changes.isEmpty()) {
            return;
        }
        var rows = changes.stream().map(change -> {
            var old = change.before();
            return "[%d,%d,%d,%s,%s,%s,%s,%d]".formatted(old.id(), change.requestId(), old.position(),
                    old.userId(), old.staffId(), change.userId(), change.staffId(), change.previousCalls());
        }).collect(Collectors.joining(",", "[", "]"));
        int count = jdbc.update("""
                UPDATE b SET nguoi_dung_noi_bo_id=c.newUser, can_bo_id=c.newStaff,
                    thoi_diem_cap_nhat=TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00')
                FROM OPENJSON(?) WITH (
                    slotId bigint '$[0]', requestId bigint '$[1]', positionId int '$[2]',
                    oldUser bigint '$[3]', oldStaff bigint '$[4]', newUser bigint '$[5]', newStaff bigint '$[6]',
                    previousCalls int '$[7]') c
                JOIN dbo.yeu_cau_ky r ON r.id=c.requestId
                JOIN dbo.phien_ban_van_ban p ON p.id=r.phien_ban_van_ban_id
                JOIN dbo.van_ban v ON v.id=p.van_ban_id
                JOIN dbo.buoc_ky b ON b.id=c.slotId AND b.yeu_cau_ky_id=r.id AND b.thu_tu_ky=c.positionId
                WHERE v.ma_phan_he=? AND r.phien_ban_adapter=? AND r.trang_thai IN ('prepared','signing')
                    AND b.trang_thai='prepared' AND b.chung_thu_id IS NULL AND b.nguoi_dung_ca_id IS NULL
                    AND (b.nguoi_dung_noi_bo_id=c.oldUser OR (b.nguoi_dung_noi_bo_id IS NULL AND c.oldUser IS NULL))
                    AND (b.can_bo_id=c.oldStaff OR (b.can_bo_id IS NULL AND c.oldStaff IS NULL))
                    AND NOT EXISTS (SELECT 1 FROM dbo.bien_nhan_ky n WHERE n.buoc_ky_id=b.id)
                    AND c.previousCalls=(SELECT COUNT(*) FROM dbo.lan_goi_dich_vu_ky a WHERE a.buoc_ky_id=b.id)
                    AND NOT EXISTS (SELECT 1 FROM dbo.yeu_cau_ky other
                                    WHERE other.phien_ban_van_ban_id=p.id AND other.id<>r.id)
                """ + ATTRIBUTED, rows, module, adapter);
        if (count != changes.size()) {
            throw ManagedDocuments.conflict();
        }
    }

    public void requireSlot(String module, String adapter, long versionId, long requestId, long slotId) {
        int matches = jdbc.queryForObject("""
                SELECT COUNT(*)
                FROM dbo.van_ban v
                JOIN dbo.phien_ban_van_ban p ON p.van_ban_id=v.id
                JOIN dbo.yeu_cau_ky r ON r.phien_ban_van_ban_id=p.id
                JOIN dbo.buoc_ky b ON b.yeu_cau_ky_id=r.id
                WHERE v.ma_phan_he=? AND r.phien_ban_adapter=? AND p.id=? AND r.id=? AND b.id=?
                  AND NOT EXISTS (SELECT 1 FROM dbo.yeu_cau_ky other
                                  WHERE other.phien_ban_van_ban_id=p.id AND other.id<>r.id)
                """, Integer.class, module, adapter, versionId, requestId, slotId);
        if (matches != 1) {
            throw ManagedDocuments.conflict();
        }
    }
}

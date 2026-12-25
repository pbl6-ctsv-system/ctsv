package pbl6.ctsv.drl.repository.signing;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import pbl6.ctsv.drl.dto.DrlPaging;
import pbl6.ctsv.drl.dto.DrlWire;
import pbl6.ctsv.drl.dto.signing.DrlReconciliationResponse.Queue;
import pbl6.ctsv.drl.dto.signing.DrlReconciliationResponse.QueueRow;

/** Only the waiting projection crosses the API boundary. Closed rows support replay and stale-tag checks. */
public final class DrlReconciliationQueue {
    public record Row(QueueRow row, long classId, long callId, byte[] fence, boolean available,
                      String role, Long userId, Long staffId, long signerId, String roundStatus) {}

    private static final String FIELDS = """
            l.ID,l.GiaiDoan,l.TrangThai,l.BatDau,l.CapNhat,l.CoBatThuong
            """;
    private static final String CHAIN = """
            FROM dbo.RLLenhKy l
            JOIN dbo.yeu_cau_ky r ON r.id=l.YeuCauKyID AND r.phien_ban_adapter='ctsv-drl-b5h-v1'
                AND r.che_do_thuc_hien='REAL'
            JOIN dbo.he_thong_ngoai h ON h.id=r.he_thong_cung_cap_id AND h.ma='CA_DUT'
            JOIN dbo.phien_ban_van_ban p ON p.id=r.phien_ban_van_ban_id
            JOIN dbo.van_ban v ON v.id=p.van_ban_id AND v.ma_phan_he='DRL'
            JOIN dbo.RLVanBanKy x ON x.PhienBanVanBanID=p.id
            JOIN dbo.RLLopDot c ON c.ID=x.LopDotID
            JOIN dbo.RLKhoaDot k ON k.ID=c.KhoaDotID
            JOIN dbo.RLDot d ON d.ID=k.DotID
            JOIN dbo.buoc_ky b ON b.id=l.BuocKyID AND b.yeu_cau_ky_id=r.id
            JOIN dbo.lan_goi_dich_vu_ky a ON a.yeu_cau_ky_id=r.id AND a.buoc_ky_id=b.id
                AND a.id=CASE WHEN l.GiaiDoan='UPLOAD' THEN l.LanTaiLenID ELSE l.LanKyID END
                AND a.loai_thao_tac=CASE WHEN l.GiaiDoan='UPLOAD' THEN 'UPLOAD' ELSE 'SIGN' END
                AND a.phien_ban_adapter=r.phien_ban_adapter AND a.phien_ban_hop_dong='CA_DUT_V1'
            LEFT JOIN dbo.RLDoiSoatKy pending ON pending.LenhKyID=l.ID AND pending.QuyetDinhLuc IS NULL
            WHERE l.GiaiDoan IN ('UPLOAD','SIGN','SAVE')
              AND (l.GiaiDoan<>'SAVE' OR EXISTS (
                  SELECT 1 FROM dbo.bien_nhan_ky n
                  WHERE n.id=l.BienNhanKyID AND n.lan_goi_id=a.id AND n.yeu_cau_ky_id=r.id
                    AND n.buoc_ky_id=b.id AND n.he_thong_cung_cap_id=h.id
                    AND n.duoc_chon=CASE WHEN l.TrangThai='SIGNED' THEN 1 ELSE 0 END))
            """;
    private static final String AVAILABLE = """
            d.TrangThai=1 AND l.HttpGoc=202 AND l.KetThuc IS NULL AND pending.ID IS NULL
                AND l.TrangThai IN ('PENDING_RECONCILIATION','PENDING_SAVE')
            """;
    private final JdbcTemplate jdbc;

    public DrlReconciliationQueue(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public int interruptedCount() {
        return jdbc.queryForObject("""
                SELECT COUNT(*) FROM dbo.RLLenhKy l
                JOIN dbo.yeu_cau_ky r ON r.id=l.YeuCauKyID AND r.phien_ban_adapter='ctsv-drl-b5h-v1'
                WHERE l.KetThuc IS NULL AND (r.che_do_thuc_hien='REAL' OR r.che_do_thuc_hien IS NULL)
                  AND (l.HttpGoc IS NULL OR EXISTS (
                       SELECT 1 FROM dbo.RLDoiSoatKy d WHERE d.LenhKyID=l.ID AND d.QuyetDinhLuc IS NULL))
                """, Integer.class);
    }

    /** Includes completed SAVE commands so a replay can be authorized without redoing I/O. */
    public Optional<Long> signerSlot(long documentId, long attemptId, long signerId) {
        return jdbc.query("SELECT l.BuocKyID " + CHAIN + """
                  AND v.id=? AND l.ID=? AND l.NguoiDungID=? AND l.GiaiDoan='SAVE'
                """, (r, i) -> r.getLong(1), documentId, attemptId, signerId).stream().findFirst();
    }

    public Queue list(int page, int size, String phase) {
        String filtered = CHAIN + " AND " + AVAILABLE + (phase == null ? "" : " AND l.GiaiDoan=?");
        Object[] filter = phase == null ? new Object[0] : new Object[]{phase};
        long total = jdbc.queryForObject("SELECT COUNT_BIG(*) " + filtered, Long.class, filter);
        long offset = (long) page * size;
        Object[] args = phase == null ? new Object[]{offset, size} : new Object[]{phase, offset, size};
        List<QueueRow> items = offset >= total ? List.of() : jdbc.query("SELECT " + FIELDS + filtered
                + " ORDER BY l.BatDau,l.ID OFFSET ? ROWS FETCH NEXT ? ROWS ONLY", (r, i) -> item(r), args);
        return new Queue(items, DrlPaging.of(page, size, total), List.of(), Map.of());
    }

    public Optional<Row> find(long id) {
        String select = "SELECT " + FIELDS + """
                ,c.ID AS classId,a.id AS callId,l.PhienBan,b.vai_tro_nguoi_ky,b.nguoi_dung_noi_bo_id,
                b.can_bo_id,l.NguoiDungID,d.TrangThai AS roundStatus,
                """ + " CASE WHEN " + AVAILABLE + " THEN 1 ELSE 0 END AS available ";
        return jdbc.query(select + CHAIN + " AND l.ID=?", (r, i) -> new Row(item(r), r.getLong("classId"),
                r.getLong("callId"), r.getBytes("PhienBan"), r.getBoolean("available"), r.getString("vai_tro_nguoi_ky"),
                r.getObject("nguoi_dung_noi_bo_id", Long.class), r.getObject("can_bo_id", Long.class),
                r.getLong("NguoiDungID"), DrlWire.roundStatus(r.getInt("roundStatus")).name()), id)
                .stream().findFirst();
    }

    private static QueueRow item(ResultSet r) throws SQLException {
        return new QueueRow(r.getString("ID"), r.getString("GiaiDoan"), r.getString("TrangThai"),
                DrlWire.wire(r.getObject("BatDau", OffsetDateTime.class).toInstant()),
                DrlWire.wire(r.getObject("CapNhat", OffsetDateTime.class).toInstant()),
                r.getBoolean("CoBatThuong"), List.of());
    }
}

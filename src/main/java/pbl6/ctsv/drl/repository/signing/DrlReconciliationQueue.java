package pbl6.ctsv.drl.repository.signing;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import pbl6.ctsv.drl.dto.DrlPaging;
import pbl6.ctsv.drl.dto.DrlWire;
import pbl6.ctsv.drl.dto.signing.DrlReconciliationResponse.Context;
import pbl6.ctsv.drl.dto.signing.DrlReconciliationResponse.Filter;
import pbl6.ctsv.drl.dto.signing.DrlReconciliationResponse.Queue;
import pbl6.ctsv.drl.dto.signing.DrlReconciliationResponse.QueueRow;
import pbl6.ctsv.foundation.api.StudentReferenceSource.ManagingUnit;
import pbl6.ctsv.foundation.api.StudentReferenceSource.TrainingClass;

/** Only the waiting projection crosses the API boundary. Closed rows support replay and stale-tag checks. */
public final class DrlReconciliationQueue {
    public record Row(QueueRow row, long classId, long callId, byte[] fence, boolean available,
                      String role, Long userId, Long staffId, long signerId, String roundStatus, Scope scope, String documentType) {}

    public record Scope(String roundId, String code, String name, long classId, long unitId) {}
    public record Directory(Map<Long, TrainingClass> classes, Map<Long, ManagingUnit> units) {
        public Context context(Scope scope, String document, String role) {
            var c = classes.get(scope.classId());
            var u = units.get(scope.unitId());
            return new Context(scope.roundId(), scope.code(), scope.name(), c == null ? null : c.code(),
                    c == null ? null : c.name(), u == null ? null : u.code(), u == null ? null : u.name(), document, role);
        }
    }
    private static final String SCOPE = " d.ID AS roundId,d.MaDot,d.TenDot,c.LopID,k.KhoaID ";

    private static final String FIELDS = """
            l.ID,l.GiaiDoan,l.TrangThai,l.BatDau,l.CapNhat,l.CoBatThuong,x.LoaiVanBan,b.vai_tro_nguoi_ky,
            """ + SCOPE;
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

    private static Scope scope(ResultSet r) throws SQLException {
        return new Scope(r.getString("roundId"), r.getString("MaDot"), r.getString("TenDot"),
                r.getLong("LopID"), r.getLong("KhoaID"));
    }

    public List<Scope> scopes() {
        return jdbc.query("SELECT DISTINCT " + SCOPE + CHAIN + " AND " + AVAILABLE, (r, i) -> scope(r));
    }

    public Queue list(int page, int size, Filter filter, List<Scope> scopes, Directory directory) {
        var rounds = scopes.stream().map(s -> Map.of("id", s.roundId(), "name", s.name())).distinct()
                .sorted(java.util.Comparator.comparing(m -> m.get("name"))).toList();
        var faculties = directory.units().values().stream().filter(u -> u.code() != null)
                .map(u -> Map.of("code", u.code(), "name", u.name() == null ? u.code() : u.name()))
                .distinct().sorted(java.util.Comparator.comparing(m -> m.get("name"))).toList();
        String sql = CHAIN + " AND " + AVAILABLE;
        var args = new ArrayList<Object>();
        if (filter.phase() != null) {
            sql += " AND l.GiaiDoan=?";
            args.add(filter.phase());
        }
        if (filter.roundId() != null) {
            sql += " AND d.ID=?";
            args.add(filter.roundId());
        }
        if (filter.facultyCode() != null) {
            sql += " AND k.KhoaID IN (SELECT CONVERT(bigint,value) FROM OPENJSON(?))";
            args.add(directory.units().values().stream().filter(u -> filter.facultyCode().equals(u.code()))
                    .map(ManagingUnit::id).toList().toString());
        }
        if (filter.keyword() != null) {
            var keyword = DrlWire.fold(filter.keyword());
            sql += " AND (l.ID=TRY_CONVERT(bigint,?) OR c.LopID IN (SELECT CONVERT(bigint,value) FROM OPENJSON(?)))";
            args.add(keyword.startsWith("#") ? keyword.substring(1) : keyword);
            args.add(directory.classes().values().stream().filter(c -> DrlWire.fold(c.code()).contains(keyword)
                    || DrlWire.fold(c.name()).contains(keyword)).map(TrainingClass::id).toList().toString());
        }
        long total = jdbc.queryForObject("SELECT COUNT_BIG(*) " + sql, Long.class, args.toArray());
        long offset = (long) page * size;
        args.add(offset);
        args.add(size);
        List<QueueRow> items = offset >= total ? List.of() : jdbc.query("SELECT " + FIELDS + sql
                + " ORDER BY l.BatDau,l.ID OFFSET ? ROWS FETCH NEXT ? ROWS ONLY",
                (r, i) -> item(r, directory.context(scope(r), document(r), r.getString("vai_tro_nguoi_ky"))), args.toArray());
        return new Queue(items, DrlPaging.of(page, size, total), List.of(), Map.of("rounds", rounds, "faculties", faculties));
    }

    private static String document(ResultSet r) throws SQLException {
        return r.getInt("LoaiVanBan") == 1 ? "BIEN_BAN" : "BANG_TONG_HOP";
    }

    public Optional<Row> find(long id) {
        String select = "SELECT " + FIELDS + """
                ,c.ID AS classId,a.id AS callId,l.PhienBan,b.nguoi_dung_noi_bo_id,
                b.can_bo_id,l.NguoiDungID,d.TrangThai AS roundStatus,
                """ + " CASE WHEN " + AVAILABLE + " THEN 1 ELSE 0 END AS available ";
        return jdbc.query(select + CHAIN + " AND l.ID=?", (r, i) -> new Row(item(r, null), r.getLong("classId"),
                r.getLong("callId"), r.getBytes("PhienBan"), r.getBoolean("available"), r.getString("vai_tro_nguoi_ky"),
                r.getObject("nguoi_dung_noi_bo_id", Long.class), r.getObject("can_bo_id", Long.class),
                r.getLong("NguoiDungID"), DrlWire.roundStatus(r.getInt("roundStatus")).name(), scope(r), document(r)), id)
                .stream().findFirst();
    }

    private static QueueRow item(ResultSet r, Context context) throws SQLException {
        return new QueueRow(r.getString("ID"), r.getString("GiaiDoan"), r.getString("TrangThai"),
                DrlWire.wire(r.getObject("BatDau", OffsetDateTime.class).toInstant()),
                DrlWire.wire(r.getObject("CapNhat", OffsetDateTime.class).toInstant()),
                r.getBoolean("CoBatThuong"), List.of(), context);
    }
}

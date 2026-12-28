package pbl6.ctsv.shcn.foundation;

import pbl6.ctsv.shcn.shared.roster.SemesterRosterSql;

import java.sql.*;
import java.util.*;
import java.util.function.Function;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.foundation.api.FoundationAccess;
import pbl6.ctsv.shcn.phancongkhoa.config.PhanCongKhoaSettings;
import pbl6.ctsv.shcn.phancongkhoa.dto.PhanCongKhoaDtos.*;
import pbl6.ctsv.shcn.phancongkhoa.exception.PhanCongKhoaFailure;
import pbl6.ctsv.shcn.phancongkhoa.validation.PhanCongKhoaRequests;
import pbl6.ctsv.shcn.phancongkhoa.validation.PhanCongKhoaRequests.PageQuery;

//shcn: read-only adapter authorized by the owner; no Foundation Entity/Repository imports or DML.
public final class JdbcPhanCongKhoaFoundation implements PhanCongKhoaFoundationPort {
    private final pbl6.ctsv.shcn.shared.access.ShcnFacultyAccess authority;
    private final JdbcTemplate jdbc;
    private final PhanCongKhoaSettings settings;

    public JdbcPhanCongKhoaFoundation(JdbcTemplate jdbc, PhanCongKhoaSettings settings,
            pbl6.ctsv.shcn.shared.access.ShcnFacultyAccess authority) {
        this.authority = authority;
        this.jdbc = jdbc;
        this.settings = settings;
    }

    private void transaction() {
        if (!TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("SHCN read adapter requires a local transaction");
    }

    @Override
    public Actor quyen(FoundationAccess.Identity identity) {
        transaction();
        return authority.assignments(identity);
    }

    @Override
    public PhamViDTO phamVi(Actor actor) {
        transaction();
        var counts = new HashMap<String, Integer>();
        actor.khoa().forEach(k -> counts.merge(k.ma(), 1, Integer::sum));
        return new PhamViDTO(actor.khoa().stream().map(k -> {
            String reason = !k.dangHoatDong() ? "KHONG_DU_DIEU_KIEN"
                    : counts.get(k.ma()) > 1 ? "CHUA_XAC_MINH_ANH_XA"
                            : !maLuuDuoc(k.ma()) ? "MA_KHONG_PHU_HOP_SHCN" : null;
            // The authorization scope has no school year. The version list supplies its own denominator.
            Integer activeClasses = null;
            return new KhoaDTO(Long.toString(k.id()), k.ma(), k.ten(), k.doc(), k.lap(), k.guiChuyenVien(),
                    activeClasses, reason == null, reason);
        }).toList());
    }

    @Override
    public boolean maLuuDuoc(String value) {
        transaction();
        if (!PhanCongKhoaRequests.selectableCode(value))
            return false;
        return Boolean.TRUE.equals(jdbc.queryForObject(
                "SELECT CASE WHEN CONVERT(nvarchar(128),CONVERT(varchar(32),?)) COLLATE Latin1_General_100_BIN2=CONVERT(nvarchar(128),?) COLLATE Latin1_General_100_BIN2 THEN 1 ELSE 0 END",
                Boolean.class, value, value));
    }

    private long source() {
        transaction();
        if (settings.sourceCode() == null || settings.sourceCode().isBlank())
            throw PhanCongKhoaFailure.unavailable();
        var ids = jdbc.query("SELECT id FROM dbo.he_thong_ngoai WITH(HOLDLOCK) WHERE ma=? AND dang_hoat_dong=1",
                (r, n) -> r.getLong(1), settings.sourceCode());
        if (ids.size() != 1)
            throw PhanCongKhoaFailure.unavailable();
        return ids.getFirst();
    }

    @Override
    public List<String> namHoc() {
        long src = source();
        var years = jdbc.queryForList("""
                SELECT DISTINCT nam_hoc_nguon FROM dbo.hoc_ky WITH(HOLDLOCK)
                WHERE he_thong_nguon_id=? AND dang_hien_dien_nguon=1
                  AND nam_hoc_nguon IS NOT NULL AND LTRIM(RTRIM(nam_hoc_nguon))<>N''
                ORDER BY nam_hoc_nguon DESC
                """, String.class, src);
        for (String year : years) {
            try {
                PhanCongKhoaRequests.requiredYear(year);
            } catch (PhanCongKhoaFailure invalidSource) {
                throw PhanCongKhoaFailure.unavailable();
            }
        }
        return List.copyOf(years);
    }

    private static String search(String... columns) {
        // SQL Server CHARINDEX(N'', value) is 0: an empty search must explicitly mean no filter.
        return "(?=N'' OR "
                + String.join(" OR ",
                        Arrays.stream(columns).map(c -> "CHARINDEX(?,COALESCE(" + c + ",N''))>0").toList())
                + ")";
    }

    private static String roundTripProjection(String column) {
        return "CASE WHEN CONVERT(nvarchar(128),CONVERT(varchar(32)," + column
                + ")) COLLATE Latin1_General_100_BIN2=CONVERT(nvarchar(128)," + column
                + ") COLLATE Latin1_General_100_BIN2 THEN 1 ELSE 0 END code_round_trip";
    }

    private static boolean selectableRowCode(ResultSet row, String code) throws SQLException {
        return PhanCongKhoaRequests.selectableCode(code) && row.getBoolean("code_round_trip");
    }

    private String classSelect() {
        return """
        SELECT l.id,l.ma,l.ten,d.ma faculty,
          (SELECT COUNT_BIG(*) FROM dbo.lop_sinh_hoat x WITH(HOLDLOCK) WHERE x.he_thong_nguon_id=l.he_thong_nguon_id AND x.dang_hien_dien_nguon=1 AND x.ma=l.ma) code_count,
        """
                + roundTripProjection("l.ma");
    }

    private String classFrom() {
        return """
         FROM dbo.lop_sinh_hoat l WITH(HOLDLOCK) JOIN dbo.don_vi d WITH(HOLDLOCK) ON d.id=l.khoa_quan_ly_id
         WHERE l.khoa_quan_ly_id=? AND l.he_thong_nguon_id=? AND l.dang_hien_dien_nguon=1 AND d.he_thong_nguon_id=l.he_thong_nguon_id AND d.dang_hien_dien_nguon=1
        """;
    }

    private LopDTO classRow(ResultSet r, Khoa khoa) throws SQLException {
        String ma = r.getString("ma");
        String reason = !khoa.dangHoatDong() ? "KHONG_DU_DIEU_KIEN"
                : r.getLong("code_count") != 1 ? "CHUA_XAC_MINH_ANH_XA"
                        : !selectableRowCode(r, ma) ? "MA_KHONG_PHU_HOP_SHCN" : null;
        return new LopDTO(Long.toString(r.getLong("id")), ma, r.getString("ten"), r.getString("faculty"),
                reason == null, reason);
    }

    private static final String PARTICIPATING = " AND EXISTS (SELECT 1 FROM eligible e WHERE e.class_id=l.id AND e.faculty_id=d.id) ";

    @Override
    public Page<LopDTO> lop(Khoa khoa, String year, PageQuery query) {
        long src = source();
        String scope = year == null ? SemesterRosterSql.ALL_TERMS : SemesterRosterSql.SCOPE;
        var args = new ArrayList<Object>();
        args.add(src);
        if (year != null)
            args.addAll(Arrays.asList(year, null, null));
        args.add(khoa.id());
        args.add(src);
        String from = classFrom() + PARTICIPATING;
        from += " AND " + search("l.ma", "l.ten");
        args.add(query.q());
        args.add(query.q());
        args.add(query.q());
        long total = jdbc.queryForObject(scope + "SELECT COUNT_BIG(*)" + from, Long.class, args.toArray());
        args.add(query.offset());
        args.add(query.size());
        var rows = jdbc.query(
                scope + classSelect() + from + " ORDER BY l.id OFFSET ? ROWS FETCH NEXT ? ROWS ONLY",
                (r, n) -> classRow(r, khoa), args.toArray());
        return new Page<>(rows, query.page(), query.size(), total);
    }

    @Override
    public List<LopDTO> tatCaLopHoatDong(Khoa khoa, String year) {
        long src = source();
        return jdbc.query(
                SemesterRosterSql.SCOPE + classSelect() + classFrom() + PARTICIPATING + " ORDER BY l.id",
                (r, n) -> classRow(r, khoa), src, Objects.requireNonNull(year), null, null, khoa.id(), src);
    }

    @Override
    public Map<String, LopDTO> lopTheoMa(Khoa khoa, Collection<String> codes) {
        if (codes.isEmpty())
            return Map.of();
        long src = source();
        var rows = new ArrayList<LopDTO>();
        for (var part : parts(codes)) {
            var args = new ArrayList<Object>(List.of(khoa.id(), src));
            args.addAll(part);
            rows.addAll(jdbc.query(classSelect() + classFrom() + " AND l.ma IN (" + marks(part.size()) + ")",
                    (r, n) -> classRow(r, khoa), args.toArray()));
        }
        return unique(rows, LopDTO::maLop);
    }

    private String staffCode() {
        if (!settings.staffMappingVerified()
                || settings.staffCodeColumn() != PhanCongKhoaSettings.StaffCodeColumn.MA_CB)
            throw PhanCongKhoaFailure.unavailable();
        // HoSoCanBo.MaHS -> API staff_code -> can_bo.ma_cb, approved by the owner.
        return "c.ma_cb";
    }

    // Owner 18/12/2026: select GVCN from the current SIS unit, without employment-history data.
    private String staffFrom() {
        return """
         FROM dbo.can_bo c WITH(HOLDLOCK)
         WHERE c.he_thong_nguon_id=? AND c.don_vi_nguon_id=? AND c.dang_hien_dien_nguon=1
           AND ISNULL(c.huu_tri_nguon,N'0')<>N'1' AND ISNULL(c.het_hieu_luc_nguon,N'0')<>N'1'
           AND EXISTS(SELECT 1 FROM dbo.don_vi d WITH(HOLDLOCK)
             WHERE d.id=c.don_vi_nguon_id AND d.he_thong_nguon_id=c.he_thong_nguon_id AND d.dang_hien_dien_nguon=1)
        """;
    }

    private ArrayList<Object> staffArgs(Khoa khoa, long src) {
        return new ArrayList<>(List.of(src, khoa.id()));
    }

    private String staffSelect(String code) {
        return "SELECT c.id," + code
                + " teacher_code,c.ho_ten,(SELECT COUNT_BIG(*) FROM dbo.can_bo x WITH(HOLDLOCK) WHERE x.he_thong_nguon_id=c.he_thong_nguon_id AND "
                + code.replace("c.", "x.") + "=" + code + ") code_count," + roundTripProjection(code);
    }

    private GiangVienDTO staffRow(ResultSet r, Khoa khoa) throws SQLException {
        String code = r.getString("teacher_code");
        String reason = !khoa.dangHoatDong() ? "KHONG_DU_DIEU_KIEN"
                : r.getLong("code_count") != 1 ? "CHUA_XAC_MINH_ANH_XA"
                        : !selectableRowCode(r, code) ? "MA_KHONG_PHU_HOP_SHCN" : null;
        return new GiangVienDTO(Long.toString(r.getLong("id")), code, r.getString("ho_ten"), khoa.ma(),
                reason == null, reason);
    }

    @Override
    public Page<GiangVienDTO> giangVien(Khoa khoa, PageQuery query) {
        String code = staffCode();
        long src = source();
        String from = staffFrom() + " AND " + search(code, "c.ho_ten");
        var args = staffArgs(khoa, src);
        args.add(query.q());
        args.add(query.q());
        args.add(query.q());
        long total = jdbc.queryForObject("SELECT COUNT_BIG(*)" + from, Long.class, args.toArray());
        args.add(query.offset());
        args.add(query.size());
        var rows = jdbc.query(staffSelect(code) + from + " ORDER BY c.id OFFSET ? ROWS FETCH NEXT ? ROWS ONLY",
                (r, n) -> classRowStaff(r, khoa), args.toArray());
        return new Page<>(rows, query.page(), query.size(), total);
    }

    private GiangVienDTO classRowStaff(ResultSet r, Khoa khoa) throws SQLException {
        return staffRow(r, khoa);
    }

    @Override
    public Map<String, GiangVienDTO> giangVienTheoMa(Khoa khoa, Collection<String> codes) {
        if (codes.isEmpty())
            return Map.of();
        String code = staffCode();
        long src = source();
        var rows = new ArrayList<GiangVienDTO>();
        for (var part : parts(codes)) {
            var args = staffArgs(khoa, src);
            args.addAll(part);
            rows.addAll(jdbc.query(
                    staffSelect(code) + staffFrom() + " AND " + code + " IN (" + marks(part.size()) + ")",
                    (r, n) -> staffRow(r, khoa), args.toArray()));
        }
        return unique(rows, GiangVienDTO::maGiaoVien);
    }

    @Override
    public boolean trungMaLopTheoCollation(List<String> codes) {
        transaction();
        if (codes.isEmpty())
            return false;
        String values = String.join(",", Collections.nCopies(codes.size(), "(CONVERT(varchar(32),?))"));
        return jdbc.queryForObject(
                "SELECT COUNT_BIG(*)-COUNT_BIG(DISTINCT v.ma) FROM (VALUES " + values + ") v(ma)", Long.class,
                codes.toArray()) > 0;
    }

    private static String marks(int count) {
        return String.join(",", Collections.nCopies(count, "?"));
    }

    private static List<List<String>> parts(Collection<String> values) {
        var all = new ArrayList<>(new LinkedHashSet<>(values));
        var parts = new ArrayList<List<String>>();
        for (int i = 0; i < all.size(); i += 900)
            parts.add(all.subList(i, Math.min(i + 900, all.size())));
        return parts;
    }

    private static <T> Map<String, T> unique(List<T> rows, Function<T, String> code) {
        var result = new HashMap<String, T>();
        var duplicate = new HashSet<String>();
        for (T row : rows) {
            String key = code.apply(row);
            if (key == null)
                continue;
            if (result.putIfAbsent(key, row) != null)
                duplicate.add(key);
        }
        duplicate.forEach(result::remove);
        return result;
    }
}

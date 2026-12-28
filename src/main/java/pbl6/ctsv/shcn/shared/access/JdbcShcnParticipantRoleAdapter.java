package pbl6.ctsv.shcn.shared.access;

import pbl6.ctsv.shcn.shared.roster.SemesterRosterSql;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** Read-only SQL adapter. No Foundation entity/repository dependency or runtime role assignment. */
public final class JdbcShcnParticipantRoleAdapter implements ShcnParticipantRolePort {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final String sourceCode, issuer;
    private final java.util.function.LongFunction<Set<String>> secretaryScopes;

    public JdbcShcnParticipantRoleAdapter(JdbcTemplate jdbc, ObjectMapper json, String sourceCode,
            String issuer) {
        this.jdbc = jdbc;
        this.json = json;
        this.sourceCode = sourceCode;
        this.issuer = issuer;
        this.secretaryScopes = user -> Set.of();
    }

    public JdbcShcnParticipantRoleAdapter(JdbcTemplate jdbc, ObjectMapper json, String sourceCode,
            String issuer, ShcnFacultyAccess faculty) {
        this.jdbc = jdbc;
        this.json = json;
        this.sourceCode = sourceCode;
        this.issuer = issuer;
        this.secretaryScopes = faculty::secretaryScopes;
    }

    private long source() {
        if (!TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("SHCN participant reads require a transaction");
        if (sourceCode == null || sourceCode.isBlank() || issuer == null || issuer.isBlank())
            throw new Failure();
        var ids = jdbc.query(
                "SELECT id FROM dbo.he_thong_ngoai WITH(HOLDLOCK) WHERE ma=? AND loai_he_thong=N'SIS' AND dang_hoat_dong=1",
                (r, n) -> r.getLong(1), sourceCode);
        if (ids.size() != 1)
            throw new Failure();
        return ids.getFirst();
    }

    private Optional<Long> semester(long src, String code) {
        if (code == null || code.isBlank())
            return Optional.empty();
        var ids = jdbc.query(
                "SELECT id FROM dbo.hoc_ky WITH(HOLDLOCK) WHERE he_thong_nguon_id=? AND ma=? AND dang_hien_dien_nguon=1",
                (r, n) -> r.getLong(1), src, code);
        if (ids.size() > 1)
            throw new Failure();
        return ids.stream().findFirst();
    }

    @Override
    public Optional<StudentClassIdentity> resolveStudentClass(long userId, String maHocKy) {
        long src = source();
        var ky = semester(src, maHocKy);
        if (ky.isEmpty())
            return Optional.empty();
        var rows = jdbc.query(
                SemesterRosterSql.SEMESTER
                        + """
            SELECT e.student_id,e.mssv,e.ho_ten,e.class_code,e.faculty_code
            FROM eligible e
            JOIN dbo.nguoi_dung u WITH(HOLDLOCK) ON u.id=e.nguoi_dung_id AND u.dang_hoat_dong=1 AND u.thoi_diem_xoa IS NULL
            WHERE e.nguoi_dung_id=?
            """,
                (r, n) -> new StudentClassIdentity(r.getLong(1), userId, r.getString(2), r.getString(3),
                        r.getString(4), r.getString(5), false),
                src, ky.get(), userId);
        if (rows.size() > 1)
            throw new Failure();
        if (rows.isEmpty())
            return Optional.empty();
        var student = rows.getFirst();
        var leaders = findActiveClassPresidentsByClasses(maHocKy, List.of(student.maLop()))
                .get(student.maLop());
        boolean president = leaders.stream().map(ClassPresidentIdentity::studentId).distinct().count() == 1
                && leaders.stream().anyMatch(p -> p.userId() == userId && p.studentId() == student.studentId());
        return Optional.of(new StudentClassIdentity(student.studentId(), userId, student.mssv(),
                student.hoTen(), student.maLop(), student.maKhoa(), president));
    }

    @Override
    public Map<String, List<ClassPresidentIdentity>> findActiveClassPresidentsByClasses(String maHocKy,
            Collection<String> maLops) {
        long src = source();
        var result = new LinkedHashMap<String, List<ClassPresidentIdentity>>();
        if (maLops == null)
            throw new IllegalArgumentException("Class codes required");
        for (String code : maLops) {
            if (code == null || code.isBlank() || code.length() > 32)
                throw new IllegalArgumentException("Invalid class code");
            result.putIfAbsent(code, new ArrayList<>());
        }
        if (result.isEmpty())
            return Map.of();
        var ky = semester(src, maHocKy);
        if (ky.isPresent()) {
            var rows = jdbc.query(
                    SemesterRosterSql.SEMESTER
                            + """
                SELECT DISTINCT u.id,e.student_id,a.ID account_id,e.mssv,e.ho_ten,u.dia_chi_email,e.class_code
                FROM eligible e
                JOIN dbo.nguoi_dung u WITH(HOLDLOCK) ON u.id=e.nguoi_dung_id AND u.dang_hoat_dong=1 AND u.thoi_diem_xoa IS NULL
                JOIN dbo.phan_cong_lop officer WITH(HOLDLOCK) ON officer.sinh_vien_id=e.student_id AND officer.lop_id=e.class_id
                  AND officer.hoc_ky_id=e.hoc_ky_id AND officer.he_thong_nguon_id=e.he_thong_nguon_id AND officer.dang_hien_dien_nguon=1
                  AND officer.ma_chuc_vu_nguon=N'LT'
                  AND CONVERT(varbinary(128),officer.ma_chuc_vu_nguon)=CONVERT(varbinary(128),N'LT')
                JOIN dbo.dinh_danh_dang_nhap d WITH(HOLDLOCK) ON d.nguoi_dung_id=u.id AND d.thoi_diem_xac_minh IS NOT NULL
                JOIN dbo.TaiKhoan a WITH(HOLDLOCK) ON CONVERT(varchar(36),a.ID)=d.ma_chu_the_dang_nhap AND a.TrangThai=1
                WHERE EXISTS(SELECT 1 FROM OPENJSON(?) wanted WHERE wanted.[value]=e.class_code)
                  AND d.ma_nha_cung_cap=?
                """,
                    (r, n) -> new ClassPresidentIdentity(r.getLong(1), r.getLong(2),
                            UUID.fromString(r.getString(3)), r.getString(4), r.getString(5), r.getString(6),
                            r.getString(7)),
                    src, ky.get(), encode(result.keySet()), issuer);
            for (var row : rows) {
                var list = result.get(row.maLop());
                if (list == null)
                    throw new Failure();
                list.add(row);
            }
        }
        result.replaceAll((code, rows) -> List.copyOf(rows));
        return Collections.unmodifiableMap(result);
    }

    @Override
    public Optional<StaffIdentity> resolveStaffIdentity(long userId) {
        long src = source();
        var rows = jdbc.query(
                """
            SELECT cb.id,cb.ma_cb,cb.ho_ten,cb.dia_chi_email
            FROM dbo.can_bo cb WITH(HOLDLOCK)
            JOIN dbo.nguoi_dung u WITH(HOLDLOCK) ON u.id=cb.nguoi_dung_id AND u.dang_hoat_dong=1 AND u.thoi_diem_xoa IS NULL
            WHERE cb.nguoi_dung_id=? AND cb.he_thong_nguon_id=?
            """,
                (r, n) -> new StaffIdentity(r.getLong(1), userId, r.getString(2), r.getString(3),
                        r.getString(4)),
                userId, src);
        if (rows.size() > 1)
            throw new Failure();
        return rows.stream().findFirst();
    }

    @Override
    public Set<String> resolveCurrentActiveHomeroomClasses(String maCb) {
        long src = source();
        if (maCb == null || maCb.isBlank())
            return Set.of();
        return Collections.unmodifiableSet(new LinkedHashSet<>(jdbc.query(
                """
            WITH latest AS (
                SELECT TOP(1) id FROM shcn.shcn_danh_sach_phan_cong_tong_hop WITH(HOLDLOCK)
                WHERE trang_thai='CO_HIEU_LUC' ORDER BY ngay_co_hieu_luc DESC,id DESC
            )
            SELECT DISTINCT p.ma_lop FROM latest t
            JOIN shcn.shcn_tong_hop_nguon_khoa n WITH(HOLDLOCK) ON n.ma_danh_sach_tong_hop=t.id
            JOIN shcn.shcn_phan_cong_gvcn_khoa p WITH(HOLDLOCK) ON p.ma_danh_sach_khoa=n.ma_danh_sach_khoa
            JOIN dbo.lop_sinh_hoat l WITH(HOLDLOCK) ON l.ma=p.ma_lop AND l.he_thong_nguon_id=? AND l.dang_hien_dien_nguon=1
            JOIN dbo.can_bo cb WITH(HOLDLOCK) ON cb.ma_cb=p.ma_giao_vien AND cb.he_thong_nguon_id=?
            WHERE p.ma_giao_vien=? AND cb.dang_hien_dien_nguon=1
              AND COALESCE(TRIM(cb.huu_tri_nguon),N'') IN(N'',N'0')
              AND COALESCE(TRIM(cb.het_hieu_luc_nguon),N'') IN(N'',N'0')
              AND COALESCE(TRIM(cb.ma_bo_phan_nguon),N'')<>N'990'
            """,
                (r, n) -> r.getString(1), src, src, maCb)));
    }

    @Override
    public Set<String> resolveFacultyRoleScopes(long userId, String permissionCode) {
        if (!Set.of("shcn.bienBanLop.read", "shcn.baoCaoKhoa.read", "shcn.baoCaoKhoa.prepare",
                "shcn.baoCaoKhoa.signThuKy").contains(Objects.requireNonNullElse(permissionCode, "")))
            return Set.of();
        return secretaryScopes.apply(userId);
    }

    private String encode(Collection<String> values) {
        try {
            return json.writeValueAsString(values);
        } catch (JsonProcessingException e) {
            throw new Failure();
        }
    }
}

package pbl6.ctsv.shcn.shared.access;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** Read-only SQL adapter. No Foundation entity/repository dependency or runtime role assignment. */
public final class JdbcShcnParticipantRoleAdapter implements ShcnParticipantRolePort {
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final String sourceCode,issuer;
    public JdbcShcnParticipantRoleAdapter(JdbcTemplate jdbc,ObjectMapper json,String sourceCode,String issuer) {
        this.jdbc=jdbc;this.json=json;this.sourceCode=sourceCode;this.issuer=issuer;
    }
    private long source() {
        if(!TransactionSynchronizationManager.isActualTransactionActive())throw new IllegalStateException("SHCN participant reads require a transaction");
        if(sourceCode==null || sourceCode.isBlank() || issuer==null || issuer.isBlank())throw new Failure();
        var ids=jdbc.query("SELECT id FROM dbo.he_thong_ngoai WITH(HOLDLOCK) WHERE ma=? AND loai_he_thong=N'SIS' AND dang_hoat_dong=1",(r,n)->r.getLong(1),sourceCode);
        if(ids.size()!=1)throw new Failure();return ids.getFirst();
    }
    private Optional<Long> semester(long src,String code) {
        if(code==null || code.isBlank())return Optional.empty();
        var ids=jdbc.query("SELECT id FROM dbo.hoc_ky WITH(HOLDLOCK) WHERE he_thong_nguon_id=? AND ma=? AND dang_hien_dien_nguon=1",(r,n)->r.getLong(1),src,code);
        if(ids.size()>1)throw new Failure();return ids.stream().findFirst();
    }
    // The exact IAM account linked to the Foundation user must hold the same active business role.
    private static final String ROLE_JOINS="""
        JOIN dbo.phan_quyen_nguoi_dung p WITH(HOLDLOCK) ON p.nguoi_dung_id=u.id
        JOIN dbo.vai_tro r WITH(HOLDLOCK) ON r.id=p.vai_tro_id AND r.dang_hoat_dong=1
        JOIN dbo.VaiTro ar WITH(HOLDLOCK) ON ar.MaVaiTro=r.ma COLLATE Latin1_General_100_BIN2 AND ar.TrangThai=1
        JOIN dbo.TaiKhoan_VaiTro av WITH(HOLDLOCK) ON av.VaiTroID=ar.ID
        JOIN dbo.TaiKhoan a WITH(HOLDLOCK) ON a.ID=av.TaiKhoanID AND a.TrangThai=1
        JOIN dbo.dinh_danh_dang_nhap d WITH(HOLDLOCK) ON d.nguoi_dung_id=u.id
            AND d.ma_chu_the_dang_nhap=CONVERT(varchar(36),a.ID) AND d.thoi_diem_xac_minh IS NOT NULL
        """;
    private static final String ACTIVE_GRANT="""
        AND p.ma_phan_he=N'SHCN' AND d.ma_nha_cung_cap=?
        AND (p.hieu_luc_tu IS NULL OR p.hieu_luc_tu<=TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00'))
        AND (p.hieu_luc_den IS NULL OR p.hieu_luc_den>TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00'))
        """;
    private static final String STUDENT_CLASS_JOINS="""
        LEFT JOIN dbo.phan_lop_ren_luyen pl WITH(HOLDLOCK) ON pl.sinh_vien_id=sv.id
            AND pl.he_thong_nguon_id=? AND pl.hoc_ky_id=? AND pl.dang_hien_dien_nguon=1
        JOIN dbo.lop_sinh_hoat l WITH(HOLDLOCK) ON l.id=CASE WHEN pl.sinh_vien_id IS NULL THEN sv.lop_hien_tai_id ELSE pl.lop_ren_luyen_id END
            AND l.he_thong_nguon_id=? AND l.dang_hien_dien_nguon=1
        """;

    @Override public Optional<StudentClassIdentity> resolveStudentClass(long userId,String maHocKy) {
        long src=source();var ky=semester(src,maHocKy);if(ky.isEmpty())return Optional.empty();
        var rows=jdbc.query("""
            SELECT sv.id,sv.mssv,sv.ho_ten,l.ma,k.ma ma_khoa
            FROM dbo.sinh_vien sv WITH(HOLDLOCK)
            JOIN dbo.nguoi_dung u WITH(HOLDLOCK) ON u.id=sv.nguoi_dung_id AND u.dang_hoat_dong=1 AND u.thoi_diem_xoa IS NULL
            """+STUDENT_CLASS_JOINS+"""
            LEFT JOIN dbo.don_vi k WITH(HOLDLOCK) ON k.id=l.khoa_quan_ly_id AND k.he_thong_nguon_id=? AND k.dang_hien_dien_nguon=1
            WHERE sv.nguoi_dung_id=? AND sv.he_thong_nguon_id=? AND sv.dang_hien_dien_nguon=1
            """,(r,n)->new StudentClassIdentity(r.getLong(1),userId,r.getString(2),r.getString(3),r.getString(4),r.getString(5),false),src,ky.get(),src,src,userId,src);
        if(rows.size()>1)throw new Failure();if(rows.isEmpty())return Optional.empty();
        var student=rows.getFirst();var leaders=findActiveClassPresidentsByClasses(maHocKy,List.of(student.maLop())).get(student.maLop());
        boolean president=leaders.stream().map(ClassPresidentIdentity::studentId).distinct().count()==1
            &&leaders.stream().anyMatch(p->p.userId()==userId&&p.studentId()==student.studentId());
        return Optional.of(new StudentClassIdentity(student.studentId(),userId,student.mssv(),student.hoTen(),student.maLop(),student.maKhoa(),president));
    }

    @Override public Map<String,List<ClassPresidentIdentity>> findActiveClassPresidentsByClasses(String maHocKy,Collection<String> maLops) {
        long src=source();var result=new LinkedHashMap<String,List<ClassPresidentIdentity>>();
        if(maLops==null)throw new IllegalArgumentException("Class codes required");
        for(String code:maLops) { if(code==null || code.isBlank() || code.length()>32)throw new IllegalArgumentException("Invalid class code");result.putIfAbsent(code,new ArrayList<>()); }
        if(result.isEmpty())return Map.of();var ky=semester(src,maHocKy);
        if(ky.isPresent()) {
            var rows=jdbc.query("""
                SELECT DISTINCT u.id,sv.id student_id,a.ID account_id,sv.mssv,sv.ho_ten,u.dia_chi_email,l.ma
                FROM dbo.sinh_vien sv WITH(HOLDLOCK)
                JOIN dbo.nguoi_dung u WITH(HOLDLOCK) ON u.id=sv.nguoi_dung_id AND u.dang_hoat_dong=1 AND u.thoi_diem_xoa IS NULL
                """+STUDENT_CLASS_JOINS+"""
                JOIN dbo.phan_cong_lop officer WITH(HOLDLOCK) ON officer.sinh_vien_id=sv.id AND officer.lop_id=l.id
                  AND officer.hoc_ky_id=? AND officer.he_thong_nguon_id=? AND officer.dang_hien_dien_nguon=1
                  AND officer.ma_chuc_vu_nguon=N'LT'
                  AND CONVERT(varbinary(128),officer.ma_chuc_vu_nguon)=CONVERT(varbinary(128),N'LT')
                JOIN dbo.dinh_danh_dang_nhap d WITH(HOLDLOCK) ON d.nguoi_dung_id=u.id AND d.thoi_diem_xac_minh IS NOT NULL
                JOIN dbo.TaiKhoan a WITH(HOLDLOCK) ON CONVERT(varchar(36),a.ID)=d.ma_chu_the_dang_nhap AND a.TrangThai=1
                WHERE sv.he_thong_nguon_id=? AND sv.dang_hien_dien_nguon=1
                  AND EXISTS(SELECT 1 FROM OPENJSON(?) wanted WHERE wanted.[value]=l.ma)
                  AND d.ma_nha_cung_cap=?
                """,(r,n)->new ClassPresidentIdentity(r.getLong(1),r.getLong(2),UUID.fromString(r.getString(3)),r.getString(4),r.getString(5),r.getString(6),r.getString(7)),
                src,ky.get(),src,ky.get(),src,src,encode(result.keySet()),issuer);
            for(var row:rows) { var list=result.get(row.maLop());if(list==null)throw new Failure();list.add(row); }
        }
        result.replaceAll((code,rows)->List.copyOf(rows));return Collections.unmodifiableMap(result);
    }

    @Override public Optional<StaffIdentity> resolveStaffIdentity(long userId) {
        long src=source();var rows=jdbc.query("""
            SELECT cb.id,cb.ma_cb,cb.ho_ten,cb.dia_chi_email
            FROM dbo.can_bo cb WITH(HOLDLOCK)
            JOIN dbo.nguoi_dung u WITH(HOLDLOCK) ON u.id=cb.nguoi_dung_id AND u.dang_hoat_dong=1 AND u.thoi_diem_xoa IS NULL
            WHERE cb.nguoi_dung_id=? AND cb.he_thong_nguon_id=?
            """,(r,n)->new StaffIdentity(r.getLong(1),userId,r.getString(2),r.getString(3),r.getString(4)),userId,src);
        if(rows.size()>1)throw new Failure();return rows.stream().findFirst();
    }

    @Override public Set<String> resolveCurrentActiveHomeroomClasses(String maCb) {
        long src=source();if(maCb==null || maCb.isBlank())return Set.of();
        return Collections.unmodifiableSet(new LinkedHashSet<>(jdbc.query("""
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
            """,(r,n)->r.getString(1),src,src,maCb)));
    }

    @Override public Set<String> resolveFacultyRoleScopes(long userId,String permissionCode) {
        long src=source();if(permissionCode==null || !permissionCode.startsWith("shcn.") || resolveStaffIdentity(userId).isEmpty())return Set.of();
        return Collections.unmodifiableSet(new LinkedHashSet<>(jdbc.query("""
            WITH roots AS (
                SELECT DISTINCT p.don_vi_id,p.bao_gom_don_vi_con
                FROM dbo.nguoi_dung u WITH(HOLDLOCK)
                """+ROLE_JOINS+"""
                JOIN dbo.VaiTro_ChucNang vc WITH(HOLDLOCK) ON vc.VaiTroID=ar.ID
                JOIN dbo.ChucNang c WITH(HOLDLOCK) ON c.ID=vc.ChucNangID AND c.TrangThai=1
                WHERE u.id=? AND u.dang_hoat_dong=1 AND u.thoi_diem_xoa IS NULL AND p.don_vi_id IS NOT NULL
                  AND r.ma COLLATE Latin1_General_100_BIN2 IN(N'shcn_thu_ky_khoa')
                  AND c.MaChucNang=? COLLATE Latin1_General_100_BIN2
                """+ACTIVE_GRANT+"""
            ), scope_tree AS (
                SELECT dv.id,dv.ma,roots.bao_gom_don_vi_con,
                    CAST('/'+CONVERT(varchar(20),dv.id)+'/' AS varchar(max)) visited
                FROM roots JOIN dbo.don_vi dv WITH(HOLDLOCK) ON dv.id=roots.don_vi_id
                WHERE dv.he_thong_nguon_id=? AND dv.dang_hien_dien_nguon=1
                UNION ALL
                SELECT dv.id,dv.ma,s.bao_gom_don_vi_con,
                    CAST(s.visited+CONVERT(varchar(20),dv.id)+'/' AS varchar(max))
                FROM scope_tree s JOIN dbo.don_vi dv WITH(HOLDLOCK) ON dv.don_vi_cha_id=s.id
                WHERE s.bao_gom_don_vi_con=1 AND dv.he_thong_nguon_id=? AND dv.dang_hien_dien_nguon=1
                  AND CHARINDEX('/'+CONVERT(varchar(20),dv.id)+'/',s.visited)=0
            )
            SELECT DISTINCT ma FROM scope_tree OPTION(MAXRECURSION 0)
            """,(r,n)->r.getString(1),userId,permissionCode,issuer,src,src)));
    }
    private String encode(Collection<String> values) {
        try { return json.writeValueAsString(values); } catch(JsonProcessingException e) { throw new Failure(); }
    }
}

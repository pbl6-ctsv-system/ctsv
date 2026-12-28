package pbl6.ctsv.shcn.phathanh.repository;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import java.time.*;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.shcn.phathanh.dto.PhatHanhDtos.*;
import pbl6.ctsv.shcn.phathanh.exception.PhatHanhFailure;

/** SHCN-owned read adapter and native CAS/bulk operations; no Foundation entities or schema changes. */
public class PhatHanhRepository {
    private final EntityManager em;
    private final JdbcTemplate jdbc;
    private final ObjectMapper json;
    private final String sourceCode, issuer;

    public PhatHanhRepository(EntityManager em, JdbcTemplate jdbc, ObjectMapper json, String sourceCode,
            String issuer) {
        this.em = em;
        this.jdbc = jdbc;
        this.json = json;
        this.sourceCode = sourceCode;
        this.issuer = issuer;
    }

    private void tx() {
        if (!TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("SHCN publishing needs a transaction");
        em.flush();
    }

    public long source() {
        tx();
        if (sourceCode == null || sourceCode.isBlank() || issuer == null || issuer.isBlank())
            throw PhatHanhFailure.unavailable();
        var ids = jdbc.query(
                "SELECT id FROM dbo.he_thong_ngoai WITH(HOLDLOCK) WHERE ma=? AND loai_he_thong=N'SIS' AND dang_hoat_dong=1",
                (r, n) -> r.getLong(1), sourceCode);
        if (ids.size() != 1)
            throw PhatHanhFailure.unavailable();
        return ids.getFirst();
    }

    // Count only an active, verified identity bound to an active IAM account for this issuer.
    private static final String ACTIVE_ACCOUNT = """
  EXISTS(SELECT 1 FROM dbo.dinh_danh_dang_nhap d WITH(HOLDLOCK)
   JOIN dbo.TaiKhoan a WITH(HOLDLOCK) ON d.ma_chu_the_dang_nhap=CONVERT(varchar(36),a.ID) AND a.TrangThai=1
   WHERE d.nguoi_dung_id=u.id AND d.ma_nha_cung_cap=? AND d.thoi_diem_xac_minh IS NOT NULL)
  """;

    public List<ClassRow> classes(long dot) {
        long src = source();
        var rows = jdbc.query(
                """
   SELECT l.id,c.id class_id,l.ma_lop,c.ten,l.ma_khoa,l.ma_giao_vien,g.ho_ten,u.id teacher_user,
     l.trang_thai_xep_lich,l.ngay_hop,l.tiet_dau,l.tiet_cuoi,l.hinh_thuc,l.ma_phong
   FROM shcn.shcn_lich_hop_lop l WITH(HOLDLOCK)
   LEFT JOIN dbo.lop_sinh_hoat c WITH(HOLDLOCK) ON c.ma=l.ma_lop AND c.he_thong_nguon_id=? AND c.dang_hien_dien_nguon=1
   LEFT JOIN dbo.can_bo g WITH(HOLDLOCK) ON g.ma_cb=l.ma_giao_vien AND g.he_thong_nguon_id=?
   LEFT JOIN dbo.nguoi_dung u WITH(HOLDLOCK) ON u.id=g.nguoi_dung_id AND u.dang_hoat_dong=1 AND u.thoi_diem_xoa IS NULL AND
   """
                        + ACTIVE_ACCOUNT + """
   WHERE l.ma_dot=? ORDER BY l.ma_khoa,l.ma_lop,l.id
   """,
                (r, n) -> new ClassRow(r.getLong(1), r.getLong(2), r.getString(3), r.getString(4),
                        r.getString(5), r.getString(6), r.getString(7), r.getObject(8, Long.class),
                        r.getString(9), r.getObject(10, LocalDate.class), r.getObject(11, Integer.class),
                        r.getObject(12, Integer.class), r.getString(13), r.getString(14)),
                src, src, issuer, dot);
        if (rows.stream().map(ClassRow::id).distinct().count() != rows.size()
                || rows.stream().anyMatch(r -> r.classId() < 1 || r.tenLop() == null || r.tenLop().isBlank()
                        || r.teacherUser() != null && (r.tenGiaoVien() == null || r.tenGiaoVien().isBlank())))
            throw PhatHanhFailure.unavailable();
        return rows;
    }

    public String semesterName(String code) {
        var rows = jdbc.query(
                "SELECT ten FROM dbo.hoc_ky WITH(HOLDLOCK) WHERE he_thong_nguon_id=? AND ma=? AND dang_hien_dien_nguon=1",
                (r, n) -> r.getString(1), source(), code);
        if (rows.size() != 1 || rows.getFirst() == null)
            throw PhatHanhFailure.unavailable();
        return rows.getFirst();
    }

    public Map<Long, Long> studentAccounts(Collection<Long> students) {
        if (students.isEmpty())
            return Map.of();
        long src = source();
        String ids;
        try {
            ids = json.writeValueAsString(students);
        } catch (java.io.IOException e) {
            throw PhatHanhFailure.unavailable();
        }
        var result = new LinkedHashMap<Long, Long>();
        jdbc.query(
                """
   SELECT s.id,u.id FROM dbo.sinh_vien s WITH(HOLDLOCK)
   JOIN dbo.nguoi_dung u WITH(HOLDLOCK) ON u.id=s.nguoi_dung_id AND u.dang_hoat_dong=1 AND u.thoi_diem_xoa IS NULL
   WHERE s.he_thong_nguon_id=? AND s.dang_hien_dien_nguon=1
    AND EXISTS(SELECT 1 FROM OPENJSON(?) wanted WHERE TRY_CONVERT(bigint,wanted.[value])=s.id) AND
   """
                        + ACTIVE_ACCOUNT,
                (org.springframework.jdbc.core.RowCallbackHandler) r -> result.put(r.getLong(1), r.getLong(2)),
                src, ids, issuer);
        return result;
    }

    public boolean verifiedNotice(long dot) {
        tx();
        return Boolean.TRUE.equals(jdbc.queryForObject(
                """
   SELECT CASE WHEN EXISTS(SELECT 1 FROM shcn.shcn_thong_bao_dot t WITH(HOLDLOCK)
    JOIN dbo.van_ban v WITH(HOLDLOCK) ON CONVERT(varchar(36),v.ma_van_ban)=t.ma_ho_so_tai_lieu AND v.ma_phan_he=N'SHCN' AND v.loai_van_ban=N'SHCN_THONG_BAO_DOT'
    JOIN dbo.phien_ban_van_ban p WITH(HOLDLOCK) ON p.van_ban_id=v.id AND p.thoi_diem_chot IS NOT NULL
    JOIN dbo.yeu_cau_ky q WITH(HOLDLOCK) ON q.phien_ban_van_ban_id=p.id AND q.phien_ban_adapter=N'ctsv-shcn-pp-tb-v1' AND q.trang_thai=N'completed'
    JOIN dbo.tep_ket_qua_ky a WITH(HOLDLOCK) ON a.yeu_cau_ky_id=q.id AND a.trang_thai_toan_ven=N'verified' AND a.trang_thai_kiem_tra_chu_ky=N'cryptographic_verified'
    JOIN dbo.bien_nhan_ky n WITH(HOLDLOCK) ON n.id=a.bien_nhan_ky_id AND n.yeu_cau_ky_id=q.id AND n.duoc_chon=1
    WHERE t.ma_dot=? AND t.trang_thai='DA_DUYET_KY') THEN 1 ELSE 0 END
   """,
                Boolean.class, dot));
    }

    public void lockTemplate(long dot, OffsetDateTime now) {
        tx();
        changed(jdbc.update(
                "UPDATE shcn.shcn_mau_bien_ban SET trang_thai='DA_KHOA',ngay_cap_nhat=? WHERE ma_dot=? AND trang_thai='NHAP'",
                now, dot));
        em.clear();
    }

    public void publish(long dot, byte[] version, String account, long notice, OffsetDateTime now) {
        tx();
        changed(jdbc.update(
                "UPDATE shcn.shcn_dot_sinh_hoat SET trang_thai='DA_PHAT_HANH',ma_nguoi_phat_hanh=?,ngay_phat_hanh=?,ma_thong_bao_phat_hanh=?,ngay_cap_nhat=? WHERE id=? AND phien_ban_ghi=? AND trang_thai='DA_DUYET_KY' AND ngay_phat_hanh IS NULL",
                account, now, notice, now, dot, version));
        em.clear();
    }

    private static void changed(int count) {
        if (count != 1)
            throw new PhatHanhFailure(409, "VERSION_CONFLICT");
    }

    public void audit(long user, long dot, OffsetDateTime now) {
        tx();
        jdbc.update(
                "INSERT dbo.nhat_ky_thao_tac(su_kien_id,loai_chu_the_thao_tac,nguoi_dung_id,hanh_dong,loai_doi_tuong,doi_tuong_id,thoi_diem_tao) VALUES(?,N'user',?,N'PHAT_HANH_DOT_SHCN',N'shcn_dot_sinh_hoat',?,?)",
                UUID.randomUUID().toString(), user, Long.toString(dot), now);
    }

    public List<ProgressRow> progress(long dot, String faculty, String classroom) {
        tx();
        return jdbc
                .query("""
   SELECT l.ma_lop,COALESCE(c.ten,l.ma_lop) ten_lop,l.ma_khoa,t.loai_doi_tuong_nhan,
    COUNT_BIG(*) total,SUM(CONVERT(bigint,CASE WHEN r.thoi_diem_chuyen_thanh_cong IS NULL THEN 0 ELSE 1 END)) delivered,
    SUM(CONVERT(bigint,CASE WHEN r.thoi_diem_doc IS NULL THEN 0 ELSE 1 END)) opened
   FROM shcn.shcn_lich_hop_lop l WITH(HOLDLOCK)
   JOIN dbo.thong_bao n WITH(HOLDLOCK) ON n.doi_tuong_id=CONVERT(nvarchar(128),l.id) AND n.ma_phan_he=N'SHCN' AND n.loai_doi_tuong=N'shcn_lich_hop'
    AND n.trang_thai=N'published' AND n.thoi_diem_cong_bo<=TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00')
   JOIN dbo.nguoi_nhan_thong_bao r WITH(HOLDLOCK) ON r.thong_bao_id=n.id
   JOIN dbo.doi_tuong_nhan_thong_bao t WITH(HOLDLOCK) ON t.thong_bao_id=n.id AND t.nguoi_dung_id=r.nguoi_dung_id AND t.ma_phan_he=N'SHCN'
   LEFT JOIN dbo.lop_sinh_hoat c WITH(HOLDLOCK) ON c.id=t.lop_id
   WHERE l.ma_dot=? AND (? IS NULL OR l.ma_khoa=?) AND (? IS NULL OR l.ma_lop=?)
    AND t.loai_doi_tuong_nhan IN(N'GVCN',N'LOP_TRUONG',N'SINH_VIEN')
   GROUP BY l.ma_lop,c.ten,l.ma_khoa,t.loai_doi_tuong_nhan ORDER BY l.ma_khoa,l.ma_lop,t.loai_doi_tuong_nhan
   """,
                        (r, n) -> new ProgressRow(r.getString(1), r.getString(2), r.getString(3),
                                r.getString(4), r.getLong(5), r.getLong(6), r.getLong(7)),
                        dot, faculty, faculty, classroom, classroom);
    }
}

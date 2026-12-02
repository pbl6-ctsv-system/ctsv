package pbl6.ctsv.foundation.repository;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.security.MessageDigest;
import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.foundation.api.*;

/** Read the current catalogue with range locks in the authorized caller's short transaction. */
public final class NhomHocBongRepository implements NhomHocBongSource {
    private final JdbcTemplate jdbc;
    private final AcademicSemesterSource semesters;
    private final ObjectMapper json;
    public NhomHocBongRepository(JdbcTemplate jdbc,AcademicSemesterSource semesters,ObjectMapper json) {
        this.jdbc=jdbc;this.semesters=semesters;this.json=json;
    }
    @Override public DanhMuc doc(long hocKyId) {
        if(!TransactionSynchronizationManager.isActualTransactionActive())throw new IllegalStateException("Group catalogue requires caller transaction");
        var semester=semesters.findById(hocKyId).orElseThrow(()->new FoundationAccess.Failure(404,"NOT_FOUND","semesterId"));
        if(!semester.present()||!maKy(semester.code()))throw new FoundationAccess.Failure(503,"SCOPE_SOURCE_UNAVAILABLE","semesterId");
        var cohorts=jdbc.query("SELECT id,ma,nam_tuyen_sinh_nguon FROM dbo.khoa_hoc WITH(HOLDLOCK) WHERE dang_hien_dien_nguon=1 ORDER BY id",
            (r,n)->new KhoaHoc(r.getLong(1),r.getString(2),r.getString(3)));
        var majors=jdbc.query("""
            SELECT n.id,n.ma,n.ten,q.id AS quoc_gia_id,q.ma AS quoc_gia_ma,q.ten AS quoc_gia_ten,
                d.id AS khoa_id,d.ma AS khoa_ma,d.ten AS khoa_ten,
                CASE WHEN q.dang_hien_dien_nguon=1 AND d.id IS NOT NULL THEN CAST(1 AS bit) ELSE CAST(0 AS bit) END AS path_present
            FROM dbo.nganh_noi_bo n WITH(HOLDLOCK)
            LEFT JOIN dbo.nganh_quoc_gia q WITH(HOLDLOCK) ON q.id=n.nganh_quoc_gia_id
            LEFT JOIN dbo.don_vi d WITH(HOLDLOCK) ON d.id=q.don_vi_id
            WHERE n.dang_hien_dien_nguon=1 ORDER BY n.id
            """,(r,n)->new Nganh(r.getLong("id"),r.getString("ma"),r.getString("ten"),(Long)r.getObject("quoc_gia_id"),r.getString("quoc_gia_ma"),r.getString("quoc_gia_ten"),
                (Long)r.getObject("khoa_id"),r.getString("khoa_ma"),r.getString("khoa_ten"),r.getBoolean("path_present")));
        var programs=jdbc.query("""
            SELECT c.id,c.nganh_noi_bo_id,c.ma,c.ten,c.loai_ctdt_nguon,c.bat_dau_nguon,
                c.hoc_ky_bat_dau_id,h.ma AS start_code,h.dang_hien_dien_nguon AS start_present
            FROM dbo.chuong_trinh_dao_tao c WITH(HOLDLOCK)
            LEFT JOIN dbo.hoc_ky h WITH(HOLDLOCK) ON h.id=c.hoc_ky_bat_dau_id
            WHERE c.dang_hien_dien_nguon=1 ORDER BY c.id
            """,(r,n)->new ChuongTrinh(r.getLong("id"),(Long)r.getObject("nganh_noi_bo_id"),r.getString("ma"),r.getString("ten"),
                ScholarshipScopeRepository.programType(r.getString("loai_ctdt_nguon")),r.getString("bat_dau_nguon"),(Long)r.getObject("hoc_ky_bat_dau_id"),r.getString("start_code"),r.getBoolean("start_present")));
        try {
            var bytes=json.writeValueAsBytes(List.of("foundation:cohort-internal-major:1",hocKyId,semester.code(),cohorts,majors,programs));
            return new DanhMuc(Base64.getUrlEncoder().withoutPadding().encodeToString(MessageDigest.getInstance("SHA-256").digest(bytes)),semester.code(),cohorts,majors,programs);
        }catch(java.io.IOException|java.security.NoSuchAlgorithmException e){throw new IllegalStateException("Cannot fingerprint group catalogue",e);}
    }
    private static boolean maKy(String value){return value!=null&&value.matches("[0-9]{2}(10|20|21)");}
}

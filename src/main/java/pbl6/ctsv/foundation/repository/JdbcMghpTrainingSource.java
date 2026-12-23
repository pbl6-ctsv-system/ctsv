package pbl6.ctsv.foundation.repository;

import static pbl6.ctsv.foundation.sync.JdbcFoundationSyncReadPort.requireSource;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import pbl6.ctsv.foundation.api.FoundationSyncReadPort.VerifiedSourceContext;
import pbl6.ctsv.foundation.api.MghpTrainingSource;

/** Reads source-present records in the caller's verified local transaction. */
public final class JdbcMghpTrainingSource implements MghpTrainingSource {
    private final JdbcTemplate jdbc;

    public JdbcMghpTrainingSource(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    @Override
    public Optional<TrainingFacts> read(VerifiedSourceContext context, long studentId, long semesterId) {
        long sourceId = requireSource(context, "students", "programs", "cohorts", "classes", "academic-results");
        var students = jdbc.query("""
                SELECT s.id,s.mssv,s.ma_dinh_danh_ben_ngoai,s.sha256_ban_ghi_nguon,s.thoi_diem_dong_bo,
                    s.trang_thai_hoc_tap_nguon,s.hoc_ky_ap_dung_nguon_id,s.ngay_nhap_hoc_nguon,
                    s.hoc_ky_bat_dau_nguon_id,s.hoc_ky_ket_thuc_nguon_id,
                    p.id program_id,p.ma program_code,p.ten program_name,
                    k.id cohort_id,k.ma cohort_code,k.nam_tuyen_sinh_nguon cohort_name,
                    l.id class_id,l.ma class_code,l.ten class_name,l.chuong_trinh_dao_tao_id class_program_id
                FROM dbo.sinh_vien s
                LEFT JOIN dbo.chuong_trinh_dao_tao p ON p.id=s.chuong_trinh_hien_tai_id
                    AND p.he_thong_nguon_id=s.he_thong_nguon_id AND p.dang_hien_dien_nguon=1
                LEFT JOIN dbo.khoa_hoc k ON k.id=s.khoa_hoc_hien_tai_id
                    AND k.he_thong_nguon_id=s.he_thong_nguon_id AND k.dang_hien_dien_nguon=1
                LEFT JOIN dbo.lop_sinh_hoat l ON l.id=s.lop_hien_tai_id
                    AND l.he_thong_nguon_id=s.he_thong_nguon_id AND l.dang_hien_dien_nguon=1
                WHERE s.id=? AND s.he_thong_nguon_id=? AND s.dang_hien_dien_nguon=1 AND s.thoi_diem_xoa IS NULL
                """, (row, index) -> new TrainingFacts(row.getLong("id"), row.getString("mssv"), sourceId,
                        context.sourceEpoch(), row.getString("ma_dinh_danh_ben_ngoai"),
                        row.getString("sha256_ban_ghi_nguon"), row.getObject("thoi_diem_dong_bo", OffsetDateTime.class),
                        semesterId, reference(row, "program"), reference(row, "cohort"), reference(row, "class"),
                        row.getObject("class_program_id", Long.class), row.getString("trang_thai_hoc_tap_nguon"),
                        row.getObject("hoc_ky_ap_dung_nguon_id", Long.class), row.getString("ngay_nhap_hoc_nguon"),
                        row.getObject("hoc_ky_bat_dau_nguon_id", Long.class),
                        row.getObject("hoc_ky_ket_thuc_nguon_id", Long.class), java.util.List.of()), studentId, sourceId);
        if (students.isEmpty()) {
            return Optional.empty();
        }
        var academic = jdbc.query("""
                SELECT id,chuong_trinh_dao_tao_id,ma_dinh_danh_ben_ngoai,sha256_ban_ghi_nguon,
                    thoi_hoc_nguon,ngung_hoc_nguon,dung_hoc_nguon
                FROM dbo.du_lieu_hoc_vu_dong_bo
                WHERE sinh_vien_id=? AND hoc_ky_id=? AND he_thong_nguon_id=? AND dang_hien_dien_nguon=1
                ORDER BY id
                """, (row, index) -> new AcademicFacts(row.getLong("id"),
                        row.getObject("chuong_trinh_dao_tao_id", Long.class), row.getString("ma_dinh_danh_ben_ngoai"),
                        row.getString("sha256_ban_ghi_nguon"), row.getString("thoi_hoc_nguon"),
                        row.getString("ngung_hoc_nguon"), row.getString("dung_hoc_nguon")), studentId, semesterId, sourceId);
        var student = students.getFirst();
        return Optional.of(new TrainingFacts(student.studentId(), student.studentCode(), student.sourceId(),
                student.sourceEpoch(), student.sourceRecordId(), student.recordHash(), student.observedAt(), semesterId,
                student.program(), student.cohort(), student.trainingClass(), student.classProgramId(),
                student.studyStatus(), student.statusSemesterId(), student.admissionDate(), student.startSemesterId(),
                student.endSemesterId(), academic));
    }

    private static Reference reference(ResultSet row, String prefix) throws SQLException {
        Long id = row.getObject(prefix + "_id", Long.class);
        return id == null ? null : new Reference(id, row.getString(prefix + "_code"), row.getString(prefix + "_name"));
    }
}

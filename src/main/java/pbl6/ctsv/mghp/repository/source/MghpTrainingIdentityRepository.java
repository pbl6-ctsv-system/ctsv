package pbl6.ctsv.mghp.repository.source;

import java.util.List;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import pbl6.ctsv.mghp.HandlerException.IntakeProblem;

@Repository
@ConditionalOnProperty(name = "ctsv.mghp.applications.enabled", havingValue = "true")
public class MghpTrainingIdentityRepository {
    private final JdbcTemplate jdbc;

    public MghpTrainingIdentityRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void lockStudent(long studentId) {
        // SQL transaction must exist before a transaction-owned app-lock, even with mocked auth ports.
        jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.mghp_ho_so WHERE sinh_vien_id=?", Long.class, studentId);
        Integer result = jdbc.queryForObject("""
                DECLARE @result int;
                EXEC @result=sys.sp_getapplock @Resource=?,@LockMode='Exclusive',@LockOwner='Transaction',@LockTimeout=5000;
                SELECT @result;
                """, Integer.class, "ctsv.mghp.student." + studentId);
        if (result == null || result < 0) throw new IntakeProblem(503, "DEPENDENCY_UNAVAILABLE", "studentId");
    }

    public List<Long> recognizedPrograms(long studentId) {
        return jdbc.query("""
                SELECT COALESCE(b.chuong_trinh_dao_tao_id,p.chuong_trinh_dao_tao_id) program_id
                FROM dbo.mghp_quyen_huong b WITH(UPDLOCK,HOLDLOCK,INDEX(ix_mghp_sis_benefit_student))
                LEFT JOIN dbo.qua_trinh_theo_hoc p ON p.id=b.qua_trinh_hoc_id
                WHERE b.sinh_vien_id=?
                """, (row, index) -> row.getObject("program_id", Long.class), studentId);
    }

    public Long legacyProgram(long processId) {
        var rows = jdbc.query("SELECT chuong_trinh_dao_tao_id FROM dbo.qua_trinh_theo_hoc WHERE id=?",
                (row, index) -> row.getObject(1, Long.class), processId);
        return rows.isEmpty() ? null : rows.getFirst();
    }
}

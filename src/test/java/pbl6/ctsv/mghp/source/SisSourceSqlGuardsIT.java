package pbl6.ctsv.mghp.source;

import static org.assertj.core.api.Assertions.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/** Real SQL, synthetic transaction-local rows on the explicitly approved clone. */
class SisSourceSqlGuardsIT {
    private void rolledBack(Consumer<Fixture> action) {
        var source = SisSourceTestDatabase.source();
        new TransactionTemplate(new DataSourceTransactionManager(source)).executeWithoutResult(status -> {
            status.setRollbackOnly();
            action.accept(new Fixture(new JdbcTemplate(source)));
        });
    }

    @Test void differentStudentsCanSubmitTheSamePolicyWithoutCreatingProcesses() {
        rolledBack(fixture -> {
            long before = fixture.jdbc.queryForObject("SELECT COUNT(*) FROM dbo.qua_trinh_theo_hoc", Long.class);
            long first = fixture.application(fixture.studentId);
            long other = fixture.jdbc.queryForObject("SELECT TOP(1) id FROM dbo.sinh_vien WHERE id<>? AND chuong_trinh_hien_tai_id IS NOT NULL ORDER BY id", Long.class, fixture.studentId);
            long second = fixture.application(other);
            assertThat(second).isNotEqualTo(first);
            assertThat(fixture.jdbc.queryForObject("SELECT COUNT(*) FROM dbo.qua_trinh_theo_hoc", Long.class)).isEqualTo(before);
        });
    }

    @Test void oneStudentCannotCreateTwoRootsForTheSameRoundAndPolicy() {
        rolledBack(fixture -> {
            fixture.application(fixture.studentId);
            assertThatThrownBy(() -> fixture.application(fixture.studentId)).isInstanceOf(org.springframework.dao.DataAccessException.class);
        });
    }

    @Test void acceptedSourceSnapshotCannotBeRewritten() {
        rolledBack(fixture -> {
            long application = fixture.application(fixture.studentId);
            long submission = fixture.submission(application, fixture.snapshot(fixture.studentId));
            assertThatThrownBy(() -> fixture.jdbc.update("UPDATE dbo.mghp_phien_ban_ho_so SET du_lieu_dao_tao_nguon=JSON_MODIFY(du_lieu_dao_tao_nguon,'$.program.name',N'Changed') WHERE id=?", submission))
                    .isInstanceOf(org.springframework.dao.DataAccessException.class);
        });
    }

    @Test void snapshotCannotReferToAnotherStudent() {
        rolledBack(fixture -> {
            long application = fixture.application(fixture.studentId);
            assertThatThrownBy(() -> fixture.submission(application, fixture.snapshot(fixture.studentId + 1)))
                    .isInstanceOf(org.springframework.dao.DataAccessException.class);
        });
    }

    @Test void programBindingSurvivesAChangeOfSemesterOrPolicy() {
        rolledBack(fixture -> {
            fixture.benefit(fixture.programId, fixture.policyId);
            long anotherProgram = fixture.jdbc.queryForObject("SELECT TOP(1) id FROM dbo.chuong_trinh_dao_tao WHERE id<>? ORDER BY id", Long.class, fixture.programId);
            long anotherPolicy = fixture.jdbc.queryForObject("SELECT TOP(1) id FROM dbo.mghp_chinh_sach WHERE id<>? ORDER BY id", Long.class, fixture.policyId);
            assertThatThrownBy(() -> fixture.benefit(anotherProgram, anotherPolicy))
                    .isInstanceOf(org.springframework.dao.DataAccessException.class);
        });
    }

    @Test void canonicalSourceContextGuardsAreInstalledAndEnabled() {
        var jdbc = new JdbcTemplate(SisSourceTestDatabase.source());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM sys.triggers WHERE is_disabled=0 AND name IN(N'tr_mghp_sis_candidate_context',N'tr_mghp_sis_line_context',N'tr_mghp_sis_result_context',N'tr_mghp_sis_portal_identity')", Integer.class)).isEqualTo(4);
    }

    @Test void legacyToLegacyGrantsAlsoCannotRecognizeTwoPrograms() {
        rolledBack(fixture -> {
            long otherProgram = fixture.jdbc.queryForObject("SELECT TOP(1) id FROM dbo.chuong_trinh_dao_tao WHERE id<>? ORDER BY id", Long.class, fixture.programId);
            for (long program : new long[] {fixture.programId, otherProgram}) {
                long process = fixture.jdbc.queryForObject("SET NOCOUNT ON; INSERT dbo.qua_trinh_theo_hoc(sinh_vien_id,chuong_trinh_dao_tao_id,ma_qua_trinh_hoc) VALUES(?,?,?); SELECT CAST(SCOPE_IDENTITY() AS bigint)", Long.class, fixture.studentId, program, "SIS-LEGACY-GUARD-" + UUID.randomUUID());
                Runnable grant = () -> fixture.jdbc.update("INSERT dbo.mghp_quyen_huong(ma_quyen_huong,sinh_vien_id,qua_trinh_hoc_id,chinh_sach_id,ma_pham_vi) VALUES(?,?,?,?,N'LEGACY_GUARD')", "SIS-LEGACY-GRANT-" + UUID.randomUUID(), fixture.studentId, process, fixture.policyId);
                if (program == fixture.programId) grant.run();
                else assertThatThrownBy(grant::run).isInstanceOf(org.springframework.dao.DataAccessException.class)
                        .satisfies(failure -> assertThat(sqlError(failure)).isEqualTo(51167));
            }
        });
    }

    @Test void benefitAssessmentMustKeepItsRecognizedProgram() {
        rolledBack(fixture -> {
            long benefit = fixture.benefit(fixture.programId,fixture.policyId);
            long otherProgram = fixture.jdbc.queryForObject("SELECT TOP(1) id FROM dbo.chuong_trinh_dao_tao WHERE id<>? ORDER BY id",Long.class,fixture.programId);
            var snapshot = new ObjectMapper().createObjectNode().put("version",1).put("studentId",Long.toString(fixture.studentId)).put("semesterId",Long.toString(fixture.semesterId));
            snapshot.putObject("program").put("id",Long.toString(otherProgram));
            assertThatThrownBy(() -> fixture.jdbc.update("INSERT dbo.mghp_danh_gia_dieu_kien(sinh_vien_id,quyen_huong_nguon_id,hoc_ky_ap_dung_id,phien_ban_chinh_sach_id,ma_pham_vi,so_phien_ban_danh_gia,chuong_trinh_dao_tao_id,du_lieu_dao_tao_nguon) VALUES(?,?,?,?,N'HP',1,?,?)",fixture.studentId,benefit,fixture.semesterId,fixture.policyVersionId,otherProgram,snapshot.toString()))
                    .isInstanceOf(org.springframework.dao.DataAccessException.class)
                    .satisfies(failure -> assertThat(sqlError(failure)).isEqualTo(51162));
        });
    }

    private static int sqlError(Throwable failure) {
        for (Throwable cause=failure;cause!=null;cause=cause.getCause())
            if (cause instanceof java.sql.SQLException sql) return sql.getErrorCode();
        throw new AssertionError("Expected SQL Server rejection",failure);
    }

    static final class Fixture {
        final JdbcTemplate jdbc;
        final Map<String, Object> student;
        final long studentId;
        final long programId;
        final long roundId;
        final long semesterId;
        final long policyId;
        final long policyVersionId;

        Fixture(JdbcTemplate jdbc) {
            this.jdbc = jdbc;
            student = jdbc.queryForMap("""
                    SELECT TOP(1) * FROM dbo.sinh_vien WHERE nguoi_dung_id IS NOT NULL
                      AND chuong_trinh_hien_tai_id IS NOT NULL AND lop_hien_tai_id IS NOT NULL
                      AND khoa_hoc_hien_tai_id IS NOT NULL AND khoa_quan_ly_hien_tai_id IS NOT NULL
                      AND dan_toc_id IS NOT NULL AND ngay_sinh IS NOT NULL ORDER BY id
                    """);
            studentId = ((Number) student.get("id")).longValue();
            programId = ((Number) student.get("chuong_trinh_hien_tai_id")).longValue();
            var round = jdbc.queryForMap("""
                    SELECT TOP(1) r.id round_id,r.hoc_ky_id semester_id,p.id policy_version_id,p.chinh_sach_id policy_id
                    FROM dbo.mghp_dot_xet r JOIN dbo.mghp_chinh_sach_dot_xet c ON c.dot_xet_id=r.id
                    JOIN dbo.mghp_phien_ban_chinh_sach p ON p.id=c.phien_ban_chinh_sach_id ORDER BY r.id,p.id
                    """);
            roundId = ((Number) round.get("round_id")).longValue();
            semesterId = ((Number) round.get("semester_id")).longValue();
            policyId = ((Number) round.get("policy_id")).longValue();
            policyVersionId = ((Number) round.get("policy_version_id")).longValue();
        }

        long application(long studentId) {
            return jdbc.queryForObject("""
                    SET NOCOUNT ON;
                    INSERT dbo.mghp_ho_so(ma_ho_so,dot_xet_id,sinh_vien_id,qua_trinh_hoc_id,chinh_sach_id,phien_ban_chinh_sach_id,trang_thai,chuong_trinh_dao_tao_id,che_do_nguon)
                    SELECT ?,?,s.id,NULL,?,?,N'submitted',s.chuong_trinh_hien_tai_id,N'sis' FROM dbo.sinh_vien s WHERE s.id=?;
                    SELECT CAST(SCOPE_IDENTITY() AS bigint);
                    """, Long.class, "SIS-SQL-" + UUID.randomUUID(), roundId, policyId, policyVersionId, studentId);
        }

        String snapshot(long snapshotStudent) {
            var root = new ObjectMapper().createObjectNode();
            root.put("version", 1).put("studentId", Long.toString(snapshotStudent)).put("semesterId", Long.toString(semesterId));
            root.putObject("program").put("id", Long.toString(programId)).put("name", "SQL fixture program");
            return root.toString();
        }

        long submission(long application, String snapshot) {
            return jdbc.queryForObject("""
                    SET NOCOUNT ON;
                    INSERT dbo.mghp_phien_ban_ho_so(ho_so_id,lan_sua_doi,nguoi_nop_id,thoi_diem_nop,loai_lan_nop,ma_thao_tac_nop,
                      ho_ten_khai_bao,so_cccd_khai_bao,ngay_sinh_khai_bao,noi_sinh_khai_bao,gioi_tinh_khai_bao,dan_toc_khai_bao_id,
                      lop_khai_bao_id,mssv_khai_bao,khoa_hoc_khai_bao_id,khoa_quan_ly_khai_bao_id,dia_chi_thuong_tru_khai_bao,
                      so_dien_thoai_khai_bao,du_lieu_dao_tao_nguon)
                    SELECT ?,1,s.nguoi_dung_id,SYSDATETIMEOFFSET(),N'initial',?,s.ho_ten,COALESCE(s.so_cccd,N'000000000001'),
                      s.ngay_sinh,N'Địa chỉ fixture SQL',COALESCE(s.gioi_tinh,N'1'),s.dan_toc_id,s.lop_hien_tai_id,s.mssv,
                      s.khoa_hoc_hien_tai_id,s.khoa_quan_ly_hien_tai_id,N'Địa chỉ fixture SQL',COALESCE(s.so_dien_thoai,N'0900000001'),?
                    FROM dbo.sinh_vien s WHERE s.id=?;
                    SELECT CAST(SCOPE_IDENTITY() AS bigint);
                    """, Long.class, application, UUID.randomUUID(), snapshot, studentId);
        }

        long benefit(long programId, long policyId) {
            return jdbc.queryForObject("""
                    SET NOCOUNT ON;
                    INSERT dbo.mghp_quyen_huong(ma_quyen_huong,sinh_vien_id,qua_trinh_hoc_id,chinh_sach_id,ma_pham_vi,chuong_trinh_dao_tao_id)
                    VALUES(?,?,NULL,?,N'HP',?); SELECT CAST(SCOPE_IDENTITY() AS bigint);
                    """, Long.class, "SIS-SQL-BENEFIT-" + UUID.randomUUID(), studentId, policyId, programId);
        }
    }
}

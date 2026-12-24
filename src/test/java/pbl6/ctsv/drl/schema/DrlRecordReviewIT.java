package pbl6.ctsv.drl.schema;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.Set;
import javax.sql.DataSource;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.drl.repository.classroom.DrlClassRepository;
import pbl6.ctsv.drl.repository.dossier.DrlDossierRepository;
import pbl6.ctsv.drl.repository.review.DrlReviewRepository;
import pbl6.ctsv.drl.service.review.DrlRecordReviewService;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.foundation.api.StudentReferenceSource;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.Tag;
import org.springframework.jdbc.core.JdbcTemplate;
import pbl6.ctsv.drl.exception.DrlProblem;
import pbl6.ctsv.drl.fixture.DrlDossierFixture;
import pbl6.ctsv.drl.fixture.DrlTestDatabase;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static pbl6.ctsv.drl.fixture.DrlDossierFixture.insert;
import static pbl6.ctsv.drl.fixture.DrlSqlTestSupport.assertSqlError;
import static pbl6.ctsv.drl.fixture.DrlSqlTestSupport.inRollback;

/** SQL Server evidence for DRL-114 review state and class-scoped reads. */
@Tag("drl-sql")
class DrlRecordReviewIT {
    private static DataSource source;

    @BeforeAll
    static void migrate() throws Exception {
        source = DrlTestDatabase.migrateFresh();
    }

    @Test
    void reviewMilestoneColumnsAndPairConstraintExist() {
        var jdbc = new JdbcTemplate(source);
        var columns = jdbc.queryForList("""
                SELECT name FROM sys.columns WHERE object_id=OBJECT_ID('dbo.RLLopDot')
                AND name IN ('NgayGuiKhoa','NgayKhoaKy','NguoiXNCTSVID','NgayXNCTSV')
                """, String.class);
        assertThat(columns).containsExactlyInAnyOrder("NgayGuiKhoa", "NgayKhoaKy", "NguoiXNCTSVID", "NgayXNCTSV");
        assertThat(jdbc.queryForList("""
                SELECT name FROM sys.check_constraints WHERE parent_object_id=OBJECT_ID('dbo.RLLopDot')
                AND name='CK_RLLopDot_XacNhan'
                """, String.class)).containsExactly("CK_RLLopDot_XacNhan");
    }

    @Test
    void confirmationColumnsCannotBeWrittenPartially() throws Exception {
        inRollback(source, (connection, jdbc) -> {
            var data = DrlDossierFixture.create(jdbc);
            long user = insert(jdbc, "INSERT dbo.nguoi_dung (dia_chi_email) VALUES (?)", "review-" + data.root() + "@example.invalid");
            assertSqlError(547, () -> jdbc.update("UPDATE dbo.RLLopDot SET NguoiXNCTSVID=? WHERE ID=?", user, data.root()));
            assertSqlError(547, () -> jdbc.update("UPDATE dbo.RLLopDot SET NgayXNCTSV=TODATETIMEOFFSET(SYSUTCDATETIME(), '+00:00') WHERE ID=?", data.root()));
        });
    }

    @Test
    void reviewListHidesDraftRoundEvenWithReviewPermission() {
        var manager = new JdbcTransactionManager(source);
        var jdbc = new JdbcTemplate(source);
        var authz = mock(FoundationAuthzPort.class);
        when(authz.checkManagement(11L, FoundationAuthzPort.SubsystemCode.DRL, "drl.record.review"))
                .thenReturn(FoundationAuthzPort.AuthorizationDecision.allow());
        var review = new DrlRecordReviewService(new DrlReviewRepository(jdbc), new DrlClassRepository(jdbc),
                new DrlDossierRepository(jdbc), authz, mock(StudentReferenceSource.class), null, null, manager);
        new TransactionTemplate(manager).executeWithoutResult(status -> {
            status.setRollbackOnly();
            var draft = DrlDossierFixture.create(jdbc);
            assertThat(jdbc.queryForObject("SELECT TrangThai FROM dbo.RLDot WHERE ID=?", Integer.class, draft.round()))
                    .isZero();
            assertThatThrownBy(() -> review.list(draft.round(), 0, 20, 11L))
                    .isInstanceOfSatisfying(DrlProblem.class, problem -> {
                        assertThat(problem.status().value()).isEqualTo(404);
                        assertThat(problem.errorCode()).isEqualTo("RESOURCE_NOT_FOUND");
                    });
        });
    }

    @Test
    void reviewPageSelectsOnlyFacultySignedClassesAndCarriesConfirmationState() {
        var manager = new JdbcTransactionManager(source);
        var jdbc = new JdbcTemplate(source);
        new TransactionTemplate(manager).executeWithoutResult(status -> {
            status.setRollbackOnly();
            var data = DrlDossierFixture.create(jdbc);
            long second = DrlDossierFixture.anotherRoot(jdbc, data);
            DrlDossierFixture.pair(jdbc, data.root());
            DrlDossierFixture.closeClass(jdbc, data.root());
            DrlDossierFixture.complete(jdbc, data.root());
            jdbc.update("UPDATE dbo.RLLopDot SET NgayGuiKhoa=? WHERE ID=?", OffsetDateTime.parse("2098-12-31T00:00:00Z"), data.root());
            jdbc.update("UPDATE dbo.RLLopDot SET NgayKhoaKy=? WHERE ID=?", OffsetDateTime.parse("2099-01-01T00:00:00Z"), data.root());
            long user = insert(jdbc, "INSERT dbo.nguoi_dung (dia_chi_email) VALUES (?)", "review-page-" + data.root() + "@example.invalid");
            jdbc.update("UPDATE dbo.RLLopDot SET NguoiXNCTSVID=?, NgayXNCTSV=? WHERE ID=?", user,
                    OffsetDateTime.parse("2099-01-02T00:00:00Z"), data.root());
            jdbc.update("UPDATE dbo.RLDot SET TrangThai=1 WHERE ID=?", data.round());
            var classes = new DrlClassRepository(jdbc);
            long classId = classes.find(data.root()).orElseThrow().classId();
            var students = mock(StudentReferenceSource.class);
            var authz = mock(FoundationAuthzPort.class);
            when(authz.checkManagement(user, FoundationAuthzPort.SubsystemCode.DRL, "drl.record.review"))
                    .thenReturn(FoundationAuthzPort.AuthorizationDecision.allow());
            when(students.classIdentities(Set.of(classId))).thenReturn(Map.of(classId,
                    new StudentReferenceSource.TrainingClass(classId, "A", "Lớp A")));
            var service = new DrlRecordReviewService(new DrlReviewRepository(jdbc), classes,
                    new DrlDossierRepository(jdbc), authz, students, null, null, manager);
            var page = service.list(data.round(), 0, 20, user);
            assertThat(page.items()).hasSize(1);
            var item = page.items().getFirst();
            assertThat(item.classRoundId()).isEqualTo(Long.toString(data.root()));
            assertThat(item.confirmedAt()).isNotNull();
            assertThat(item.confirmerId()).isEqualTo(Long.toString(user));
            assertThat(item.allowedActions()).isEmpty();
            assertThat(jdbc.queryForObject("SELECT NgayKhoaKy FROM dbo.RLLopDot WHERE ID=?", Object.class, second)).isNull();
        });
    }
}

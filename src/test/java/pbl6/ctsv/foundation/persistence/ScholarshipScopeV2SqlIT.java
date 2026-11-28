package pbl6.ctsv.foundation.persistence;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.SQLException;
import java.util.*;
import java.util.function.Consumer;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.orm.jpa.*;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.foundation.api.FoundationAccess.Failure;
import pbl6.ctsv.foundation.api.ScholarshipScopeSource;
import pbl6.ctsv.foundation.repository.FoundationRepository;
import pbl6.ctsv.foundation.repository.ScholarshipScopeRepository;
import pbl6.ctsv.hocbong.kkht.round.ScholarshipTestDatabase;
import static org.assertj.core.api.Assertions.*;

/** HB04-002/005/006/007/008/011/015. Real SQL/JPA/provider, no HTTP/Auth/DEV or external SIS.
 * Guarded HB test DB only. Normal fixtures roll back. Lock cases commit their own synthetic
 * rows first, then delete only those exact IDs, so fixture write locks cannot mask a missing read lock.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ScholarshipScopeV2SqlIT {
    DataSource ds;
    JdbcTemplate jdbc;
    LocalContainerEntityManagerFactoryBean factory;
    TransactionTemplate tx;
    ScholarshipScopeSource source;

    @BeforeAll void guardValidateAndUseRealFoundationSemesterProvider() throws Exception {
        ds = ScholarshipTestDatabase.source();
        var flyway = Flyway.configure().dataSource(ds).cleanDisabled(true).baselineOnMigrate(false).load();
        flyway.validate();
        assertThat(flyway.info().pending()).as("T03.3b does not apply migrations").isEmpty();
        jdbc = new JdbcTemplate(ds);
        factory = new LocalContainerEntityManagerFactoryBean();
        factory.setDataSource(ds); factory.setPackagesToScan("pbl6.ctsv.foundation");
        factory.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
        factory.getJpaPropertyMap().put("hibernate.hbm2ddl.auto", "validate"); factory.afterPropertiesSet();
        var manager = new JpaTransactionManager(factory.getObject()); manager.setDataSource(ds); manager.afterPropertiesSet();
        tx = new TransactionTemplate(manager);
        var em = SharedEntityManagerCreator.createSharedEntityManager(factory.getObject());
        source = new ScholarshipScopeRepository(jdbc, new FoundationRepository(em, jdbc), new ObjectMapper());
    }
    @AfterAll void close() { if (factory != null) factory.destroy(); }

    @Test void realQueryReturnsSeparateProgramsWithoutInternalMajorOrGradesAndWithStartOnly() {
        fixture(f -> {
            var result = source.catalogV2(f.term());
            assertThat(result.groups()).extracting("cohortId", "nationalMajorId", "programId", "studentCount")
                .containsExactly(tuple(f.cohort(), f.major(), f.program1(), 2), tuple(f.cohort(), f.major(), f.program2(), 1));
            assertThat(result.groups()).extracting(ScholarshipScopeSource.GroupV2::programType).containsExactly("CN", "KS");
            assertThat(result.groups().getFirst().nationalMajorName()).isEqualTo("SYN national major");
            assertThat(result.groups().getFirst().programName()).isEqualTo("SYN program CN");
            assertThat(result.revision()).matches("[A-Za-z0-9_-]{43}");
            assertThat(jdbc.queryForObject("SELECT ngay_ket_thuc FROM dbo.hoc_ky WHERE id=?", java.sql.Date.class, f.term())).isNull();
            assertThat(jdbc.queryForObject("SELECT nganh_noi_bo_id FROM dbo.chuong_trinh_dao_tao WHERE id=?", Long.class, f.program1())).isNull();
        });
    }

    @ParameterizedTest @ValueSource(strings = {"cohort", "program", "national-major", "admission", "cohort-presence", "program-presence", "national-major-presence", "admission-presence", "admission-code"})
    void incompletePresentSourceIsUnavailableRatherThanPartialCatalog(String missing) {
        fixture(f -> {
            switch (missing) {
                case "cohort" -> jdbc.update("UPDATE dbo.sinh_vien SET khoa_hoc_hien_tai_id=NULL WHERE id=?", f.student1());
                case "program" -> jdbc.update("UPDATE dbo.sinh_vien SET chuong_trinh_hien_tai_id=NULL WHERE id=?", f.student1());
                case "national-major" -> jdbc.update("UPDATE dbo.chuong_trinh_dao_tao SET nganh_quoc_gia_id=NULL WHERE id=?", f.program1());
                case "admission" -> jdbc.update("UPDATE dbo.sinh_vien SET hoc_ky_bat_dau_nguon_id=NULL WHERE id=?", f.student1());
                case "cohort-presence" -> jdbc.update("UPDATE dbo.khoa_hoc SET dang_hien_dien_nguon=0 WHERE id=?", f.cohort());
                case "program-presence" -> jdbc.update("UPDATE dbo.chuong_trinh_dao_tao SET dang_hien_dien_nguon=0 WHERE id=?", f.program1());
                case "national-major-presence" -> jdbc.update("UPDATE dbo.nganh_quoc_gia SET dang_hien_dien_nguon=0 WHERE id=?", f.major());
                case "admission-presence" -> jdbc.update("UPDATE dbo.hoc_ky SET dang_hien_dien_nguon=0 WHERE id=?", f.prior());
                case "admission-code" -> jdbc.update("UPDATE dbo.hoc_ky SET ma=N'unmapped' WHERE id=?", f.prior());
                default -> throw new AssertionError(missing);
            }
            assertUnavailable(() -> source.catalogV2(f.term()));
        });
    }

    @Test void unknownTypeAndNullableLabelsDoNotFilterStudentsOrInferTypeFromName() {
        fixture(f -> {
            jdbc.update("UPDATE dbo.chuong_trinh_dao_tao SET ma=NULL,ten=N'Cử nhân',loai_ctdt_nguon=N'unknown' WHERE id=?", f.program1());
            jdbc.update("UPDATE dbo.chuong_trinh_dao_tao SET loai_ctdt_nguon=NULL WHERE id=?", f.program2());
            jdbc.update("UPDATE dbo.nganh_quoc_gia SET ma=NULL,ten=NULL WHERE id=?", f.major());
            var result = source.catalogV2(f.term());
            assertThat(result.groups()).hasSize(2).allSatisfy(g -> {
                assertThat(g.programType()).isNull(); assertThat(g.nationalMajorName()).isNull();
            });
            assertThat(result.groups()).extracting(ScholarshipScopeSource.GroupV2::studentCount).containsExactly(2, 1);
        });
    }

    @Test void sameCountDifferentStudentChangesRevisionWhileAcademicStatusDoesNotFilterRoster() {
        fixture(f -> {
            String before = source.catalogV2(f.term()).revision();
            jdbc.update("UPDATE dbo.sinh_vien SET trang_thai_hoc_tap_nguon=N'not-a-scholarship-filter' WHERE id=?", f.student1());
            assertThat(source.catalogV2(f.term()).revision()).isEqualTo(before);
            jdbc.update("DELETE FROM dbo.sinh_vien WHERE id=?", f.student1());
            student(f.prefix(), f.term(), f.cohort(), f.program1(), true);
            var result = source.catalogV2(f.term());
            assertThat(result.groups().getFirst().studentCount()).isEqualTo(2);
            assertThat(result.revision()).isNotEqualTo(before);
        });
    }

    @ParameterizedTest @ValueSource(strings = {"cohort-label", "major-label", "program-label", "program-type", "program-mapping", "presence", "admission", "semester-version"})
    void sourceRevisionTracksReferencedMetadataMappingsAndMembership(String change) {
        fixture(f -> {
            String before = source.catalogV2(f.term()).revision();
            switch (change) {
                case "cohort-label" -> jdbc.update("UPDATE dbo.khoa_hoc SET ma=ma+N'-changed' WHERE id=?", f.cohort());
                case "major-label" -> jdbc.update("UPDATE dbo.nganh_quoc_gia SET ten=N'changed' WHERE id=?", f.major());
                case "program-label" -> jdbc.update("UPDATE dbo.chuong_trinh_dao_tao SET ten=N'changed' WHERE id=?", f.program1());
                case "program-type" -> jdbc.update("UPDATE dbo.chuong_trinh_dao_tao SET loai_ctdt_nguon=N'KS' WHERE id=?", f.program1());
                case "program-mapping" -> {
                    long other = insert("INSERT dbo.nganh_quoc_gia(ma) OUTPUT INSERTED.id VALUES(?)", f.prefix()+"-N2");
                    jdbc.update("UPDATE dbo.chuong_trinh_dao_tao SET nganh_quoc_gia_id=? WHERE id=?", other, f.program1());
                }
                case "presence" -> jdbc.update("UPDATE dbo.sinh_vien SET dang_hien_dien_nguon=0 WHERE id=?", f.student1());
                case "admission" -> jdbc.update("UPDATE dbo.sinh_vien SET hoc_ky_bat_dau_nguon_id=? WHERE id=?", f.prior(), f.student1());
                case "semester-version" -> jdbc.update("UPDATE dbo.hoc_ky SET ten=N'changed' WHERE id=?", f.term());
                default -> throw new AssertionError(change);
            }
            assertThat(source.catalogV2(f.term()).revision()).isNotEqualTo(before);
        });
    }

    @Test void emptyRosterIsRealEmptyAndSelectedSemesterErrorsRemainDistinct() {
        fixture(f -> {
            jdbc.update("UPDATE dbo.sinh_vien SET dang_hien_dien_nguon=0 WHERE mssv LIKE ?", f.prefix()+"%");
            assertThat(source.catalogV2(f.term()).groups()).isEmpty();
            jdbc.update("UPDATE dbo.hoc_ky SET dang_hien_dien_nguon=0 WHERE id=?", f.term());
            assertUnavailable(() -> source.catalogV2(f.term()));
            assertThatThrownBy(() -> source.catalogV2(Long.MAX_VALUE)).isInstanceOfSatisfying(Failure.class, e -> {
                assertThat(e.status()).isEqualTo(404); assertThat(e.code()).isEqualTo("NOT_FOUND");
            });
        });
    }

    @ParameterizedTest @ValueSource(strings = {"student", "cohort", "program", "national-major", "admission", "phantom-student"})
    void readLocksBlockSecondSessionUntilCallerFinishes(String kind) {
        Fixture f = tx.execute(status -> createFixture()); // committed before reader: no fixture write locks
        try {
            Mutation mutation = mutation(f, kind);
            tx.executeWithoutResult(status -> {
                assertThat(source.catalogV2(f.term()).groups()).hasSize(2);
                SQLException blocked = Assertions.assertThrows(SQLException.class, () -> writeThenRollback(mutation, 300));
                assertThat(blocked.getErrorCode()).as("SQL Server lock timeout, not a fixture/SQL error").isEqualTo(1222);
            });
            assertThat(writeThenRollback(mutation, 2000)).as("source locks released at caller commit").isOne();
        } catch (SQLException failure) {
            throw new AssertionError(failure);
        } finally {
            tx.executeWithoutResult(status -> cleanupCommittedFixture(f));
        }
    }

    private void fixture(Consumer<Fixture> action) {
        tx.executeWithoutResult(status -> { status.setRollbackOnly(); action.accept(createFixture()); });
    }
    private Fixture createFixture() {
        assertThat(jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.sinh_vien WHERE dang_hien_dien_nguon=1", Long.class))
            .as("isolated HB catalog fixture: do not overwrite other test data").isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.hoc_ky WHERE ma IN(N'8620',N'8710',N'8720')", Long.class))
            .as("reserved synthetic source semesters must be unused").isZero();
        String prefix = "SYN-HB04-"+UUID.randomUUID();
        long term = insert("INSERT dbo.hoc_ky(ma,ten,so_thu_tu,ngay_bat_dau) OUTPUT INSERTED.id VALUES(N'8710',?,9999,'2087-09-01')", prefix);
        long prior = insert("INSERT dbo.hoc_ky(ma,ten,so_thu_tu) OUTPUT INSERTED.id VALUES(N'8620',?,99999)", prefix);
        long future = insert("INSERT dbo.hoc_ky(ma,ten,so_thu_tu) OUTPUT INSERTED.id VALUES(N'8720',?,1)", prefix);
        long cohort = insert("INSERT dbo.khoa_hoc(ma) OUTPUT INSERTED.id VALUES(?)", prefix+"-K");
        long major = insert("INSERT dbo.nganh_quoc_gia(ma,ten) OUTPUT INSERTED.id VALUES(?,N'SYN national major')", prefix+"-N");
        long p1 = insert("INSERT dbo.chuong_trinh_dao_tao(ma,ten,nganh_quoc_gia_id,loai_ctdt_nguon) OUTPUT INSERTED.id VALUES(?,N'SYN program CN',?,N'CN')", prefix+"-P1", major);
        long p2 = insert("INSERT dbo.chuong_trinh_dao_tao(ma,ten,nganh_quoc_gia_id,loai_ctdt_nguon) OUTPUT INSERTED.id VALUES(?,N'SYN program KS',?,N'KS')", prefix+"-P2", major);
        long s1 = student(prefix, term, cohort, p1, true);
        student(prefix, prior, cohort, p1, true); student(prefix, term, cohort, p2, true);
        student(prefix, future, null, null, true); student(prefix, null, null, null, false);
        return new Fixture(prefix, term, prior, future, cohort, major, p1, p2, s1);
    }
    private long student(String prefix, Long term, Long cohort, Long program, boolean present) {
        return insert("INSERT dbo.sinh_vien(mssv,khoa_hoc_hien_tai_id,chuong_trinh_hien_tai_id,hoc_ky_bat_dau_nguon_id,dang_hien_dien_nguon) OUTPUT INSERTED.id VALUES(?,?,?,?,?)",
            prefix+"-"+UUID.randomUUID().toString().substring(0,8), cohort, program, term, present);
    }
    private long insert(String sql, Object... args) { return jdbc.queryForObject(sql, Long.class, args); }
    private void cleanupCommittedFixture(Fixture f) {
        jdbc.update("DELETE dbo.sinh_vien WHERE mssv LIKE ?", f.prefix()+"%");
        jdbc.update("DELETE dbo.chuong_trinh_dao_tao WHERE id IN (?,?) AND ma LIKE ?", f.program1(), f.program2(), f.prefix()+"%");
        jdbc.update("DELETE dbo.nganh_quoc_gia WHERE id=? AND ma LIKE ?", f.major(), f.prefix()+"%");
        jdbc.update("DELETE dbo.khoa_hoc WHERE id=? AND ma LIKE ?", f.cohort(), f.prefix()+"%");
        jdbc.update("DELETE dbo.hoc_ky WHERE id IN(?,?,?) AND ten=?", f.term(), f.prior(), f.future(), f.prefix());
    }
    private Mutation mutation(Fixture f, String kind) {
        return switch (kind) {
            case "student" -> new Mutation("UPDATE dbo.sinh_vien SET khoa_hoc_hien_tai_id=khoa_hoc_hien_tai_id WHERE id=?", new Object[]{f.student1()});
            case "cohort" -> new Mutation("UPDATE dbo.khoa_hoc SET ma=ma WHERE id=?", new Object[]{f.cohort()});
            case "program" -> new Mutation("UPDATE dbo.chuong_trinh_dao_tao SET ten=ten WHERE id=?", new Object[]{f.program1()});
            case "national-major" -> new Mutation("UPDATE dbo.nganh_quoc_gia SET ten=ten WHERE id=?", new Object[]{f.major()});
            case "admission" -> new Mutation("UPDATE dbo.hoc_ky SET ten=ten WHERE id=?", new Object[]{f.prior()});
            case "phantom-student" -> new Mutation("INSERT dbo.sinh_vien(mssv,khoa_hoc_hien_tai_id,chuong_trinh_hien_tai_id,hoc_ky_bat_dau_nguon_id) VALUES(?,?,?,?)", new Object[]{f.prefix()+"-phantom", f.cohort(), f.program1(), f.term()});
            default -> throw new AssertionError(kind);
        };
    }
    private int writeThenRollback(Mutation mutation, int timeout) throws SQLException {
        try (var connection = ds.getConnection()) {
            connection.setAutoCommit(false);
            try (var command = connection.createStatement(); var statement = connection.prepareStatement(mutation.sql())) {
                command.execute("SET LOCK_TIMEOUT "+timeout);
                for (int i=0; i<mutation.args().length; i++) statement.setObject(i+1, mutation.args()[i]);
                return statement.executeUpdate();
            } finally { connection.rollback(); }
        }
    }
    private static void assertUnavailable(Runnable action) {
        assertThatThrownBy(action::run).isInstanceOfSatisfying(Failure.class, e -> {
            assertThat(e.status()).isEqualTo(503); assertThat(e.code()).isEqualTo("SCOPE_SOURCE_UNAVAILABLE");
        });
    }
    private record Mutation(String sql, Object[] args) {}
    private record Fixture(String prefix, long term, long prior, long future, long cohort, long major, long program1, long program2, long student1) {}
}

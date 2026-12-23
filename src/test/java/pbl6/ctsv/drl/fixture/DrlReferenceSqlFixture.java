package pbl6.ctsv.drl.fixture;

import java.math.BigDecimal;
import java.sql.SQLException;
import java.util.Set;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.autoconfigure.domain.EntityScan;
import org.springframework.boot.context.TypeExcludeFilter;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.ComponentScan;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.FilterType;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.CtsvApplication;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.auth.AuthDirectoryAccess;
import pbl6.ctsv.drl.reference.DrlReferenceData;
import pbl6.ctsv.foundation.api.FoundationSyncReadPort.VerifiedSourceContext;
import pbl6.ctsv.foundation.api.StaffReferenceSource;
import pbl6.ctsv.foundation.api.StudentReferenceSource;
import pbl6.ctsv.foundation.api.StudentReferenceSource.AcademicLoad;
import pbl6.ctsv.foundation.api.StudentReferenceSource.AcademicLoadStatus;

import static org.assertj.core.api.Assertions.assertThat;

/** Shared Spring Boot SQL rollback harness for DRL reference-data integration suites. */
@SpringBootTest(classes = DrlReferenceSqlFixture.ReaderTestDependencies.class, webEnvironment = SpringBootTest.WebEnvironment.NONE,
        properties = {
                "spring.config.location=classpath:/application.properties",
                "spring.autoconfigure.exclude=org.springframework.boot.autoconfigure.flyway.FlywayAutoConfiguration",
                "spring.flyway.enabled=false",
                "ctsv.foundation.enabled=true",
                "ctsv.auth.enabled=false",
                "ctsv.auth.origins[0]=https://ctsv.test",
                "ctsv.sync.enabled=false",
                "foundation.resources.enabled=false"
        })
@ActiveProfiles("drl-reference-data-it")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public abstract class DrlReferenceSqlFixture {
    protected static final long UNKNOWN_ID = Long.MAX_VALUE;
    protected static final BigDecimal POSITIVE = new BigDecimal("1.1250000001");
    protected static final String SOURCE_CODE = "DRL-REF-" + UUID.randomUUID();
    protected static final Set<String> DRL_READ_RESOURCES = Set.of(
            "units", "ethnicities", "nationalities", "localities", "plans", "cohorts", "national-majors",
            "staff", "programs", "classes", "students", "class-advisors", "class-officers", "academic-results",
            "conduct-class-assignments");

    @Autowired
    protected JdbcTemplate jdbc;
    @Autowired
    protected JpaTransactionManager transactionManager;
    @Autowired
    protected DrlReferenceData references;
    @Autowired
    protected StudentReferenceSource studentReferences;
    @Autowired
    protected StaffReferenceSource staffReferences;
    protected TransactionTemplate tx;
    protected long sourceId;
    protected VerifiedSourceContext snapshot;

    @DynamicPropertySource
    static void configureSource(DynamicPropertyRegistry registry) {
        registry.add("ctsv.sync.authoritative-source-code", () -> SOURCE_CODE);
    }

    @BeforeAll
    void useCallerTransactions() {
        tx = new TransactionTemplate(transactionManager);
        assertThat(DrlReferenceData.REQUIRED_RESOURCES).containsExactlyInAnyOrderElementsOf(DRL_READ_RESOURCES);
    }

    // Exercise the real Foundation readers and authorization without loading unrelated file policies.
    @Configuration(proxyBeanMethods = false)
    @Profile({"drl-reference-data-it", "drl-form-it"})
    @EnableAutoConfiguration
    @EntityScan(basePackageClasses = CtsvApplication.class)
    @ComponentScan(basePackages = {"pbl6.ctsv.drl", "pbl6.ctsv.foundation", "pbl6.ctsv.shared"},
            excludeFilters = @ComponentScan.Filter(type = FilterType.CUSTOM, classes = TypeExcludeFilter.class))
    public static class ReaderTestDependencies {
        @Bean
        DataSource dataSource() throws SQLException {
            return DrlTestDatabase.migrateFresh();
        }

        @Bean
        AuthAccess unusedAuthAccess() {
            return new AuthAccess() {
                @Override
                public Principal verifyAccessToken(String token) {
                    throw new AssertionError("Reference data must not authenticate a request");
                }

                @Override
                public State requireCtsvAccess(Principal principal, UUID mappedAccountId) {
                    throw new AssertionError("Reference data must not authenticate a request");
                }
            };
        }

        @Bean
        AuthDirectoryAccess unusedAuthDirectoryAccess() {
            return actor -> {
                throw new AssertionError("Reference data must not call the authentication directory");
            };
        }
    }

    protected void officer(long term, long classId, long student, String code) {
        jdbc.update("""
                INSERT dbo.phan_cong_lop(he_thong_nguon_id,ma_dinh_danh_ben_ngoai,hoc_ky_id,
                                         lop_id,sinh_vien_id,ma_chuc_vu_nguon)
                VALUES(?,?,?,?,?,?)
                """, sourceId, key(), term, classId, student, code);
    }

    protected void inRollback(Runnable test) {
        tx.executeWithoutResult(status -> {
            status.setRollbackOnly();
            sourceId = insertSource();
            UUID epoch = UUID.randomUUID();
            insertCheckpoints(sourceId, epoch, DRL_READ_RESOURCES);

            // Fixture writes are setup. The gate is the first reader operation in this transaction.
            snapshot = references.openSnapshot();
            assertThat(snapshot.sourceEpoch()).isEqualTo(epoch);
            test.run();
        });
    }

    protected long insertSource() {
        return insert("""
                INSERT dbo.he_thong_ngoai(ma, ten, loai_he_thong, che_do_ket_noi, dang_hoat_dong)
                VALUES (?, N'DRL Synthetic Reference Source', N'SIS', N'API', 1)
                """, SOURCE_CODE);
    }

    protected void insertCheckpoints(long fixtureSourceId, UUID epoch, Set<String> resources) {
        for (String resource : resources) {
            jdbc.update("""
                    INSERT dbo.dong_bo_trang_thai(he_thong_nguon_id, tai_nguyen, source_epoch,
                                                  ct_version, thoi_diem_thanh_cong_cuoi)
                    VALUES (?, ?, ?, 0, SYSUTCDATETIME())
                    """, fixtureSourceId, resource, epoch);
        }
    }

    protected long semester(String code, boolean present) {
        return insert("INSERT dbo.hoc_ky(he_thong_nguon_id, ma, dang_hien_dien_nguon) VALUES (?, ?, ?)", sourceId, code, present);
    }

    protected long cohort(String code, String admissionYear, boolean present) {
        return insert("INSERT dbo.khoa_hoc(he_thong_nguon_id, ma, nam_tuyen_sinh_nguon, dang_hien_dien_nguon) VALUES (?, ?, ?, ?)", sourceId,
                code, admissionYear, present);
    }

    protected long catalogClass(String code, String name, Long unitId, String combinedClassFlag, boolean present) {
        return insert("""
                INSERT dbo.lop_sinh_hoat(he_thong_nguon_id, ma, ten, khoa_quan_ly_id, lop_ghep_nguon, dang_hien_dien_nguon)
                VALUES (?, ?, ?, ?, ?, ?)
                """, sourceId, code, name, unitId, combinedClassFlag, present);
    }

    protected void assignment(long sourceId, long semesterId, long studentId, long classId, boolean present) {
        jdbc.update("""
                INSERT dbo.phan_lop_ren_luyen(he_thong_nguon_id, ma_dinh_danh_ben_ngoai, hoc_ky_id,
                                            sinh_vien_id, lop_ren_luyen_id, dang_hien_dien_nguon)
                VALUES (?, ?, ?, ?, ?, ?)
                """, sourceId, key(), semesterId, studentId, classId, present);
    }

    protected long program(String code, String name, String type) {
        return insert("INSERT dbo.chuong_trinh_dao_tao(he_thong_nguon_id, ma, ten, loai_ctdt_nguon) VALUES (?, ?, ?, ?)", sourceId, code, name, type);
    }

    protected long student() {
        return student(key(), null, null, null, null, true);
    }

    protected long student(String mssv, Long trainingClass, Long cohort, Long program, String educationSystem, boolean present) {
        return insert("""
                INSERT dbo.sinh_vien(he_thong_nguon_id, mssv, ho_ten, lop_hien_tai_id, khoa_hoc_hien_tai_id, chuong_trinh_hien_tai_id,
                    he_dao_tao_nguon, dang_hien_dien_nguon)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """, sourceId, mssv, "Sinh viên synthetic", trainingClass, cohort, program, educationSystem, present);
    }

    protected void load(long student, long semester, BigDecimal amount, boolean present) {
        jdbc.update("""
                INSERT dbo.du_lieu_hoc_vu_dong_bo(he_thong_nguon_id, sinh_vien_id, hoc_ky_id, hp_dang_ky, dang_hien_dien_nguon)
                VALUES (?, ?, ?, ?, ?)
                """, sourceId, student, semester, amount, present);
    }

    protected long staff(Long unit, String code, String name, String position, String retired, String department) {
        return insert("""
                INSERT dbo.can_bo(he_thong_nguon_id, don_vi_nguon_id, ma_cb, ho_ten, ma_chuc_vu_nguon, huu_tri_nguon, ma_bo_phan_nguon)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """, sourceId, unit, code, name, position, retired, department);
    }

    protected void homeroomAssignment(long evaluationClass, long semester, Long homeroomTeacher, Long adviser) {
        jdbc.update("""
                INSERT dbo.phan_cong_co_van_lop(he_thong_nguon_id, lop_id, hoc_ky_id, can_bo_chu_nhiem_id, can_bo_id)
                VALUES (?, ?, ?, ?, ?)
                """, sourceId, evaluationClass, semester, homeroomTeacher, adviser);
    }

    protected long userOtherThan(long profileId) {
        String sql = "INSERT dbo.nguoi_dung(dia_chi_email) VALUES (?)";
        long id = insert(sql, key() + "@example.test");
        return id == profileId ? insert(sql, key() + "@example.test") : id;
    }

    protected static AcademicLoad presentLoad(BigDecimal value) {
        var status = value == null ? AcademicLoadStatus.NULL
                : value.signum() == 0 ? AcademicLoadStatus.ZERO : AcademicLoadStatus.POSITIVE;
        return new AcademicLoad(status, value == null ? null : value.setScale(10));
    }

    protected long insert(String sql, Object... parameters) {
        return DrlDossierFixture.insert(jdbc, sql, parameters);
    }

    protected static String key() {
        return "D25-" + UUID.randomUUID();
    }
}

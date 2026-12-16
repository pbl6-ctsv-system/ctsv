package pbl6.ctsv.drl;

import java.math.BigDecimal;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.LongStream;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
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
import pbl6.ctsv.drl.reference.DrlReferenceData.EvaluationClass;
import pbl6.ctsv.drl.reference.DrlReferenceData.EvaluationClassStatus;
import pbl6.ctsv.foundation.api.AcademicSemesterSource.Semester;
import pbl6.ctsv.foundation.api.FoundationSyncReadPort.ReadUnavailable;
import pbl6.ctsv.foundation.api.FoundationSyncReadPort.VerifiedSourceContext;
import pbl6.ctsv.foundation.api.StaffReferenceSource;
import pbl6.ctsv.foundation.api.StaffReferenceSource.FacultyPosition;
import pbl6.ctsv.foundation.api.StaffReferenceSource.Staff;
import pbl6.ctsv.foundation.api.StudentReferenceSource;
import pbl6.ctsv.foundation.api.StudentReferenceSource.AcademicLoad;
import pbl6.ctsv.foundation.api.StudentReferenceSource.AcademicLoadStatus;
import pbl6.ctsv.foundation.api.StudentReferenceSource.ClassSummary;
import pbl6.ctsv.foundation.api.StudentReferenceSource.Cohort;
import pbl6.ctsv.foundation.api.StudentReferenceSource.ManagingUnit;
import pbl6.ctsv.foundation.api.StudentReferenceSource.TrainingClass;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static pbl6.ctsv.foundation.api.StudentReferenceSource.SemesterStatus.ABSENT_FROM_SOURCE;
import static pbl6.ctsv.foundation.api.StudentReferenceSource.SemesterStatus.NOT_FOUND;
import static pbl6.ctsv.foundation.api.StudentReferenceSource.SemesterStatus.PRESENT;
import static pbl6.ctsv.foundation.api.StudentReferenceSource.AcademicLoadStatus.MISSING;
import static pbl6.ctsv.foundation.api.StudentReferenceSource.AcademicLoadStatus.MULTIPLE;

/** SQL IT for DRL-02.5 using rollback fixtures and production read ports. */
@SpringBootTest(classes = CtsvApplication.class, webEnvironment = SpringBootTest.WebEnvironment.NONE,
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
@Import(DrlReferenceDataIT.ReaderTestDependencies.class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class DrlReferenceDataIT {
    private static final long UNKNOWN_ID = Long.MAX_VALUE;
    private static final BigDecimal POSITIVE = new BigDecimal("1.1250000001");
    private static final String SOURCE_CODE = "DRL-REF-" + UUID.randomUUID();
    private static final Set<String> DRL_READ_RESOURCES = Set.of(
            "units", "ethnicities", "nationalities", "localities", "plans", "cohorts", "national-majors",
            "staff", "programs", "classes", "students", "class-advisors", "class-officers", "academic-results",
            "conduct-class-assignments");

    @Autowired
    private JdbcTemplate jdbc;
    @Autowired
    private JpaTransactionManager transactionManager;
    @Autowired
    private DrlReferenceData references;
    @Autowired
    private StudentReferenceSource studentReferences;
    @Autowired
    private StaffReferenceSource staffReferences;
    private TransactionTemplate tx;
    private long sourceId;
    private VerifiedSourceContext snapshot;

    @DynamicPropertySource
    static void configureSource(DynamicPropertyRegistry registry) {
        registry.add("ctsv.sync.authoritative-source-code", () -> SOURCE_CODE);
    }

    @BeforeAll
    void useCallerTransactions() {
        tx = new TransactionTemplate(transactionManager);
        assertThat(DrlReferenceData.REQUIRED_RESOURCES).containsExactlyInAnyOrderElementsOf(DRL_READ_RESOURCES);
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class ReaderTestDependencies {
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

    @Test
    void opensTheRealSourceGateAndRollsBackTheSourceAndItsCheckpoints() {
        inRollback(() -> {
            assertThat(snapshot.sourceId()).isEqualTo(sourceId);
            assertThat(snapshot.asOf()).isNotNull();
        });

        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.he_thong_ngoai WHERE ma = ?",
                Integer.class, SOURCE_CODE)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.dong_bo_trang_thai WHERE he_thong_nguon_id = ?",
                Integer.class, sourceId)).isZero();
    }

    @Test
    void rejectsTheSourceWhenARequiredCheckpointIsMissing() {
        tx.executeWithoutResult(status -> {
            status.setRollbackOnly();
            var incompleteResources = new HashSet<>(DRL_READ_RESOURCES);
            incompleteResources.remove("class-officers");
            insertCheckpoints(insertSource(), UUID.randomUUID(), incompleteResources);

            assertThatThrownBy(references::openSnapshot).isInstanceOfSatisfying(ReadUnavailable.class, failure -> {
                assertThat(failure.errorCode()).isEqualTo("SYNC_BASELINE_REQUIRED");
                assertThat(failure.httpStatus()).isEqualTo(503);
            });
        });
    }

    @Test
    void pagesAndFindsSemestersWithDistinctSourcePresence() {
        String key = key();
        inRollback(() -> {
            long active = insert("""
                    INSERT dbo.hoc_ky(he_thong_nguon_id, ma, ten, nam_hoc_nguon, ngay_bat_dau, ngay_ket_thuc, trang_thai_xac_minh_moc)
                    VALUES (?, ?, ?, ?, ?, ?, ?)
                    """, sourceId, key + "-A", "Học kỳ kiểm thử", "2098-2099", LocalDate.of(2098, 9, 1),
                    LocalDate.of(2098, 12, 20), "CHUA_XAC_MINH");
            long absent = semester(key + "-B", false);
            semester(key(), true);

            var first = studentReferences.findSemesters(snapshot, key, 0, 1);
            assertThat(first.page()).isZero();
            assertThat(first.size()).isEqualTo(1);
            assertThat(first.totalElements()).isEqualTo(1);
            assertThat(first.items()).extracting(Semester::id).containsExactly(active);

            var second = studentReferences.findSemesters(snapshot, key, 1, 1);
            assertThat(second.page()).isEqualTo(1);
            assertThat(second.size()).isEqualTo(1);
            assertThat(second.totalElements()).isEqualTo(1);
            assertThat(second.items()).isEmpty();

            var found = references.findSemester(active).orElseThrow();
            assertThat(found.code()).isEqualTo(key + "-A");
            assertThat(found.name()).isEqualTo("Học kỳ kiểm thử");
            assertThat(found.sourceAcademicYear()).isEqualTo("2098-2099");
            assertThat(found.startDate()).isEqualTo(LocalDate.of(2098, 9, 1));
            assertThat(found.endDate()).isEqualTo(LocalDate.of(2098, 12, 20));
            assertThat(found.milestoneVerificationStatus()).isEqualTo("CHUA_XAC_MINH");
            assertThat(found.present()).isTrue();
            assertThat(references.findSemester(absent).orElseThrow().present()).isFalse();
            assertThat(references.findSemester(UNKNOWN_ID)).isEmpty();
        });
    }

    @Test
    void distinguishesUnavailableSemesterFromMissingAcademicLoad() {
        inRollback(() -> {
            long current = semester(key(), true);
            long absent = semester(key(), false);
            long student = student();
            load(student, absent, POSITIVE, true);
            var ids = List.of(student);

            var found = references.findStudents(snapshot, current, ids);
            assertThat(found.semesterStatus()).isEqualTo(PRESENT);
            assertThat(found.students().get(student).academicLoad()).isEqualTo(new AcademicLoad(MISSING, null));

            var deleted = references.findStudents(snapshot, absent, ids);
            assertThat(deleted.semesterStatus()).isEqualTo(ABSENT_FROM_SOURCE);
            assertThat(deleted.students()).isEmpty();

            var missing = references.findStudents(snapshot, UNKNOWN_ID, ids);
            assertThat(missing.semesterStatus()).isEqualTo(NOT_FOUND);
            assertThat(missing.students()).isEmpty();
        });
    }

    @Test
    void preservesMssvAndReturnsOnlyFoundStudentProfiles() {
        inRollback(() -> {
            long semester = semester(key(), true);
            String classCode = key();
            long trainingClass = insert("INSERT dbo.lop_sinh_hoat(he_thong_nguon_id, ma, ten) VALUES (?, ?, ?)", sourceId,
                    classCode, "Lớp đào tạo synthetic");
            long withClass = student("001234", trainingClass, null, null, null, true);
            long withoutClass = student(key(), null, null, null, null, false);

            var students = references.findStudents(snapshot, semester, List.of(withClass, withoutClass, UNKNOWN_ID)).students();
            assertThat(students).containsOnlyKeys(withClass);
            var found = students.get(withClass);
            assertThat(found.id()).isEqualTo(withClass);
            assertThat(found.mssv()).isEqualTo("001234");
            assertThat(found.fullName()).isEqualTo("Sinh viên synthetic");
            assertThat(found.present()).isTrue();
            assertThat(found.trainingClass())
                    .isEqualTo(new TrainingClass(trainingClass, classCode, "Lớp đào tạo synthetic"));
            assertThat(students).doesNotContainKey(withoutClass);
        });
    }

    @Test
    void pagesCohortsAndUsesStudentLinkInsteadOfTrainingClassLink() {
        inRollback(() -> {
            long semester = semester(key(), true);
            String search = key();
            long studentCohort = cohort(search + "-A", "2097", true);
            long classCohort = cohort(search + "-B", null, false);
            cohort(key(), "2096", true);
            long trainingClass = insert("INSERT dbo.lop_sinh_hoat(he_thong_nguon_id, ma, khoa_hoc_id) VALUES (?, ?, ?)", sourceId, key(), classCohort);
            long assigned = student(key(), trainingClass, studentCohort, null, null, true);
            long unassigned = student(key(), trainingClass, null, null, null, true);
            var expected = new Cohort(studentCohort, search + "-A", "2097", true);

            var first = studentReferences.findCohorts(snapshot, search, 0, 1);
            assertThat(first.page()).isZero();
            assertThat(first.size()).isEqualTo(1);
            assertThat(first.totalElements()).isEqualTo(1);
            assertThat(first.items()).containsExactly(expected);

            var second = studentReferences.findCohorts(snapshot, search, 1, 1);
            assertThat(second.page()).isEqualTo(1);
            assertThat(second.size()).isEqualTo(1);
            assertThat(second.totalElements()).isEqualTo(1);
            assertThat(second.items()).isEmpty();

            var students = references.findStudents(snapshot, semester, List.of(assigned, unassigned)).students();
            assertThat(students.get(assigned).trainingClass().id()).isEqualTo(trainingClass);
            assertThat(students.get(assigned).cohort()).isEqualTo(expected);
            assertThat(students.get(unassigned).cohort()).isNull();
        });
    }

    @Test
    void pagesClassesWithManagingUnitAndSourcePresence() {
        inRollback(() -> {
            String search = key();
            String unitCode = key();
            long managingUnit = insert("INSERT dbo.don_vi(he_thong_nguon_id, ma, ten) VALUES (?, ?, ?)", sourceId,
                    unitCode, "Khoa quản lý synthetic");
            long linkedClass = catalogClass(search + "-A", "Lớp có Khoa", managingUnit, "0", true);
            long unlinkedClass = catalogClass(search + "-B", "Lớp thiếu Khoa", null, null, false);
            catalogClass(key(), "Lớp ngoài tìm kiếm", managingUnit, "0", true);

            var first = studentReferences.findClasses(snapshot, search, 0, 1);
            assertThat(first.page()).isZero();
            assertThat(first.size()).isEqualTo(1);
            assertThat(first.totalElements()).isEqualTo(1);
            assertThat(first.items()).containsExactly(new ClassSummary(linkedClass, search + "-A",
                    "Lớp có Khoa", true, new ManagingUnit(managingUnit, unitCode, "Khoa quản lý synthetic"), "0"));

            var second = studentReferences.findClasses(snapshot, search, 1, 1);
            assertThat(second.page()).isEqualTo(1);
            assertThat(second.totalElements()).isEqualTo(1);
            assertThat(second.items()).isEmpty();
            var pastEnd = studentReferences.findClasses(snapshot, search, 2, 1);
            assertThat(pastEnd.items()).isEmpty();
            assertThat(pastEnd.totalElements()).isEqualTo(1);
        });
    }

    @Test
    void distinguishesCombinedOrdinaryAndMissingClassFlags() {
        inRollback(() -> {
            String code = key();
            String name = key() + "%_[]";
            long combined = catalogClass(code + "-A", name + " A", null, "1", true);
            long ordinary = catalogClass(code + "-B", name + " B", null, "0", true);
            long missingFlag = catalogClass(code + "-C", name + " C", null, null, true);
            catalogClass(code + "-D", name.replace("%", "X") + " D", null, "1", true);

            var page = studentReferences.findClasses(snapshot, name, 0, 10);
            assertThat(page.totalElements()).isEqualTo(3);
            assertThat(page.items()).extracting(ClassSummary::id).containsExactly(combined, ordinary, missingFlag);
            assertThat(page.items()).extracting(ClassSummary::sourceCombinedClassFlag).containsExactly("1", "0", null);
            assertThat(page.items()).extracting(ClassSummary::combinedClass).containsExactly(true, false, null);
        });
    }

    @Test
    void findsDistinctManagingFacultiesFromTheRequestedClasses() {
        inRollback(() -> {
            String prefix = key();
            String name = "Khoa cùng tên synthetic";
            String firstCode = prefix + "-A";
            String secondCode = prefix + "-B";
            long secondUnit = insert("INSERT dbo.don_vi(he_thong_nguon_id, ma, ten, loai_don_vi) VALUES (?, ?, ?, ?)", sourceId,
                    secondCode, name, "phong");
            long firstUnit = insert("INSERT dbo.don_vi(he_thong_nguon_id, ma, ten) VALUES (?, ?, ?)", sourceId, firstCode, name);
            long outsideUnit = insert("""
                    INSERT dbo.don_vi(he_thong_nguon_id, ma, ten, loai_don_vi, ma_bo_phan_nguon, is_us_nguon)
                    VALUES (?, ?, ?, ?, ?, ?)
                    """, sourceId, prefix + "-C", "Khoa ngoài phạm vi", "khoa", "199", "1");
            long secondClass = catalogClass(key(), "Lớp ghép", secondUnit, "1", true);
            long firstClass = catalogClass(key(), "Lớp thường", firstUnit, "0", true);
            long anotherFirstClass = catalogClass(key(), "Lớp cùng Khoa", firstUnit, "0", true);
            long unlinkedClass = catalogClass(key(), "Lớp thiếu Khoa", null, "0", true);
            catalogClass(key(), "Lớp ngoài phạm vi", outsideUnit, "0", true);

            var classes = List.of(secondClass, firstClass, anotherFirstClass, firstClass, unlinkedClass, UNKNOWN_ID);
            assertThat(references.findManagingFaculties(snapshot, classes)).containsExactly(
                    new ManagingUnit(firstUnit, firstCode, name), new ManagingUnit(secondUnit, secondCode, name));
        });
    }

    @Test
    void keepsAnEmptyScopeEmptyAndRejectsInvalidClassIds() {
        inRollback(() -> {
            long unit = insert("INSERT dbo.don_vi(he_thong_nguon_id, ma) VALUES (?, ?)", sourceId, key());
            long trainingClass = catalogClass(key(), "Lớp có Khoa", unit, "0", true);

            assertThat(references.findManagingFaculties(snapshot, List.of())).isEmpty();
            assertThatThrownBy(() -> references.findManagingFaculties(snapshot, null))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> references.findManagingFaculties(snapshot, Collections.singletonList(null)))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> references.findManagingFaculties(snapshot, List.of(trainingClass, 0L)))
                    .isInstanceOf(IllegalArgumentException.class);
        });
    }

    @Test
    void acceptsAClassScopeLargerThanTheSqlParameterLimit() {
        inRollback(() -> {
            String code = key();
            String name = "Khoa phạm vi lớn synthetic";
            long unit = insert("INSERT dbo.don_vi(he_thong_nguon_id, ma, ten) VALUES (?, ?, ?)", sourceId, code, name);
            long trainingClass = catalogClass(key(), "Lớp có Khoa", unit, "0", true);
            var classes = new ArrayList<>(LongStream.range(UNKNOWN_ID - 2_100, UNKNOWN_ID).boxed().toList());
            classes.add(trainingClass);

            assertThat(references.findManagingFaculties(snapshot, classes)).containsExactly(new ManagingUnit(unit, code, name));
        });
    }

    @Test
    void usesTrainingClassWhenNoEffectiveCombinedAssignmentExists() {
        inRollback(() -> {
            long semester = semester(key(), true);
            long otherSemester = semester(key(), true);
            long source = sourceId;
            long original = catalogClass(key(), "Lớp đào tạo", null, "0", true);
            long combined = catalogClass(key(), "Lớp ghép", null, "1", true);
            long ordinary = catalogClass(key(), "Lớp thường", null, "0", true);
            long unclassified = catalogClass(key(), "Lớp thiếu cờ", null, null, true);
            long unassigned = student(key(), original, null, null, null, true);
            long excludedRows = student(key(), original, null, null, null, true);
            assignment(source, otherSemester, excludedRows, combined, true);
            assignment(source, semester, excludedRows, combined, false);
            long removed = catalogClass(key(), "Vắng nguồn", null, "1", false);
            assignment(source, semester, excludedRows, removed, true);
            assignment(source, semester, excludedRows, ordinary, true);
            assignment(source, semester, excludedRows, unclassified, true);

            var batch = references.findEvaluationClasses(snapshot, semester, List.of(unassigned, excludedRows));
            assertThat(batch.semesterStatus()).isEqualTo(PRESENT);
            assertThat(batch.students()).containsOnlyKeys(unassigned, excludedRows);
            assertThat(batch.students().values()).allSatisfy(studentClass -> {
                assertThat(studentClass.status()).isEqualTo(EvaluationClassStatus.RESOLVED);
                assertThat(studentClass.trainingClass().id()).isEqualTo(original);
                assertThat(studentClass.evaluationClass()).isEqualTo(studentClass.trainingClass());
            });
            assertThat(references.findClassRoster(snapshot, semester, original).members()).extracting(EvaluationClass::studentId)
                    .containsExactlyInAnyOrder(unassigned, excludedRows);
            assertThat(references.findClassRoster(snapshot, semester, combined).members()).isEmpty();
            assertThat(references.findClassRoster(snapshot, semester, ordinary).members()).isEmpty();
            assertThat(references.findClassRoster(snapshot, semester, unclassified).members()).isEmpty();
            assertThat(references.findClassRoster(snapshot, otherSemester, combined).members())
                    .extracting(EvaluationClass::studentId).containsExactly(excludedRows);
        });
    }

    @Test
    void usesCombinedClassAndItsFacultyAndIncludesStudentWithoutBallot() {
        inRollback(() -> {
            long semester = semester(key(), true);
            long source = sourceId;
            long originalUnit = insert("INSERT dbo.don_vi(he_thong_nguon_id, ma) VALUES (?, ?)", sourceId, key());
            long combinedUnit = insert("INSERT dbo.don_vi(he_thong_nguon_id, ma) VALUES (?, ?)", sourceId, key());
            long original = catalogClass(key(), "Lớp đào tạo", originalUnit, "0", true);
            long combined = catalogClass(key(), "Lớp ghép", combinedUnit, "1", true);
            String mssv = key();
            long assigned = student(mssv, original, null, null, null, true);
            assignment(source, semester, assigned, combined, true);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.RLPhieu WHERE SinhVienID = ?",
                    Integer.class, assigned)).isZero();

            var result = references.findEvaluationClasses(snapshot, semester, List.of(assigned)).students().get(assigned);
            assertThat(result.status()).isEqualTo(EvaluationClassStatus.RESOLVED);
            assertThat(result.mssv()).isEqualTo(mssv);
            assertThat(result.trainingClass().id()).isEqualTo(original);
            assertThat(result.trainingClass().managingUnit().id()).isEqualTo(originalUnit);
            assertThat(result.evaluationClass().id()).isEqualTo(combined);
            assertThat(result.evaluationClass().managingUnit().id()).isEqualTo(combinedUnit);

            var roster = references.findClassRoster(snapshot, semester, combined);
            assertThat(roster.semesterStatus()).isEqualTo(PRESENT);
            assertThat(roster.members()).containsExactly(result);
            assertThat(references.findClassRoster(snapshot, semester, original).members()).isEmpty();
        });
    }

    @Test
    void isolatesConflictingCombinedAssignmentsFromResolvedStudentsAndRosters() {
        inRollback(() -> {
            long semester = semester(key(), true);
            long source = sourceId;
            long original = catalogClass(key(), "Lớp đào tạo", null, "0", true);
            long combined = catalogClass(key(), "Lớp ghép A", null, "1", true);
            long otherCombined = catalogClass(key(), "Lớp ghép B", null, "1", true);
            long unresolved = student(key(), original, null, null, null, true);
            long assigned = student(key(), original, null, null, null, true);
            assignment(source, semester, unresolved, combined, true);
            assignment(source, semester, unresolved, otherCombined, true);
            assignment(source, semester, assigned, combined, true);
            assignment(insert("INSERT dbo.he_thong_ngoai(ma) VALUES (?)", key()), semester, assigned, combined, true);

            var results = references.findEvaluationClasses(snapshot, semester, List.of(unresolved, assigned)).students();
            assertThat(results.get(unresolved).status()).isEqualTo(EvaluationClassStatus.NEEDS_VERIFICATION);
            assertThat(results.get(unresolved).trainingClass().id()).isEqualTo(original);
            assertThat(results.get(unresolved).evaluationClass()).isNull();
            assertThat(results.get(assigned).evaluationClass().id()).isEqualTo(combined);
            var combinedRoster = references.findClassRoster(snapshot, semester, combined);
            assertThat(combinedRoster.members()).containsExactly(results.get(assigned));
            assertThat(combinedRoster.studentsNeedingVerification()).containsExactly(results.get(unresolved));
            var otherCombinedRoster = references.findClassRoster(snapshot, semester, otherCombined);
            assertThat(otherCombinedRoster.members()).isEmpty();
            assertThat(otherCombinedRoster.studentsNeedingVerification()).containsExactly(results.get(unresolved));
            var originalRoster = references.findClassRoster(snapshot, semester, original);
            assertThat(originalRoster.members()).isEmpty();
            assertThat(originalRoster.studentsNeedingVerification()).containsExactly(results.get(unresolved));
        });
    }

    @Test
    void readsCurriculumTypeFromStudentProgramAndPreservesMissingFields() {
        inRollback(() -> {
            long semester = semester(key(), true);
            String bachelorCode = key();
            String engineerCode = key();
            long bachelorProgram = program(bachelorCode, "Cử nhân synthetic", "CN");
            long engineerProgram = program(engineerCode, "Kỹ sư synthetic", "KS");
            long programWithoutType = program(key(), "Chưa có loại", null);
            long bachelor = student(key(), null, null, bachelorProgram, "KS", true);
            long engineer = student(key(), null, null, engineerProgram, "CN", true);
            long missingProgram = student(key(), null, null, null, "CN", true);
            long missingType = student(key(), null, null, programWithoutType, "KS", true);
            load(missingProgram, semester, POSITIVE, true);
            load(missingType, semester, POSITIVE, true);

            var students = references.findStudents(snapshot, semester, List.of(bachelor, engineer, missingProgram, missingType)).students();
            assertThat(students.get(bachelor).program().id()).isEqualTo(bachelorProgram);
            assertThat(students.get(bachelor).program().code()).isEqualTo(bachelorCode);
            assertThat(students.get(bachelor).program().name()).isEqualTo("Cử nhân synthetic");
            assertThat(students.get(bachelor).program().curriculumType()).isEqualTo("CN");
            assertThat(students.get(engineer).program().id()).isEqualTo(engineerProgram);
            assertThat(students.get(engineer).program().code()).isEqualTo(engineerCode);
            assertThat(students.get(engineer).program().name()).isEqualTo("Kỹ sư synthetic");
            assertThat(students.get(engineer).program().curriculumType()).isEqualTo("KS");
            assertThat(students.get(missingProgram).program()).isNull();
            assertThat(students.get(missingType).program().id()).isEqualTo(programWithoutType);
            assertThat(students.get(missingType).program().curriculumType()).isNull();
            assertThat(students.get(missingProgram).academicLoad()).isEqualTo(presentLoad(POSITIVE));
            assertThat(students.get(missingType).academicLoad()).isEqualTo(presentLoad(POSITIVE));
        });
    }

    @Test
    void separatesPositiveZeroNullAndMissingForExactStudentAndSemester() {
        inRollback(() -> {
            long semester = semester(key(), true);
            long otherSemester = semester(key(), true);
            long positive = student();
            long zero = student();
            long nullValue = student();
            long missing = student();
            long differentStudent = student();
            load(positive, semester, POSITIVE, true);
            load(zero, semester, BigDecimal.ZERO, true);
            load(nullValue, semester, null, true);
            load(missing, otherSemester, POSITIVE, true);
            load(differentStudent, semester, POSITIVE, true);

            var students = references.findStudents(snapshot, semester, List.of(positive, zero, nullValue, missing)).students();
            assertThat(students).containsOnlyKeys(positive, zero, nullValue, missing);
            assertThat(students.get(positive).academicLoad()).isEqualTo(presentLoad(POSITIVE));
            assertThat(students.get(zero).academicLoad()).isEqualTo(presentLoad(BigDecimal.ZERO));
            assertThat(students.get(nullValue).academicLoad()).isEqualTo(presentLoad(null));
            assertThat(students.get(missing).academicLoad()).isEqualTo(new AcademicLoad(MISSING, null));
        });
    }

    @Test
    void marksEachDuplicateCurrentLoadForVerificationAndPreservesOtherStudents() {
        inRollback(() -> {
            long semester = semester(key(), true);
            long repeated = student();
            long conflicting = student();
            long unaffected = student();
            load(repeated, semester, POSITIVE, true);
            load(repeated, semester, POSITIVE, true);
            load(conflicting, semester, POSITIVE, true);
            load(conflicting, semester, BigDecimal.ZERO, true);
            load(unaffected, semester, POSITIVE, true);

            var students = references.findStudents(snapshot, semester, List.of(repeated, conflicting, unaffected)).students();
            var unresolved = new AcademicLoad(MULTIPLE, null);
            assertThat(students.get(repeated).academicLoad()).isEqualTo(unresolved);
            assertThat(students.get(conflicting).academicLoad()).isEqualTo(unresolved);
            assertThat(students.get(unaffected).academicLoad()).isEqualTo(presentLoad(POSITIVE));
        });
    }

    @Test
    void excludesDeletedSourceLoadsFromValueAndDuplicateDetection() {
        inRollback(() -> {
            long semester = semester(key(), true);
            long hasCurrent = student();
            long onlyDeleted = student();
            load(hasCurrent, semester, POSITIVE, true);
            load(hasCurrent, semester, BigDecimal.ZERO, false);
            load(onlyDeleted, semester, POSITIVE, false);

            var students = references.findStudents(snapshot, semester, List.of(hasCurrent, onlyDeleted)).students();
            assertThat(students.get(hasCurrent).academicLoad()).isEqualTo(presentLoad(POSITIVE));
            assertThat(students.get(onlyDeleted).academicLoad()).isEqualTo(new AcademicLoad(MISSING, null));
        });
    }

    @Test
    void sharesTheCallerTransactionAndDeduplicatesLargeIdLists() {
        String semesterCode = key();
        inRollback(() -> {
            long semester = semester(semesterCode, true);
            long first = student();
            long second = student();
            var singleton = references.findStudents(snapshot, semester, List.of(first));
            var group = references.findStudents(snapshot, semester, List.of(second, first));
            assertThat(singleton.students()).containsOnlyKeys(first);
            assertThat(group.students()).containsOnlyKeys(first, second);
            assertThat(group.students().get(first)).isEqualTo(singleton.students().get(first));
            assertThat(references.findStudents(snapshot, semester, List.of()).students()).isEmpty();
            var scope = new ArrayList<>(LongStream.rangeClosed(1, 2500).map(i -> Long.MAX_VALUE - i).boxed().toList());
            scope.add(first);
            assertThat(references.findStudents(snapshot, semester, scope).students()).containsOnlyKeys(first);
            assertThat(references.findStudents(snapshot, semester, Collections.nCopies(2500, first)).students())
                    .containsOnlyKeys(first);
            assertThatThrownBy(() -> references.findStudents(snapshot, semester, List.of(-1L)))
                    .isInstanceOf(IllegalArgumentException.class);
        });
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.hoc_ky WHERE ma = ?", Integer.class, semesterCode))
                .isZero();
    }

    @Test
    void readsServingDeansAndFacultyRepresentativesFromCurrentUnit() {
        inRollback(() -> {
            long faculty = insert("INSERT dbo.don_vi(he_thong_nguon_id, ma) VALUES (?, ?)", sourceId, key());
            long otherFaculty = insert("INSERT dbo.don_vi(he_thong_nguon_id, ma) VALUES (?, ?)", sourceId, key());
            long dean = staff(faculty, key(), "Trưởng khoa", "CV1209", "0", null);
            long deputy = staff(faculty, key(), "Phó trưởng khoa", "CV1210", null, "101");
            staff(faculty, key(), "Trưởng Bộ môn", "CV1211", null, null);
            staff(faculty, key(), "Trưởng khoa nghỉ hưu", "CV1209", "1", "101");
            staff(faculty, key(), "Phó trưởng khoa lưu trữ", "CV1210", "0", "990");
            staff(otherFaculty, key(), "Trưởng khoa khác", "CV1209", "0", null);
            staff(null, key(), "Thiếu đơn vị công tác", "CV1209", null, null);

            assertThat(references.findDeans(snapshot, faculty)).singleElement().satisfies(result -> {
                assertThat(result.id()).isEqualTo(dean);
                assertThat(result.employingUnitId()).isEqualTo(faculty);
                assertThat(result.position()).isEqualTo(FacultyPosition.TRUONG_KHOA);
            });
            assertThat(references.findFacultyRepresentatives(snapshot, faculty)).extracting(Staff::id)
                    .containsExactlyInAnyOrder(dean, deputy);
        });
    }

    @Test
    void searchesReplacementStaffByEvaluationClassFacultyAndLiteralNameOrCode() {
        inRollback(() -> {
            long faculty = insert("INSERT dbo.don_vi(he_thong_nguon_id, ma) VALUES (?, ?)", sourceId, key());
            long trainingFaculty = insert("INSERT dbo.don_vi(he_thong_nguon_id, ma) VALUES (?, ?)", sourceId, key());
            long evaluationClass = catalogClass(key(), "Lớp đánh giá", faculty, "1", true);
            long classWithoutFaculty = catalogClass(key(), "Lớp thiếu Khoa", null, "0", true);
            String deanCode = "CB%_" + key();
            long dean = staff(faculty, deanCode, "Nguyễn Văn An", "CV1209", "0", null);
            long unknownPosition = staff(faculty, key(), "Trần Bình", null, null, null);
            long retired = staff(faculty, key(), "Lê Hoài", "CV1220", "1", null);
            staff(trainingFaculty, key(), "Trần Bình", null, null, null);

            assertThat(references.findHomeroomReplacementCandidates(snapshot, evaluationClass, "  ")).extracting(Staff::id)
                    .containsExactlyInAnyOrder(dean, unknownPosition).doesNotContain(retired);
            assertThat(references.findHomeroomReplacementCandidates(snapshot, evaluationClass, "Trần Bình")).extracting(Staff::id)
                    .containsExactly(unknownPosition);
            assertThat(references.findHomeroomReplacementCandidates(snapshot, evaluationClass, "CB%_")).extracting(Staff::id)
                    .containsExactly(dean);
            assertThat(references.findHomeroomReplacementCandidates(snapshot, classWithoutFaculty, null)).isEmpty();
        });
    }

    @Test
    void suggestsOnlyTheDistinctHomeroomTeacherFromTheExactClassAndSemester() {
        inRollback(() -> {
            long semester = semester(key(), true);
            long otherSemester = semester(key(), true);
            long faculty = insert("INSERT dbo.don_vi(he_thong_nguon_id, ma) VALUES (?, ?)", sourceId, key());
            long evaluationClass = catalogClass(key(), "Lớp đánh giá", faculty, "1", true);
            long otherClass = catalogClass(key(), "Lớp khác", null, "0", true);
            String assignedCode = key();
            long assigned = staff(faculty, assignedCode, "GVCN nguồn", null, null, null);
            long adviser = staff(insert("INSERT dbo.don_vi(he_thong_nguon_id, ma) VALUES (?, ?)", sourceId, key()), key(), "Cố vấn nguồn", null, null, null);

            homeroomAssignment(evaluationClass, semester, assigned, adviser);
            homeroomAssignment(evaluationClass, semester, assigned, null);
            homeroomAssignment(evaluationClass, semester, null, adviser);
            homeroomAssignment(evaluationClass, otherSemester, adviser, null);
            homeroomAssignment(otherClass, semester, adviser, null);

            assertThat(references.findSuggestedHomeroomTeacher(snapshot, semester, evaluationClass)).hasValueSatisfying(result -> {
                assertThat(result.id()).isEqualTo(assigned);
                assertThat(result.code()).isEqualTo(assignedCode);
            });
        });
    }

    @Test
    void countsCurrentTeachersReturnedByFoundationBeforeCheckingTheManagingFaculty() {
        inRollback(() -> {
            long term = semester(key(), true);
            long faculty = insert("INSERT dbo.don_vi(he_thong_nguon_id, ma) VALUES (?, ?)", sourceId, key());
            long other = insert("INSERT dbo.don_vi(he_thong_nguon_id, ma) VALUES (?, ?)", sourceId, key());
            long group = catalogClass(key(), "Lớp đánh giá", faculty, "0", true);
            long retired = staff(faculty, key(), "Đã nghỉ", null, "1", null);
            long serving = staff(faculty, key(), "Đang công tác", null, null, null);
            homeroomAssignment(group, term, retired, null);
            homeroomAssignment(group, term, serving, null);

            assertThat(staffReferences.findAssignedHomeroomTeachers(snapshot, term, Set.of(group)).get(group))
                    .extracting(Staff::id).containsExactly(serving);
            assertThat(references.findSuggestedHomeroomTeacher(snapshot, term, group).map(Staff::id)).contains(serving);

            long outside = staff(other, key(), "Khác Khoa", null, null, null);
            homeroomAssignment(group, term, outside, null);
            assertThat(staffReferences.findAssignedHomeroomTeachers(snapshot, term, Set.of(group)).get(group))
                    .extracting(Staff::id).containsExactlyInAnyOrder(serving, outside);
            assertThat(references.findSuggestedHomeroomTeacher(snapshot, term, group)).isEmpty();
        });
    }

    @Test
    void rejectsAnAssignedTeacherFromAnotherFaculty() {
        inRollback(() -> {
            long term = semester(key(), true);
            long faculty = insert("INSERT dbo.don_vi(he_thong_nguon_id, ma) VALUES (?, ?)", sourceId, key());
            long other = insert("INSERT dbo.don_vi(he_thong_nguon_id, ma) VALUES (?, ?)", sourceId, key());
            long group = catalogClass(key(), "Lớp ghép", faculty, "1", true);
            homeroomAssignment(group, term, staff(other, key(), "Cán bộ khác Khoa", null, null, null), null);
            assertThat(references.findSuggestedHomeroomTeacher(snapshot, term, group)).isEmpty();
        });
    }

    @Test
    void rejectsAnAssignedTeacherWhenTheClassHasNoManagingFaculty() {
        inRollback(() -> {
            long term = semester(key(), true);
            long unit = insert("INSERT dbo.don_vi(he_thong_nguon_id, ma) VALUES (?, ?)", sourceId, key());
            long group = catalogClass(key(), "Lớp chưa có Khoa", null, "0", true);
            homeroomAssignment(group, term, staff(unit, key(), "GVCN nguồn", null, null, null), null);
            assertThat(references.findSuggestedHomeroomTeacher(snapshot, term, group)).isEmpty();
        });
    }

    @Test
    void leavesHomeroomSuggestionEmptyForMissingOrConflictingTeachers() {
        inRollback(() -> {
            long semester = semester(key(), true);
            long faculty = insert("INSERT dbo.don_vi(he_thong_nguon_id, ma) VALUES (?, ?)", sourceId, key());
            long evaluationClass = catalogClass(key(), "Lớp đánh giá", faculty, "1", true);
            long first = staff(faculty, key(), "Cán bộ thứ nhất", null, null, null);
            long second = staff(insert("INSERT dbo.don_vi(he_thong_nguon_id, ma) VALUES (?, ?)", sourceId, key()), key(), "Cán bộ thứ hai", null, null, null);

            assertThat(references.findSuggestedHomeroomTeacher(snapshot, semester, evaluationClass)).isEmpty();
            homeroomAssignment(evaluationClass, semester, null, first);
            assertThat(references.findSuggestedHomeroomTeacher(snapshot, semester, evaluationClass)).isEmpty();
            jdbc.update("""
                    INSERT dbo.phan_cong_co_van_lop(he_thong_nguon_id, lop_id, hoc_ky_id, can_bo_chu_nhiem_id_goc_nguon)
                    VALUES (?, ?, ?, ?)
                    """, sourceId, evaluationClass, semester, key());
            assertThat(references.findSuggestedHomeroomTeacher(snapshot, semester, evaluationClass)).isEmpty();
            homeroomAssignment(evaluationClass, semester, first, null);
            homeroomAssignment(evaluationClass, semester, second, null);
            assertThat(references.findSuggestedHomeroomTeacher(snapshot, semester, evaluationClass)).isEmpty();
        });
    }

    @Test
    void readsNullableUserLinksIndependentlyOfStudentAndStaffIds() {
        inRollback(() -> {
            long semester = semester(key(), true);
            long trainingClass = catalogClass(key(), "Lớp đào tạo", null, "0", true);
            long linkedStudent = student(key(), trainingClass, null, null, null, true);
            long unlinkedStudent = student(key(), trainingClass, null, null, null, true);
            long linkedStaff = staff(null, key(), "Cán bộ có liên kết", null, null, null);
            long unlinkedStaff = staff(null, key(), "Cán bộ chưa liên kết", null, null, null);
            long studentUser = userOtherThan(linkedStudent);
            long staffUser = userOtherThan(linkedStaff);
            jdbc.update("UPDATE dbo.sinh_vien SET nguoi_dung_id = ? WHERE id = ?", studentUser, linkedStudent);
            jdbc.update("UPDATE dbo.can_bo SET nguoi_dung_id = ? WHERE id = ?", staffUser, linkedStaff);

            var students = references.findStudents(snapshot, semester, List.of(linkedStudent, unlinkedStudent)).students();
            assertThat(students.get(linkedStudent).id()).isEqualTo(linkedStudent);
            assertThat(students.get(linkedStudent).userId()).isEqualTo(studentUser).isNotEqualTo(linkedStudent);
            assertThat(students.get(unlinkedStudent).userId()).isNull();
            assertThat(references.findClassRoster(snapshot, semester, trainingClass).members())
                    .extracting(EvaluationClass::studentId, EvaluationClass::userId)
                    .containsExactlyInAnyOrder(tuple(linkedStudent, studentUser), tuple(unlinkedStudent, null));
            assertThat(references.findStaff(linkedStaff)).hasValueSatisfying(result -> {
                assertThat(result.id()).isEqualTo(linkedStaff);
                assertThat(result.userId()).isEqualTo(staffUser).isNotEqualTo(linkedStaff);
            });
            assertThat(references.findStaff(unlinkedStaff)).hasValueSatisfying(result ->
                    assertThat(result.userId()).isNull());
            assertThat(references.findStaff(UNKNOWN_ID)).isEmpty();
        });
    }

    @Test
    void suggestsLeadersByClassAndSemesterWithoutGrantingOrRequiringABallot() {
        inRollback(() -> {
            long term = semester(key(), true);
            long other = semester(key(), true);
            long a = catalogClass(key(), "A", null, "0", true);
            long b = catalogClass(key(), "B", null, "0", true);
            long first = student(key(), a, null, null, null, true);
            long second = student(key(), b, null, null, null, true);
            officer(term, a, first, "LT");
            officer(term, b, second, "LT");
            officer(term, b, first, "LP");
            officer(other, a, second, "LT");
            assertThat(references.findSuggestedClassLeaders(snapshot, term, Set.of(a, b)))
                    .containsExactlyInAnyOrderEntriesOf(Map.of(a, first, b, second));
            assertThat(references.findSuggestedClassLeaders(snapshot, other, Set.of(a, b))).isEmpty();
            assertThat(references.findSuggestedClassLeaders(snapshot, term, Set.of())).isEmpty();
        });
    }

    @Test
    void combinedAssignmentSupersedesOriginalClassAndConflictsNeverAutoSelect() {
        inRollback(() -> {
            long term = semester(key(), true);
            long a = catalogClass(key(), "A", null, "0", true);
            long b = catalogClass(key(), "B", null, "1", true);
            long first = student(key(), a, null, null, null, true);
            assignment(sourceId, term, first, b, true);
            officer(term, a, first, "LT");
            officer(term, b, first, "LT");
            assertThat(references.findSuggestedClassLeaders(snapshot, term, Set.of(a, b))).isEqualTo(Map.of(b, first));
            long second = student(key(), b, null, null, null, true);
            officer(term, b, second, "LT");
            assertThat(references.findSuggestedClassLeaders(snapshot, term, Set.of(a, b))).isEmpty();
            assertThat(references.findClassRoster(snapshot, term, b).members())
                    .extracting(EvaluationClass::studentId).containsExactlyInAnyOrder(first, second);
        });
    }

    private void officer(long term, long classId, long student, String code) {
        jdbc.update("""
                INSERT dbo.phan_cong_lop(he_thong_nguon_id,ma_dinh_danh_ben_ngoai,hoc_ky_id,
                                         lop_id,sinh_vien_id,ma_chuc_vu_nguon)
                VALUES(?,?,?,?,?,?)
                """, sourceId, key(), term, classId, student, code);
    }

    private void inRollback(Runnable test) {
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

    private long insertSource() {
        return insert("""
                INSERT dbo.he_thong_ngoai(ma, ten, loai_he_thong, che_do_ket_noi, dang_hoat_dong)
                VALUES (?, N'DRL Synthetic Reference Source', N'SIS', N'API', 1)
                """, SOURCE_CODE);
    }

    private void insertCheckpoints(long fixtureSourceId, UUID epoch, Set<String> resources) {
        for (String resource : resources) {
            jdbc.update("""
                    INSERT dbo.dong_bo_trang_thai(he_thong_nguon_id, tai_nguyen, source_epoch,
                                                  ct_version, thoi_diem_thanh_cong_cuoi)
                    VALUES (?, ?, ?, 0, SYSUTCDATETIME())
                    """, fixtureSourceId, resource, epoch);
        }
    }

    private long semester(String code, boolean present) {
        return insert("INSERT dbo.hoc_ky(he_thong_nguon_id, ma, dang_hien_dien_nguon) VALUES (?, ?, ?)", sourceId, code, present);
    }

    private long cohort(String code, String admissionYear, boolean present) {
        return insert("INSERT dbo.khoa_hoc(he_thong_nguon_id, ma, nam_tuyen_sinh_nguon, dang_hien_dien_nguon) VALUES (?, ?, ?, ?)", sourceId,
                code, admissionYear, present);
    }

    private long catalogClass(String code, String name, Long unitId, String combinedClassFlag, boolean present) {
        return insert("""
                INSERT dbo.lop_sinh_hoat(he_thong_nguon_id, ma, ten, khoa_quan_ly_id, lop_ghep_nguon, dang_hien_dien_nguon)
                VALUES (?, ?, ?, ?, ?, ?)
                """, sourceId, code, name, unitId, combinedClassFlag, present);
    }

    private void assignment(long sourceId, long semesterId, long studentId, long classId, boolean present) {
        jdbc.update("""
                INSERT dbo.phan_lop_ren_luyen(he_thong_nguon_id, ma_dinh_danh_ben_ngoai, hoc_ky_id,
                                            sinh_vien_id, lop_ren_luyen_id, dang_hien_dien_nguon)
                VALUES (?, ?, ?, ?, ?, ?)
                """, sourceId, key(), semesterId, studentId, classId, present);
    }

    private long program(String code, String name, String type) {
        return insert("INSERT dbo.chuong_trinh_dao_tao(he_thong_nguon_id, ma, ten, loai_ctdt_nguon) VALUES (?, ?, ?, ?)", sourceId, code, name, type);
    }

    private long student() {
        return student(key(), null, null, null, null, true);
    }

    private long student(String mssv, Long trainingClass, Long cohort, Long program, String educationSystem, boolean present) {
        return insert("""
                INSERT dbo.sinh_vien(he_thong_nguon_id, mssv, ho_ten, lop_hien_tai_id, khoa_hoc_hien_tai_id, chuong_trinh_hien_tai_id,
                    he_dao_tao_nguon, dang_hien_dien_nguon)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?)
                """, sourceId, mssv, "Sinh viên synthetic", trainingClass, cohort, program, educationSystem, present);
    }

    private void load(long student, long semester, BigDecimal amount, boolean present) {
        jdbc.update("""
                INSERT dbo.du_lieu_hoc_vu_dong_bo(he_thong_nguon_id, sinh_vien_id, hoc_ky_id, hp_dang_ky, dang_hien_dien_nguon)
                VALUES (?, ?, ?, ?, ?)
                """, sourceId, student, semester, amount, present);
    }

    private long staff(Long unit, String code, String name, String position, String retired, String department) {
        return insert("""
                INSERT dbo.can_bo(he_thong_nguon_id, don_vi_nguon_id, ma_cb, ho_ten, ma_chuc_vu_nguon, huu_tri_nguon, ma_bo_phan_nguon)
                VALUES (?, ?, ?, ?, ?, ?, ?)
                """, sourceId, unit, code, name, position, retired, department);
    }

    private void homeroomAssignment(long evaluationClass, long semester, Long homeroomTeacher, Long adviser) {
        jdbc.update("""
                INSERT dbo.phan_cong_co_van_lop(he_thong_nguon_id, lop_id, hoc_ky_id, can_bo_chu_nhiem_id, can_bo_id)
                VALUES (?, ?, ?, ?, ?)
                """, sourceId, evaluationClass, semester, homeroomTeacher, adviser);
    }

    private long userOtherThan(long profileId) {
        String sql = "INSERT dbo.nguoi_dung(dia_chi_email) VALUES (?)";
        long id = insert(sql, key() + "@example.test");
        return id == profileId ? insert(sql, key() + "@example.test") : id;
    }

    private static AcademicLoad presentLoad(BigDecimal value) {
        var status = value == null ? AcademicLoadStatus.NULL
                : value.signum() == 0 ? AcademicLoadStatus.ZERO : AcademicLoadStatus.POSITIVE;
        return new AcademicLoad(status, value == null ? null : value.setScale(10));
    }

    private long insert(String sql, Object... parameters) {
        return DrlDossierFixture.insert(jdbc, sql, parameters);
    }

    private static String key() {
        return "D25-" + UUID.randomUUID();
    }
}

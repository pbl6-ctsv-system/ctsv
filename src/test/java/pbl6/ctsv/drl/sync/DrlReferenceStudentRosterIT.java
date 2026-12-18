package pbl6.ctsv.drl.sync;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.LongStream;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import pbl6.ctsv.drl.fixture.DrlReferenceSqlFixture;
import pbl6.ctsv.drl.reference.DrlReferenceData.EvaluationClass;
import pbl6.ctsv.drl.reference.DrlReferenceData.EvaluationClassStatus;
import pbl6.ctsv.foundation.api.AcademicSemesterSource;
import pbl6.ctsv.foundation.api.AcademicSemesterSource.Semester;
import pbl6.ctsv.foundation.api.FoundationSyncReadPort.ReadUnavailable;
import pbl6.ctsv.foundation.api.StudentReferenceSource;
import pbl6.ctsv.foundation.api.StudentReferenceSource.AcademicLoad;
import pbl6.ctsv.foundation.api.StudentReferenceSource.CandidateFilter;
import pbl6.ctsv.foundation.api.StudentReferenceSource.ClassCriteria;
import pbl6.ctsv.foundation.api.StudentReferenceSource.ClassSummary;
import pbl6.ctsv.foundation.api.StudentReferenceSource.Cohort;
import pbl6.ctsv.foundation.api.StudentReferenceSource.ManagingUnit;
import pbl6.ctsv.foundation.api.StudentReferenceSource.Selection;
import pbl6.ctsv.foundation.api.StudentReferenceSource.TrainingClass;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;
import static pbl6.ctsv.foundation.api.StudentReferenceSource.AcademicLoadStatus.MISSING;
import static pbl6.ctsv.foundation.api.StudentReferenceSource.AcademicLoadStatus.MULTIPLE;
import static pbl6.ctsv.foundation.api.StudentReferenceSource.SemesterStatus.ABSENT_FROM_SOURCE;
import static pbl6.ctsv.foundation.api.StudentReferenceSource.SemesterStatus.NOT_FOUND;
import static pbl6.ctsv.foundation.api.StudentReferenceSource.SemesterStatus.PRESENT;

/** SQL IT for DRL student, semester, cohort, class and academic-load reference reads. */
@Tag("drl-sql")
class DrlReferenceStudentRosterIT extends DrlReferenceSqlFixture {
    @Autowired
    private AcademicSemesterSource semesters;

    @Test
    void scopesByOriginalTrainingModeAndResolvedManagingUnitBeforeCountingOrSelecting() {
        inRollback(() -> {
            long term = semester(key(), true);
            long faculty = insert("INSERT dbo.don_vi(he_thong_nguon_id, ma, ma_bo_phan_nguon) VALUES (?, ?, '199')",
                    sourceId, key());
            long office = insert("INSERT dbo.don_vi(he_thong_nguon_id, ma, ma_bo_phan_nguon) VALUES (?, ?, '120')",
                    sourceId, key());
            long regular = catalogClass(key(), "Chính quy", faculty, "0", true);
            long unknownMode = catalogClass(key(), "Chưa có hệ", faculty, "0", true);
            long other = catalogClass(key(), "Liên thông", faculty, "0", true);
            long wrongUnit = catalogClass(key(), "Phòng quản lý", office, "0", true);
            long combined = catalogClass(key(), "Lớp ghép", faculty, "1", true);
            jdbc.update("UPDATE dbo.lop_sinh_hoat SET hinh_thuc_dao_tao_nguon = 'HT1' WHERE id IN (?, ?)",
                    regular, wrongUnit);
            jdbc.update("UPDATE dbo.lop_sinh_hoat SET hinh_thuc_dao_tao_nguon = 'HT2' WHERE id = ?", other);
            long main = student(key(), regular, null, null, null, true);
            long moved = student(key(), wrongUnit, null, null, null, true);
            long invalid = student(key(), wrongUnit, null, null, null, true);
            long excluded = student(key(), other, null, null, null, true);
            long missing = student();
            long unknown = student(key(), unknownMode, null, null, null, true);
            for (long id : List.of(main, moved, invalid, excluded, missing, unknown)) {
                load(id, term, POSITIVE, true);
            }
            for (long id : List.of(moved, excluded, missing, unknown)) {
                assignment(sourceId, term, id, combined, true);
            }

            assertThat(studentReferences.findManagingUnitsForClasses(snapshot, List.of(combined)))
                    .extracting(ManagingUnit::groupCode).containsExactly("199");
            var all = new CandidateFilter(term, null, null, null, null, null, Set.of(), Set.of());
            assertThat(studentReferences.select(snapshot, all)).hasSize(6);
            var scope = new CandidateFilter(term, null, null, null, null, null, Set.of(), Set.of(),
                    new ClassCriteria("HT1", "199", null));
            var page = studentReferences.preview(snapshot, scope, 0, 1);
            assertThat(page.totalElements()).isEqualTo(3);
            assertThat(page.items()).singleElement().satisfies(row -> assertThat(row.selection().studentId()).isEqualTo(main));
            assertThat(studentReferences.select(snapshot, scope))
                    .extracting(Selection::studentId, Selection::evaluationClassId, Selection::facultyId)
                    .containsExactly(tuple(main, regular, faculty), tuple(moved, combined, faculty),
                            tuple(invalid, wrongUnit, null));
            var explicit = new CandidateFilter(term, null, null, null, null, Set.of(excluded, missing, unknown),
                    Set.of(), Set.of(), scope.criteria());
            assertThat(studentReferences.select(snapshot, explicit)).isEmpty();
            var merged = new CandidateFilter(term, null, null, faculty, null, null, Set.of(), Set.of(),
                    new ClassCriteria("HT1", "199", true));
            assertThat(studentReferences.select(snapshot, merged)).extracting(Selection::studentId).containsExactly(moved);
            var ordinary = new CandidateFilter(term, null, null, faculty, null, null, Set.of(), Set.of(),
                    new ClassCriteria("HT1", "199", false));
            assertThat(studentReferences.select(snapshot, ordinary)).extracting(Selection::studentId).containsExactly(main);
            long second = catalogClass(key(), "Lớp ghép khác", faculty, "1", true);
            assignment(sourceId, term, moved, second, true);
            var byClass = new CandidateFilter(term, null, null, faculty, Set.of(combined), null, Set.of(), Set.of(),
                    merged.criteria());
            assertThat(studentReferences.select(snapshot, byClass)).isEmpty();
            assertThat(studentReferences.select(snapshot, merged)).isEmpty();
            assertThat(studentReferences.select(snapshot, scope).get(1).classification().placement())
                    .isEqualTo(StudentReferenceSource.ClassStatus.MULTIPLE_COMBINED);
        });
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

            var found = semesters.findById(active).orElseThrow();
            assertThat(found.code()).isEqualTo(key + "-A");
            assertThat(found.name()).isEqualTo("Học kỳ kiểm thử");
            assertThat(found.sourceAcademicYear()).isEqualTo("2098-2099");
            assertThat(found.startDate()).isEqualTo(LocalDate.of(2098, 9, 1));
            assertThat(found.endDate()).isEqualTo(LocalDate.of(2098, 12, 20));
            assertThat(found.milestoneVerificationStatus()).isEqualTo("CHUA_XAC_MINH");
            assertThat(found.present()).isTrue();
            assertThat(semesters.findById(absent).orElseThrow().present()).isFalse();
            assertThat(semesters.findById(UNKNOWN_ID)).isEmpty();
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
            assertThat(studentReferences.findManagingUnitsForClasses(snapshot, classes)).containsExactly(
                    new ManagingUnit(firstUnit, firstCode, name), new ManagingUnit(secondUnit, secondCode, name));
        });
    }

    @Test
    void keepsAnEmptyScopeEmptyAndRejectsInvalidClassIds() {
        inRollback(() -> {
            long unit = insert("INSERT dbo.don_vi(he_thong_nguon_id, ma) VALUES (?, ?)", sourceId, key());
            long trainingClass = catalogClass(key(), "Lớp có Khoa", unit, "0", true);

            assertThat(studentReferences.findManagingUnitsForClasses(snapshot, List.of())).isEmpty();
            assertThatThrownBy(() -> studentReferences.findManagingUnitsForClasses(snapshot, null))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> studentReferences.findManagingUnitsForClasses(snapshot, Collections.singletonList(null)))
                    .isInstanceOf(IllegalArgumentException.class);
            assertThatThrownBy(() -> studentReferences.findManagingUnitsForClasses(snapshot, List.of(trainingClass, 0L)))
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

            assertThat(studentReferences.findManagingUnitsForClasses(snapshot, classes)).containsExactly(new ManagingUnit(unit, code, name));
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
    void semesterIdentitiesReadsPresentAndAbsentHistoricalSemestersByPrimaryKey() {
        inRollback(() -> {
            String presentCode = key();
            String absentCode = key();
            long presentId = insert(
                    "INSERT dbo.hoc_ky(he_thong_nguon_id, ma, ten, dang_hien_dien_nguon) VALUES (?, ?, N'Học kỳ hiện hành', 1)",
                    sourceId, presentCode);
            long absentId = insert(
                    "INSERT dbo.hoc_ky(he_thong_nguon_id, ma, ten, dang_hien_dien_nguon) VALUES (?, ?, N'Học kỳ lịch sử', 0)",
                    sourceId, absentCode);

            var identities = studentReferences.semesterIdentities(Set.of(presentId, absentId, UNKNOWN_ID));
            assertThat(identities).containsOnlyKeys(presentId, absentId);
            assertThat(identities.get(presentId)).isEqualTo(
                    new StudentReferenceSource.SemesterIdentity(presentId, presentCode, "Học kỳ hiện hành"));
            assertThat(identities.get(absentId)).isEqualTo(
                    new StudentReferenceSource.SemesterIdentity(absentId, absentCode, "Học kỳ lịch sử"));
            assertThat(studentReferences.semesterIdentities(Set.of())).isEmpty();
        });
    }
}

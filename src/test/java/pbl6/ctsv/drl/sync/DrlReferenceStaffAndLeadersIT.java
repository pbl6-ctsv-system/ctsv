package pbl6.ctsv.drl.sync;

import java.util.List;
import java.util.Map;
import java.util.Set;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import pbl6.ctsv.drl.fixture.DrlReferenceSqlFixture;
import pbl6.ctsv.drl.reference.DrlReferenceData.EvaluationClass;
import pbl6.ctsv.foundation.api.StaffReferenceSource.FacultyPosition;
import pbl6.ctsv.foundation.api.StaffReferenceSource.Staff;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

/** SQL IT for DRL staff, homeroom-teacher, faculty-representative and class-leader reference reads. */
@Tag("drl-sql")
class DrlReferenceStaffAndLeadersIT extends DrlReferenceSqlFixture {
    @Test
    void checksEmploymentForEveryCurrentReadButKeepsHistoricalStaff() {
        inRollback(() -> {
            long unit = insert("INSERT dbo.don_vi(he_thong_nguon_id, ma, ma_bo_phan_nguon) VALUES (?, ?, '199')",
                    sourceId, key());
            long term = semester(key(), true);
            long group = catalogClass(key(), "Lớp", unit, "0", true);
            long active = staff(unit, key(), "Active", "CV1209", " 0 ", "101");
            long expired = staff(unit, key(), "Expired", "CV1209", "0", "101");
            long retired = staff(unit, key(), "Retired", "CV1209", " 1 ", "101");
            long unknown = staff(unit, key(), "Unknown", "CV1209", "2", "101");
            long archived = staff(unit, key(), "Archived", "CV1209", null, " 990 ");
            jdbc.update("UPDATE dbo.can_bo SET het_hieu_luc_nguon = ' 0 ' WHERE id = ?", active);
            jdbc.update("UPDATE dbo.can_bo SET het_hieu_luc_nguon = ' 1 ' WHERE id = ?", expired);
            for (long id : List.of(active, expired, retired, unknown, archived)) {
                homeroomAssignment(group, term, id, null);
            }

            assertThat(staffReferences.findServingStaff(snapshot, Set.of(unit), Set.of(FacultyPosition.TRUONG_KHOA)))
                    .extracting(Staff::id).containsExactly(active);
            assertThat(staffReferences.findStaffByClassManagingUnit(snapshot, group, null))
                    .extracting(Staff::id).containsExactly(active);
            var teachers = staffReferences.findAssignedHomeroomTeachers(snapshot, term, Set.of(group)).get(group);
            assertThat(teachers).extracting(Staff::id).containsExactly(active);
            assertThat(staffReferences.staffIdentities(Set.of(expired, retired, unknown, archived)))
                    .containsOnlyKeys(expired, retired, unknown, archived);
            assertThat(teachers).extracting(Staff::unitGroupCode).containsExactly("199");
        });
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

            assertThat(staffReferences.findServingStaff(snapshot, Set.of(faculty), Set.of(FacultyPosition.TRUONG_KHOA))).singleElement().satisfies(result -> {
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

            assertThat(references.findUniqueHomeroomTeachers(snapshot, semester, Set.of(evaluationClass)))
                    .hasEntrySatisfying(evaluationClass, result -> {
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
            assertThat(references.findUniqueHomeroomTeachers(snapshot, term, Set.of(group)).get(group).id()).isEqualTo(serving);

            long outside = staff(other, key(), "Khác Khoa", null, null, null);
            homeroomAssignment(group, term, outside, null);
            assertThat(staffReferences.findAssignedHomeroomTeachers(snapshot, term, Set.of(group)).get(group))
                    .extracting(Staff::id).containsExactlyInAnyOrder(serving, outside);
            assertThat(references.findUniqueHomeroomTeachers(snapshot, term, Set.of(group))).isEmpty();
        });
    }

    @Test
    void keepsAnAssignedTeacherFromAnotherUnitForTheExactClassAndTerm() {
        inRollback(() -> {
            long term = semester(key(), true);
            long faculty = insert("INSERT dbo.don_vi(he_thong_nguon_id, ma) VALUES (?, ?)", sourceId, key());
            long other = insert("INSERT dbo.don_vi(he_thong_nguon_id, ma) VALUES (?, ?)", sourceId, key());
            long group = catalogClass(key(), "Lớp ghép", faculty, "1", true);
            long teacher = staff(other, key(), "Cán bộ khác Khoa", null, null, null);
            homeroomAssignment(group, term, teacher, null);
            assertThat(references.findUniqueHomeroomTeachers(snapshot, term, Set.of(group)).get(group).id()).isEqualTo(teacher);
        });
    }

    @Test
    void reportsMissingClassManagementSeparatelyFromTheAssignedTeacher() {
        inRollback(() -> {
            long term = semester(key(), true);
            long unit = insert("INSERT dbo.don_vi(he_thong_nguon_id, ma) VALUES (?, ?)", sourceId, key());
            long group = catalogClass(key(), "Lớp chưa có Khoa", null, "0", true);
            long teacher = staff(unit, key(), "GVCN nguồn", null, null, null);
            homeroomAssignment(group, term, teacher, null);
            assertThat(studentReferences.findManagingUnitsForClasses(snapshot, List.of(group))).isEmpty();
            assertThat(references.findUniqueHomeroomTeachers(snapshot, term, Set.of(group)).get(group).id())
                    .isEqualTo(teacher);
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

            assertThat(references.findUniqueHomeroomTeachers(snapshot, semester, Set.of(evaluationClass))).isEmpty();
            homeroomAssignment(evaluationClass, semester, null, first);
            assertThat(references.findUniqueHomeroomTeachers(snapshot, semester, Set.of(evaluationClass))).isEmpty();
            jdbc.update("""
                    INSERT dbo.phan_cong_co_van_lop(he_thong_nguon_id, lop_id, hoc_ky_id, can_bo_chu_nhiem_id_goc_nguon)
                    VALUES (?, ?, ?, ?)
                    """, sourceId, evaluationClass, semester, key());
            assertThat(references.findUniqueHomeroomTeachers(snapshot, semester, Set.of(evaluationClass))).isEmpty();
            homeroomAssignment(evaluationClass, semester, first, null);
            homeroomAssignment(evaluationClass, semester, second, null);
            assertThat(references.findUniqueHomeroomTeachers(snapshot, semester, Set.of(evaluationClass))).isEmpty();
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
            var identities = staffReferences.staffIdentities(Set.of(linkedStaff, unlinkedStaff, UNKNOWN_ID));
            assertThat(identities).containsOnlyKeys(linkedStaff, unlinkedStaff);
            assertThat(identities.get(linkedStaff).id()).isEqualTo(linkedStaff);
            assertThat(identities.get(linkedStaff).userId()).isEqualTo(staffUser).isNotEqualTo(linkedStaff);
            assertThat(identities.get(unlinkedStaff).userId()).isNull();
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
}

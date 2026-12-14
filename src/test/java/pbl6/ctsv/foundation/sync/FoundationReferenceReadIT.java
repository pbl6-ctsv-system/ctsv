package pbl6.ctsv.foundation.sync;

import java.sql.SQLException;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.foundation.api.FoundationSyncReadPort;
import pbl6.ctsv.foundation.api.FoundationSyncReadPort.ReadUnavailable;
import pbl6.ctsv.foundation.api.FoundationSyncReadPort.VerifiedSourceContext;
import pbl6.ctsv.foundation.api.HocVuHocBongTheoKySource;
import pbl6.ctsv.foundation.api.StaffReferenceSource.FacultyPosition;
import pbl6.ctsv.foundation.api.StudentReferenceSource;
import pbl6.ctsv.foundation.api.StudentReferenceSource.AcademicLoadStatus;
import pbl6.ctsv.foundation.api.StudentReferenceSource.CandidateFilter;
import pbl6.ctsv.foundation.api.StudentReferenceSource.ClassStatus;
import pbl6.ctsv.foundation.repository.FoundationRepository;
import pbl6.ctsv.foundation.repository.HocVuHocBongTheoKyRepository;
import pbl6.ctsv.foundation.repository.JdbcStaffReferenceRepository;
import pbl6.ctsv.foundation.repository.JdbcStudentReferenceRepository;
import pbl6.ctsv.foundation.repository.NhomCtdtDanhMucRepository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;
import static org.assertj.core.api.Assertions.assertThatIllegalStateException;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static pbl6.ctsv.foundation.sync.SyncTestSupport.INSTANCE;
import static pbl6.ctsv.foundation.sync.SyncTestSupport.JSON;
import static pbl6.ctsv.foundation.sync.SyncTestSupport.applyFull;
import static pbl6.ctsv.foundation.sync.SyncTestSupport.applyIncremental;
import static pbl6.ctsv.foundation.sync.SyncTestSupport.deleteItem;
import static pbl6.ctsv.foundation.sync.SyncTestSupport.emptyData;
import static pbl6.ctsv.foundation.sync.SyncTestSupport.insertActiveSource;
import static pbl6.ctsv.foundation.sync.SyncTestSupport.localId;
import static pbl6.ctsv.foundation.sync.SyncTestSupport.shortId;
import static pbl6.ctsv.foundation.sync.SyncTestSupport.upsertItem;

class FoundationReferenceReadIT {
    private static final Set<String> RESOURCES = Set.of("units", "classes", "plans", "students", "programs",
            "cohorts", "academic-results", "conduct-class-assignments", "staff", "class-advisors", "class-officers");

    private static DataSource ds;
    private JdbcTemplate jdbc;
    private TransactionTemplate tx;
    private FoundationSyncReadPort gate;
    private StudentReferenceSource students;
    private long source;

    @BeforeAll
    static void initSchema() throws SQLException {
        ds = SyncTargetTestDatabase.ensureLatestSchema();
    }

    @BeforeEach
    void setup() {
        jdbc = new JdbcTemplate(ds);
        tx = new TransactionTemplate(new DataSourceTransactionManager(ds));
        var fixture = tx.execute(status -> SyncReadFixture.create(jdbc, RESOURCES));
        source = fixture.sourceId();
        gate = fixture.port(jdbc);
        students = new JdbcStudentReferenceRepository(jdbc);
    }

    @Test
    void rejectsMissingOrDisabledSourceIncompleteCheckpointsAndMismatchedEpochs() {
        var unknown = new JdbcFoundationSyncReadPort(jdbc, key(), new SyncReadinessInspector());
        unavailable(unknown, RESOURCES, "SYNC_BASELINE_REQUIRED");
        unavailable(gate, Set.of("courses", "units"), "SYNC_BASELINE_REQUIRED");
        jdbc.update("UPDATE dbo.dong_bo_trang_thai SET source_epoch = NEWID() WHERE he_thong_nguon_id = ?"
                + " AND tai_nguyen = 'classes'", source);
        unavailable(gate, RESOURCES, "SYNC_EPOCH_MISMATCH");
        jdbc.update("UPDATE dbo.he_thong_ngoai SET dang_hoat_dong = 0 WHERE id = ?", source);
        unavailable(gate, Set.of("units"), "SYNC_BASELINE_REQUIRED");
    }

    @Test
    void rejectsExclusiveDispatchAndForgedExpiredOrInsufficientContexts() throws SQLException {
        try (var writer = jdbc.getDataSource().getConnection()) {
            writer.setAutoCommit(false);
            SyncLockProtocol.acquireReadGateExclusive(writer, source, 500);
            unavailable(gate, RESOURCES, "SYNC_IN_PROGRESS");
            writer.rollback();
        }
        var expired = tx.execute(status -> gate.acquireVerifiedSnapshotGate(RESOURCES));
        tx.executeWithoutResult(status -> {
            var scope = gate.acquireVerifiedSnapshotGate(Set.of("cohorts"));
            var repeated = gate.acquireVerifiedSnapshotGate(Set.of("cohorts"));
            assertThat(students.findCohorts(repeated, "", 0, 1).items()).isEmpty();
            var copy = new VerifiedSourceContext(scope.sourceId(), scope.sourceEpoch(), scope.asOf());
            assertThatIllegalStateException().isThrownBy(() -> students.findCohorts(copy, "", 0, 1));
            assertThatIllegalStateException().isThrownBy(() -> students.findClasses(scope, "", 0, 1));
            assertThatIllegalStateException().isThrownBy(() -> students.findCohorts(expired, "", 0, 1));
            assertThat(students.findCohorts(scope, "", 0, 1).items()).isEmpty();
        });
    }

    @Test
    void rejectsUnknownSourceForeignOrAbsentSemestersAndOmitsForeignRowsOnAllJoins() {
        tx.executeWithoutResult(status -> {
            var ctx = gate.acquireVerifiedSnapshotGate(RESOURCES);
            status.setRollbackOnly();
            long other = insert("dbo.he_thong_ngoai(ma)", key());
            long legacy = insert("dbo.hoc_ky(ma)", key());
            long foreign = insert("dbo.hoc_ky(ma, he_thong_nguon_id)", key(), other);
            long absent = insert("dbo.hoc_ky(ma, he_thong_nguon_id, dang_hien_dien_nguon)", key(), source, false);
            for (long id : List.of(legacy, foreign, absent)) {
                assertThatIllegalArgumentException().isThrownBy(() -> students.select(ctx, all(id)));
            }
            long semester = insert("dbo.hoc_ky(ma, he_thong_nguon_id)", key(), source);
            long otherClass = insert("dbo.lop_sinh_hoat(ma, he_thong_nguon_id)", key(), other);
            long student = student(otherClass);
            long ghost = student(null);
            jdbc.update("UPDATE dbo.sinh_vien SET he_thong_nguon_id = ? WHERE id = ?", other, ghost);
            load(student, semester, 7, other);
            assertThat(students.select(ctx, all(semester))).singleElement().satisfies(item -> {
                assertThat(item.studentId()).isEqualTo(student);
                assertThat(item.classification().academic()).isEqualTo(AcademicLoadStatus.MISSING);
                assertThat(item.classification().placement()).isEqualTo(ClassStatus.NO_TRAINING_CLASS);
            });
        });
    }

    @Test
    void previewGroupsAllPagesAndNarrowSelectionUsesTheSameScopeBeforeAndAfterExclusions() {
        tx.executeWithoutResult(status -> {
            var ctx = gate.acquireVerifiedSnapshotGate(RESOURCES);
            status.setRollbackOnly();
            long semester = insert("dbo.hoc_ky(ma, he_thong_nguon_id)", key(), source);
            long unit = insert("dbo.don_vi(ma, he_thong_nguon_id)", key(), source);
            long original = trainingClass(null, "");
            long combined = trainingClass(unit, "1");
            long second = trainingClass(unit, "1");
            long a = student(original);
            long b = student(original);
            long c = student(original);
            long d = student(original);
            long e = student(original);
            long f = student(null);
            long cohort = insert("dbo.khoa_hoc(ma, he_thong_nguon_id)", key(), source);
            long program = insert("dbo.chuong_trinh_dao_tao(ma, he_thong_nguon_id, loai_ctdt_nguon)", key(), source, "CN");
            jdbc.update("UPDATE dbo.sinh_vien SET khoa_hoc_hien_tai_id = ?, chuong_trinh_hien_tai_id = ? WHERE id = ?", cohort, program, a);
            assign(a, semester, combined);
            assign(b, semester, combined);
            assign(b, semester, second);
            load(a, semester, 2, source);
            load(b, semester, -1, source);
            load(c, semester, 0, source);
            load(d, semester, null, source);
            load(e, semester, 1, source);
            load(e, semester, 2, source);

            var filter = new CandidateFilter(semester, null, null, null, null, null, Set.of(a, d), Set.of());
            var page = students.preview(ctx, filter, 0, 2);
            var selected = students.select(ctx, filter);
            assertThat(page.totalElements()).isEqualTo(6);
            assertThat(page.counts().values().stream().mapToLong(Long::longValue).sum()).isEqualTo(6);
            assertThat(selected).extracting(s -> s.classification().academic()).containsExactly(
                    AcademicLoadStatus.POSITIVE, AcademicLoadStatus.NEGATIVE, AcademicLoadStatus.ZERO,
                    AcademicLoadStatus.NULL, AcademicLoadStatus.MULTIPLE, AcademicLoadStatus.MISSING);
            assertThat(selected.getFirst().evaluationClassId()).isEqualTo(combined);
            assertThat(selected.get(1).classification().placement()).isEqualTo(ClassStatus.MULTIPLE_COMBINED);
            assertThat(selected.get(1).evaluationClassId()).isNull();
            assertThat(selected.get(2).classification().missingFaculty()).isTrue();
            assertThat(selected.get(3).classification().marked()).isTrue();
            assertThat(selected.get(5).studentId()).isEqualTo(f);
            for (int i = 0; i < 3; i++) {
                var next = students.preview(ctx, filter, i, 2);
                assertThat(next.counts()).isEqualTo(page.counts());
                assertThat(next.items()).extracting(StudentReferenceSource.Candidate::selection)
                        .isEqualTo(selected.subList(i * 2, i * 2 + 2));
            }
            var scoped = new CandidateFilter(semester, cohort, "CN", unit, Set.of(combined), Set.of(a, b),
                    Set.of(a), Set.of());
            assertThat(students.select(ctx, scoped)).containsExactly(selected.getFirst());
            var excluded = new CandidateFilter(semester, null, null, null, Set.of(combined), null, Set.of(), Set.of(a));
            assertThat(students.select(ctx, excluded)).isEmpty();
            assertThat(students.select(ctx, new CandidateFilter(semester, null, null, null, Set.of(), null,
                    Set.of(), Set.of()))).isEmpty();
            assertThat(students.select(ctx, new CandidateFilter(semester, null, null, null, null, Set.of(),
                    Set.of(), Set.of()))).isEmpty();
        });
    }

    @Test
    void filtersEachDimensionIndependentlyWhileKeepingAnomaliesOfAnAssignedStudent() {
        tx.executeWithoutResult(status -> {
            var ctx = gate.acquireVerifiedSnapshotGate(RESOURCES);
            status.setRollbackOnly();
            long semester = insert("dbo.hoc_ky(ma, he_thong_nguon_id)", key(), source);
            long first = insert("dbo.don_vi(ma, he_thong_nguon_id)", key(), source);
            long second = insert("dbo.don_vi(ma, he_thong_nguon_id)", key(), source);
            long cohort = insert("dbo.khoa_hoc(ma, he_thong_nguon_id)", key(), source);
            long program = insert("dbo.chuong_trinh_dao_tao(ma, he_thong_nguon_id, loai_ctdt_nguon)", key(), source, "CN");
            long original = trainingClass(second, "0");
            long combined = trainingClass(first, "1");
            long gone = trainingClass(second, "1");
            long a = student(original);
            long b = student(original);
            long withoutOriginal = student(null);
            assign(a, semester, combined);
            assign(a, semester, gone);
            assign(withoutOriginal, semester, combined);
            jdbc.update("UPDATE dbo.lop_sinh_hoat SET dang_hien_dien_nguon=0 WHERE id=?", gone);
            jdbc.update("UPDATE dbo.sinh_vien SET khoa_hoc_hien_tai_id = ?, chuong_trinh_hien_tai_id = ?"
                    + " WHERE he_thong_nguon_id = ?", cohort, program, source);

            var faculty = new CandidateFilter(semester, null, null, first, null, null, Set.of(), Set.of());
            var page = students.preview(ctx, faculty, 0, 10);
            var selection = students.select(ctx, faculty);
            assertThat(page.items()).extracting(StudentReferenceSource.Candidate::selection).isEqualTo(selection);
            assertThat(selection).extracting(StudentReferenceSource.Selection::studentId).containsExactly(a, withoutOriginal);
            assertThat(page.counts()).hasSize(2);
            assertThat(selection.getFirst().classification().missingTrainingClass()).isFalse();
            assertThat(selection.getLast().classification().missingTrainingClass()).isTrue();
            assertThat(selection.getLast().evaluationClassId()).isEqualTo(combined);

            for (var mismatch : List.of(
                    new CandidateFilter(semester, cohort + 1, null, null, null, null, Set.of(), Set.of()),
                    new CandidateFilter(semester, null, "KS", null, null, null, Set.of(), Set.of()))) {
                assertThat(students.select(ctx, mismatch)).isEmpty();
                assertThat(students.preview(ctx, mismatch, 0, 10).totalElements()).isZero();
            }
            var individual = new CandidateFilter(semester, null, null, null, null, Set.of(b), Set.of(), Set.of());
            assertThat(students.select(ctx, individual)).extracting(StudentReferenceSource.Selection::studentId)
                    .containsExactly(b);
        });
    }

    @Test
    void reportsNonLeadershipIncludingNullAndUnknownCodesAndSkipsInactiveStaff() {
        tx.executeWithoutResult(status -> {
            var ctx = gate.acquireVerifiedSnapshotGate(RESOURCES);
            status.setRollbackOnly();
            var staff = new JdbcStaffReferenceRepository(jdbc);
            long unit = insert("dbo.don_vi(ma, he_thong_nguon_id)", key(), source);
            for (String code : new String[] {"CV1209", "CV1210", "OTHER", null}) {
                insert("dbo.can_bo(ma_cb, ho_ten, he_thong_nguon_id, ma_chuc_vu_nguon, don_vi_nguon_id)",
                        key(), "Person", source, code, unit);
            }
            insert("dbo.can_bo(ma_cb, ho_ten, he_thong_nguon_id, dang_hien_dien_nguon, don_vi_nguon_id)",
                    key(), "Absent", source, false, unit);
            assertThat(staff.findServingStaff(ctx, Set.of(unit), Set.of())).isEmpty();
            assertThat(staff.findServingStaff(ctx, Set.of(unit), Set.of(FacultyPosition.NONE)))
                    .hasSize(2).allMatch(s -> s.position() == FacultyPosition.NONE);
        });
    }

    @Test
    void attachedIdentitiesRemainAvailableDuringSyncAfterMovesRetirementAndSourceAbsence() throws SQLException {
        try (var writer = jdbc.getDataSource().getConnection()) {
            writer.setAutoCommit(false);
            SyncLockProtocol.acquireReadGateExclusive(writer, source, 500);
            tx.executeWithoutResult(status -> {
                status.setRollbackOnly();
                long unit = insert("dbo.don_vi(ma, he_thong_nguon_id, dang_hien_dien_nguon)", key(), source, false);
                long original = trainingClass(unit, "0");
                long student = student(original);
                long assigned = student(original);
                long evaluation = trainingClass(unit, "1");
                long term = insert("dbo.hoc_ky(ma, he_thong_nguon_id)", key(), source);
                assign(assigned, term, evaluation);
                jdbc.update("UPDATE dbo.sinh_vien SET dang_hien_dien_nguon = 0 WHERE id = ?", assigned);
                long person = insert("dbo.can_bo(ma_cb, ho_ten, he_thong_nguon_id, huu_tri_nguon,"
                        + " dang_hien_dien_nguon)", key(), "Retired", source, "1", false);
                jdbc.update("UPDATE dbo.sinh_vien SET dang_hien_dien_nguon = 0, lop_hien_tai_id = NULL,"
                        + " ho_ten = N'New name' WHERE id = ?", student);
                jdbc.update("UPDATE dbo.lop_sinh_hoat SET dang_hien_dien_nguon = 0, khoa_quan_ly_id = NULL"
                        + " WHERE id = ?", original);

                var staff = new JdbcStaffReferenceRepository(jdbc);
                var identities = students.studentIdentities(Set.of(student, assigned));
                assertThat(identities.get(student).fullName()).isEqualTo("New name");
                assertThat(identities.get(student).trainingClassId()).isNull();
                assertThat(identities.get(assigned).trainingClassId()).isEqualTo(original).isNotEqualTo(evaluation);
                assertThat(students.classIdentities(Set.of(original, evaluation))).containsOnlyKeys(original, evaluation);
                assertThat(students.unitIdentities(Set.of(unit))).containsOnlyKeys(unit);
                assertThat(staff.staffIdentities(Set.of(person)).get(person).fullName()).isEqualTo("Retired");
            });
            writer.rollback();
        }
    }

    @Test
    void multiUnitAndAssignmentQueriesRequireEveryCurrentParentAndFilterIneligibleStaff() {
        tx.executeWithoutResult(status -> {
            var ctx = gate.acquireVerifiedSnapshotGate(RESOURCES);
            status.setRollbackOnly();
            var staff = new JdbcStaffReferenceRepository(jdbc);
            long other = insert("dbo.he_thong_ngoai(ma)", key());
            long term = insert("dbo.hoc_ky(ma, he_thong_nguon_id)", key(), source);
            long u = insert("dbo.don_vi(ma, he_thong_nguon_id)", key(), source);
            long v = insert("dbo.don_vi(ma, he_thong_nguon_id)", key(), source);
            long cl = trainingClass(u, "0");
            String person = "dbo.can_bo(ma_cb,ho_ten,he_thong_nguon_id,don_vi_nguon_id,huu_tri_nguon,"
                    + "ma_bo_phan_nguon,dang_hien_dien_nguon,ma_chuc_vu_nguon)";
            String advisor = "dbo.phan_cong_co_van_lop(he_thong_nguon_id,hoc_ky_id,lop_id,can_bo_chu_nhiem_id,dang_hien_dien_nguon)";
            String officer = "dbo.phan_cong_lop(he_thong_nguon_id,ma_dinh_danh_ben_ngoai,hoc_ky_id,lop_id,"
                    + "sinh_vien_id,ma_chuc_vu_nguon,dang_hien_dien_nguon)";
            long first = insert(person, key(), "A", source, u, null, null, true, "CV1209");
            long second = insert(person, key(), "B", source, v, "0", "101", true, "CV1209");
            for (long id : List.of(insert(person, key(), "retired", source, u, "1", null, true, "CV1209"),
                    insert(person, key(), "excluded", source, u, null, "990", true, "CV1209"),
                    insert(person, key(), "absent", source, u, null, null, false, "CV1209"),
                    insert(person, key(), "foreign", other, u, null, null, true, "CV1209"))) {
                insert(advisor, source, term, cl, id, true);
            }
            insert(advisor, other, term, cl, first, true);
            insert(advisor, source, term, cl, second, false);
            insert(officer, other, key(), term, cl, student(cl), "LT", true);
            insert(officer, source, key(), term, cl, student(cl), "LT", false);
            long absent = student(cl);
            long foreign = student(cl);
            jdbc.update("UPDATE dbo.sinh_vien SET dang_hien_dien_nguon=0 WHERE id=?", absent);
            jdbc.update("UPDATE dbo.sinh_vien SET he_thong_nguon_id=? WHERE id=?", other, foreign);
            insert(officer, source, key(), term, cl, absent, "LT", true);
            insert(officer, source, key(), term, cl, foreign, "LT", true);
            var classes = Set.of(cl);
            var positions = Set.of(FacultyPosition.TRUONG_KHOA);
            assertThat(staff.findServingStaff(ctx, Set.of(u, v), positions))
                    .extracting(p -> p.id()).containsExactlyInAnyOrder(first, second);
            assertThat(staff.findStaffByClassManagingUnit(ctx, cl, null)).extracting(p -> p.id()).containsExactly(first);
            assertThat(staff.findAssignedHomeroomTeachers(ctx, term, classes)).isEmpty();
            assertThat(students.findAssignedClassLeaders(ctx, term, classes)).isEmpty();
            insert(advisor, source, term, cl, first, true);
            long sv = student(cl);
            insert(officer, source, key(), term, cl, sv, "LT", true);
            assertThat(staff.findAssignedHomeroomTeachers(ctx, term, classes).get(cl)).extracting(p -> p.id()).containsExactly(first);
            assertThat(students.findAssignedClassLeaders(ctx, term, classes).get(cl)).containsExactly(sv);
            jdbc.update("UPDATE dbo.don_vi SET dang_hien_dien_nguon=0 WHERE id=?", u);
            assertThat(staff.findStaffByClassManagingUnit(ctx, cl, "")).isEmpty();
            assertThat(staff.findServingStaff(ctx, Set.of(u, v), positions)).extracting(p -> p.id()).containsExactly(second);
            assertThat(staff.findAssignedHomeroomTeachers(ctx, term, classes)).isEmpty();
            jdbc.update("UPDATE dbo.don_vi SET dang_hien_dien_nguon=1 WHERE id=?", u);
            for (String invalid : List.of("he_thong_nguon_id=" + other, "he_thong_nguon_id=" + source + ", dang_hien_dien_nguon=0")) {
                jdbc.update("UPDATE dbo.lop_sinh_hoat SET " + invalid + " WHERE id=?", cl);
                assertThat(staff.findStaffByClassManagingUnit(ctx, cl, "")).isEmpty();
                assertThat(staff.findAssignedHomeroomTeachers(ctx, term, classes)).isEmpty();
                assertThat(students.findAssignedClassLeaders(ctx, term, classes)).isEmpty();
            }
        });
    }

    @Test
    void leftJoinsPreserveStudentsButNeverProjectForeignOrAbsentDetails() {
        tx.executeWithoutResult(status -> {
            var ctx = gate.acquireVerifiedSnapshotGate(RESOURCES);
            status.setRollbackOnly();
            long other = insert("dbo.he_thong_ngoai(ma)", key());
            long term = insert("dbo.hoc_ky(ma, he_thong_nguon_id)", key(), source);
            for (long owner : List.of(source, other)) {
                boolean present = owner == other;
                long unit = insert("dbo.don_vi(ma,he_thong_nguon_id,dang_hien_dien_nguon)", key(), owner, present);
                long cl = trainingClass(unit, "0");
                long cohort = insert("dbo.khoa_hoc(ma,he_thong_nguon_id,dang_hien_dien_nguon)", key(), owner, present);
                long program = insert("dbo.chuong_trinh_dao_tao(ma,he_thong_nguon_id,dang_hien_dien_nguon,loai_ctdt_nguon)",
                        key(), owner, present, "CN");
                long sv = student(cl);
                jdbc.update("UPDATE dbo.sinh_vien SET khoa_hoc_hien_tai_id=?, chuong_trinh_hien_tai_id=? WHERE id=?",
                        cohort, program, sv);
                long combined = trainingClass(null, "1");
                assign(sv, term, combined);
                jdbc.update("UPDATE dbo.phan_lop_ren_luyen SET he_thong_nguon_id=?, dang_hien_dien_nguon=? WHERE sinh_vien_id=?", owner, present, sv);
                load(sv, term, 7, owner);
                jdbc.update("UPDATE dbo.du_lieu_hoc_vu_dong_bo SET dang_hien_dien_nguon=? WHERE sinh_vien_id=?", present, sv);
                var filter = new CandidateFilter(term, null, null, null, null, Set.of(sv), Set.of(), Set.of());
                var candidate = students.preview(ctx, filter, 0, 10).items().getFirst();
                assertThat(candidate.selection().evaluationClassId()).isEqualTo(cl);
                assertThat(candidate.selection().facultyId()).isNull();
                assertThat(candidate.cohortId()).isNull();
                assertThat(candidate.curriculumType()).isNull();
                assertThat(candidate.selection().classification().academic()).isEqualTo(AcademicLoadStatus.MISSING);
                jdbc.update("UPDATE dbo.lop_sinh_hoat SET he_thong_nguon_id=?,dang_hien_dien_nguon=? WHERE id=?",owner,present,cl);
                assertThat(students.preview(ctx, filter, 0, 10).items().getFirst().trainingClassId()).isNull();
                jdbc.update("UPDATE dbo.sinh_vien SET dang_hien_dien_nguon=0 WHERE id=?", sv);
                assertThat(students.preview(ctx, filter, 0, 10).items()).isEmpty();
                assertThat(students.select(ctx, filter)).isEmpty();
            }
        });
    }

    @Test
    void rejectedGateReleasesOnlyTheAcquisitionThatFailedInsideTheCallersTransaction() throws Exception {
        try (var writer = jdbc.getDataSource().getConnection()) {
            writer.setAutoCommit(false);
            tx.executeWithoutResult(status -> {
                assertThatThrownBy(() -> gate.acquireVerifiedSnapshotGate(Set.of("courses")))
                        .isInstanceOf(ReadUnavailable.class);
                assertThatCode(() -> {
                    SyncLockProtocol.acquireReadGateExclusive(writer, source, 1000);
                    writer.rollback();
                }).doesNotThrowAnyException();
                gate.acquireVerifiedSnapshotGate(RESOURCES);
                assertThatThrownBy(() -> gate.acquireVerifiedSnapshotGate(Set.of("courses")))
                        .isInstanceOf(ReadUnavailable.class);
                assertThatThrownBy(() -> SyncLockProtocol.acquireReadGateExclusive(writer, source, 100))
                        .isInstanceOf(SyncErrors.SyncException.class);
            });
            writer.rollback();
        }
    }

    @Test
    void historicalIdentityReadsRequireATransactionEvenWithEmptyInputs() {
        var staff = new JdbcStaffReferenceRepository(jdbc);
        assertThatIllegalStateException().isThrownBy(() -> students.studentIdentities(Set.of(1L)));
        assertThatIllegalStateException().isThrownBy(() -> students.classIdentities(Set.of()));
        assertThatIllegalStateException().isThrownBy(() -> students.unitIdentities(Set.of(1L)));
        assertThatIllegalStateException().isThrownBy(() -> staff.staffIdentities(Set.of()));
    }

    @Test
    void validatesIdsAndShortCircuitsEmptyScopesBeforeLookingUpTheSemester() {
        tx.executeWithoutResult(status -> {
            var ctx = gate.acquireVerifiedSnapshotGate(RESOURCES);
            var staff = new JdbcStaffReferenceRepository(jdbc);
            long missing = Long.MAX_VALUE;
            assertThat(staff.findServingStaff(ctx, Set.of(), Set.of(FacultyPosition.NONE))).isEmpty();
            assertThat(staff.findAssignedHomeroomTeachers(ctx, missing, Set.of())).isEmpty();
            assertThat(students.findAssignedClassLeaders(ctx, missing, Set.of())).isEmpty();
            assertThat(students.findClassFacts(ctx, missing, List.of())).isEmpty();
            assertThat(students.findStudents(ctx, missing, List.of())).isEmpty();
            assertThat(students.findManagingUnitsForClasses(ctx, List.of())).isEmpty();
            assertThat(students.studentIdentities(Set.of())).isEmpty();
            assertThat(staff.staffIdentities(Set.of())).isEmpty();
            var empty = new CandidateFilter(missing, null, null, null, Set.of(), null, Set.of(), Set.of());
            assertThat(students.select(ctx, empty)).isEmpty();
            assertThat(students.preview(ctx, empty, 0, 5).totalElements()).isZero();
            assertThatIllegalArgumentException().isThrownBy(() -> students.select(ctx, null));
            assertThatIllegalArgumentException().isThrownBy(() -> students.preview(ctx, null, 0, 5));
            assertThatIllegalArgumentException().isThrownBy(() -> staff.findServingStaff(ctx, null, Set.of()));
            assertThatIllegalArgumentException().isThrownBy(() -> staff.findServingStaff(ctx, Set.of(), null));
            assertThatIllegalArgumentException().isThrownBy(() -> staff.findAssignedHomeroomTeachers(ctx, 0, Set.of()));
            assertThatIllegalArgumentException().isThrownBy(() -> staff.findStaffByClassManagingUnit(ctx, -1, ""));
            assertThatIllegalArgumentException().isThrownBy(() -> students.findAssignedClassLeaders(ctx, 1, null));
            assertThatIllegalArgumentException().isThrownBy(() -> students.findAssignedClassLeaders(ctx, 1, Set.of(0L)));
            assertThatIllegalArgumentException().isThrownBy(() -> students.findClassRosterCandidates(ctx, 1, 0));
            assertThatIllegalArgumentException().isThrownBy(() -> students.semesterStatus(ctx, -1));
            assertThatIllegalArgumentException().isThrownBy(() -> students.classIdentities(null));
            assertThatIllegalArgumentException().isThrownBy(() -> staff.staffIdentities(Set.of(-1L)));
        });
    }

    @Test
    void foundationScholarshipPortsPreserveNullVsZeroAbsentFilteringAndDirectNationalMajor() throws Exception {
        var ds = jdbc.getDataSource();
        var store = new DurableSyncStore(ds, SyncTargetTestDatabase.DATABASE_NAME, INSTANCE, 5000);
        String tag = shortId();
        long sourceId = insertActiveSource(jdbc, "SYNC08B3-" + tag);
        UUID epoch = UUID.randomUUID();

        applyFull(store, sourceId, "units", epoch, 10L);
        applyFull(store, sourceId, "ethnicities", epoch, 10L);
        applyFull(store, sourceId, "nationalities", epoch, 10L);
        applyFull(store, sourceId, "localities", epoch, 10L);
        applyFull(store, sourceId, "plans", epoch, 10L,
                upsertItem(71001L, null, emptyData("plans").put("code", "HK08B3-" + tag).put("name", "HK1 25-26")));
        applyFull(store, sourceId, "cohorts", epoch, 10L,
                upsertItem(72001L, null, emptyData("cohorts").put("code", "K22-" + tag)));
        applyFull(store, sourceId, "national-majors", epoch, 10L,
                upsertItem(73001L, null, emptyData("national-majors").put("code", "7480201-" + tag).put("name", "CNTT")));
        applyFull(store, sourceId, "programs", epoch, 10L,
                upsertItem(74001L, null, emptyData("programs")
                        .put("code", "CT-DIRECT-" + tag).put("name", "CT Direct")
                        .put("national_major_source_id", "73001").put("curriculum_type", "CN").put("start_plan_source_id", "71001")),
                upsertItem(74002L, null, emptyData("programs")
                        .put("code", "CT-NULLQG-" + tag).put("name", "CT Null Major")
                        .put("curriculum_type", "KS").put("start_plan_source_id", "71001")));
        applyFull(store, sourceId, "classes", epoch, 10L);
        applyFull(store, sourceId, "students", epoch, 10L,
                upsertItem(75001L, null, emptyData("students")
                        .put("student_code", "SV08B3-1-" + tag).put("full_name", "SV Null Avg")),
                upsertItem(75002L, null, emptyData("students")
                        .put("student_code", "SV08B3-2-" + tag).put("full_name", "SV Zero Avg + Dup")),
                upsertItem(75003L, null, emptyData("students")
                        .put("student_code", "SV08B3-3-" + tag).put("full_name", "SV Absent Academic")),
                upsertItem(75004L, null, emptyData("students")
                        .put("student_code", "SV08B3-4-" + tag).put("full_name", "SV Current Program Only")
                        .put("program_source_id", "74001")),
                upsertItem(75005L, null, emptyData("students")
                        .put("student_code", "SV08B3-5-" + tag).put("full_name", "SV Null Academic Program")
                        .put("program_source_id", "74001")));
        applyFull(store, sourceId, "academic-results", epoch, 10L,
                upsertItem(76001L, null, emptyData("academic-results")
                        .put("plan_source_id", "71001").put("program_source_id", "74001").put("student_source_id", "75001")),
                upsertItem(76002L, null, emptyData("academic-results")
                        .put("plan_source_id", "71001").put("program_source_id", "74001").put("student_source_id", "75002")
                        .put("scholarship_average", "0.00").put("conduct_score_source", "85")),
                upsertItem(76003L, null, emptyData("academic-results")
                        .put("plan_source_id", "71001").put("program_source_id", "74001").put("student_source_id", "75002")
                        .put("scholarship_average", "8.50").put("conduct_score_source", "90")),
                upsertItem(76004L, null, emptyData("academic-results")
                        .put("plan_source_id", "71001").put("program_source_id", "74001").put("student_source_id", "75003")
                        .put("scholarship_average", "9.00")),
                upsertItem(76005L, null, emptyData("academic-results")
                        .put("plan_source_id", "71001").put("student_source_id", "75005")
                        .put("scholarship_average", "8.75")));
        applyIncremental(store, sourceId, "academic-results", epoch, 10L, 11L, deleteItem(76004L, 11L));

        long termId = localId(jdbc, "hoc_ky", sourceId, "71001");
        long majorId = localId(jdbc, "nganh_quoc_gia", sourceId, "73001");
        long progDirectId = localId(jdbc, "chuong_trinh_dao_tao", sourceId, "74001");
        long progNullMajorId = localId(jdbc, "chuong_trinh_dao_tao", sourceId, "74002");
        long sv1Id = localId(jdbc, "sinh_vien", sourceId, "75001");
        long sv2Id = localId(jdbc, "sinh_vien", sourceId, "75002");
        long sv3Id = localId(jdbc, "sinh_vien", sourceId, "75003");
        long sv4Id = localId(jdbc, "sinh_vien", sourceId, "75004");
        long sv5Id = localId(jdbc, "sinh_vien", sourceId, "75005");
        assertThat(jdbc.queryForObject("SELECT chuong_trinh_hien_tai_id FROM dbo.sinh_vien WHERE id = ?", Long.class, sv4Id))
                .isEqualTo(progDirectId);
        assertThat(jdbc.queryForObject("SELECT chuong_trinh_hien_tai_id FROM dbo.sinh_vien WHERE id = ?", Long.class, sv5Id))
                .isEqualTo(progDirectId);

        var groupCatalog = new NhomCtdtDanhMucRepository(jdbc, JSON);
        var periodSource = new HocVuHocBongTheoKyRepository(jdbc, JSON);

        tx.executeWithoutResult(status -> {
            var catalog = groupCatalog.doc();
            assertThat(catalog.majors()).filteredOn(m -> m.id() == majorId).singleElement()
                    .satisfies(m -> assertThat(m.facultyId()).isNull());
            assertThat(catalog.programmes()).filteredOn(p -> p.id() == progDirectId).singleElement()
                    .satisfies(p -> assertThat(p.nationalMajorId()).isEqualTo(majorId));
            assertThat(catalog.programmes()).filteredOn(p -> p.id() == progNullMajorId).singleElement()
                    .satisfies(p -> assertThat(p.nationalMajorId()).isNull());

            var data = periodSource.doc(termId, List.of(progDirectId));
            assertThat(data.sinhVien()).extracting(HocVuHocBongTheoKySource.SinhVien::id)
                    .containsExactly(sv1Id, sv2Id)
                    .doesNotContain(sv3Id, sv4Id, sv5Id);
            assertThat(data.hocVu()).hasSize(3);
            assertThat(data.thanhVien()).hasSize(3);
            assertThat(data.thanhVien()).extracting(HocVuHocBongTheoKySource.ThanhVien::sinhVienId)
                    .containsExactly(sv1Id, sv2Id, sv2Id);
            assertThat(data.thanhVien()).allSatisfy(tv -> assertThat(tv.chuongTrinhId()).isEqualTo(progDirectId));
            assertThat(data.hocVu()).filteredOn(h -> h.hocVu().sinhVienId() == sv1Id).singleElement()
                    .satisfies(h -> {
                        assertThat(h.hocVu().diemTrungBinhHocBong()).isNull();
                        assertThat(h.duDieuKienTotNghiep()).isNull();
                    });
            assertThat(data.hocVu()).filteredOn(h -> h.hocVu().sinhVienId() == sv2Id)
                    .hasSize(2)
                    .anySatisfy(h -> assertThat(h.hocVu().diemTrungBinhHocBong()).isEqualByComparingTo("0"));
            assertThat(data.hocPhi()).isEmpty();

            var page1 = periodSource.docTrang(termId, List.of(progDirectId), 0, 1);
            assertThat(page1.sinhVienIds()).containsExactly(sv1Id);
            assertThat(page1.nextAfterStudentId()).isEqualTo(sv1Id);
            var page2 = periodSource.docTrang(termId, List.of(progDirectId), sv1Id, 1);
            assertThat(page2.sinhVienIds()).containsExactly(sv2Id);
            var splitPage = periodSource.docTrangHocPhiTach(termId, List.of(progDirectId), 0, 2);
            assertThat(splitPage.sinhVienIds()).containsExactly(sv1Id, sv2Id);
            assertThat(splitPage.duLieu().hocPhi()).isEmpty();
            assertThat(splitPage.duLieu().phienDuLieu()).isNotBlank().isNotEqualTo(data.phienDuLieu());
        });
    }

    @Test
    void unifiedStaffExternalIdLookupInFoundationRepositoryExcludesNullAndEmptyRows() {
        String tag = shortId();
        String sourceCode = "DAOTAO-G4-" + tag;
        long sourceId = insertActiveSource(jdbc, sourceCode);

        jdbc.update("""
                INSERT dbo.can_bo(he_thong_nguon_id, ma_cb, ho_ten, ma_dinh_danh_ben_ngoai)
                VALUES (?, ?, N'Can bo dong bo 1', N'EXT-SYNCED-1'),
                       (?, ?, N'Can bo dong bo 2', N'EXT-SYNCED-2'),
                       (?, ?, N'Can bo thieu ma', NULL),
                       (?, ?, N'Can bo rong', N'')
                """,
                sourceId, "G4-1-" + tag,
                sourceId, "G4-2-" + tag,
                sourceId, "G4-3-" + tag,
                sourceId, "G4-4-" + tag);

        var repo = new FoundationRepository(null, jdbc);
        var page = repo.profileChoices("staff", "G4-", Set.of(sourceCode), 0, 20, 0);

        assertThat(page.totalElements()).isEqualTo(2L);
        assertThat(page.items()).extracting(m -> m.get("code") + "->" + m.get("sourceId"))
                .containsExactly("G4-1-" + tag + "->EXT-SYNCED-1", "G4-2-" + tag + "->EXT-SYNCED-2");
    }

    private void unavailable(FoundationSyncReadPort port, Set<String> resources, String reason) {
        assertThatThrownBy(() -> tx.execute(status -> port.acquireVerifiedSnapshotGate(resources)))
                .isInstanceOfSatisfying(ReadUnavailable.class, error -> {
                    assertThat(error.httpStatus()).isEqualTo(503);
                    assertThat(error.errorCode()).isEqualTo(reason);
                });
    }

    private static CandidateFilter all(long semester) {
        return new CandidateFilter(semester, null, null, null, null, null, Set.of(), Set.of());
    }

    private long student(Long classId) {
        return insert("dbo.sinh_vien(he_thong_nguon_id, mssv, ho_ten, lop_hien_tai_id)", source, key(), "Name", classId);
    }

    private long trainingClass(Long unit, String flag) {
        return insert("dbo.lop_sinh_hoat(he_thong_nguon_id, ma, khoa_quan_ly_id, lop_ghep_nguon)",
                source, key(), unit, flag);
    }

    private void assign(long student, long semester, long classId) {
        jdbc.update("""
                INSERT dbo.phan_lop_ren_luyen(he_thong_nguon_id, ma_dinh_danh_ben_ngoai, hoc_ky_id,
                                             sinh_vien_id, lop_ren_luyen_id)
                VALUES (?, ?, ?, ?, ?)
                """, source, key(), semester, student, classId);
    }

    private void load(long student, long semester, Integer amount, long owner) {
        jdbc.update("""
                INSERT dbo.du_lieu_hoc_vu_dong_bo(he_thong_nguon_id, sinh_vien_id, hoc_ky_id, hp_dang_ky)
                VALUES (?, ?, ?, ?)
                """, owner, student, semester, amount);
    }

    private long insert(String columns, Object... params) {
        String placeholders = String.join(",", Collections.nCopies(params.length, "?"));
        return jdbc.queryForObject("INSERT " + columns + " OUTPUT INSERTED.id VALUES (" + placeholders + ")",
                Long.class, params);
    }

    private static String key() {
        return "S06-" + UUID.randomUUID();
    }
}

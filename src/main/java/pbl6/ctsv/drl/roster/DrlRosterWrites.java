package pbl6.ctsv.drl.roster;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.PreparedStatementCreator;

/** Writes roster rows under the round lock held by the application service. */
final class DrlRosterWrites {
    record Enrollment(long studentId, long evaluationClassId, long facultyId) {}

    record NewFaculty(long facultyId, Long representativeStaffId) {}

    record NewClass(long evaluationClassId, long facultyId, Long leaderStudentId, Long advisorStaffId) {}

    record StoredFaculty(long facultyRoundId, Long representativeStaffId) {}

    record StoredClass(long classRoundId, long facultyId, Long leaderStudentId,
                       Long advisorStaffId, boolean locked) {}

    record ExistingScopes(Map<Long, StoredFaculty> faculties, Map<Long, StoredClass> classes) {}

    private record BallotInsert(long studentId, long evaluationClassId, long facultyId,
                                DrlRosterSelection.Metadata metadata) {}

    private record ClassPath(long evaluationClassId, long facultyId) {}

    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;

    DrlRosterWrites(JdbcTemplate jdbc, ObjectMapper mapper) {
        this.jdbc = jdbc;
        this.mapper = mapper;
    }

    ExistingScopes existingScopes(long roundId) {
        return jdbc.query("""
                SELECT k.ID, k.KhoaID, k.DaiDienKhoaID, l.ID, l.LopID, l.LopTruongID, l.GVCNID,
                       CONVERT(bit, CASE WHEN l.NgayChotLop IS NOT NULL OR l.NgayLapHoSo IS NOT NULL
                          OR (d.TrangThai=0 AND (l.XacNhanGVCN=1 OR l.NgayGuiKhoa IS NOT NULL
                              OR l.NgayXNCTSV IS NOT NULL OR k.NgayGuiCTSV IS NOT NULL
                              OR EXISTS (SELECT 1 FROM dbo.RLHopLop h WHERE h.LopDotID=l.ID)
                              OR EXISTS (SELECT 1 FROM dbo.RLVanBanKy v WHERE v.LopDotID=l.ID)))
                          THEN 1 ELSE 0 END)
                FROM dbo.RLKhoaDot k JOIN dbo.RLDot d ON d.ID=k.DotID
                LEFT JOIN dbo.RLLopDot l ON l.KhoaDotID = k.ID
                WHERE k.DotID = ?
                """, rows -> {
            var faculties = new HashMap<Long, StoredFaculty>();
            var classes = new HashMap<Long, StoredClass>();
            while (rows.next()) {
                long facultyId = rows.getLong(2);
                faculties.putIfAbsent(facultyId, new StoredFaculty(rows.getLong(1),
                        rows.getObject(3, Long.class)));
                long classRoundId = rows.getLong(4);
                if (!rows.wasNull()) {
                    long evaluationClassId = rows.getLong(5);
                    classes.put(evaluationClassId, new StoredClass(classRoundId, facultyId,
                            rows.getObject(6, Long.class), rows.getObject(7, Long.class), rows.getBoolean(8)));
                }
            }
            return new ExistingScopes(Map.copyOf(faculties), Map.copyOf(classes));
        }, roundId);
    }

    void apply(long roundId, List<Enrollment> students, Map<Long, DrlRosterSelection.Metadata> metadata,
               List<NewFaculty> faculties, List<NewClass> classes, DrlRosterEditPlan plan, Runnable beforeBallots) {
        var paths = new LinkedHashSet<ClassPath>();
        students.forEach(student -> paths.add(new ClassPath(student.evaluationClassId(), student.facultyId())));
        if (plan != null) {
            plan.removed().forEach(row -> paths.add(new ClassPath(row.evaluationClassId(), row.facultyId())));
        }
        if (paths.isEmpty()) {
            return;
        }
        var facultyIds = paths.stream().map(ClassPath::facultyId).distinct().toList();
        lockExistingFaculties(roundId, json(facultyIds));
        if (!faculties.isEmpty()) {
            int inserted = jdbc.update("""
                    INSERT dbo.RLKhoaDot (DotID, KhoaID, DaiDienKhoaID)
                    SELECT ?, f.facultyId, f.representativeStaffId
                    FROM OPENJSON(CAST(? AS nvarchar(max)))
                    WITH (facultyId bigint, representativeStaffId bigint) f
                    """, roundId, json(faculties));
            requireCount(inserted, faculties.size(), "faculty rounds");
        }

        lockExistingClasses(roundId, json(List.copyOf(paths)));
        if (!classes.isEmpty()) {
            int inserted = jdbc.update("""
                    INSERT dbo.RLLopDot (KhoaDotID, LopID, LopTruongID, GVCNID)
                    SELECT k.ID, l.evaluationClassId, l.leaderStudentId, l.advisorStaffId
                    FROM OPENJSON(CAST(? AS nvarchar(max)))
                    WITH (evaluationClassId bigint, facultyId bigint, leaderStudentId bigint, advisorStaffId bigint) l
                    JOIN dbo.RLKhoaDot k ON k.DotID = ? AND k.KhoaID = l.facultyId
                    """, json(classes), roundId);
            requireCount(inserted, classes.size(), "class rounds");
        }

        if (plan != null && !plan.removed().isEmpty()) {
            var ids = json(plan.removed().stream().map(DrlRosterEditPlan.RemovedBallot::ballotId).toList());
            lockRemovedBallots(roundId, ids);
            beforeBallots.run();
            remove(roundId, ids, plan);
        }
        if (!students.isEmpty()) {
            var rows = students.stream().map(s -> new BallotInsert(s.studentId(), s.evaluationClassId(),
                    s.facultyId(), metadata.get(s.studentId()))).toList();
            beforeBallots.run();
            int inserted = jdbc.update("""
                    INSERT dbo.RLPhieu (LopDotID, SinhVienID, LoaiLopGhep, KhoaHocID, MaKhoaHoc, HeDaoTao, LopDaoTaoID)
                    SELECT l.ID, s.studentId, s.combined, s.cohortId, s.cohortCode, s.curriculumType, s.trainingClassId
                    FROM OPENJSON(CAST(? AS nvarchar(max)))
                    WITH (studentId bigint, evaluationClassId bigint, facultyId bigint,
                          combined bit '$.metadata.combined', cohortId bigint '$.metadata.cohortId',
                          cohortCode nvarchar(128) '$.metadata.cohortCode', curriculumType nvarchar(16) '$.metadata.curriculumType',
                          trainingClassId bigint '$.metadata.trainingClassId') s
                    JOIN dbo.RLKhoaDot k ON k.DotID = ? AND k.KhoaID = s.facultyId
                    JOIN dbo.RLLopDot l ON l.KhoaDotID = k.ID AND l.LopID = s.evaluationClassId
                    """, json(rows), roundId);
            requireCount(inserted, students.size(), "ballots");
        }
    }

    private void remove(long roundId, String ids, DrlRosterEditPlan plan) {
        int removed = jdbc.update("""
                DELETE p FROM dbo.RLPhieu p
                JOIN OPENJSON(CAST(? AS nvarchar(max))) WITH (id bigint '$') r ON r.id=p.ID
                JOIN dbo.RLLopDot l ON l.ID=p.LopDotID
                JOIN dbo.RLKhoaDot k ON k.ID=l.KhoaDotID
                WHERE k.DotID=? AND p.XacNhanSV=0 AND p.XacNhanLop=0
                  AND l.NgayChotLop IS NULL AND l.NgayLapHoSo IS NULL
                """, ids, roundId);
        requireCount(removed, plan.removed().size(), "removed ballots");
        if (!plan.classes().isEmpty()) {
            int classes = jdbc.update("""
                    DELETE l FROM dbo.RLLopDot l
                    JOIN OPENJSON(CAST(? AS nvarchar(max))) WITH (id bigint '$') r ON r.id=l.ID
                    JOIN dbo.RLKhoaDot k ON k.ID=l.KhoaDotID
                    WHERE k.DotID=? AND NOT EXISTS(SELECT 1 FROM dbo.RLPhieu p WHERE p.LopDotID=l.ID)
                    """, json(plan.classes().stream().map(DrlRosterEditPlan.RemovedClass::classRoundId).toList()), roundId);
            requireCount(classes, plan.classes().size(), "removed classes");
        }
        if (!plan.faculties().isEmpty()) {
            int faculties = jdbc.update("""
                    DELETE k FROM dbo.RLKhoaDot k
                    JOIN OPENJSON(CAST(? AS nvarchar(max))) WITH (id bigint '$') r ON r.id=k.ID
                    WHERE k.DotID=? AND NOT EXISTS(SELECT 1 FROM dbo.RLLopDot l WHERE l.KhoaDotID=k.ID)
                    """, json(plan.faculties().stream().map(DrlRosterEditPlan.RemovedFaculty::facultyRoundId).toList()), roundId);
            requireCount(faculties, plan.faculties().size(), "removed faculties");
        }
    }

    private void lockRemovedBallots(long roundId, String ids) {
        executeScopeLock("""
                DECLARE @id bigint, @locked bigint;
                DECLARE rosterBallots CURSOR LOCAL FAST_FORWARD FOR
                    SELECT p.ID FROM OPENJSON(CAST(? AS nvarchar(max))) WITH (id bigint '$') r
                    JOIN dbo.RLPhieu p ON p.ID=r.id JOIN dbo.RLLopDot l ON l.ID=p.LopDotID
                    JOIN dbo.RLKhoaDot k ON k.ID=l.KhoaDotID WHERE k.DotID=? ORDER BY p.ID;
                OPEN rosterBallots;
                FETCH NEXT FROM rosterBallots INTO @id;
                WHILE @@FETCH_STATUS = 0
                BEGIN
                    SELECT @locked = ID FROM dbo.RLPhieu WITH (UPDLOCK, HOLDLOCK, ROWLOCK, INDEX(PK_RLPhieu))
                    WHERE ID = @id;
                    FETCH NEXT FROM rosterBallots INTO @id;
                END;
                CLOSE rosterBallots;
                DEALLOCATE rosterBallots;
                """, ids, roundId);
    }

    // Acquire point locks in primary-key order. ORDER BY on a join with UPDLOCK alone can sort
    // only after the reads, and other DRL writers can lock existing children while holding a shared round lock.
    private void lockExistingFaculties(long roundId, String facultyIds) {
        executeScopeLock("""
                DECLARE @id bigint, @locked bigint;
                DECLARE rosterFaculties CURSOR LOCAL FAST_FORWARD FOR
                    SELECT k.ID FROM OPENJSON(CAST(? AS nvarchar(max))) WITH (facultyId bigint '$') f
                    JOIN dbo.RLKhoaDot k ON k.DotID = ? AND k.KhoaID = f.facultyId
                    ORDER BY k.ID;
                OPEN rosterFaculties;
                FETCH NEXT FROM rosterFaculties INTO @id;
                WHILE @@FETCH_STATUS = 0
                BEGIN
                    SELECT @locked = ID FROM dbo.RLKhoaDot WITH (UPDLOCK, HOLDLOCK, ROWLOCK, INDEX(PK_RLKhoaDot))
                    WHERE ID = @id;
                    FETCH NEXT FROM rosterFaculties INTO @id;
                END;
                CLOSE rosterFaculties;
                DEALLOCATE rosterFaculties;
                """, facultyIds, roundId);
    }

    private void lockExistingClasses(long roundId, String paths) {
        executeScopeLock("""
                DECLARE @id bigint, @locked bigint;
                DECLARE rosterClasses CURSOR LOCAL FAST_FORWARD FOR
                    SELECT l.ID FROM OPENJSON(CAST(? AS nvarchar(max))) WITH (evaluationClassId bigint, facultyId bigint) p
                    JOIN dbo.RLKhoaDot k ON k.DotID = ? AND k.KhoaID = p.facultyId
                    JOIN dbo.RLLopDot l ON l.KhoaDotID = k.ID AND l.LopID = p.evaluationClassId
                    ORDER BY l.ID;
                OPEN rosterClasses;
                FETCH NEXT FROM rosterClasses INTO @id;
                WHILE @@FETCH_STATUS = 0
                BEGIN
                    SELECT @locked = ID FROM dbo.RLLopDot WITH (UPDLOCK, HOLDLOCK, ROWLOCK, INDEX(PK_RLLopDot))
                    WHERE ID = @id;
                    FETCH NEXT FROM rosterClasses INTO @id;
                END;
                CLOSE rosterClasses;
                DEALLOCATE rosterClasses;
                """, paths, roundId);
    }

    private void executeScopeLock(String sql, String scope, long roundId) {
        jdbc.execute((PreparedStatementCreator) connection -> {
            var statement = connection.prepareStatement(sql);
            statement.setNString(1, scope);
            statement.setLong(2, roundId);
            return statement;
        }, statement -> {
            statement.execute();
            return null;
        });
    }

    private static void requireCount(int inserted, int expected, String category) {
        if (inserted != expected) {
            throw new DataAccessResourceFailureException("Roster change did not affect all " + category);
        }
    }

    private String json(List<?> rows) {
        try {
            return mapper.writeValueAsString(rows);
        } catch (JsonProcessingException failure) {
            throw new IllegalStateException("Could not serialize the roster write set", failure);
        }
    }
}

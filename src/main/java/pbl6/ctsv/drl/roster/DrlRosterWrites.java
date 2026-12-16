package pbl6.ctsv.drl.roster;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.PreparedStatementCreator;

/** Appends roster rows under the round lock held by the application service. */
final class DrlRosterWrites {
    record Enrollment(long studentId, long evaluationClassId, long facultyId) {}

    record NewFaculty(long facultyId, Long representativeStaffId) {}

    record NewClass(long evaluationClassId, long facultyId, Long leaderStudentId, Long advisorStaffId) {}

    record StoredFaculty(long facultyRoundId, long facultyId, Long representativeStaffId) {}

    record StoredClass(long classRoundId, long evaluationClassId, long facultyId, Long leaderStudentId,
                       Long advisorStaffId, boolean locked) {}

    record ExistingScopes(Map<Long, StoredFaculty> faculties, Map<Long, StoredClass> classes) {}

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
                       CONVERT(bit, CASE WHEN l.NgayChotLop IS NOT NULL OR l.NgayLapHoSo IS NOT NULL THEN 1 ELSE 0 END)
                FROM dbo.RLKhoaDot k
                LEFT JOIN dbo.RLLopDot l ON l.KhoaDotID = k.ID
                WHERE k.DotID = ?
                """, rows -> {
            var faculties = new HashMap<Long, StoredFaculty>();
            var classes = new HashMap<Long, StoredClass>();
            while (rows.next()) {
                long facultyId = rows.getLong(2);
                faculties.putIfAbsent(facultyId, new StoredFaculty(rows.getLong(1), facultyId,
                        rows.getObject(3, Long.class)));
                long classRoundId = rows.getLong(4);
                if (!rows.wasNull()) {
                    long evaluationClassId = rows.getLong(5);
                    classes.put(evaluationClassId, new StoredClass(classRoundId, evaluationClassId, facultyId,
                            rows.getObject(6, Long.class), rows.getObject(7, Long.class), rows.getBoolean(8)));
                }
            }
            return new ExistingScopes(Map.copyOf(faculties), Map.copyOf(classes));
        }, roundId);
    }

    int append(long roundId, List<Enrollment> students, List<NewFaculty> faculties, List<NewClass> classes,
               Runnable beforeBallots) {
        if (students.isEmpty()) {
            return 0;
        }
        var paths = students.stream().map(student -> new ClassPath(student.evaluationClassId(), student.facultyId()))
                .distinct().toList();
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

        lockExistingClasses(roundId, json(paths));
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

        beforeBallots.run();
        int inserted = jdbc.update("""
                INSERT dbo.RLPhieu (LopDotID, SinhVienID)
                SELECT l.ID, s.studentId
                FROM OPENJSON(CAST(? AS nvarchar(max))) WITH (studentId bigint, evaluationClassId bigint, facultyId bigint) s
                JOIN dbo.RLKhoaDot k ON k.DotID = ? AND k.KhoaID = s.facultyId
                JOIN dbo.RLLopDot l ON l.KhoaDotID = k.ID AND l.LopID = s.evaluationClassId
                """, json(students), roundId);
        requireCount(inserted, students.size(), "ballots");
        return inserted;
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
            throw new DataAccessResourceFailureException("Roster insert did not write all " + category);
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

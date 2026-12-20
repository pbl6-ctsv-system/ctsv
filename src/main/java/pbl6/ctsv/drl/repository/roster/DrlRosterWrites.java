package pbl6.ctsv.drl.repository.roster;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import pbl6.ctsv.drl.dto.roster.DrlRosterRequest.Operation;
import pbl6.ctsv.drl.repository.DrlSqlSupport;
import pbl6.ctsv.shared.audit.AuditWriter;

/** Writes roster rows under the round lock held by the application service. */
public final class DrlRosterWrites {
    public record Metadata(Boolean combined, Long cohortId, String cohortCode, String curriculumType, Long trainingClassId) {}

    public record RemovedBallot(long ballotId, long studentId, long evaluationClassId, long facultyId) {}
    public record RemovedClass(long id, long classRoundId, Long leaderId, Long advisorId, String version) {}
    public record RemovedFaculty(long id, long facultyRoundId, Long representativeId, String version) {}

    public record Removals(List<RemovedBallot> removed, List<RemovedClass> classes, List<RemovedFaculty> faculties) {}

    public record StoredReceipt(String body, byte[] fingerprint) {}

    public record Enrollment(long studentId, long evaluationClassId, long facultyId) {}

    public record NewFaculty(long facultyId, Long representativeStaffId) {}

    public record NewClass(long evaluationClassId, long facultyId, Long leaderStudentId, Long advisorStaffId) {}

    private record BallotInsert(long studentId, long evaluationClassId, long facultyId,
                                Metadata metadata) {}

    private final AuditWriter audit = new AuditWriter();
    private final JdbcTemplate jdbc;
    private final ObjectMapper mapper;

    public DrlRosterWrites(JdbcTemplate jdbc, ObjectMapper mapper) {
        this.jdbc = jdbc;
        this.mapper = mapper;
    }

    public void lockCommand(long actor, long roundId, UUID key, Operation operation) {
        String prefix = operation == Operation.ADD_STUDENTS ? "drl:roster:add:" : "drl:roster:edit:";
        String resource = prefix + actor + ":" + roundId + ":" + key;
        DrlSqlSupport.acquireCommandLock(jdbc, DrlSqlSupport.LockProbe.ROSTER_RECEIPT, resource,
                "Could not lock the DRL roster command");
    }

    public Optional<StoredReceipt> findReceipt(long actor, long roundId, UUID key, Operation operation) {
        return jdbc.query("""
                SELECT PhanHoi, MaBamYeuCau FROM dbo.RLDanhSachXetBienNhan
                WHERE NguoiDungID = ? AND DotID = ? AND ThaoTac = ?
                  AND MaChongTrung = CONVERT(uniqueidentifier, ?)
                """, (row, index) -> new StoredReceipt(row.getString(1), row.getBytes(2)),
                actor, roundId, operation.name(), key.toString()).stream().findFirst();
    }

    public void record(long actor, long roundId, UUID key, Operation operation, byte[] digest, String body,
                       String studentIds, String committedAt, String reason, Map<String, String> details) {
        jdbc.execute((ConnectionCallback<Long>) connection -> audit.append(connection, actor, null, key,
                operation == Operation.ADD_STUDENTS ? "RL_THEM_DANH_SACH_XET" : "RL_SUA_DANH_SACH_XET",
                "RLDot", Long.toString(roundId), reason, details));
        jdbc.update("""
                INSERT dbo.RLDanhSachXetBienNhan
                    (NguoiDungID, DotID, ThaoTac, MaChongTrung, MaBamYeuCau, PhanHoi, SinhVienDaXacDinh, ThoiDiemTao)
                VALUES (?, ?, ?, CONVERT(uniqueidentifier, ?), ?, ?, ?, CONVERT(datetimeoffset(7), ?))
                """, actor, roundId, operation.name(), key.toString(), digest, body,
                studentIds, committedAt);
    }

    // Deadline edits hold a shared round lock and update one class before touching its ballots.
    // Only an OPEN append can overlap them. Lock the existing classes as a set before INSERT.
    public boolean lockOpenClasses(List<Long> classRoundIds) {
        int count = jdbc.queryForObject("""
                SELECT COUNT(*) FROM OPENJSON(CAST(? AS nvarchar(max))) WITH (id bigint '$') ids
                JOIN dbo.RLLopDot l WITH (UPDLOCK, INDEX(PK_RLLopDot)) ON l.ID = ids.id
                WHERE l.NgayChotLop IS NULL AND l.NgayLapHoSo IS NULL
                """, Integer.class, json(classRoundIds));
        return count == classRoundIds.size();
    }

    public void apply(long roundId, long semesterId, List<Enrollment> students, Map<Long, Metadata> metadata,
                      List<NewFaculty> faculties, List<NewClass> classes, Removals removals, Runnable beforeBallots) {
        if (!faculties.isEmpty()) {
            int inserted = jdbc.update("""
                    INSERT dbo.RLKhoaDot (DotID, KhoaID, DaiDienKhoaID)
                    SELECT ?, f.facultyId, f.representativeStaffId
                    FROM OPENJSON(CAST(? AS nvarchar(max)))
                    WITH (facultyId bigint, representativeStaffId bigint) f
                    """, roundId, json(faculties));
            requireCount(inserted, faculties.size(), "faculty rounds");
        }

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

        if (removals != null && !removals.removed().isEmpty()) {
            var ids = json(removals.removed().stream().map(RemovedBallot::ballotId).toList());
            beforeBallots.run();
            remove(roundId, ids, removals);
        }
        if (!students.isEmpty()) {
            var rows = students.stream().map(s -> new BallotInsert(s.studentId(), s.evaluationClassId(),
                    s.facultyId(), metadata.get(s.studentId()))).toList();
            beforeBallots.run();
            int inserted = jdbc.update("""
                    INSERT dbo.RLPhieu (HocKyID, LopDotID, SinhVienID, LoaiLopGhep, KhoaHocID, MaKhoaHoc, HeDaoTao, LopDaoTaoID)
                    SELECT ?, l.ID, s.studentId, s.combined, s.cohortId, s.cohortCode, s.curriculumType, s.trainingClassId
                    FROM OPENJSON(CAST(? AS nvarchar(max)))
                    WITH (studentId bigint, evaluationClassId bigint, facultyId bigint,
                          combined bit '$.metadata.combined', cohortId bigint '$.metadata.cohortId',
                          cohortCode nvarchar(128) '$.metadata.cohortCode', curriculumType nvarchar(16) '$.metadata.curriculumType',
                          trainingClassId bigint '$.metadata.trainingClassId') s
                    JOIN dbo.RLKhoaDot k ON k.DotID = ? AND k.KhoaID = s.facultyId
                    JOIN dbo.RLLopDot l ON l.KhoaDotID = k.ID AND l.LopID = s.evaluationClassId
                    """, semesterId, json(rows), roundId);
            requireCount(inserted, students.size(), "ballots");
        }
    }

    private void remove(long roundId, String ids, Removals removals) {
        // Drive the join from the requested IDs. The reverse plan reparsed OPENJSON for every ballot.
        int removed = jdbc.update("""
                DELETE p FROM OPENJSON(CAST(? AS nvarchar(max))) WITH (id bigint '$') r
                INNER LOOP JOIN dbo.RLPhieu p ON p.ID=r.id
                JOIN dbo.RLLopDot l ON l.ID=p.LopDotID
                JOIN dbo.RLKhoaDot k ON k.ID=l.KhoaDotID
                WHERE k.DotID=? AND p.XacNhanSV=0 AND p.XacNhanLop=0
                  AND l.NgayChotLop IS NULL AND l.NgayLapHoSo IS NULL
                """, ids, roundId);
        requireCount(removed, removals.removed().size(), "removed ballots");
        if (!removals.classes().isEmpty()) {
            int classes = jdbc.update("""
                    DELETE l FROM dbo.RLLopDot l
                    JOIN OPENJSON(CAST(? AS nvarchar(max))) WITH (id bigint '$') r ON r.id=l.ID
                    JOIN dbo.RLKhoaDot k ON k.ID=l.KhoaDotID
                    WHERE k.DotID=? AND NOT EXISTS(SELECT 1 FROM dbo.RLPhieu p WHERE p.LopDotID=l.ID)
                    """, json(removals.classes().stream().map(RemovedClass::classRoundId).toList()), roundId);
            requireCount(classes, removals.classes().size(), "removed classes");
        }
        if (!removals.faculties().isEmpty()) {
            int faculties = jdbc.update("""
                    DELETE k FROM dbo.RLKhoaDot k
                    JOIN OPENJSON(CAST(? AS nvarchar(max))) WITH (id bigint '$') r ON r.id=k.ID
                    WHERE k.DotID=? AND NOT EXISTS(SELECT 1 FROM dbo.RLLopDot l WHERE l.KhoaDotID=k.ID)
                    """, json(removals.faculties().stream().map(RemovedFaculty::facultyRoundId).toList()), roundId);
            requireCount(faculties, removals.faculties().size(), "removed faculties");
        }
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

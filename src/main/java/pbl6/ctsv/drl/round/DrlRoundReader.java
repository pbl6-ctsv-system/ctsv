package pbl6.ctsv.drl.round;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonUnwrapped;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.drl.round.DrlRoundAccess.ReadPermissions;
import pbl6.ctsv.drl.round.DrlRoundModels.Schedule;
import pbl6.ctsv.drl.support.DrlAccess;
import pbl6.ctsv.drl.support.DrlPaging;
import pbl6.ctsv.drl.support.DrlProblem;
import pbl6.ctsv.drl.support.DrlSqlSupport;
import pbl6.ctsv.drl.support.DrlView;
import pbl6.ctsv.drl.support.DrlWire;
import pbl6.ctsv.drl.support.DrlWire.RoundStatus;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.foundation.api.FoundationSyncReadPort;
import pbl6.ctsv.foundation.api.StudentReferenceSource;
import pbl6.ctsv.foundation.api.StudentReferenceSource.SemesterIdentity;
import pbl6.ctsv.foundation.api.StudentReferenceSource.StudentIdentity;
import pbl6.ctsv.foundation.api.StudentReferenceSource.TrainingClass;

import static pbl6.ctsv.drl.support.DrlWire.id;
import static pbl6.ctsv.drl.support.DrlWire.wire;

/** Read model for the school-wide round and personal-deadline screens. */
public final class DrlRoundReader {
    public record Meta(String moduleCode, String scope, @JsonInclude(JsonInclude.Include.NON_NULL) String roundId) {}
    public record Collection<T>(List<T> items, DrlPaging page, List<String> allowedActions, Meta meta) {}

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record RoundItem(String roundId, String roundCode, String title, String semesterId,
                            String semesterCode, String semesterName, String formVersionId,
                            String formCode, int formVersion, String formTitle,
                            RoundStatus status, List<String> allowedActions) {}

    public record WireSchedule(String selfStartAt, String commonSelfDeadline, String classStartAt,
                               String classDeadline) {}

    public record RoundDetail(@JsonUnwrapped RoundItem round,
                              @JsonInclude(JsonInclude.Include.NON_NULL) WireSchedule schedule) {}

    public record SemesterItem(String semesterId, String semesterCode, String semesterName, List<String> allowedActions) {}

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record DeadlineDetail(String roundId, String classRoundId, String evaluationClassId,
                                 String evaluationClassName, String ballotId, String studentId,
                                 String studentCode, String studentName, boolean selfConfirmed,
                                 String classLockedAt, String commonSelfDeadline, String classDeadline,
                                 String extendedSelfDeadline, String effectiveSelfDeadline,
                                 List<String> allowedActions) {}

    record RoundRow(long roundId, String roundCode, String title, long semesterId, long formVersionId,
                    String formCode, int formVersion, String formTitle, RoundStatus status,
                    Schedule schedule, byte[] version) {}

    record DeadlineRow(long roundId, long classRoundId, long evaluationClassId, long ballotId, long studentId,
                       boolean selfConfirmed, Instant classLockedAt, Instant dossierCreatedAt, RoundStatus status,
                       Instant commonSelfDeadline, Instant classDeadline, Instant extendedSelfDeadline, byte[] version) {}

    private static final List<String> NO_ACTIONS = List.of();
    private static final List<String> UPDATE = List.of("update");
    private static final List<String> CREATE = List.of("create");
    private static final String ROUND_COLUMNS = """
            d.ID, d.MaDot, d.TenDot, d.HocKyID, d.BieuMauID,
            bm.MaBieuMau, bm.SoPhienBan, bm.TenBieuMau, d.TrangThai
            """;
    private static final String ROUND_FROM = " FROM dbo.RLDot AS d JOIN dbo.RLBieuMau AS bm ON bm.ID = d.BieuMauID";
    private static final String BALLOT_COLUMNS = """
            d.ID AS DotID, l.ID AS LopDotID, l.LopID, p.ID AS PhieuID, p.SinhVienID,
            p.XacNhanSV, l.NgayChotLop, l.NgayLapHoSo, d.TrangThai, d.KetThucSV, d.KetThucLop, p.HanGiaHanSV
            """;
    private static final String BALLOT_JOINS = """
            FROM dbo.RLPhieu AS p
            JOIN dbo.RLLopDot AS l ON l.ID = p.LopDotID
            JOIN dbo.RLKhoaDot AS k ON k.ID = l.KhoaDotID
            JOIN dbo.RLDot AS d ON d.ID = k.DotID
            """;
    private static final String ROUND_VISIBILITY = """
              AND (:full = 1 OR EXISTS (
                  SELECT 1 FROM dbo.RLKhoaDot AS k JOIN dbo.RLLopDot AS l ON l.KhoaDotID = k.ID
                  WHERE k.DotID = d.ID
                    AND ((:review = 1 AND l.NgayKhoaKy IS NOT NULL) OR (:approve = 1 AND l.NgayXNCTSV IS NOT NULL))
              ))
            """;

    private final JdbcTemplate jdbc;
    private final NamedParameterJdbcTemplate namedJdbc;
    private final TransactionTemplate read;
    private final FoundationAuthzPort authz;
    private final FoundationSyncReadPort sync;
    private final StudentReferenceSource students;
    private final ObjectMapper mapper;

    public DrlRoundReader(JdbcTemplate jdbc, PlatformTransactionManager transactions, FoundationAuthzPort authz,
                          FoundationSyncReadPort sync, StudentReferenceSource students, ObjectMapper mapper) {
        this.jdbc = jdbc;
        this.namedJdbc = new NamedParameterJdbcTemplate(jdbc);
        this.read = new TransactionTemplate(transactions);
        this.authz = authz;
        this.sync = sync;
        this.students = students;
        this.mapper = mapper;
    }

    public Collection<RoundItem> list(long actor, int page, int size, Long semesterId, RoundStatus status) {
        return read.execute(transaction -> {
            ReadPermissions permissions = DrlRoundAccess.readPermissions(authz, actor);
            var params = scopeParameters(permissions);
            String filter = ROUND_FROM + " WHERE 1 = 1" + ROUND_VISIBILITY;
            if (semesterId != null) {
                filter += " AND d.HocKyID = :semesterId";
                params.addValue("semesterId", semesterId);
            }
            if (status != null) {
                filter += " AND d.TrangThai = :status";
                params.addValue("status", DrlWire.statusValue(status));
            }
            var result = readPage(ROUND_COLUMNS, filter, "d.ID DESC", params, page, size,
                    (row, index) -> mapRound(row, null, null));
            var rows = result.rows();
            var semesterIds = rows.stream().map(RoundRow::semesterId).collect(Collectors.toSet());
            var semesters = semesterIds.isEmpty() ? Map.<Long, SemesterIdentity>of()
                    : safeMap(students.semesterIdentities(semesterIds));
            DrlRoundAccess.requireUnchanged(authz, actor, permissions);
            var items = rows.stream()
                    .map(row -> roundItem(row, semesters.get(row.semesterId()), permissions.manage()))
                    .toList();
            return collection(items, page, size, result.total(), permissions.manage() ? CREATE : NO_ACTIONS, null);
        });
    }

    public Collection<SemesterItem> semesters(long actor, int page, int size, String keyword) {
        DrlAccess.requireManage(authz, actor);
        try {
            return read.execute(transaction -> {
                var source = sync.acquireVerifiedSnapshotGate(Set.of("plans"));
                DrlAccess.requireManage(authz, actor);
                // Foundation pages the small academic calendar including summer terms.
                // Count and page eligible terms under the same plans gate.
                int batchSize = 100;
                long offset = (long) page * size;
                long total = 0;
                var items = new ArrayList<SemesterItem>();
                for (int batch = 0; ; batch++) {
                    var result = students.findSemesters(source, keyword, batch, batchSize);
                    for (var term : result.items()) {
                        if (!DrlRoundPolicy.isMainSemester(term.code())) {
                            continue;
                        }
                        if (total >= offset && items.size() < size) {
                            items.add(new SemesterItem(id(term.id()), term.code(), term.name(), NO_ACTIONS));
                        }
                        total++;
                    }
                    if ((batch + 1L) * batchSize >= result.totalElements()) {
                        break;
                    }
                }
                DrlAccess.requireManage(authz, actor);
                return collection(items, page, size, total, NO_ACTIONS, null);
            });
        } catch (FoundationSyncReadPort.ReadUnavailable unavailable) {
            throw DrlProblem.syncUnavailable(unavailable);
        }
    }

    public DrlView detail(long actor, long roundId) {
        DrlRoundAccess.readPermissions(authz, actor);
        return read.execute(transaction -> {
            lockRoundForRead(roundId);
            ReadPermissions permissions = DrlRoundAccess.readPermissions(authz, actor);
            if (!permissions.full()) {
                var params = scopeParameters(permissions).addValue("roundId", roundId);
                boolean visible = !namedJdbc.queryForList("SELECT d.ID FROM dbo.RLDot AS d WHERE d.ID = :roundId"
                        + ROUND_VISIBILITY, params, Long.class).isEmpty();
                if (!visible) {
                    throw DrlProblem.notFound();
                }
            }
            var view = renderRound(readRound(roundId), permissions.full(), permissions.manage());
            DrlRoundAccess.requireUnchanged(authz, actor, permissions);
            return view;
        });
    }

    public Collection<DeadlineDetail> deadlines(long actor, long roundId, int page, int size, Long classRoundId,
                                                Long studentId) {
        DrlAccess.requireManage(authz, actor);
        return read.execute(transaction -> {
            lockRoundForRead(roundId);
            DrlAccess.requireManage(authz, actor);
            var params = new MapSqlParameterSource("roundId", roundId);
            String filter = BALLOT_JOINS + " WHERE d.ID = :roundId";
            if (classRoundId != null) {
                filter += " AND l.ID = :classRoundId";
                params.addValue("classRoundId", classRoundId);
            }
            if (studentId != null) {
                filter += " AND p.SinhVienID = :studentId";
                params.addValue("studentId", studentId);
            }
            var result = readPage(BALLOT_COLUMNS, filter, "p.ID", params, page, size,
                    (row, index) -> mapDeadline(row, null));
            var rows = result.rows();
            var classIds = rows.stream().map(DeadlineRow::evaluationClassId).collect(Collectors.toSet());
            var studentIds = rows.stream().map(DeadlineRow::studentId).collect(Collectors.toSet());
            var classes = classIds.isEmpty() ? Map.<Long, TrainingClass>of()
                    : safeMap(students.classIdentities(classIds));
            var identities = studentIds.isEmpty() ? Map.<Long, StudentIdentity>of()
                    : safeMap(students.studentIdentities(studentIds));
            DrlAccess.requireManage(authz, actor);
            Instant now = serverTime();
            var items = rows.stream()
                    .map(row -> deadlineDetail(row, classes.get(row.evaluationClassId()),
                            identities.get(row.studentId()), now))
                    .toList();
            return collection(items, page, size, result.total(), NO_ACTIONS, id(roundId));
        });
    }

    public DrlView deadline(long actor, long roundId, long ballotId) {
        DrlAccess.requireManage(authz, actor);
        return read.execute(transaction -> {
            lockManagedDeadline(actor, roundId, ballotId);
            var view = renderDeadline(readDeadline(roundId, ballotId), false);
            DrlAccess.requireManage(authz, actor);
            return view;
        });
    }

    private void lockRoundForRead(long roundId) {
        lockExisting("SELECT ID FROM dbo.RLDot WITH (HOLDLOCK, INDEX(PK_RLDot)) WHERE ID = ?", roundId);
    }

    // Both paths take U before CAS or reading the companion. A shared domain lock
    // could block the updater's promotion to X while the reader waits on its CAS.
    void lockManagedDeadline(long actor, long roundId, long ballotId) {
        lockRoundForRead(roundId);
        var scope = jdbc.queryForList("SELECT l.ID " + BALLOT_JOINS + "WHERE d.ID = ? AND p.ID = ?",
                Long.class, roundId, ballotId);
        // A revoked caller must not learn whether the ballot belongs to this round.
        DrlAccess.requireManage(authz, actor);
        long classRoundId = scope.stream().findFirst().orElseThrow(DrlProblem::notFound);
        lockExisting("""
                SELECT ID FROM dbo.RLLopDot WITH (UPDLOCK, HOLDLOCK, INDEX(PK_RLLopDot)) WHERE ID = ?
                """, classRoundId);
        lockExisting("""
                SELECT ID FROM dbo.RLPhieu WITH (UPDLOCK, HOLDLOCK, INDEX(PK_RLPhieu)) WHERE ID = ? AND LopDotID = ?
                """, ballotId, classRoundId);
        DrlAccess.requireManage(authz, actor);
    }

    private void lockExisting(String sql, Object... parameters) {
        if (jdbc.queryForList(sql, Long.class, parameters).isEmpty()) {
            throw DrlProblem.notFound();
        }
    }

    RoundRow readRound(long roundId) {
        return jdbc.query("SELECT " + ROUND_COLUMNS + """
                , d.BatDauSV, d.KetThucSV, d.BatDauLop, d.KetThucLop, v.PhienBan AS AggregateVersion
                """ + ROUND_FROM + """
                 LEFT JOIN dbo.RLDotPhienBan AS v ON v.DotID = d.ID
                WHERE d.ID = ?
                """, (row, index) -> mapRound(row, new Schedule(instant(row, "BatDauSV"), instant(row, "KetThucSV"),
                instant(row, "BatDauLop"), instant(row, "KetThucLop")), row.getBytes("AggregateVersion")), roundId)
                .stream().findFirst().orElseThrow(DrlProblem::notFound);
    }

    DeadlineRow readDeadline(long roundId, long ballotId) {
        return jdbc.query("SELECT " + BALLOT_COLUMNS + ", v.PhienBan AS AggregateVersion " + BALLOT_JOINS + """
                LEFT JOIN dbo.RLPhieuPhienBan AS v ON v.PhieuID = p.ID
                WHERE d.ID = ? AND p.ID = ?
                """, (row, index) -> mapDeadline(row, row.getBytes("AggregateVersion")), roundId, ballotId)
                .stream().findFirst().orElseThrow(DrlProblem::notFound);
    }

    Instant serverTime() {
        return DrlSqlSupport.serverTime(jdbc);
    }

    DrlView renderRound(RoundRow row, boolean full, boolean manage) {
        SemesterIdentity semester = safeMap(students.semesterIdentities(Set.of(row.semesterId())))
                .get(row.semesterId());
        RoundItem item = roundItem(row, semester, manage);
        WireSchedule schedule = null;
        if (full) {
            var window = row.schedule();
            schedule = new WireSchedule(wire(window.selfStartAt()), wire(window.commonSelfDeadline()),
                    wire(window.classStartAt()), wire(window.classDeadline()));
        }
        return DrlView.render(mapper, new RoundDetail(item, schedule), "round", row.roundId(), row.version(),
                full && !item.allowedActions().isEmpty());
    }

    DrlView renderDeadline(DeadlineRow row, boolean forPrecondition) {
        TrainingClass evaluationClass = safeMap(students.classIdentities(Set.of(row.evaluationClassId())))
                .get(row.evaluationClassId());
        StudentIdentity identity = safeMap(students.studentIdentities(Set.of(row.studentId())))
                .get(row.studentId());
        DeadlineDetail detail = deadlineDetail(row, evaluationClass, identity, serverTime());
        return DrlView.render(mapper, detail, "deadline", row.ballotId(), row.version(),
                forPrecondition || !detail.allowedActions().isEmpty());
    }

    private static DeadlineDetail deadlineDetail(DeadlineRow row, TrainingClass evaluationClass,
                                                 StudentIdentity identity, Instant now) {
        return new DeadlineDetail(id(row.roundId()), id(row.classRoundId()), id(row.evaluationClassId()),
                evaluationClass == null ? null : evaluationClass.name(), id(row.ballotId()), id(row.studentId()),
                identity == null ? null : identity.mssv(), identity == null ? null : identity.fullName(),
                row.selfConfirmed(), wire(row.classLockedAt()), wire(row.commonSelfDeadline()),
                wire(row.classDeadline()), wire(row.extendedSelfDeadline()),
                wire(DrlRoundPolicy.effectiveSelfDeadline(row)), DrlRoundPolicy.deadlineActions(row, now));
    }

    private static RoundItem roundItem(RoundRow row, SemesterIdentity semester, boolean manage) {
        var actions = manage && DrlRoundPolicy.canUpdateSchedule(row.status()) ? UPDATE : NO_ACTIONS;
        return new RoundItem(id(row.roundId()), row.roundCode(), row.title(), id(row.semesterId()),
                semester == null ? null : semester.code(), semester == null ? null : semester.name(),
                id(row.formVersionId()), row.formCode(), row.formVersion(), row.formTitle(), row.status(), actions);
    }

    private static RoundRow mapRound(ResultSet row, Schedule schedule, byte[] version) throws SQLException {
        return new RoundRow(row.getLong("ID"), row.getString("MaDot"), row.getString("TenDot"), row.getLong("HocKyID"),
                row.getLong("BieuMauID"), row.getString("MaBieuMau"), row.getInt("SoPhienBan"),
                row.getString("TenBieuMau"), DrlWire.roundStatus(row.getInt("TrangThai")), schedule, version);
    }

    private static DeadlineRow mapDeadline(ResultSet row, byte[] version) throws SQLException {
        return new DeadlineRow(row.getLong("DotID"), row.getLong("LopDotID"), row.getLong("LopID"),
                row.getLong("PhieuID"), row.getLong("SinhVienID"), row.getBoolean("XacNhanSV"),
                instant(row, "NgayChotLop"), instant(row, "NgayLapHoSo"), DrlWire.roundStatus(row.getInt("TrangThai")),
                instant(row, "KetThucSV"), instant(row, "KetThucLop"), instant(row, "HanGiaHanSV"), version);
    }

    private static Instant instant(ResultSet row, String name) throws SQLException {
        OffsetDateTime time = row.getObject(name, OffsetDateTime.class);
        return time == null ? null : time.toInstant();
    }

    private static <K, V> Map<K, V> safeMap(Map<K, V> map) {
        return map == null ? Map.of() : map;
    }

    private static MapSqlParameterSource scopeParameters(ReadPermissions permissions) {
        return new MapSqlParameterSource("full", permissions.full())
                .addValue("review", permissions.review())
                .addValue("approve", permissions.approve());
    }

    private record PageRows<T>(List<T> rows, long total) {}

    // Use one result set so a concurrent insert cannot split the count from the page.
    // Beyond the last page only row 1 carries the total. It is never mapped as an item.
    private <T> PageRows<T> readPage(String columns, String filter, String order, MapSqlParameterSource params,
                                      int page, int size, RowMapper<T> mapper) {
        long offset = (long) page * size;
        params.addValue("offset", offset).addValue("endRow", offset + size);
        String sql = """
                WITH ranked AS (
                    SELECT %s, ROW_NUMBER() OVER (ORDER BY %s) AS rn, COUNT_BIG(*) OVER () AS total
                    %s
                )
                SELECT * FROM ranked
                WHERE rn BETWEEN :offset + 1 AND :endRow OR (rn = 1 AND total <= :offset)
                ORDER BY rn
                """.formatted(columns, order, filter);
        return namedJdbc.query(sql, params, rs -> {
            var rows = new ArrayList<T>();
            long total = 0;
            while (rs.next()) {
                total = rs.getLong("total");
                if (total > offset) {
                    rows.add(mapper.mapRow(rs, rows.size()));
                }
            }
            return new PageRows<>(rows, total);
        });
    }

    private static <T> Collection<T> collection(List<T> items, int page, int size, long total,
                                                 List<String> actions, String roundId) {
        return new Collection<>(items, DrlPaging.of(page, size, total), actions,
                new Meta("DRL", "QUAN_LY", roundId));
    }
}

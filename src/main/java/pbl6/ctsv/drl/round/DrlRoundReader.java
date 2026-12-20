package pbl6.ctsv.drl.round;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonUnwrapped;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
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
    @JsonInclude(JsonInclude.Include.NON_NULL)
    public record Meta(String moduleCode, String scope, String roundId, List<Integer> academicYears) {}
    public record Collection<T>(List<T> items, DrlPaging page, List<String> allowedActions, Meta meta) {}

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record RoundItem(String roundId, String roundCode, String title, String semesterId,
                            String semesterCode, String semesterName, String formVersionId,
                            String formCode, int formVersion, String formTitle,
                            RoundStatus status, List<String> allowedActions,
                            @JsonInclude(JsonInclude.Include.NON_NULL) WireSchedule schedule,
                            @JsonInclude(JsonInclude.Include.NON_NULL) Scope scope) {}

    public record Scope(long studentCount, int classCount, int facultyCount, int missingCount) {
        static final Scope EMPTY = new Scope(0, 0, 0, 0);
    }

    public record WireSchedule(String selfStartAt, String commonSelfDeadline, String classStartAt,
                               String classDeadline) {}

    public record RoundDetail(@JsonUnwrapped RoundItem round,
                              @JsonInclude(JsonInclude.Include.NON_NULL) Boolean hasEverHadStudents) {}

    public record SemesterItem(String semesterId, String semesterCode, String semesterName, boolean occupied,
                               List<String> allowedActions) {}

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record DeadlineDetail(String roundId, String classRoundId, String evaluationClassId,
                                 String evaluationClassName, String ballotId, String studentId,
                                 String studentCode, String studentName, boolean selfConfirmed,
                                 String classLockedAt, String commonSelfDeadline, String classDeadline,
                                 String extendedSelfDeadline, String effectiveSelfDeadline,
                                 List<String> allowedActions) {}

    record RoundRow(long roundId, String roundCode, String title, long semesterId, long formVersionId,
                    String formCode, int formVersion, String formTitle, RoundStatus status,
                    Schedule schedule, boolean everAdded, byte[] version) {}

    record DeadlineRow(long roundId, long classRoundId, long evaluationClassId, long ballotId, long studentId,
                       boolean selfConfirmed, Instant classLockedAt, Instant dossierCreatedAt, RoundStatus status,
                       Instant commonSelfDeadline, Instant classDeadline, Instant extendedSelfDeadline, byte[] version) {}

    private static final List<String> NO_ACTIONS = List.of();
    private static final List<String> UPDATE = List.of("update");
    private static final List<String> CREATE = List.of("create");
    private static final String ROUND_COLUMNS = """
            d.ID, d.MaDot, d.TenDot, d.HocKyID, d.BieuMauID,
            bm.MaBieuMau, bm.SoPhienBan, bm.TenBieuMau, d.TrangThai,
            d.BatDauSV, d.KetThucSV, d.BatDauLop, d.KetThucLop, d.DaTungCoSinhVien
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

    public Collection<RoundItem> list(long actor, int page, int size, Long semesterId, RoundStatus status,
                                      Integer academicYear, Integer semesterHalf) {
        return read.execute(transaction -> {
            ReadPermissions permissions = DrlRoundAccess.readPermissions(authz, actor);
            var params = scopeParameters(permissions);
            String filter = " WHERE 1 = 1" + ROUND_VISIBILITY;
            if (semesterId != null) {
                filter += " AND d.HocKyID = :semesterId";
                params.addValue("semesterId", semesterId);
            }
            var calendar = calendar(filter, params, academicYear, semesterHalf);
            params.addValue("terms", calendar.selected());
            if (academicYear != null || semesterHalf != null) {
                filter += " AND t.termId IS NOT NULL";
            }
            if (status != null) {
                filter += " AND d.TrangThai = :status";
                params.addValue("status", DrlWire.statusValue(status));
            }
            String from = ROUND_FROM + """
                     LEFT JOIN OPENJSON(:terms) WITH (termId bigint '$[0]', termCode int '$[1]') t
                         ON t.termId = d.HocKyID
                    """;
            String order = "CASE WHEN d.TrangThai = 2 THEN 1 ELSE 0 END, t.termCode DESC, d.ID DESC";
            var result = readPage(ROUND_COLUMNS, from + filter, order, params, page, size,
                    (row, index) -> mapRound(row, null));
            var rows = result.rows();
            var counts = permissions.manage() ? scopes(rows.stream().map(RoundRow::roundId).toList())
                    : Map.<Long, Scope>of();
            DrlRoundAccess.requireUnchanged(authz, actor, permissions);
            var items = rows.stream()
                    .map(row -> roundItem(row, calendar.terms().get(row.semesterId()), permissions.full(),
                            permissions.manage() ? counts.getOrDefault(row.roundId(), Scope.EMPTY) : null, false))
                    .toList();
            return new Collection<>(items, DrlPaging.of(page, size, result.total()),
                    permissions.manage() ? CREATE : NO_ACTIONS, new Meta("DRL", "QUAN_LY", null, calendar.years()));
        });
    }

    private record Calendar(Map<Long, SemesterIdentity> terms, List<Integer> years, String selected) {}

    // Only attached terms visible to this actor can contribute a year. Resolve labels through the
    // public historical port once and pass numeric term keys to SQL for ordering before pagination.
    private Calendar calendar(String filter, MapSqlParameterSource params, Integer year, Integer half) {
        var ids = Set.copyOf(namedJdbc.queryForList("SELECT DISTINCT d.HocKyID FROM dbo.RLDot AS d" + filter,
                params, Long.class));
        var terms = ids.isEmpty() ? Map.<Long, SemesterIdentity>of() : safeMap(students.semesterIdentities(ids));
        var main = terms.values().stream().filter(term -> DrlRoundPolicy.isMainSemester(term.code())).toList();
        var years = main.stream().map(term -> academicYear(term.code())).distinct()
                .sorted(Comparator.reverseOrder()).toList();
        String selected = main.stream()
                .filter(term -> year == null || academicYear(term.code()) == year)
                .filter(term -> half == null || term.code().charAt(2) - '0' == half)
                .map(term -> "[" + term.id() + "," + Integer.parseInt(term.code()) + "]")
                .collect(Collectors.joining(",", "[", "]"));
        return new Calendar(terms, years, selected);
    }

    private static int academicYear(String termCode) {
        return 2000 + Integer.parseInt(termCode.substring(0, 2));
    }

    // Count empty positions only. Live assignment validity is verified in the assignment workspace.
    private Map<Long, Scope> scopes(List<Long> roundIds) {
        if (roundIds.isEmpty()) {
            return Map.of();
        }
        return namedJdbc.query("""
                SELECT k.DotID, SUM(p.students), COUNT(l.ID), COUNT(DISTINCT k.ID),
                       COUNT(DISTINCT CASE WHEN k.DaiDienKhoaID IS NULL THEN k.ID END)
                           + 2 * COUNT(l.ID) - COUNT(l.LopTruongID) - COUNT(l.GVCNID)
                FROM dbo.RLKhoaDot k
                LEFT JOIN dbo.RLLopDot l ON l.KhoaDotID = k.ID
                CROSS APPLY (SELECT COUNT_BIG(*) AS students FROM dbo.RLPhieu WHERE LopDotID = l.ID) p
                WHERE k.DotID IN (:roundIds)
                GROUP BY k.DotID
                """, Map.of("roundIds", roundIds), rs -> {
            var rows = new HashMap<Long, Scope>();
            while (rs.next()) {
                rows.put(rs.getLong(1), new Scope(rs.getLong(2), rs.getInt(3), rs.getInt(4), rs.getInt(5)));
            }
            return rows;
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
                var occupied = Set.copyOf(jdbc.queryForList(
                        "SELECT HocKyID FROM dbo.RLDot WHERE TrangThai < 2", Long.class));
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
                            items.add(new SemesterItem(id(term.id()), term.code(), term.name(),
                                    occupied.contains(term.id()), NO_ACTIONS));
                        }
                        total++;
                    }
                    if (result.items().isEmpty() || (batch + 1L) * batchSize >= result.totalElements()) {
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
            if (rows.isEmpty()) {
                return collection(List.of(), page, size, result.total(), NO_ACTIONS, id(roundId));
            }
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

    private record DeadlineScope(long facultyRoundId, long classRoundId) {}

    // Acquire locks strictly in canonical order (round -> faculty -> class -> ballot).
    // Both GET and PATCH take U on class and ballot before CAS or reading the companion.
    void lockManagedDeadline(long actor, long roundId, long ballotId) {
        lockRoundForRead(roundId);
        var scopes = jdbc.query("SELECT k.ID, l.ID " + BALLOT_JOINS + "WHERE d.ID = ? AND p.ID = ?",
                (row, index) -> new DeadlineScope(row.getLong(1), row.getLong(2)), roundId, ballotId);
        // A revoked caller must not learn whether the ballot belongs to this round.
        DrlAccess.requireManage(authz, actor);
        var scope = scopes.stream().findFirst().orElseThrow(DrlProblem::notFound);
        lockExisting("""
                SELECT ID FROM dbo.RLKhoaDot WITH (HOLDLOCK, INDEX(PK_RLKhoaDot)) WHERE ID = ? AND DotID = ?
                """, scope.facultyRoundId(), roundId);
        lockExisting("""
                SELECT ID FROM dbo.RLLopDot WITH (UPDLOCK, HOLDLOCK, INDEX(PK_RLLopDot)) WHERE ID = ? AND KhoaDotID = ?
                """, scope.classRoundId(), scope.facultyRoundId());
        lockExisting("""
                SELECT ID FROM dbo.RLPhieu WITH (UPDLOCK, HOLDLOCK, INDEX(PK_RLPhieu)) WHERE ID = ? AND LopDotID = ?
                """, ballotId, scope.classRoundId());
        DrlAccess.requireManage(authz, actor);
    }

    private void lockExisting(String sql, Object... parameters) {
        if (jdbc.queryForList(sql, Long.class, parameters).isEmpty()) {
            throw DrlProblem.notFound();
        }
    }

    RoundRow readRound(long roundId) {
        return jdbc.query("SELECT " + ROUND_COLUMNS + ", v.PhienBan AS AggregateVersion " + ROUND_FROM + """
                 LEFT JOIN dbo.RLDotPhienBan AS v ON v.DotID = d.ID
                WHERE d.ID = ?
                """, (row, index) -> mapRound(row, row.getBytes("AggregateVersion")), roundId)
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
        Scope scope = manage ? scopes(List.of(row.roundId())).getOrDefault(row.roundId(), Scope.EMPTY) : null;
        boolean deletable = manage && scope.facultyCount() == 0 && canDelete(row);
        RoundItem item = roundItem(row, semester, full, scope, deletable);
        return DrlView.render(mapper, new RoundDetail(item, manage ? row.everAdded() : null),
                "round", row.roundId(), row.version(),
                full && !item.allowedActions().isEmpty());
    }

    boolean canDelete(RoundRow row) {
        return row.status() == RoundStatus.DRAFT && !row.everAdded() && !jdbc.queryForList("""
                SELECT DotID FROM dbo.RLDotPhienBanKetQua WHERE DotID = ? AND PhienBanKetQua = 0
                AND NOT EXISTS (SELECT 1 FROM dbo.RLKhoaDot WHERE DotID = ?)
                """, Long.class, row.roundId(), row.roundId()).isEmpty();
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

    private static RoundItem roundItem(RoundRow row, SemesterIdentity semester, boolean full,
                                       Scope scope, boolean deletable) {
        var actions = scope != null && DrlRoundPolicy.canUpdateSchedule(row.status()) ? UPDATE : NO_ACTIONS;
        if (deletable) {
            actions = List.of("update", "delete");
        }
        var window = row.schedule();
        WireSchedule schedule = full ? new WireSchedule(wire(window.selfStartAt()), wire(window.commonSelfDeadline()),
                wire(window.classStartAt()), wire(window.classDeadline())) : null;
        return new RoundItem(id(row.roundId()), row.roundCode(), row.title(), id(row.semesterId()),
                semester == null ? null : semester.code(), semester == null ? null : semester.name(),
                id(row.formVersionId()), row.formCode(), row.formVersion(), row.formTitle(), row.status(), actions,
                schedule, scope);
    }

    private static RoundRow mapRound(ResultSet row, byte[] version) throws SQLException {
        var schedule = new Schedule(instant(row, "BatDauSV"), instant(row, "KetThucSV"),
                instant(row, "BatDauLop"), instant(row, "KetThucLop"));
        return new RoundRow(row.getLong("ID"), row.getString("MaDot"), row.getString("TenDot"), row.getLong("HocKyID"),
                row.getLong("BieuMauID"), row.getString("MaBieuMau"), row.getInt("SoPhienBan"),
                row.getString("TenBieuMau"), DrlWire.roundStatus(row.getInt("TrangThai")), schedule,
                row.getBoolean("DaTungCoSinhVien"), version);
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
                                      int page, int size, RowMapper<T> rowMapper) {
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
                    rows.add(rowMapper.mapRow(rs, rows.size()));
                }
            }
            return new PageRows<>(rows, total);
        });
    }

    private static <T> Collection<T> collection(List<T> items, int page, int size, long total,
                                                 List<String> actions, String roundId) {
        return new Collection<>(items, DrlPaging.of(page, size, total), actions,
                new Meta("DRL", "QUAN_LY", roundId, null));
    }
}

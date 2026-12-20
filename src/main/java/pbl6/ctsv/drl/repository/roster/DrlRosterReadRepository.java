package pbl6.ctsv.drl.repository.roster;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Consumer;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import pbl6.ctsv.drl.dto.DrlWire.RoundStatus;
import pbl6.ctsv.drl.dto.DrlWire;
import pbl6.ctsv.drl.dto.roster.DrlRosterFilter.Filter;
import pbl6.ctsv.drl.exception.DrlProblem;
import pbl6.ctsv.drl.repository.DrlSqlSupport;
import pbl6.ctsv.drl.repository.roster.DrlRosterWrites.RemovedClass;
import pbl6.ctsv.drl.repository.roster.DrlRosterWrites.RemovedFaculty;

/** Queries read from DRL tables inside the caller's roster transaction. */
public final class DrlRosterReadRepository {
    public static final String BALLOT_SCOPE = """
            FROM dbo.RLPhieu AS p
            JOIN dbo.RLLopDot AS l ON l.ID = p.LopDotID
            JOIN dbo.RLKhoaDot AS k ON k.ID = l.KhoaDotID
            """;
    private static final String ROUND_SELECT = """
            SELECT HocKyID, TrangThai, KetThucSV
            FROM dbo.RLDot
            """;
    private static final int ROUND_WAIT_SECONDS = 5;

    public enum RoundLock { READ, WRITE, EXCLUSIVE }

    public record StoredFaculty(long facultyRoundId, Long representativeStaffId) {}

    public record StoredClass(long classRoundId, long facultyId, Long leaderStudentId,
                       Long advisorStaffId, boolean locked) {}

    public record ExistingScopes(Map<Long, StoredFaculty> faculties, Map<Long, StoredClass> classes) {}

    public record Schedule(long semesterId, RoundStatus state, Instant commonDeadline) {}

    public record Marks(Set<Long> attached, Set<Long> published) {}

    public record BallotRow(long ballotId, long studentId, long classRoundId, long classId, long facultyId,
                             Long trainingClassId, Boolean combined, String cohortCode, String curriculumType,
                             boolean confirmed) {}

    public record PageRows(List<BallotRow> rows, long total) {}

    @FunctionalInterface
    public interface IndexRowConsumer {
        void add(long studentId, long ballotId, long classId, long facultyId, Boolean combined,
                 Long cohortId, String cohortCode, String curriculumType);
    }

    private final JdbcTemplate jdbc;
    private final NamedParameterJdbcTemplate named;

    public DrlRosterReadRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
        this.named = new NamedParameterJdbcTemplate(jdbc);
    }

    public ExistingScopes existingScopes(long roundId) {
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

    public Schedule schedule(long roundId, RoundLock lock) {
        String hint = switch (lock) {
            case READ -> "WITH (HOLDLOCK, INDEX(PK_RLDot))";
            case WRITE -> "WITH (UPDLOCK, HOLDLOCK, ROWLOCK, INDEX(PK_RLDot))";
            case EXCLUSIVE -> "WITH (XLOCK, HOLDLOCK, ROWLOCK, INDEX(PK_RLDot))";
        };
        return jdbc.query(connection -> {
            var statement = connection.prepareStatement(ROUND_SELECT + hint + " WHERE ID = ?");
            statement.setLong(1, roundId);
            statement.setQueryTimeout(ROUND_WAIT_SECONDS);
            return statement;
        }, (row, index) -> new Schedule(row.getLong(1), DrlWire.roundStatus(row.getInt(2)),
                row.getObject(3, OffsetDateTime.class).toInstant()))
                .stream().findFirst().orElseThrow(DrlProblem::notFound);
    }

    public Instant serverTime() {
        return DrlSqlSupport.serverTime(jdbc);
    }

    public record EditBallot(long ballotId, long studentId, long evaluationClassId, long facultyId, boolean locked) {}

    /** Stream the current scope so an edit never needs a second list of all students. */
    public int forEachBallot(long roundId, Consumer<EditBallot> consumer) {
        return jdbc.query("""
                SELECT p.ID, p.SinhVienID, l.LopID, k.KhoaID,
                       CASE WHEN p.XacNhanSV=1 OR p.XacNhanLop=1 OR p.ThamDuHop IS NOT NULL OR p.KhongDanhGia=1
                              OR p.HanGiaHanSV IS NOT NULL OR p.TongDiemLopChot IS NOT NULL
                              OR EXISTS (SELECT 1 FROM dbo.RLPhieuDiemCT ct WHERE ct.PhieuID=p.ID)
                            THEN 1 ELSE 0 END
                """ + BALLOT_SCOPE + " WHERE k.DotID=? ORDER BY p.ID", rows -> {
            int count = 0;
            while (rows.next()) {
                consumer.accept(new EditBallot(rows.getLong(1), rows.getLong(2), rows.getLong(3),
                        rows.getLong(4), rows.getBoolean(5)));
                count++;
            }
            return count;
        }, roundId);
    }

    public void forEachScope(long roundId, BiConsumer<RemovedClass, RemovedFaculty> consumer) {
        jdbc.query("""
                    SELECT l.LopID, l.ID, l.LopTruongID, l.GVCNID, CONVERT(varchar(16), l.PhienBan, 2),
                           k.KhoaID, k.ID, k.DaiDienKhoaID, CONVERT(varchar(16), k.PhienBan, 2)
                    FROM dbo.RLKhoaDot k JOIN dbo.RLLopDot l ON l.KhoaDotID=k.ID
                    WHERE k.DotID=?
                    """, row -> {
            consumer.accept(new RemovedClass(row.getLong(1), row.getLong(2), row.getObject(3, Long.class),
                            row.getObject(4, Long.class), row.getString(5)),
                    new RemovedFaculty(row.getLong(6), row.getLong(7), row.getObject(8, Long.class), row.getString(9)));
        }, roundId);
    }

    public Set<Long> attachedStudents(long roundId, List<Long> ids) {
        return new HashSet<>(named.queryForList("""
                SELECT p.SinhVienID FROM dbo.RLPhieu p
                JOIN dbo.RLLopDot l ON l.ID = p.LopDotID
                JOIN dbo.RLKhoaDot k ON k.ID = l.KhoaDotID
                WHERE k.DotID = :round AND p.SinhVienID IN (:ids)
                """, Map.of("round", roundId, "ids", ids), Long.class));
    }

    public Marks marks(long roundId, long semesterId) {
        var attached = new HashSet<Long>();
        var published = new HashSet<Long>();
        jdbc.query("SELECT p.SinhVienID, d.ID " + BALLOT_SCOPE + """
                JOIN dbo.RLDot AS d ON d.ID = k.DotID
                WHERE p.HocKyID = ? AND (d.ID = ? OR d.TrangThai = 2)
                """, row -> {
            var scope = row.getLong(2) == roundId ? attached : published;
            scope.add(row.getLong(1));
        }, semesterId, roundId);
        return new Marks(attached, published);
    }

    // Keep the index in ballot order without copying the roster.
    public void readIndex(long roundId, IndexRowConsumer index) {
        jdbc.query("""
                SELECT p.ID, p.SinhVienID, l.LopID, k.KhoaID, p.LoaiLopGhep, p.KhoaHocID, p.MaKhoaHoc, p.HeDaoTao
                """ + BALLOT_SCOPE + " WHERE k.DotID = ? ORDER BY p.ID", row -> {
            index.add(row.getLong(2), row.getLong(1), row.getLong(3), row.getLong(4),
                    row.getObject(5, Boolean.class), row.getObject(6, Long.class), row.getString(7), row.getString(8));
        }, roundId);
    }

    public PageRows ballots(long roundId, Filter filter, long offset, int size, boolean search) {
        String scope = BALLOT_SCOPE + " WHERE k.DotID = ?";
        var parameters = new ArrayList<Object>();
        parameters.add(roundId);
        if (filter.facultyId() != null) {
            scope += " AND k.KhoaID = ?";
            parameters.add(filter.facultyId());
        }
        if (filter.evaluationClassId() != null) {
            scope += " AND l.LopID = ?";
            parameters.add(filter.evaluationClassId());
        }
        if (!search) {
            return readPage(scope, parameters, offset, size);
        }
        // Keyword matching uses historical Foundation identities, so it precedes pagination in the service.
        String query = """
                SELECT p.ID, p.SinhVienID, l.ID, l.LopID, k.KhoaID,
                       p.LopDaoTaoID, p.LoaiLopGhep, p.MaKhoaHoc, p.HeDaoTao, p.XacNhanSV
                """ + scope + " ORDER BY p.ID";
        var rows = jdbc.query(query, DrlRosterReadRepository::ballotRow, parameters.toArray());
        return new PageRows(rows, rows.size());
    }

    // Use one result set so a concurrent append cannot split the count from the page.
    // Beyond the last page only row 1 carries the total; it is never mapped as an item.
    private PageRows readPage(String scope, List<Object> scopeParameters, long offset, int size) {
        var parameters = new ArrayList<Object>(scopeParameters.size() + 3);
        parameters.addAll(scopeParameters);
        parameters.add(offset + 1);
        parameters.add(offset + size);
        parameters.add(offset);
        String sql = """
                WITH ranked AS (
                    SELECT p.ID, p.SinhVienID, l.ID AS ClassRoundID, l.LopID, k.KhoaID,
                           p.LopDaoTaoID, p.LoaiLopGhep, p.MaKhoaHoc, p.HeDaoTao, p.XacNhanSV,
                           ROW_NUMBER() OVER (ORDER BY p.ID) AS rn, COUNT_BIG(*) OVER () AS total
                    %s
                )
                SELECT ID, SinhVienID, ClassRoundID, LopID, KhoaID,
                       LopDaoTaoID, LoaiLopGhep, MaKhoaHoc, HeDaoTao, XacNhanSV, total
                FROM ranked
                WHERE rn BETWEEN ? AND ? OR (rn = 1 AND total <= ?)
                ORDER BY rn
                """.formatted(scope);
        return jdbc.query(sql, rs -> {
            var rows = new ArrayList<BallotRow>();
            long total = 0;
            while (rs.next()) {
                total = rs.getLong("total");
                if (total > offset) {
                    rows.add(ballotRow(rs, rows.size()));
                }
            }
            return new PageRows(rows, total);
        }, parameters.toArray());
    }

    private static BallotRow ballotRow(ResultSet row, int index) throws SQLException {
        return new BallotRow(row.getLong(1), row.getLong(2), row.getLong(3), row.getLong(4), row.getLong(5),
                row.getObject(6, Long.class), row.getObject(7, Boolean.class),
                row.getString(8), row.getString(9), row.getBoolean(10));
    }
}

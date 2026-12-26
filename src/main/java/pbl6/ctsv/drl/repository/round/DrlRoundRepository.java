package pbl6.ctsv.drl.repository.round;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import pbl6.ctsv.drl.dto.DrlWire.RoundStatus;
import pbl6.ctsv.drl.dto.DrlWire;
import pbl6.ctsv.drl.dto.round.DrlRoundReadPermissions;
import pbl6.ctsv.drl.dto.round.DrlRoundRequest.Schedule;
import pbl6.ctsv.drl.dto.round.DrlRoundResponse.Scope;
import pbl6.ctsv.drl.exception.DrlProblem;
import pbl6.ctsv.drl.repository.DrlSqlSupport;

/** Round queries and the ordered read locks used by detail and deadline operations. */
public final class DrlRoundRepository {
    public record RoundRow(long roundId, String roundCode, String title, long semesterId, long formVersionId,
                           String formCode, int formVersion, String formTitle, RoundStatus status,
                           Schedule schedule, byte[] version) {}

    public record DeadlineRow(long roundId, long classRoundId, long evaluationClassId, long ballotId, long studentId,
                              boolean selfConfirmed, Instant classLockedAt, Instant dossierCreatedAt, RoundStatus status,
                              Instant commonSelfDeadline, Instant classDeadline, Instant extendedSelfDeadline) {}

    private static final String ROUND_COLUMNS = """
            d.ID, d.MaDot, d.TenDot, d.HocKyID, d.BieuMauID,
            bm.MaBieuMau, bm.SoPhienBan, bm.TenBieuMau, d.TrangThai,
            d.BatDauSV, d.KetThucSV, d.BatDauLop, d.KetThucLop
            """;
    private static final String ROUND_FROM = " FROM dbo.RLDot AS d JOIN dbo.RLBieuMau AS bm ON bm.ID = d.BieuMauID ";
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
                    AND (:review = 1 OR :approve = 1) AND l.NgayKhoaKy IS NOT NULL
              ))
            """;

    private final JdbcTemplate jdbc;
    private final NamedParameterJdbcTemplate namedJdbc;

    public DrlRoundRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
        this.namedJdbc = new NamedParameterJdbcTemplate(jdbc);
    }

    private static String roundFilter(MapSqlParameterSource params, Long semesterId) {
        String filter = " WHERE 1 = 1" + ROUND_VISIBILITY;
        if (semesterId != null) {
            filter += " AND d.HocKyID = :semesterId";
            params.addValue("semesterId", semesterId);
        }
        return filter;
    }

    public Set<Long> visibleSemesterIds(DrlRoundReadPermissions permissions, Long semesterId) {
        var params = scopeParameters(permissions);
        String filter = roundFilter(params, semesterId);
        return Set.copyOf(namedJdbc.queryForList("SELECT DISTINCT d.HocKyID FROM dbo.RLDot AS d" + filter,
                params, Long.class));
    }

    public PageRows<RoundRow> rounds(DrlRoundReadPermissions permissions, Long semesterId, String selectedTerms,
                                     boolean restrictTerms, RoundStatus status, int page, int size) {
        var params = scopeParameters(permissions);
        String filter = roundFilter(params, semesterId);
        params.addValue("terms", selectedTerms);
        if (restrictTerms) {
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
        return readPage(ROUND_COLUMNS, from + filter, order, params, page, size,
                (row, index) -> mapRound(row, null));
    }

    public Map<Long, Instant> publicationTimes(List<RoundRow> rows) {
        var ids = rows.stream().filter(row -> row.status() == RoundStatus.PUBLISHED)
                .map(row -> Long.toString(row.roundId())).toList();
        if (ids.isEmpty()) {
            return Map.of();
        }
        // One audit event per published round. Leave ambiguous or missing history undated.
        var times = new HashMap<Long, Instant>();
        namedJdbc.query("""
                SELECT doi_tuong_id, MAX(thoi_diem_tao) AS published_at
                FROM dbo.nhat_ky_thao_tac
                WHERE hanh_dong = N'RL_CONG_BO' AND loai_doi_tuong = N'RLDot' AND doi_tuong_id IN (:ids)
                GROUP BY doi_tuong_id HAVING COUNT_BIG(*) = 1
                """, Map.of("ids", ids), row -> {
            times.put(row.getLong("doi_tuong_id"), instant(row, "published_at"));
        });
        return times;
    }

    public Set<Long> occupiedSemesterIds() {
        return Set.copyOf(jdbc.queryForList(
                "SELECT HocKyID FROM dbo.RLDot WHERE TrangThai < 2", Long.class));
    }

    public boolean visible(long roundId, DrlRoundReadPermissions permissions) {
        var params = scopeParameters(permissions).addValue("roundId", roundId);
        return !namedJdbc.queryForList("SELECT d.ID FROM dbo.RLDot AS d WHERE d.ID = :roundId"
                + ROUND_VISIBILITY, params, Long.class).isEmpty();
    }

    public PageRows<DeadlineRow> deadlines(long roundId, int page, int size, Long classRoundId, Long studentId) {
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
        return readPage(BALLOT_COLUMNS, filter, "p.ID", params, page, size,
                DrlRoundRepository::mapDeadline);
    }

    // Count empty positions only. Live assignment validity is verified in the assignment workspace.
    public Map<Long, Scope> scopes(List<Long> roundIds) {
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

    public void lockRoundForRead(long roundId) {
        lockExisting("SELECT ID FROM dbo.RLDot WITH (HOLDLOCK, INDEX(PK_RLDot)) WHERE ID = ?", roundId);
    }

    public record DeadlineScope(long facultyRoundId, long classRoundId) {}

    public Optional<DeadlineScope> deadlineScope(long roundId, long ballotId) {
        return jdbc.query("SELECT k.ID, l.ID " + BALLOT_JOINS + "WHERE d.ID = ? AND p.ID = ?",
                (row, index) -> new DeadlineScope(row.getLong(1), row.getLong(2)), roundId, ballotId)
                .stream().findFirst();
    }

    public void lockDeadline(long roundId, long ballotId, DeadlineScope scope) {
        lockExisting("""
                SELECT ID FROM dbo.RLKhoaDot WITH (HOLDLOCK, INDEX(PK_RLKhoaDot)) WHERE ID = ? AND DotID = ?
                """, scope.facultyRoundId(), roundId);
        // A personal confirmation owns X on its ballot before its trigger requests U on the class.
        // Taking X here makes the deadline wait at the parent instead of holding U while waiting on that ballot.
        lockExisting("""
                SELECT ID FROM dbo.RLLopDot WITH (XLOCK, HOLDLOCK, INDEX(PK_RLLopDot)) WHERE ID = ? AND KhoaDotID = ?
                """, scope.classRoundId(), scope.facultyRoundId());
        lockExisting("""
                SELECT ID FROM dbo.RLPhieu WITH (UPDLOCK, HOLDLOCK, INDEX(PK_RLPhieu)) WHERE ID = ? AND LopDotID = ?
                """, ballotId, scope.classRoundId());
    }

    private void lockExisting(String sql, Object... parameters) {
        if (jdbc.queryForList(sql, Long.class, parameters).isEmpty()) {
            throw DrlProblem.notFound();
        }
    }

    public RoundRow readRound(long roundId) {
        return jdbc.query("SELECT " + ROUND_COLUMNS + ", d.PhienBan AS AggregateVersion " + ROUND_FROM + """
                WHERE d.ID = ?
                """, (row, index) -> mapRound(row, row.getBytes("AggregateVersion")), roundId)
                .stream().findFirst().orElseThrow(DrlProblem::notFound);
    }

    public DeadlineRow readDeadline(long roundId, long ballotId) {
        return findDeadline(roundId, ballotId).orElseThrow(DrlProblem::notFound);
    }

    public Optional<DeadlineRow> findDeadline(long roundId, long ballotId) {
        return jdbc.query("SELECT " + BALLOT_COLUMNS + BALLOT_JOINS + """
                WHERE d.ID = ? AND p.ID = ?
                """, DrlRoundRepository::mapDeadline, roundId, ballotId)
                .stream().findFirst();
    }

    public Instant serverTime() {
        return DrlSqlSupport.serverTime(jdbc);
    }

    public boolean canRemoveEmptyScopes(long roundId) {
        return !jdbc.queryForList("""
                SELECT DotID FROM dbo.RLDotPhienBanKetQua WHERE DotID = ? AND PhienBanKetQua = 0
                AND NOT EXISTS (
                    SELECT 1 FROM dbo.RLKhoaDot k LEFT JOIN dbo.RLLopDot l ON l.KhoaDotID=k.ID
                    WHERE k.DotID=? AND (k.NgayGuiCTSV IS NOT NULL OR l.NgayXNCTSV IS NOT NULL
                        OR l.NgayKhoaKy IS NOT NULL OR l.NgayGuiKhoa IS NOT NULL OR l.XacNhanGVCN=1
                        OR l.NgayChotLop IS NOT NULL OR l.NgayLapHoSo IS NOT NULL
                        OR EXISTS (SELECT 1 FROM dbo.RLPhieu p WHERE p.LopDotID=l.ID)
                        OR EXISTS (SELECT 1 FROM dbo.RLHopLop h WHERE h.LopDotID=l.ID)
                        OR EXISTS (SELECT 1 FROM dbo.RLVanBanKy v WHERE v.LopDotID=l.ID))
                )
                """, Long.class, roundId, roundId).isEmpty();
    }

    private static RoundRow mapRound(ResultSet row, byte[] version) throws SQLException {
        var schedule = new Schedule(instant(row, "BatDauSV"), instant(row, "KetThucSV"),
                instant(row, "BatDauLop"), instant(row, "KetThucLop"));
        return new RoundRow(row.getLong("ID"), row.getString("MaDot"), row.getString("TenDot"), row.getLong("HocKyID"),
                row.getLong("BieuMauID"), row.getString("MaBieuMau"), row.getInt("SoPhienBan"),
                row.getString("TenBieuMau"), DrlWire.roundStatus(row.getInt("TrangThai")), schedule,
                version);
    }

    private static DeadlineRow mapDeadline(ResultSet row, int index) throws SQLException {
        return new DeadlineRow(row.getLong("DotID"), row.getLong("LopDotID"), row.getLong("LopID"),
                row.getLong("PhieuID"), row.getLong("SinhVienID"), row.getBoolean("XacNhanSV"),
                instant(row, "NgayChotLop"), instant(row, "NgayLapHoSo"), DrlWire.roundStatus(row.getInt("TrangThai")),
                instant(row, "KetThucSV"), instant(row, "KetThucLop"), instant(row, "HanGiaHanSV"));
    }

    private static Instant instant(ResultSet row, String name) throws SQLException {
        OffsetDateTime time = row.getObject(name, OffsetDateTime.class);
        return time == null ? null : time.toInstant();
    }

    private static MapSqlParameterSource scopeParameters(DrlRoundReadPermissions permissions) {
        return new MapSqlParameterSource("full", permissions.full())
                .addValue("review", permissions.review())
                .addValue("approve", permissions.approve());
    }

    public record PageRows<T>(List<T> rows, long total) {}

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
}

package pbl6.ctsv.foundation.sync;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminDtos.OffsetPage;
import pbl6.ctsv.foundation.sync.SyncAdminDtos.Checkpoint;
import pbl6.ctsv.foundation.sync.SyncAdminDtos.Detail;
import pbl6.ctsv.foundation.sync.SyncAdminDtos.GroupSummary;
import pbl6.ctsv.foundation.sync.SyncAdminDtos.History;
import pbl6.ctsv.foundation.sync.SyncAdminDtos.LastError;
import pbl6.ctsv.foundation.sync.SyncAdminDtos.Overview;
import pbl6.ctsv.foundation.sync.SyncAdminDtos.Readiness;
import pbl6.ctsv.foundation.sync.SyncAdminDtos.Resource;
import pbl6.ctsv.foundation.sync.SyncAdminDtos.Run;
import pbl6.ctsv.foundation.sync.SyncAdminDtos.Source;
import pbl6.ctsv.foundation.sync.SyncErrors.ResourceStatus;
import pbl6.ctsv.foundation.sync.SyncGroupOrchestrator.GroupSummaryCounts;
import pbl6.ctsv.foundation.sync.SyncReadinessInspector.ResourceSnapshot;

import static pbl6.ctsv.foundation.sync.SyncAdminDtos.utc;

@Component
@ConditionalOnProperty(name = {"ctsv.foundation.enabled", "ctsv.auth.enabled"}, havingValue = "true")
final class SyncAdminQueries {
    record SourceRow(Long id, String name, boolean active) {}
    private record Totals(long present, long absent) {}

    private static final com.fasterxml.jackson.databind.ObjectMapper JSON =
            new com.fasterxml.jackson.databind.ObjectMapper();

    // Only the pinned registry supplies table names. Shared target tables (e.g. hoc_phi_sinh_vien_ky) are scanned once.
    private static final String COUNTS = SyncResourceRegistry.all().stream()
            .map(SyncResourceRegistry.Entry::targetTable)
            .distinct()
            .map(table -> """
                    SELECT N'%s' AS target_table,
                       COUNT_BIG(CASE WHEN dang_hien_dien_nguon=1 THEN 1 END) AS present_count,
                       COUNT_BIG(CASE WHEN dang_hien_dien_nguon=0 THEN 1 END) AS absent_count
                    FROM dbo.[%s] WHERE he_thong_nguon_id=:source
                    """.formatted(table, table))
            .collect(Collectors.joining(" UNION ALL "));

    private static final String RUNS = """
            WITH runs AS (
                SELECT l.id run_id, l.goi_id group_id, l.tai_nguyen resource,
                       l.che_do run_mode, l.trang_thai run_status, l.so_ban_ghi processed,
                       l.thoi_diem_tao started, l.thoi_diem_ket_thuc finished, l.ma_loi error_code,
                       l.doi_chieu_json reconciliation
                FROM dbo.dong_bo_luot l
                WHERE l.he_thong_nguon_id=:source AND l.tai_nguyen IN (:bindings)
            )
            """;
    private static final String ORDER = "started DESC, run_id DESC";
    private final JdbcTemplate jdbc;
    private final NamedParameterJdbcTemplate named;
    private final SyncOrchestratorProperties properties;
    private final SyncReadinessInspector inspector;
    private final SyncGroupStore groups = new SyncGroupStore();
    private final SyncReconciler reconciler = new SyncReconciler();

    SyncAdminQueries(JdbcTemplate jdbc, SyncOrchestratorProperties properties, SyncReadinessInspector inspector) {
        this.jdbc = jdbc;
        this.named = new NamedParameterJdbcTemplate(jdbc);
        this.properties = properties;
        this.inspector = inspector;
    }

    SourceRow source() {
        return jdbc.query("SELECT id, ten, dang_hoat_dong FROM dbo.he_thong_ngoai WHERE ma=?",
                rs -> rs.next() ? new SourceRow(rs.getLong(1), rs.getString(2), rs.getBoolean(3))
                        : new SourceRow(null, null, false), properties.authoritativeSourceCode());
    }

    long activeSourceId() {
        return jdbc.execute((ConnectionCallback<Long>) conn ->
                SyncLockProtocol.activeSourceId(conn, properties.authoritativeSourceCode())
                        .orElseThrow(() -> SyncErrors.sourceNotOpen("Nguồn Đào tạo chưa đăng ký hoặc đang tắt.")));
    }

    boolean hasDeadRuns(long sourceId) {
        return Boolean.TRUE.equals(jdbc.execute((ConnectionCallback<Boolean>)
                conn -> inspector.hasDeadRunningRecords(conn, sourceId)));
    }

    void reconcile(long sourceId) {
        jdbc.execute((ConnectionCallback<Void>) conn -> {
            SyncLockProtocol.acquireDispatchLock(conn, sourceId);
            reconciler.reconcileInTransaction(conn, sourceId, "READ_PROBE");
            return null;
        });
    }

    Detail detail(SourceRow source, UUID groupId) {
        if (source.id() == null) {
            throw SyncErrors.notFound("Không tìm thấy nhóm đồng bộ.");
        }
        var loaded = jdbc.execute((ConnectionCallback<SyncGroupStore.GroupDetailWithOperator>)
                conn -> groups.readGroupDetailForSource(conn, source.id(), groupId));
        return Detail.from(loaded.detail(), loaded.operatorName());
    }

    Overview overview(SourceRow row) {
        Long id = row.id();
        var source = new Source(properties.enabled(), Objects.toString(id, null),
                properties.authoritativeSourceCode(), row.name(), row.active());
        Map<String, ResourceSnapshot> states = id == null ? Map.of() : jdbc.execute(
                (ConnectionCallback<Map<String, ResourceSnapshot>>) conn ->
                        inspector.inspectResources(conn, id, SyncResourceRegistry.allResourceNames(), true));
        Map<String, Totals> counts = new HashMap<>();
        Map<String, String> modes = new HashMap<>();
        if (id != null) {
            var parameters = runParameters(id);
            named.query(COUNTS, parameters, rs -> {
                counts.put(rs.getString(1), new Totals(rs.getLong(2), rs.getLong(3)));
            });
            named.query(RUNS + """
                    SELECT resource,run_mode FROM (
                        SELECT resource,run_mode,ROW_NUMBER() OVER(PARTITION BY resource ORDER BY %s) AS rn
                        FROM runs
                    ) ranked WHERE rn=1
                    """.formatted(ORDER), parameters, rs -> {
                modes.put(rs.getString(1), rs.getString(2));
            });
        }
        var resources = SyncResourceRegistry.all().stream().map(entry -> {
            var key = entry.resource();
            return resource(entry, row.active(), states.get(key), counts.getOrDefault(entry.targetTable(), new Totals(0, 0)), modes.get(key));
        }).toList();
        var summaries = id == null ? List.<GroupSummary>of() : groupSummaries(id);
        var active = summaries.stream().filter(group -> "RUNNING".equals(group.status())).toList();
        return new Overview(source, readiness(resources), active, summaries.isEmpty() ? null : summaries.getFirst(), resources);
    }

    private static Resource resource(SyncResourceRegistry.Entry entry, boolean active,
                                     ResourceSnapshot state, Totals counts, String mode) {
        var checkpoint = state != null && state.hasCompletedCheckpoint()
                ? new Checkpoint(state.sourceEpoch(), state.ctVersion(), utc(state.lastSuccessAt())) : null;
        String code = state == null ? null : SyncErrors.publicCode(state.lastErrorCode());
        var error = code == null ? null : new LastError(code, SyncErrors.defaultDetail(code),
                utc(state.lastErrorAt()), state.lastErrorGroupId());
        // Closing a source blocks reads immediately, but does not terminate an existing lease.
        var status = state != null && (active || state.status() == ResourceStatus.RUNNING)
                ? state.status() : ResourceStatus.SOURCE_UNOPENED;
        return new Resource(entry.resource(), entry.domain(), entry.dagOrder(), entry.parents(), active,
                status, active && state.readEligible(),
                active ? state.readIneligibleReason() : "SYNC_BASELINE_REQUIRED",
                state != null && state.dirty(), checkpoint, mode, counts.present(), counts.absent(), error,
                state == null ? null : state.activeGroupId());
    }

    private static Readiness readiness(List<Resource> resources) {
        var epochs = resources.stream().map(Resource::checkpoint).filter(Objects::nonNull)
                .map(Checkpoint::sourceEpoch).distinct().toList();
        return new Readiness(resources.size(),
                resources.stream().filter(Resource::readEligible).count(),
                resources.stream().filter(Resource::dirty).count(),
                resources.stream().filter(item -> item.checkpoint() == null).count(),
                resources.stream().filter(item -> item.status() == ResourceStatus.RUNNING).count(),
                resources.stream().filter(item -> item.lastError() != null).count(),
                epochs.size() <= 1, epochs.size() == 1 ? epochs.getFirst() : null);
    }

    private List<GroupSummary> groupSummaries(long sourceId) {
        return jdbc.query("""
                SELECT g.id,g.goi_goc_id,g.pham_vi,g.trang_thai,g.thoi_diem_tao,g.thoi_diem_bat_dau,g.thoi_diem_ket_thuc,
                       COUNT(*) total,
                       COUNT(CASE WHEN m.trang_thai=N'SUCCESS' THEN 1 END) succeeded,
                       COUNT(CASE WHEN m.trang_thai=N'FAILED' THEN 1 END) failed,
                       COUNT(CASE WHEN m.trang_thai=N'SKIPPED' THEN 1 END) skipped,
                       COUNT(CASE WHEN m.trang_thai=N'INTERRUPTED' THEN 1 END) interrupted,
                       COUNT(CASE WHEN m.trang_thai=N'PENDING' THEN 1 END) pending,
                       COUNT(CASE WHEN m.trang_thai=N'RUNNING' THEN 1 END) running
                FROM dbo.dong_bo_goi g JOIN dbo.dong_bo_goi_muc m ON m.goi_id=g.id
                WHERE g.he_thong_nguon_id=? AND (g.trang_thai=N'RUNNING' OR g.id=(
                    SELECT TOP(1) id FROM dbo.dong_bo_goi WHERE he_thong_nguon_id=?
                    ORDER BY thoi_diem_tao DESC,id DESC))
                GROUP BY g.id,g.goi_goc_id,g.pham_vi,g.trang_thai,g.thoi_diem_tao,g.thoi_diem_bat_dau,g.thoi_diem_ket_thuc
                ORDER BY g.thoi_diem_tao DESC,g.id DESC
                """, (rs, n) -> new GroupSummary(uuid(rs, "id"), uuid(rs, "goi_goc_id"),
                SyncResourceRegistry.Scope.valueOf(rs.getString("pham_vi")), rs.getString("trang_thai"),
                utc(rs.getObject("thoi_diem_tao", OffsetDateTime.class)),
                utc(rs.getObject("thoi_diem_bat_dau", OffsetDateTime.class)),
                utc(rs.getObject("thoi_diem_ket_thuc", OffsetDateTime.class)),
                new GroupSummaryCounts(rs.getInt("total"), rs.getInt("succeeded"), rs.getInt("failed"),
                        rs.getInt("skipped"), rs.getInt("interrupted"), rs.getInt("pending"), rs.getInt("running"))),
                sourceId, sourceId);
    }

    History history(SourceRow source, SyncAdminController.RunsFilter filter) {
        var params = new MapSqlParameterSource("source", source.id())
                .addValue("bindings", SyncResourceRegistry.historyNames());
        String where = " FROM runs WHERE 1=1";
        if (filter.resource() != null) {
            where += " AND resource=:resource";
            params.addValue("resource", filter.resource());
        }
        if (filter.status() != null) {
            where += " AND run_status=:status";
            params.addValue("status", filter.status());
        }
        if (filter.groupId() != null) {
            where += " AND group_id=:groupId";
            params.addValue("groupId", filter.groupId().toString());
        }
        long total = source.id() == null ? 0 : named.queryForObject(RUNS + "SELECT COUNT_BIG(*)" + where, params, Long.class);
        long offset = (long) filter.page() * filter.size();
        long pages = (total + filter.size() - 1) / filter.size();
        var page = new OffsetPage(filter.page(), filter.size(), total, Math.toIntExact(pages));
        List<Run> runs = offset >= total ? List.of() : named.query(RUNS + "SELECT *" + where
                        + " ORDER BY " + ORDER + " OFFSET :offset ROWS FETCH NEXT :limit ROWS ONLY",
                params.addValue("offset", offset).addValue("limit", filter.size()), (rs, n) -> run(rs));
        return new History(runs, page, List.of(), Map.of());
    }

    private static MapSqlParameterSource runParameters(Long id) {
        return new MapSqlParameterSource("source", id).addValue("bindings", SyncResourceRegistry.all().stream()
                .map(SyncResourceRegistry.Entry::resource).toList());
    }

    private static Run run(ResultSet rs) throws SQLException {
        String code = SyncErrors.publicCode(rs.getString("error_code"));
        return new Run(uuid(rs, "run_id"), uuid(rs, "group_id"),
                rs.getString("resource"), rs.getString("run_mode"), rs.getString("run_status"), rs.getLong("processed"),
                utc(rs.getObject("started", OffsetDateTime.class)), utc(rs.getObject("finished", OffsetDateTime.class)),
                code, code == null ? null : SyncErrors.defaultDetail(code), List.of(), reconciliation(rs));
    }

    private static com.fasterxml.jackson.databind.JsonNode reconciliation(ResultSet rs) throws SQLException {
        String raw=rs.getString("reconciliation");
        if(raw==null) return null;
        try { return JSON.readTree(raw); }
        catch(java.io.IOException e) { throw new SQLException("Invalid stored tuition reconciliation",e); }
    }

    private static UUID uuid(ResultSet rs, String column) throws SQLException {
        String value = rs.getString(column);
        return value == null ? null : UUID.fromString(value);
    }
}

package pbl6.ctsv.foundation.sync;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import javax.sql.DataSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SimpleDriverDataSource;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;

import static org.assertj.core.api.Assertions.assertThat;

/** Shared helpers, synthetic fixtures, and real SIS child-process harness for SYNC tests. */
final class SyncTestSupport {
    static final ObjectMapper JSON = new ObjectMapper();
    static final String INSTANCE = "DEV2022";
    static final String SERVICE_KEY = "sync-synthetic-service-key";
    static final UUID DEFAULT_EPOCH = UUID.fromString("11111111-aaaa-4444-bbbb-111111111111");

    private SyncTestSupport() {}

    static void applyFull(
            DurableSyncStore store, long sourceId, String resource, UUID epoch, long version, JsonNode... items)
            throws Exception {
        applyWithTarget(store, sourceId, new JdbcFoundationTarget(resource), epoch, null, version, items);
    }

    static void applyIncremental(
            DurableSyncStore store, long sourceId, String resource, UUID epoch, long fromVersion, long toVersion,
            JsonNode... items) throws Exception {
        applyWithTarget(store, sourceId, new JdbcFoundationTarget(resource), epoch, fromVersion, toVersion, items);
    }

    static void applyIncrementalWithTarget(
            DurableSyncStore store, long sourceId, SyncTarget target, UUID epoch, long fromVersion, long toVersion,
            JsonNode... items) throws Exception {
        applyWithTarget(store, sourceId, target, epoch, fromVersion, toVersion, items);
    }

    private static void applyWithTarget(
            DurableSyncStore store, long sourceId, SyncTarget target, UUID epoch, Long fromVersion, long toVersion,
            JsonNode... items) throws Exception {
        ObjectNode page = JSON.createObjectNode()
                .put("mode", fromVersion == null ? "full" : "incremental")
                .put("source_epoch", epoch.toString())
                .put("export_id", UUID.randomUUID().toString());
        if (fromVersion == null) {
            page.putNull("from_version");
        } else {
            page.put("from_version", Long.toString(fromVersion));
        }
        page.put("to_version", Long.toString(toVersion))
                .put("as_of", "2026-11-12T00:00:00Z")
                .putNull("next_cursor");
        page.set("items", JSON.valueToTree(items));

        try (var lease = store.acquire(sourceId, target.resource())) {
            UUID run = store.beginRun(lease, page);
            var outcome = store.page(lease, run, 1, null, page, target);
            assertThat(outcome.complete()).isTrue();
        }
    }

    static ObjectNode emptyData(String resource) {
        ObjectNode node = JSON.createObjectNode();
        for (var field : FoundationResourceCatalog.resource(resource).fields()) {
            if (!"source_id".equals(field.json())) {
                node.putNull(field.json());
            }
        }
        return node;
    }

    static ObjectNode unitData(String code, String name, String department, boolean active) {
        return emptyData("units")
                .put("unit_code", code)
                .put("unit_name", name)
                .put("department_code", department)
                .put("updated_at", "2026-11-12T00:00:00.1234567Z")
                .put("is_active", active)
                .put("unit_classification", "K");
    }

    static ObjectNode upsertItem(long sourceId, Long changeVersion, ObjectNode data) {
        ObjectNode item = JSON.createObjectNode()
                .put("source_id", Long.toString(sourceId))
                .put("operation", "upsert");
        if (changeVersion == null) {
            item.putNull("change_version");
        } else {
            item.put("change_version", Long.toString(changeVersion));
        }
        item.set("data", data);
        return item;
    }

    static ObjectNode deleteItem(long sourceId, long changeVersion) {
        return JSON.createObjectNode()
                .put("source_id", Long.toString(sourceId))
                .put("operation", "delete")
                .put("change_version", Long.toString(changeVersion))
                .putNull("data");
    }

    static ObjectNode wireFixture(String resource) throws Exception {
        try (var in = SyncTestSupport.class.getResourceAsStream("/fixtures/p02/wire-data.json")) {
            return (ObjectNode) JSON.readTree(in).path("data").path(resource).deepCopy();
        }
    }

    static ObjectNode wirePage(ObjectNode data) {
        var page = JSON.createObjectNode()
                .put("mode", "full")
                .put("source_epoch", "11111111-1111-4111-8111-111111111111")
                .put("export_id", UUID.randomUUID().toString())
                .put("to_version", "12")
                .put("as_of", "2026-11-12T00:00:00Z");
        page.putNull("from_version");
        page.putNull("next_cursor");
        var item = page.putArray("items").addObject()
                .put("source_id", "1")
                .put("operation", "upsert");
        item.putNull("change_version");
        item.set("data", data);
        return page;
    }

    static List<String> wireResources() throws Exception {
        var result = new ArrayList<String>();
        try (var in = SyncTestSupport.class.getResourceAsStream("/fixtures/p02/wire-data.json")) {
            JSON.readTree(in).path("data").fieldNames().forEachRemaining(result::add);
        }
        return result;
    }

    static ObjectNode ethnicityChange(long id, String code) {
        var node = JSON.createObjectNode();
        node.put("source_id", Long.toString(id));
        node.put("operation", "upsert");
        node.putNull("change_version");
        node.set("data", JSON.createObjectNode().put("code", code).put("name", "Dữ liệu giả " + code));
        return node;
    }

    static ObjectNode fullPage(UUID exportId, long upper, String cursor, JsonNode... rows) {
        return fullPage(DEFAULT_EPOCH, exportId, upper, cursor, rows);
    }

    static ObjectNode fullPage(UUID epoch, UUID exportId, long upper, String cursor, JsonNode... rows) {
        var node = JSON.createObjectNode();
        node.put("mode", "full");
        node.put("source_epoch", epoch.toString());
        node.put("export_id", exportId.toString());
        node.putNull("from_version");
        node.put("to_version", Long.toString(upper));
        node.put("as_of", "2026-11-12T01:00:00.123456789Z");
        var items = JSON.createArrayNode();
        for (var row : rows) {
            items.add(row);
        }
        node.set("items", items);
        if (cursor == null) {
            node.putNull("next_cursor");
        } else {
            node.put("next_cursor", cursor);
        }
        return node;
    }

    static long scalar(Connection connection, String sql) throws SQLException {
        try (var statement = connection.createStatement(); var rows = statement.executeQuery(sql)) {
            rows.next();
            return rows.getLong(1);
        }
    }

    static long scalar(DataSource ds, String sql) throws SQLException {
        try (var connection = ds.getConnection()) {
            return scalar(connection, sql);
        }
    }

    static void ensureProjectionTable(DataSource ds) throws SQLException {
        try (var c = ds.getConnection(); var s = c.createStatement()) {
            s.execute("""
                    IF OBJECT_ID('dbo.p02_fixture_projection') IS NULL
                    CREATE TABLE dbo.p02_fixture_projection(
                        id bigint IDENTITY PRIMARY KEY,
                        source_id bigint NULL,
                        external_id bigint NULL,
                        code nvarchar(128) NOT NULL,
                        name nvarchar(512) NULL,
                        present bit NOT NULL DEFAULT 1,
                        local_note nvarchar(128) NULL,
                        parent_id bigint NULL REFERENCES dbo.p02_fixture_projection(id),
                        UNIQUE(source_id, code)
                    )""");
            s.execute("""
                    DECLARE @name sysname=(
                        SELECT TOP(1) i.name FROM sys.indexes i
                        JOIN sys.index_columns ic ON ic.object_id=i.object_id AND ic.index_id=i.index_id
                        JOIN sys.columns x ON x.object_id=ic.object_id AND x.column_id=ic.column_id
                        WHERE i.object_id=OBJECT_ID('dbo.p02_fixture_projection')
                          AND i.is_unique_constraint=1 AND x.name=N'external_id');
                    IF @name IS NOT NULL BEGIN
                        DECLARE @drop nvarchar(max)=N'ALTER TABLE dbo.p02_fixture_projection DROP CONSTRAINT '+QUOTENAME(@name);
                        EXEC sys.sp_executesql @drop;
                    END;
                    IF NOT EXISTS(SELECT 1 FROM sys.indexes
                                  WHERE object_id=OBJECT_ID('dbo.p02_fixture_projection') AND name=N'uq_p02_source')
                        CREATE UNIQUE INDEX uq_p02_source ON dbo.p02_fixture_projection(source_id,external_id)
                        WHERE source_id IS NOT NULL AND external_id IS NOT NULL;
                    """);
        }
    }

    static long localId(JdbcTemplate jdbc, String table, long sourceId, String externalId) {
        return Objects.requireNonNull(jdbc.queryForObject(
                "SELECT id FROM dbo.[" + table + "] WHERE he_thong_nguon_id = ? AND ma_dinh_danh_ben_ngoai = ?",
                Long.class,
                sourceId, externalId));
    }

    static OffsetDateTime backdateSyncTimestamps(JdbcTemplate jdbc, String table, long id) {
        jdbc.update(
                "DECLARE @ts datetimeoffset(7) = DATEADD(day, -1, TODATETIMEOFFSET(SYSUTCDATETIME(), '+00:00'));"
                        + " UPDATE dbo.[" + table + "] SET thoi_diem_dong_bo = @ts, thoi_diem_cap_nhat = @ts WHERE id = ?",
                id);
        return readSyncTimestamp(jdbc, table, id);
    }

    static OffsetDateTime readSyncTimestamp(JdbcTemplate jdbc, String table, long id) {
        return jdbc.queryForObject(
                "SELECT thoi_diem_dong_bo FROM dbo.[" + table + "] WHERE id = ?",
                (ResultSet rs, int rowNum) -> rs.getObject(1, OffsetDateTime.class),
                id);
    }

    static void assertTimestampsEqual(
            JdbcTemplate jdbc, String table, long id, OffsetDateTime expected) {
        Map<String, OffsetDateTime> pair = jdbc.queryForObject(
                "SELECT thoi_diem_dong_bo, thoi_diem_cap_nhat FROM dbo.[" + table + "] WHERE id = ?",
                (rs, rowNum) -> Map.of(
                        "sync", rs.getObject(1, OffsetDateTime.class),
                        "updated", rs.getObject(2, OffsetDateTime.class)),
                id);
        assertThat(pair.get("sync")).as(table + ".thoi_diem_dong_bo").isEqualTo(expected);
        assertThat(pair.get("updated")).as(table + ".thoi_diem_cap_nhat").isEqualTo(expected);
    }

    static SyncGroupOrchestrator.GroupDetail awaitTerminalGroup(
            SyncGroupOrchestrator orchestrator, UUID groupId, Duration timeout) throws InterruptedException {
        long deadline = System.nanoTime() + timeout.toNanos();
        while (System.nanoTime() < deadline) {
            var detail = orchestrator.getGroupDetail(groupId);
            if (!"RUNNING".equals(detail.status())) {
                return detail;
            }
            Thread.sleep(40);
        }
        throw new AssertionError("Timed out waiting for sync group " + groupId + " to reach terminal status");
    }

    static long insertActiveSource(JdbcTemplate jdbc, String code) {
        return jdbc.queryForObject(
                """
                SET NOCOUNT ON;
                INSERT dbo.he_thong_ngoai(ma, ten, loai_he_thong, che_do_ket_noi, dang_hoat_dong)
                VALUES (?, N'SYNC Synthetic Source', N'SIS', N'API', 1);
                SELECT CAST(SCOPE_IDENTITY() AS bigint);
                """,
                Long.class, code);
    }

    static long insertUser(JdbcTemplate jdbc, String email) {
        return jdbc.queryForObject(
                """
                SET NOCOUNT ON;
                INSERT dbo.nguoi_dung(ho_ten, dia_chi_email, dang_hoat_dong, authz_version)
                VALUES (N'SYNC-05 Operator', ?, 1, 1);
                SELECT CAST(SCOPE_IDENTITY() AS bigint);
                """,
                Long.class, email);
    }

    static SyncOrchestratorProperties testProperties(HttpServer server, String sourceCode, int readGateTimeoutMs) {
        return new SyncOrchestratorProperties(
                true,
                sourceCode,
                URI.create("http://127.0.0.1:" + server.getAddress().getPort()),
                SERVICE_KEY,
                SyncTargetTestDatabase.DATABASE_NAME,
                INSTANCE,
                null,
                readGateTimeoutMs,
                2,
                120000);
    }

    static CtHttpClient fastCtClient(URI baseUrl, String resource, int limit) {
        return new CtHttpClient(baseUrl, resource, SERVICE_KEY, limit) {
            @Override
            protected void pause(int attempt) {
                // Fast deterministic retry in IT
            }

            @Override
            protected void pauseComplete(int attempt) {
                // Fast deterministic retry in IT
            }
        };
    }

    static ObjectNode unitItem(String sourceId, String code, String name) {
        ObjectNode row = JSON.createObjectNode()
                .put("source_id", sourceId)
                .put("operation", "upsert");
        row.putNull("change_version");
        ObjectNode data = JSON.createObjectNode()
                .put("unit_code", code)
                .put("unit_name", name)
                .put("is_active", true)
                .put("updated_at", "2026-12-12T00:00:00Z");
        data.putNull("department_code");
        data.putNull("archive_status");
        data.putNull("unit_classification");
        row.set("data", data);
        return row;
    }

    static String ctPage(UUID epoch, long toVersion, String nextCursor, ObjectNode... items) {
        return ctPage(epoch, UUID.randomUUID(), toVersion, nextCursor, items);
    }

    static String ctPage(UUID epoch, UUID exportId, long toVersion, String nextCursor, ObjectNode... items) {
        ObjectNode root = JSON.createObjectNode()
                .put("mode", "full")
                .put("source_epoch", epoch.toString())
                .put("export_id", exportId.toString())
                .put("to_version", Long.toString(toVersion))
                .put("as_of", "2026-12-12T00:00:00Z");
        root.putNull("from_version");
        if (nextCursor == null) {
            root.putNull("next_cursor");
        } else {
            root.put("next_cursor", nextCursor);
        }
        ArrayNode arr = root.putArray("items");
        for (ObjectNode item : items) {
            arr.add(item);
        }
        return root.toString();
    }

    static String ctIncrementalPage(UUID epoch, long fromVersion, long toVersion, String nextCursor, ObjectNode... items) {
        return ctIncrementalPage(UUID.randomUUID(), epoch, fromVersion, toVersion, nextCursor, items);
    }

    static String ctIncrementalPage(
            UUID exportId, UUID epoch, long fromVersion, long toVersion, String nextCursor, ObjectNode... items) {
        ObjectNode root = JSON.createObjectNode()
                .put("mode", "incremental")
                .put("source_epoch", epoch.toString())
                .put("export_id", exportId.toString())
                .put("from_version", Long.toString(fromVersion))
                .put("to_version", Long.toString(toVersion))
                .put("as_of", "2026-12-12T00:00:00Z");
        if (nextCursor == null) {
            root.putNull("next_cursor");
        } else {
            root.put("next_cursor", nextCursor);
        }
        ArrayNode arr = root.putArray("items");
        for (ObjectNode item : items) {
            arr.add(item);
        }
        return root.toString();
    }

    static ObjectNode ctItem(String sourceId, Map<String, String> fields) {
        ObjectNode row = JSON.createObjectNode()
                .put("source_id", sourceId)
                .put("operation", "upsert");
        row.putNull("change_version");
        ObjectNode data = JSON.createObjectNode();
        fields.forEach((k, v) -> {
            if (v == null) {
                data.putNull(k);
            } else {
                data.put(k, v);
            }
        });
        row.set("data", data);
        return row;
    }

    static Map<String, String> planData(String code, String name, String academicYear) {
        var m = new LinkedHashMap<String, String>();
        m.put("code", code);
        m.put("name", name);
        m.put("source_day", null);
        m.put("source_first_week", null);
        m.put("weeks", null);
        m.put("source_start_day", null);
        m.put("major_code_source", null);
        m.put("academic_year_source", academicYear);
        return m;
    }

    static Map<String, String> nationalMajorData(String code, String name) {
        var m = new LinkedHashMap<String, String>();
        m.put("code", code);
        m.put("name", name);
        m.put("education_level", null);
        return m;
    }

    static Map<String, String> staffData(String code, String unitSourceId, String fullName) {
        var m = new LinkedHashMap<String, String>();
        m.put("staff_code", code);
        m.put("unit_source_id", unitSourceId);
        m.put("full_name", fullName);
        m.put("position_code", "CV1209");
        m.put("email", "staff." + code.toLowerCase() + "@dut.udn.vn");
        m.put("retirement_status", null);
        m.put("expiry_status", null);
        m.put("unit_affiliation_code", null);
        m.put("department_code", null);
        return m;
    }

    static Map<String, String> programData(String code, String planId, String natId) {
        var m = new LinkedHashMap<String, String>();
        m.put("code", code);
        m.put("name", "CTĐT " + code);
        m.put("national_major_source_id", natId);
        m.put("education_level", null);
        m.put("credits", null);
        m.put("semester_count", null);
        m.put("teaching_language", null);
        m.put("source_start", null);
        m.put("source_end", null);
        m.put("start_plan_source_id", planId);
        m.put("end_plan_source_id", null);
        m.put("classification_symbol", null);
        m.put("usage_flag_source", null);
        m.put("education_level_code", null);
        m.put("new_name", null);
        m.put("curriculum_type", null);
        return m;
    }

    static boolean handleCompleteIfPost(HttpExchange exchange) throws IOException {
        if ("POST".equals(exchange.getRequestMethod()) && exchange.getRequestURI().getPath().endsWith("/complete")) {
            sendJson(exchange, 200, "{\"export_id\":\"" + UUID.randomUUID() + "\",\"status\":\"completed\",\"released\":true}");
            return true;
        }
        return false;
    }

    private static String problemJson(int status, String code, String instance) {
        return JSON.createObjectNode()
                .put("type", "urn:problem:sis:" + code.toLowerCase().replace('_', '-'))
                .put("title", code)
                .put("status", status)
                .put("detail", code)
                .put("instance", instance)
                .put("code", code)
                .put("traceId", UUID.randomUUID().toString())
                .toString();
    }

    static void sendProblem(HttpExchange exchange, int status, String code) throws IOException {
        byte[] bytes = problemJson(status, code, exchange.getRequestURI().getPath()).getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/problem+json");
        exchange.getResponseHeaders().set("Cache-Control", "no-store");
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }

    static void sendJson(HttpExchange exchange, int status, String jsonBody) throws IOException {
        byte[] bytes = jsonBody.getBytes(StandardCharsets.UTF_8);
        exchange.getResponseHeaders().set("Content-Type", "application/json");
        exchange.getResponseHeaders().set("Cache-Control", "no-store");
        exchange.sendResponseHeaders(status, bytes.length);
        exchange.getResponseBody().write(bytes);
        exchange.close();
    }

    static String shortId() {
        return UUID.randomUUID().toString().replace("-", "").substring(0, 8);
    }

    static void assertHibernateValidate(DataSource ds) {
        var factoryBean = new LocalContainerEntityManagerFactoryBean();
        factoryBean.setDataSource(ds);
        factoryBean.setPackagesToScan("pbl6.ctsv");
        factoryBean.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
        factoryBean.setJpaPropertyMap(Map.of(
                "hibernate.hbm2ddl.auto", "validate",
                "hibernate.hbm2ddl.jdbc_metadata_extraction_strategy", "individually"));
        factoryBean.afterPropertiesSet();
        try {
            assertThat(factoryBean.getObject()).isNotNull();
        } finally {
            factoryBean.destroy();
        }
    }

    /** Real SIS Spring Boot child process against sis_sync_test; restarts keep the same epoch and SQL state. */
    static final class SisProviderProcess implements AutoCloseable {
        static final Path OUT = Path.of("target", "p02-resources");
        final String key = UUID.randomUUID().toString();
        final String denied = UUID.randomUUID().toString();
        UUID epoch = UUID.randomUUID();
        final Path spool = OUT.resolve("spool-" + UUID.randomUUID());
        final int maxSlots;
        Process process;
        URI uri;

        SisProviderProcess() {
            this(2);
        }

        SisProviderProcess(int maxSlots) {
            this.maxSlots = maxSlots;
        }

        void start() throws Exception {
            close();
            Files.createDirectories(OUT);
            String cp = Path.of("..", "daotao", "target", "classes").toAbsolutePath()
                    + java.io.File.pathSeparator
                    + System.getProperty("surefire.test.class.path", System.getProperty("java.class.path"));
            Path log = OUT.resolve("provider-" + UUID.randomUUID() + ".log");
            var builder = new ProcessBuilder(
                    Path.of(System.getProperty("java.home"), "bin", "java.exe").toString(),
                    "-Xmx132m", "-Xms18m", "-XX:TieredStopAtLevel=1", "-XX:+UseSerialGC",
                    "-cp", cp, "pbl6.daotao.DaotaoApplication",
                    "--spring.profiles.active=local",
                    "--server.address=127.0.0.1",
                    "--server.port=0",
                    "--ct26.enabled=true");
            String jdbc = ((SimpleDriverDataSource) ProviderTestDatabase.dataSource()).getUrl()
                    + "integratedSecurity=true;encrypt=true;trustServerCertificate=true;connectRetryCount=0;";
            var allResources = FoundationResourceCatalog.all().stream()
                    .map(FoundationResourceCatalog.Resource::resource)
                    .toList();
            builder.environment().put("SIS_JDBC_URL", jdbc);
            builder.environment().put("SIS_SPOOL_DIRECTORY", spool.toAbsolutePath().toString());
            builder.environment().put("SIS_SERVICE_RESOURCES", String.join(",", allResources));
            builder.environment().put("SIS_SOURCE_EPOCH", epoch.toString());
            builder.environment().put("SIS_SERVICE_KEY", key);
            builder.environment().put("SPRING_APPLICATION_JSON", JSON.writeValueAsString(Map.of(
                    "sis", Map.of("ct26", Map.of(
                            "sourceEpoch", epoch.toString(),
                            "spoolDirectory", spool.toAbsolutePath().toString(),
                            "spool", Map.of("maxSlots", maxSlots),
                            "serviceKeys", Map.of("ctsv", key, "denied", denied),
                            "serviceResources", Map.of("ctsv", allResources, "denied", List.of()))))));
            process = builder.redirectErrorStream(true).redirectOutput(log.toFile()).start();
            long deadline = System.nanoTime() + Duration.ofSeconds(45).toNanos();
            while (process.isAlive() && System.nanoTime() < deadline) {
                if (Files.exists(log)) {
                    String text = Files.readString(log);
                    var matcher = Pattern.compile("Tomcat started on port (\\d+)").matcher(text);
                    if (matcher.find()) {
                        if (text.contains(key) || text.contains(denied)) {
                            throw new IllegalStateException("Credential leaked");
                        }
                        uri = URI.create("http://127.0.0.1:" + matcher.group(1));
                        return;
                    }
                }
                Thread.sleep(100);
            }
            close();
            throw new IllegalStateException("SIS startup failed; inspect " + log);
        }

        @Override
        public void close() throws Exception {
            if (process != null && process.isAlive()) {
                process.destroy();
                if (!process.waitFor(10, TimeUnit.SECONDS)) {
                    process.destroyForcibly().waitFor();
                }
            }
        }
    }

    /** Synthetic 24-resource fixture writer against guarded sis_sync_test. */
    static final class SisSyntheticFixture {
        static final List<JsonNode> RESOURCES = load();

        private SisSyntheticFixture() {}

        private static List<JsonNode> load() {
            try (var in = SyncTestSupport.class.getResourceAsStream("/fixtures/p02/resources.json")) {
                var result = new ArrayList<JsonNode>();
                for (var r : JSON.readTree(in).path("resources")) {
                    result.add(r);
                }
                return result;
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
        }

        static JsonNode resource(String name) {
            return RESOURCES.stream()
                    .filter(r -> r.path("resource").asText().equals(name))
                    .findFirst()
                    .orElseThrow();
        }

        static void seed() throws Exception {
            for (int i = RESOURCES.size() - 1; i >= 0; i--) {
                deleteProbe(RESOURCES.get(i).path("resource").asText());
            }
            for (var spec : RESOURCES) {
                for (int i = 0; i < 3; i++) {
                    write(spec, spec.path("rows").get(i));
                }
            }
        }

        static void write(JsonNode spec, JsonNode row) throws Exception {
            String table = spec.path("table").asText();
            String key = spec.path("key").asText();
            long id = row.path(key).asLong();
            try (var c = ProviderTestDatabase.open()) {
                ProviderTestDatabase.guard(c);
                boolean exists;
                try (var s = c.prepareStatement("SELECT COUNT(*) FROM dbo.[" + table + "] WHERE [" + key + "]=?")) {
                    s.setLong(1, id);
                    try (var r = s.executeQuery()) {
                        r.next();
                        exists = r.getInt(1) > 0;
                    }
                }
                var columns = new ArrayList<String>();
                row.fieldNames().forEachRemaining(columns::add);
                if (exists) {
                    columns.remove(key);
                }
                String sql = exists
                        ? "UPDATE dbo.[" + table + "] SET "
                                + String.join(",", columns.stream().map(k -> "[" + k + "]=?").toList())
                                + " WHERE [" + key + "]=?"
                        : "INSERT dbo.[" + table + "] ("
                                + String.join(",", columns.stream().map(k -> "[" + k + "]").toList())
                                + ") VALUES (" + String.join(",", Collections.nCopies(columns.size(), "?")) + ")";
                boolean identity = spec.path("identity").asBoolean() && !exists;
                if (identity) {
                    try (var s = c.createStatement()) {
                        s.execute("SET IDENTITY_INSERT dbo.[" + table + "] ON");
                    }
                }
                try (var s = c.prepareStatement(sql)) {
                    int index = 1;
                    for (var col : columns) {
                        var v = row.path(col);
                        if (v.isNull()) {
                            s.setObject(index++, null);
                        } else if (v.isIntegralNumber()) {
                            s.setLong(index++, v.longValue());
                        } else {
                            s.setString(index++, v.asText());
                        }
                    }
                    if (exists) {
                        s.setLong(index, id);
                    }
                    s.executeUpdate();
                } finally {
                    if (identity) {
                        try (var s = c.createStatement()) {
                            s.execute("SET IDENTITY_INSERT dbo.[" + table + "] OFF");
                        }
                    }
                }
                if ("DonVi".equals(table)) {
                    try (var readTime = c.prepareStatement("SELECT thoi_diem_cap_nhat FROM dbo.DonVi WHERE ID=?")) {
                        readTime.setLong(1, id);
                        try (var actual = readTime.executeQuery()) {
                            if (!actual.next()) {
                                throw new IllegalStateException("Missing synthetic unit");
                            }
                            ((ObjectNode) row).put("thoi_diem_cap_nhat",
                                    actual.getObject(1, OffsetDateTime.class).toInstant().toString());
                        }
                    }
                }
            }
        }

        static void deleteProbe(String resource) throws Exception {
            var r = resource(resource);
            try (var c = ProviderTestDatabase.open();
                 var s = c.prepareStatement(
                         "DELETE dbo.[" + r.path("table").asText() + "] WHERE [" + r.path("key").asText() + "]=?")) {
                ProviderTestDatabase.guard(c);
                s.setLong(1, r.path("rows").get(3).path(r.path("key").asText()).asLong());
                s.executeUpdate();
            }
        }
    }
}

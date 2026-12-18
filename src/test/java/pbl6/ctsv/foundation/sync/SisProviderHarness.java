package pbl6.ctsv.foundation.sync;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.microsoft.sqlserver.jdbc.SQLServerDriver;
import jakarta.persistence.EntityManager;
import java.io.File;
import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.SQLException;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Properties;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import javax.sql.DataSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.jdbc.datasource.SimpleDriverDataSource;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.foundation.api.AcademicSemesterSource;
import pbl6.ctsv.foundation.api.FoundationSyncReadPort;
import pbl6.ctsv.foundation.api.StaffReferenceSource;
import pbl6.ctsv.foundation.api.StudentReferenceSource;
import pbl6.ctsv.foundation.repository.FoundationRepository;
import pbl6.ctsv.foundation.repository.JdbcStaffReferenceRepository;
import pbl6.ctsv.foundation.repository.JdbcStudentReferenceRepository;

import static org.assertj.core.api.Assertions.assertThat;
import static pbl6.ctsv.foundation.sync.SyncTestSupport.awaitTerminalGroup;
import static pbl6.ctsv.foundation.sync.SyncTestSupport.insertActiveSource;

/**
 * Unified guarded provider test database ({@code sis_sync_test}), child DaoTao Spring Boot process,
 * synthetic 27-resource writer, CSV loader, and real 2-backend trace harness.
 */
public final class SisProviderHarness {

    public static final String DATABASE_NAME = "sis_sync_test";
    private static final String EXPECTED_INSTANCE = "DEV2022";
    private static final String OWNER_MARKER = "ctsv-sync-test-v1";
    private static final String TRACE_CODE = "SYNC09-SYNTHETIC";
    private static final ObjectMapper JSON = new ObjectMapper();

    private static final List<String> SIS_CLEAR_ORDER = List.of(
            "HocPhiCanNop",
            "HocPhiNop",
            "KhoaPhongChiTiet",
            "KhoaPhong",
            "LichSuDungPhong",
            "PhongHoc",
            "TieuThuc",
            "DiemKyHoc",
            "KhungCT",
            "LopHocPhan",
            "HocPhan",
            "GhepLopSinhHoat",
            "PhanLopRenLuyen",
            "PhanCongLop",
            "HocVu",
            "CVHT_GV",
            "HoSoSV",
            "HoSoCanBo",
            "Lop",
            "Nganh",
            "NganhQG",
            "KhoaHoc",
            "KeHoach",
            "DiaPhuong",
            "QuocTich",
            "DanToc",
            "DonVi");

    private SisProviderHarness() {}

    // ---- Guarded sis_sync_test database access (accepts -Dsync.sql.port OR P00_SQL_PORT) ----

    static DataSource providerDataSource() throws SQLException {
        SyncTargetTestDatabase.requireOptIn();
        String port = SyncTargetTestDatabase.resolvePort(
                System.getProperty("sync.sql.port"), System.getenv("P00_SQL_PORT"));
        var options = new Properties();
        options.setProperty("integratedSecurity", "true");
        options.setProperty("encrypt", "true");
        options.setProperty("trustServerCertificate", "true");
        options.setProperty("connectRetryCount", "0");
        options.setProperty("loginTimeout", "5");
        options.setProperty("socketTimeout", "45000");
        var ds = new SimpleDriverDataSource(
                new SQLServerDriver(),
                "jdbc:sqlserver://localhost:" + port + ";databaseName=" + DATABASE_NAME + ";",
                options);
        try (var connection = ds.getConnection()) {
            guardProvider(connection);
        }
        return ds;
    }

    static Connection openProvider() throws SQLException {
        var connection = providerDataSource().getConnection();
        try {
            guardProvider(connection);
            return connection;
        } catch (Exception e) {
            connection.close();
            throw e;
        }
    }

    static void guardProvider(Connection connection) throws SQLException {
        SyncTargetTestDatabase.requireOptIn();
        String sql = """
                SELECT DB_NAME(),
                       CONVERT(nvarchar(128), SERVERPROPERTY('InstanceName')),
                       (SELECT CONVERT(nvarchar(128), value)
                        FROM sys.extended_properties
                        WHERE class = 0 AND name = N'sync_test_owner'),
                       SUSER_SNAME(owner_sid),
                       SUSER_SNAME(),
                       IS_MEMBER('db_owner'),
                       compatibility_level,
                       collation_name
                FROM sys.databases
                WHERE database_id = DB_ID()
                """;
        try (var statement = connection.createStatement();
             var rows = statement.executeQuery(sql)) {
            boolean ok = rows.next()
                    && DATABASE_NAME.equals(rows.getString(1))
                    && EXPECTED_INSTANCE.equalsIgnoreCase(rows.getString(2))
                    && OWNER_MARKER.equals(rows.getString(3))
                    && Objects.equals(rows.getString(4), rows.getString(5))
                    && rows.getInt(6) == 1
                    && rows.getInt(7) == 160
                    && "Vietnamese_100_CI_AS_SC".equals(rows.getString(8));
            if (!ok) {
                throw new IllegalStateException("Provider test target/owner/marker mismatch; no mutation allowed");
            }
        }
    }

    static long providerScalar(String sql) throws SQLException {
        try (var connection = openProvider();
             var statement = connection.createStatement();
             var rows = statement.executeQuery(sql)) {
            if (!rows.next()) {
                throw new IllegalStateException("No scalar");
            }
            return rows.getLong(1);
        }
    }

    // ---- Real 2-backend CSV trace harness (used by DrlSourceTraceIT) ----

    public record Trace(JdbcTemplate jdbc, long sourceId, UUID epoch, FoundationSyncReadPort port) {
        public AcademicSemesterSource semesters(EntityManager em) {
            return new FoundationRepository(em, jdbc);
        }

        public StudentReferenceSource students() {
            return new JdbcStudentReferenceRepository(jdbc);
        }

        public StaffReferenceSource staff() {
            return new JdbcStaffReferenceRepository(jdbc);
        }

        public long local(String resource, long externalId) {
            String table = SyncResourceRegistry.spec(resource).target();
            return SyncTestSupport.localId(jdbc, table, sourceId, Long.toString(externalId));
        }
    }

    public static Trace synchronize(Set<String> resources, Path csvDir) throws Exception {
        ProviderProcess.classesDirectory();
        var ds = SyncTargetTestDatabase.dataSource();
        replaceCsvFixtures(resources, csvDir);
        try {
            return runTraceGroup(ds, resources);
        } finally {
            // No follow-up test should inherit thousands of SIS rows or a reference to an inactive parent.
            replaceCsvFixtures(Set.of(), csvDir);
        }
    }

    private static Trace runTraceGroup(DataSource ds, Set<String> resources) throws Exception {
        var sis = new JdbcTemplate(providerDataSource());
        assertThat(sis.queryForList("""
                SELECT c.DonViID FROM dbo.HoSoCanBo c LEFT JOIN dbo.DonVi u ON u.ID = c.DonViID
                WHERE c.DonViID IS NOT NULL AND (u.ID IS NULL OR u.dang_hoat_dong = 0)
                """, Long.class)).containsExactlyInAnyOrder(13L, 18L);
        SyncTargetTestDatabase.resetAndMigrate(null).validate();
        var jdbc = new JdbcTemplate(ds);
        var manager = new DataSourceTransactionManager(ds);
        var inspector = new SyncReadinessInspector();
        var port = new JdbcFoundationSyncReadPort(jdbc, TRACE_CODE, inspector);
        long source = insertActiveSource(jdbc, TRACE_CODE);
        try (var provider = new ProviderProcess()) {
            provider.start();
            var props = new SyncOrchestratorProperties(
                    true, TRACE_CODE, provider.uri, provider.key,
                    SyncTargetTestDatabase.DATABASE_NAME, EXPECTED_INSTANCE, null, 5000, 1, 120000);
            try (var worker = new SyncGroupOrchestrator(
                    ds, manager, SyncDedicatedDataSource.wrapExternal(ds), props, new SyncReconciler(), inspector)) {
                var request = new SyncGroupOrchestrator.DispatchCommand(
                        source, SyncResourceRegistry.Scope.CUSTOM, List.copyOf(resources),
                        "Synthetic SIS trace", null, null, null);
                var group = awaitTerminalGroup(worker, worker.dispatch(request).groupId(), Duration.ofMinutes(12));
                assertThat(group.status()).isEqualTo("SUCCESS");
                assertThat(group.items()).hasSize(resources.size()).allSatisfy(item -> {
                    assertThat(item.status()).as(item.resource()).isEqualTo("SUCCESS");
                    assertThat(item.runId()).isNotNull();
                });
                var trace = new Trace(jdbc, source, provider.epoch, port);
                checkInactiveUnitLink(trace, 207, 13);
                checkInactiveUnitLink(trace, 210, 18);
                var context = new TransactionTemplate(manager).execute(status ->
                        port.acquireVerifiedSnapshotGate(resources));
                assertThat(context.sourceEpoch()).isEqualTo(provider.epoch);
                assertThat(context.sourceId()).isEqualTo(source);
                checkCheckpoints(trace, resources, group.groupId());
                return trace;
            }
        }
    }

    private static void checkInactiveUnitLink(Trace trace, long staff, long unit) {
        assertThat(trace.jdbc().queryForObject("""
                SELECT COUNT(*) FROM dbo.can_bo c
                JOIN dbo.don_vi u ON u.id = c.don_vi_nguon_id AND u.he_thong_nguon_id = c.he_thong_nguon_id
                JOIN dbo.dong_bo_hien_dien h ON h.he_thong_nguon_id = u.he_thong_nguon_id
                  AND h.tai_nguyen = N'units' AND h.local_id = u.id AND h.source_id = ?
                WHERE c.he_thong_nguon_id = ? AND c.id = ? AND c.dang_hien_dien_nguon = 1
                  AND c.don_vi_nguon_id_goc_nguon = ? AND u.id = ?
                  AND u.dang_hien_dien_nguon = 0 AND h.dang_hien_dien = 0
                """, Integer.class, unit, trace.sourceId(), trace.local("staff", staff),
                Long.toString(unit), trace.local("units", unit)))
                .as("staff %d -> unit %d", staff, unit).isOne();
    }

    private static void checkCheckpoints(Trace trace, Set<String> resources, UUID groupId) {
        var checkpoints = trace.jdbc().queryForList("""
                SELECT t.tai_nguyen, t.ct_version, l.id, l.goi_id, l.so_ban_ghi
                FROM dbo.dong_bo_trang_thai t JOIN dbo.dong_bo_luot l
                  ON l.id = t.luot_thanh_cong AND l.he_thong_nguon_id = t.he_thong_nguon_id
                 AND l.tai_nguyen = t.tai_nguyen
                 AND l.source_epoch = t.source_epoch AND l.den_version = t.ct_version
                WHERE t.he_thong_nguon_id = ? AND t.source_epoch = ? AND t.dang_ghi_do = 0
                  AND l.trang_thai = 'SUCCESS' AND l.goi_id = ?
                ORDER BY t.tai_nguyen
                """, trace.sourceId(), trace.epoch(), groupId);
        assertThat(checkpoints).extracting(row -> row.get("tai_nguyen"))
                .containsExactlyInAnyOrderElementsOf(resources);
    }

    private static void replaceCsvFixtures(Set<String> resources, Path csvDir) throws Exception {
        var ordered = SyncResourceRegistry.sortByDagOrder(resources);
        for (String name : ordered) {
            assertThat(Files.isRegularFile(csvDir.resolve(SyncResourceRegistry.spec(name).table() + ".csv"))).as(name).isTrue();
        }
        try (var connection = openProvider()) {
            connection.setAutoCommit(false);
            try {
                try (var statement = connection.createStatement()) {
                    for (String table : SIS_CLEAR_ORDER) {
                        statement.executeUpdate("DELETE FROM dbo.[" + table + "]");
                    }
                }
                for (String name : ordered) {
                    insertCsvResource(connection, SyncResourceRegistry.spec(name), csvDir);
                }
                connection.commit();
            } catch (Exception | AssertionError failure) {
                connection.rollback();
                throw failure;
            }
        }
    }

    private static void insertCsvResource(Connection connection, SyncResourceRegistry.ResourceSpec spec,
                                          Path csvDir) throws Exception {
        var fields = spec.fields();
        String table = "dbo.[" + spec.table() + "]";
        try (var reader = Files.newBufferedReader(csvDir.resolve(spec.table() + ".csv"));
             var statement = connection.createStatement()) {
            var header = Arrays.asList(reader.readLine().replace("\uFEFF", "").split(",", -1));
            var headerSet = Set.copyOf(header);
            var bySql = fields.stream().collect(Collectors.toMap(SyncResourceRegistry.Field::sql, f -> f));
            assertThat(header).doesNotHaveDuplicates().allMatch(bySql::containsKey);
            for (var field : fields) {
                if (!field.nullable()) {
                    assertThat(headerSet).as(spec.table() + "." + field.sql()).contains(field.sql());
                }
            }
            var presentFields = fields.stream().filter(f -> headerSet.contains(f.sql())).toList();
            String columns = presentFields.stream().map(field -> "[" + field.sql() + "]").collect(Collectors.joining(","));
            String types = presentFields.stream().map(field -> "[" + field.sql() + "] " + field.sqlType())
                    .collect(Collectors.joining(","));
            String sql = "INSERT " + table + " (" + columns + ") SELECT " + columns + " FROM OPENJSON(?) WITH (" + types + ")";
            try (var insert = connection.prepareStatement(sql)) {
                var batch = JSON.createArrayNode();
                statement.execute("SET IDENTITY_INSERT " + table + " ON");
                try {
                    for (String line; (line = reader.readLine()) != null;) {
                        String[] values = line.split(",", -1);
                        if (line.contains("\"") || values.length != header.size()) {
                            throw new IllegalArgumentException("Unexpected CSV format in " + spec.table());
                        }
                        var row = batch.addObject();
                        for (int i = 0; i < values.length; i++) {
                            // Empty LopGhep denotes an ordinary class; other blank fields are missing.
                            if (!values[i].isEmpty() || "LopGhep".equals(header.get(i))) {
                                row.put(header.get(i), values[i]);
                            }
                        }
                        if (batch.size() == 500) {
                            insert.setNString(1, batch.toString());
                            insert.executeUpdate();
                            batch.removeAll();
                        }
                    }
                    if (!batch.isEmpty()) {
                        insert.setNString(1, batch.toString());
                        insert.executeUpdate();
                    }
                } finally {
                    statement.execute("SET IDENTITY_INSERT " + table + " OFF");
                }
            }
        }
    }

    // ---- Real DaoTao child Spring Boot process against sis_sync_test ----

    static final class ProviderProcess implements AutoCloseable {
        static final Path OUT = Path.of("target", "p02-resources");
        final String key = UUID.randomUUID().toString();
        final String denied = UUID.randomUUID().toString();
        UUID epoch = UUID.randomUUID();
        final Path spool = OUT.resolve("spool-" + UUID.randomUUID());
        final int maxSlots;
        Process process;
        URI uri;

        ProviderProcess() {
            this(2);
        }

        ProviderProcess(int maxSlots) {
            this.maxSlots = maxSlots;
        }

        static Path classesDirectory() {
            String configured = System.getProperty("sync.daotao.classes");
            Path dir = configured == null ? Path.of("..", "daotao", "target", "classes") : Path.of(configured);
            if (!Files.isRegularFile(dir.resolve("pbl6/daotao/DaotaoApplication.class"))) {
                throw new IllegalStateException("Compile DaoTao and set -Dsync.daotao.classes=<path to target/classes>");
            }
            return dir.toAbsolutePath().normalize();
        }

        void start() throws Exception {
            close();
            Files.createDirectories(OUT);
            String cp = classesDirectory()
                    + File.pathSeparator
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
            String jdbc = ((SimpleDriverDataSource) providerDataSource()).getUrl()
                    + "integratedSecurity=true;encrypt=true;trustServerCertificate=true;connectRetryCount=0;";
            var allResources = List.copyOf(SyncResourceRegistry.allResourceNames());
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

    // ---- Synthetic 25-direct-resource + tuition fixture writer against sis_sync_test ----

    static final class SyntheticFixture {
        static final List<JsonNode> RESOURCES = load();

        private SyntheticFixture() {}

        private static List<JsonNode> load() {
            try (var in = SisProviderHarness.class.getResourceAsStream("/fixtures/p02/resources.json")) {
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
            try (var c = openProvider()) {
                guardProvider(c);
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
            try (var c = openProvider();
                 var s = c.prepareStatement(
                         "DELETE dbo.[" + r.path("table").asText() + "] WHERE [" + r.path("key").asText() + "]=?")) {
                guardProvider(c);
                s.setLong(1, r.path("rows").get(3).path(r.path("key").asText()).asLong());
                s.executeUpdate();
            }
        }
    }
}

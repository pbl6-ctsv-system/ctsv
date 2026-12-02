package pbl6.ctsv.foundation.authz;

import java.util.Map;
import java.util.Properties;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SimpleDriverDataSource;

/** Task-owned AUTHZ test databases only. Upgrade milestones are explicit and never fall back to DEV. */
public final class AuthzTestDatabase {
    public static final String FRESH = "ctsv_authz_fresh_test";
    public static final String UPGRADE = "ctsv_authz_upgrade_test";
    public static final int MIN_UPGRADE_VERSION = 59;
    public static final int LATEST_VERSION = 69;

    private static final Map<String, String> MARKERS = Map.of(
            FRESH, "ctsv-authz-fresh-test",
            UPGRADE, "ctsv-authz-upgrade-test");

    public static DataSource source(String databaseName) throws Exception {
        if (!Boolean.getBoolean("authz.test.enabled") || !MARKERS.containsKey(databaseName)) {
            throw new IllegalStateException("Explicit AUTHZ opt-in and allowlisted database required");
        }
        String port = System.getenv("P00_SQL_PORT");
        if (port == null || !port.matches("[1-9][0-9]{0,4}") || Integer.parseInt(port) > 65535) {
            throw new IllegalStateException("Verified SQL port required");
        }

        var options = new Properties();
        options.setProperty("integratedSecurity", "true");
        options.setProperty("encrypt", "true");
        options.setProperty("trustServerCertificate", "true");

        var dataSource = new SimpleDriverDataSource(
                new com.microsoft.sqlserver.jdbc.SQLServerDriver(),
                "jdbc:sqlserver://localhost:" + port + ";databaseName=" + databaseName
                        + ";connectRetryCount=0;loginTimeout=5;socketTimeout=30000",
                options);

        verifyTargetIdentity(dataSource, databaseName);
        return dataSource;
    }

    public static DataSource migrateFresh() throws Exception {
        return migrate(FRESH, Integer.toString(LATEST_VERSION));
    }

    public static DataSource migrateUpgrade(String targetVersion) throws Exception {
        int milestone = parseAuthorizedMilestone(targetVersion);
        return migrate(UPGRADE, Integer.toString(milestone));
    }

    private static int parseAuthorizedMilestone(String targetVersion) {
        if (targetVersion != null && targetVersion.matches("[0-9]{1,4}")) {
            int version = Integer.parseInt(targetVersion);
            if (version >= MIN_UPGRADE_VERSION && version <= LATEST_VERSION) {
                return version;
            }
        }
        throw new IllegalArgumentException(
                "AUTHZ upgrade milestone must be " + MIN_UPGRADE_VERSION + " through " + LATEST_VERSION);
    }

    private static void verifyTargetIdentity(DataSource dataSource, String expectedName) throws Exception {
        String verificationSql = """
                SELECT DB_NAME(),
                       CONVERT(nvarchar(128), SERVERPROPERTY('InstanceName')),
                       IIF(owner_sid = SUSER_SID(), 1, 0),
                       IS_MEMBER('db_owner'),
                       compatibility_level,
                       collation_name,
                       (SELECT CONVERT(nvarchar(128), value)
                        FROM sys.extended_properties
                        WHERE class = 0 AND name = N'authz_test_owner')
                FROM sys.databases
                WHERE database_id = DB_ID()
                """;
        try (var connection = dataSource.getConnection();
             var statement = connection.createStatement();
             var rows = statement.executeQuery(verificationSql)) {
            boolean matches = rows.next()
                    && expectedName.equals(rows.getString(1))
                    && "DEV2022".equals(rows.getString(2))
                    && rows.getInt(3) == 1
                    && rows.getInt(4) == 1
                    && rows.getInt(5) == 160
                    && "Vietnamese_100_CI_AS_SC".equals(rows.getString(6))
                    && MARKERS.get(expectedName).equals(rows.getString(7));
            if (!matches) {
                throw new IllegalStateException("AUTHZ SQL target/owner/db_owner/marker mismatch");
            }
        }
    }

    private static DataSource migrate(String databaseName, String targetVersion) throws Exception {
        var dataSource = source(databaseName);
        var jdbc = new JdbcTemplate(dataSource);
        int appliedVersion = jdbc.queryForObject("""
                IF OBJECT_ID('dbo.flyway_schema_history') IS NULL SELECT 0;
                ELSE SELECT COALESCE(MAX(CONVERT(int, version)), 0)
                     FROM dbo.flyway_schema_history
                     WHERE success = 1;
                """, Integer.class);
        if (appliedVersion > Integer.parseInt(targetVersion)) {
            throw new IllegalStateException(
                    "Never target a milestone below the applied AUTHZ database version " + appliedVersion);
        }

        var flyway = Flyway.configure()
                .dataSource(dataSource)
                .target(targetVersion)
                .cleanDisabled(true)
                .baselineOnMigrate(false)
                .load();
        flyway.migrate();
        flyway.validate();
        return dataSource;
    }

    private AuthzTestDatabase() {}
}

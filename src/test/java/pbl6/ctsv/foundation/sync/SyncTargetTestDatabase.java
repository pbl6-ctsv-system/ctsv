package pbl6.ctsv.foundation.sync;

import com.microsoft.sqlserver.jdbc.SQLServerDriver;
import com.microsoft.sqlserver.jdbc.SQLServerException;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Properties;
import javax.sql.DataSource;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.flywaydb.core.Flyway;
import org.springframework.jdbc.datasource.SimpleDriverDataSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Guarded access to the dedicated SYNC SQL Server target test database ({@code ctsv_sync_test}).
 * Never falls back to {@code ctsv_dev}, {@code sis_dev}, {@code ctsv_authz_fresh_test}, or {@code ctsv_drl_fresh_test}.
 */
public final class SyncTargetTestDatabase {

    public static final String DATABASE_NAME = "ctsv_sync_test";
    private static final String EXPECTED_INSTANCE = "DEV2022";
    private static final String OWNER_MARKER = "ctsv-sync-test-v1";
    private static volatile boolean verifiedLatest = false;

    private SyncTargetTestDatabase() {}

    public static DataSource dataSource() throws SQLException {
        var ds = createDriverDataSource();
        try (var connection = ds.getConnection()) {
            guard(connection);
        }
        return ds;
    }

    public static void guard(Connection connection) throws SQLException {
        requireOptIn();
        String sql = """
                SELECT DB_NAME(),
                       CONVERT(nvarchar(128), SERVERPROPERTY('InstanceName')),
                       IIF(owner_sid = SUSER_SID(), 1, 0),
                       IS_MEMBER('db_owner'),
                       compatibility_level,
                       collation_name,
                       is_read_committed_snapshot_on,
                       (SELECT CONVERT(nvarchar(128), value)
                        FROM sys.extended_properties
                        WHERE class = 0 AND name = N'sync_test_owner')
                FROM sys.databases
                WHERE database_id = DB_ID()
                """;
        try (var statement = connection.createStatement();
             var rows = statement.executeQuery(sql)) {
            boolean ok = rows.next()
                    && DATABASE_NAME.equals(rows.getString(1))
                    && EXPECTED_INSTANCE.equalsIgnoreCase(rows.getString(2))
                    && rows.getInt(3) == 1
                    && rows.getInt(4) == 1
                    && rows.getInt(5) == 160
                    && "Vietnamese_100_CI_AS_SC".equals(rows.getString(6))
                    && rows.getInt(7) == 0
                    && OWNER_MARKER.equals(rows.getString(8));
            if (!ok) {
                throw new IllegalStateException("SYNC SQL target DB/owner/collation/RCSI/marker mismatch");
            }
        }
    }

    /** Drops all user objects inside guarded {@code ctsv_sync_test}, then migrates to {@code targetVersion} (or latest). */
    public static Flyway resetAndMigrate(String targetVersion) throws SQLException {
        verifiedLatest = false;
        var ds = dataSource();
        try (var connection = ds.getConnection()) {
            guard(connection);
            dropAllUserObjects(connection);
        }
        var flyway = migrateToInternal(ds, targetVersion);
        if (targetVersion == null || targetVersion.isBlank()) {
            verifiedLatest = true;
        }
        return flyway;
    }

    /** Migrates guarded {@code ctsv_sync_test} to {@code targetVersion} (or latest when {@code null}). */
    public static Flyway migrateTo(String targetVersion) throws SQLException {
        verifiedLatest = false;
        var flyway = migrateToInternal(dataSource(), targetVersion);
        if (targetVersion == null || targetVersion.isBlank()) {
            verifiedLatest = true;
        }
        return flyway;
    }

    /** Ensures {@code ctsv_sync_test} is cleanly migrated to the latest Flyway version without redundant drops. */
    public static DataSource ensureLatestSchema() throws SQLException {
        var ds = dataSource();
        if (verifiedLatest) {
            return ds;
        }
        var flyway = configureFlyway(ds, null);
        var validation = flyway.validateWithResult();
        var info = validation.validationSuccessful ? flyway.info() : null;
        if (validation.validationSuccessful && info.current() != null && info.pending().length == 0) {
            verifiedLatest = true;
            return ds;
        }
        if (validation.validationSuccessful && info.current() != null && info.pending().length > 0) {
            flyway.migrate();
            flyway.validate();
            verifiedLatest = true;
            return ds;
        }
        try (var connection = ds.getConnection()) {
            guard(connection);
            dropAllUserObjects(connection);
        }
        flyway.migrate();
        flyway.validate();
        verifiedLatest = true;
        return ds;
    }

    public static void assertRootSqlError(ThrowingCallable action, int expectedErrorCode) {
        assertThatThrownBy(action)
                .satisfies(failure -> {
                    Throwable current = failure;
                    SQLServerException sqlFailure = null;
                    while (current != null) {
                        if (current instanceof SQLServerException ex) {
                            sqlFailure = ex;
                        }
                        current = current.getCause();
                    }
                    assertThat((Object) sqlFailure)
                            .as("Expected root SQLServerException with error %d", expectedErrorCode)
                            .isNotNull();
                    assertThat(sqlFailure.getErrorCode()).isEqualTo(expectedErrorCode);
                });
    }

    static String resolvePort(String propertyPort, String envPort) {
        String port = (propertyPort != null && !propertyPort.isBlank()) ? propertyPort : envPort;
        if (port == null || !port.matches("[1-9][0-9]{0,4}") || Integer.parseInt(port) > 65535) {
            throw new IllegalStateException("Verified SQL TCP port required via -Dsync.sql.port or P00_SQL_PORT");
        }
        return port;
    }

    static void requireOptIn() {
        if (!Boolean.getBoolean("sync.test.enabled")) {
            throw new IllegalStateException("SYNC SQL IT requires explicit -Dsync.test.enabled=true");
        }
    }

    private static SimpleDriverDataSource createDriverDataSource() {
        requireOptIn();
        String port = resolvePort(System.getProperty("sync.sql.port"), System.getenv("P00_SQL_PORT"));
        var options = new Properties();
        options.setProperty("integratedSecurity", "true");
        options.setProperty("encrypt", "true");
        options.setProperty("trustServerCertificate", "true");
        options.setProperty("connectRetryCount", "0");
        options.setProperty("loginTimeout", "30");
        options.setProperty("socketTimeout", "90000");

        return new SimpleDriverDataSource(
                new SQLServerDriver(),
                "jdbc:sqlserver://localhost:" + port
                        + ";databaseName=" + DATABASE_NAME
                        + ";connectRetryCount=0;socketTimeout=90000;",
                options);
    }

    private static Flyway configureFlyway(DataSource ds, String targetVersion) {
        var config = Flyway.configure()
                .dataSource(ds)
                .locations("classpath:db/migration")
                .baselineOnMigrate(false)
                .cleanDisabled(true)
                .validateOnMigrate(true);
        if (targetVersion != null && !targetVersion.isBlank()) {
            config.target(targetVersion);
        }
        return config.load();
    }

    private static Flyway migrateToInternal(DataSource ds, String targetVersion) {
        var flyway = configureFlyway(ds, targetVersion);
        flyway.migrate();
        flyway.validate();
        return flyway;
    }

    private static void dropAllUserObjects(Connection connection) throws SQLException {
        executeAll(connection, """
                SELECT N'DROP VIEW ' + QUOTENAME(OBJECT_SCHEMA_NAME(object_id))
                     + N'.' + QUOTENAME(name)
                FROM sys.views
                WHERE is_ms_shipped = 0
                """);
        executeAll(connection, """
                SELECT N'ALTER TABLE ' + QUOTENAME(OBJECT_SCHEMA_NAME(parent_object_id))
                     + N'.' + QUOTENAME(OBJECT_NAME(parent_object_id))
                     + N' DROP CONSTRAINT ' + QUOTENAME(name)
                FROM sys.foreign_keys
                """);
        executeAll(connection, """
                SELECT N'DROP TABLE ' + QUOTENAME(OBJECT_SCHEMA_NAME(object_id))
                     + N'.' + QUOTENAME(name)
                FROM sys.tables
                WHERE is_ms_shipped = 0
                """);
        executeAll(connection, """
                SELECT N'DROP PROCEDURE ' + QUOTENAME(OBJECT_SCHEMA_NAME(object_id))
                     + N'.' + QUOTENAME(name)
                FROM sys.procedures
                WHERE is_ms_shipped = 0
                """);
        executeAll(connection, """
                SELECT N'DROP FUNCTION ' + QUOTENAME(OBJECT_SCHEMA_NAME(object_id))
                     + N'.' + QUOTENAME(name)
                FROM sys.objects
                WHERE is_ms_shipped = 0 AND type IN ('FN', 'IF', 'TF')
                """);
        executeAll(connection, """
                SELECT N'DROP SEQUENCE ' + QUOTENAME(OBJECT_SCHEMA_NAME(object_id))
                     + N'.' + QUOTENAME(name)
                FROM sys.sequences
                WHERE is_ms_shipped = 0
                """);
        executeAll(connection, """
                SELECT N'DROP SCHEMA ' + QUOTENAME(name)
                FROM sys.schemas
                WHERE schema_id >= 5 AND schema_id < 16384
                  AND name NOT IN (N'dbo', N'guest', N'INFORMATION_SCHEMA', N'sys')
                """);
        executeAll(connection, """
                SELECT N'DROP USER ' + QUOTENAME(name)
                FROM sys.database_principals
                WHERE type = 'S' AND authentication_type = 0
                  AND name NOT IN (N'dbo', N'guest', N'INFORMATION_SCHEMA', N'sys')
                """);
        executeAll(connection, """
                SELECT N'DROP ROLE ' + QUOTENAME(name)
                FROM sys.database_principals
                WHERE type = 'R' AND is_fixed_role = 0 AND principal_id > 0
                  AND name <> N'public'
                """);
    }

    private static void executeAll(Connection connection, String query) throws SQLException {
        var statements = new ArrayList<String>();
        try (var st = connection.createStatement();
             var rows = st.executeQuery(query)) {
            while (rows.next()) {
                statements.add(rows.getString(1));
            }
        }
        for (String ddl : statements) {
            try (var st = connection.createStatement()) {
                st.execute(ddl);
            }
        }
    }
}

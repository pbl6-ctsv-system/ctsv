package pbl6.ctsv.foundation.authz;

import com.microsoft.sqlserver.jdbc.SQLServerDriver;
import com.microsoft.sqlserver.jdbc.SQLServerException;
import java.sql.SQLException;
import java.util.Properties;
import javax.sql.DataSource;
import org.assertj.core.api.ThrowableAssert.ThrowingCallable;
import org.flywaydb.core.Flyway;
import org.springframework.jdbc.datasource.SimpleDriverDataSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Guarded access to the dedicated AUTHZ SQL Server test database; never falls back to DEV. */
public final class AuthzTestDatabase {
    public static final String FRESH = "ctsv_authz_fresh_test";
    private static final String FRESH_MARKER = "ctsv-authz-fresh-test";
    private static final Object MIGRATE_LOCK = new Object();
    private static volatile DataSource migratedFresh;
    private static volatile String migratedPort;

    public static DataSource source(String databaseName) throws Exception {
        if (!Boolean.getBoolean("authz.test.enabled") || !FRESH.equals(databaseName)) {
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
                new SQLServerDriver(),
                "jdbc:sqlserver://localhost:" + port + ";databaseName=" + databaseName
                        + ";connectRetryCount=0;loginTimeout=15;socketTimeout=30000",
                options);

        verifyTargetIdentity(dataSource, databaseName);
        return dataSource;
    }

    public static DataSource migrateFresh() throws Exception {
        if (!Boolean.getBoolean("authz.test.enabled")) {
            throw new IllegalStateException("Explicit AUTHZ opt-in and allowlisted database required");
        }
        String port = System.getenv("P00_SQL_PORT");
        if (migratedFresh != null && port != null && port.equals(migratedPort)) {
            return migratedFresh;
        }
        synchronized (MIGRATE_LOCK) {
            if (migratedFresh != null && port != null && port.equals(migratedPort)) {
                return migratedFresh;
            }
            var dataSource = source(FRESH);
            var flyway = Flyway.configure()
                    .dataSource(dataSource)
                    .cleanDisabled(true)
                    .baselineOnMigrate(false)
                    .load();
            flyway.migrate();
            flyway.validate();
            migratedPort = port;
            migratedFresh = dataSource;
            return dataSource;
        }
    }

    static void assertSqlError(ThrowingCallable action, int expectedErrorCode) {
        assertThatThrownBy(action)
                .hasRootCauseInstanceOf(SQLServerException.class)
                .satisfies(failure -> {
                    Throwable root = failure;
                    while (root.getCause() != null) {
                        root = root.getCause();
                    }
                    assertThat(((SQLException) root).getErrorCode()).isEqualTo(expectedErrorCode);
                });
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
                    && FRESH_MARKER.equals(rows.getString(7));
            if (!matches) {
                throw new IllegalStateException("AUTHZ SQL target/owner/db_owner/marker mismatch");
            }
        }
    }

    private AuthzTestDatabase() {}
}

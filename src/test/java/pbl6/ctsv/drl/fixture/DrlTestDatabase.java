package pbl6.ctsv.drl.fixture;

import com.microsoft.sqlserver.jdbc.SQLServerDriver;
import java.sql.Connection;
import java.sql.SQLException;
import java.util.Properties;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.springframework.jdbc.datasource.SimpleDriverDataSource;

/** Guarded SQL Server database for the DRL integration tests on DEV2022. */
public final class DrlTestDatabase {
    private static final String DATABASE_NAME = "ctsv_drl_fresh_test";
    private static DataSource migrated;

    private DrlTestDatabase() {}

    public static synchronized DataSource migrateFresh() throws SQLException {
        if (migrated == null) {
            var source = verifiedSource();
            var flyway = flyway(source);
            flyway.migrate();
            flyway.validate();
            migrated = source;
        }
        return migrated;
    }

    /** Guard-only access for upgrade tests that must capture data before migrate. */
    public static DataSource verifiedSource() throws SQLException {
        if (!Boolean.getBoolean("drl.test.enabled")) {
            throw new IllegalStateException("Enable DRL SQL tests with -Ddrl.test.enabled=true");
        }
        String port = System.getenv("P00_SQL_PORT");
        if (port == null || !port.matches("[1-9][0-9]{0,4}") || Integer.parseInt(port) > 65535) {
            throw new IllegalStateException("Set P00_SQL_PORT to the verified DEV2022 TCP port");
        }
        Properties options = new Properties();
        options.setProperty("integratedSecurity", "true");
        options.setProperty("encrypt", "true");
        options.setProperty("trustServerCertificate", "true");
        String url = "jdbc:sqlserver://localhost:" + port + ";databaseName=" + DATABASE_NAME
                + ";connectRetryCount=0;loginTimeout=15;socketTimeout=30000";
        var ds = new SimpleDriverDataSource(new SQLServerDriver(), url, options);
        try (Connection c = ds.getConnection(); var statement = c.createStatement();
             var result = statement.executeQuery("""
                     SELECT DB_NAME(), CONVERT(nvarchar(128), SERVERPROPERTY('InstanceName')),
                            SUSER_SNAME(owner_sid), ORIGINAL_LOGIN()
                     FROM sys.databases WHERE database_id = DB_ID()
                     """)) {
            if (!result.next()) {
                throw new IllegalStateException("DRL test database metadata unavailable");
            }
            requireTestDatabase(result.getString(1), result.getString(2), result.getString(3), result.getString(4));
        }
        return ds;
    }

    public static void requireTestDatabase(String database, String instance, String owner, String login) {
        if (!DATABASE_NAME.equals(database) || !"DEV2022".equalsIgnoreCase(instance)
                || owner == null || !owner.equalsIgnoreCase(login)) {
            throw new IllegalStateException("DRL test database, instance or owner mismatch");
        }
    }

    public static Flyway flyway(DataSource source) {
        return Flyway.configure().dataSource(source).locations("classpath:db/migration")
                .validateOnMigrate(true).baselineOnMigrate(false).cleanDisabled(true).load();
    }
}

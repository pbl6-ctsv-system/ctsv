package pbl6.ctsv.foundation.authz;

import java.util.Map;
import java.util.Properties;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.springframework.jdbc.datasource.SimpleDriverDataSource;

/** Task-owned targets only. Upgrade stages are explicit and never fall back to DEV. */
public final class AuthzTestDatabase {
    public static final String FRESH = "ctsv_authz_fresh_test";
    public static final String UPGRADE = "ctsv_authz_upgrade_test";
    private static final Map<String, String> MARKERS = Map.of(
            FRESH, "ctsv-authz-fresh-test", UPGRADE, "ctsv-authz-upgrade-test");

    public static DataSource source(String name) throws Exception {
        if (!Boolean.getBoolean("authz.test.enabled") || !MARKERS.containsKey(name))
            throw new IllegalStateException("Explicit AUTHZ opt-in and allowlisted database required");
        String port = System.getenv("P00_SQL_PORT");
        if (port == null || !port.matches("[1-9][0-9]{0,4}") || Integer.parseInt(port) > 65535)
            throw new IllegalStateException("Verified SQL port required");
        var options = new Properties();
        options.setProperty("integratedSecurity", "true");
        options.setProperty("encrypt", "true");
        options.setProperty("trustServerCertificate", "true");
        var ds = new SimpleDriverDataSource(new com.microsoft.sqlserver.jdbc.SQLServerDriver(),
                "jdbc:sqlserver://localhost:" + port + ";databaseName=" + name
                        + ";connectRetryCount=0;loginTimeout=5;socketTimeout=30000", options);
        try (var c = ds.getConnection(); var s = c.createStatement(); var r = s.executeQuery("""
                SELECT DB_NAME(),CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName')),
                  IIF(owner_sid=SUSER_SID(),1,0),IS_MEMBER('db_owner'),compatibility_level,collation_name,
                  (SELECT CONVERT(nvarchar(128),value) FROM sys.extended_properties
                   WHERE class=0 AND name=N'authz_test_owner')
                FROM sys.databases WHERE database_id=DB_ID()
                """)) {
            if (!r.next() || !name.equals(r.getString(1)) || !"DEV2022".equals(r.getString(2))
                    || r.getInt(3) != 1 || r.getInt(4) != 1 || r.getInt(5) != 160
                    || !"Vietnamese_100_CI_AS_SC".equals(r.getString(6))
                    || !MARKERS.get(name).equals(r.getString(7)))
                throw new IllegalStateException("AUTHZ SQL target/owner/db_owner/marker mismatch");
        }
        return ds;
    }

    public static DataSource migrateFresh() throws Exception {
        return migrate(FRESH, "66");
    }

    public static DataSource migrateUpgrade(String target) throws Exception {
        if (!java.util.Set.of("59","60","61","62","63","64","65","66").contains(target))
            throw new IllegalArgumentException("AUTHZ upgrade milestone must be 59 through 66");
        return migrate(UPGRADE, target);
    }

    private static DataSource migrate(String name, String target) throws Exception {
        var ds = source(name);
        var sql = new org.springframework.jdbc.core.JdbcTemplate(ds);
        int current = sql.queryForObject("""
            IF OBJECT_ID('dbo.flyway_schema_history') IS NULL SELECT 0;
            ELSE SELECT COALESCE(MAX(CONVERT(int,version)),0) FROM dbo.flyway_schema_history WHERE success=1;
            """, Integer.class);
        if (current > Integer.parseInt(target))
            throw new IllegalStateException("Never target a milestone below the applied AUTHZ database version " + current);
        var flyway = Flyway.configure().dataSource(ds).target(target).cleanDisabled(true).baselineOnMigrate(false).load();
        flyway.migrate();
        flyway.validate();
        return ds;
    }

    private AuthzTestDatabase() {}
}

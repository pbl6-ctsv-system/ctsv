package pbl6.ctsv.mghp.testsupport;

import java.util.Objects;
import java.util.Properties;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.springframework.jdbc.datasource.SimpleDriverDataSource;

/** Exact owner-approved target. No DEV fallback, clean, repair, create or reset. */
public final class QualityDatabase {
    public static final String NAME = "ctsv_mghp_quality_test";
    public static final String MARKER = "ctsv-mghp-quality-20261226";

    private QualityDatabase() {}

    public static void validateTarget(String database, String instance, boolean owned, int compatibility,
            String collation, String marker) {
        if (!NAME.equals(database) || !"DEV2022".equals(instance) || !owned || compatibility != 160
                || !"Vietnamese_100_CI_AS_SC".equals(collation) || !MARKER.equals(marker)) {
            throw new IllegalStateException("Wrong MGHP quality database/instance/owner/marker");
        }
    }

    public static DataSource source() {
        if (!Boolean.getBoolean("mghp.quality.enabled")) {
            throw new IllegalStateException("MGHP quality suite requires explicit opt-in");
        }
        String port = Objects.toString(System.getenv("MGHP_QUALITY_SQL_PORT"), "");
        if (!port.matches("[1-9][0-9]{0,4}") || Integer.parseInt(port) > 65535) {
            throw new IllegalStateException("Verified MGHP SQL port is required");
        }
        var properties = new Properties();
        properties.setProperty("integratedSecurity", "true");
        properties.setProperty("encrypt", "true");
        properties.setProperty("trustServerCertificate", "true");
        var source = new SimpleDriverDataSource(new com.microsoft.sqlserver.jdbc.SQLServerDriver(),
                "jdbc:sqlserver://localhost:" + port + ";databaseName=" + NAME
                        + ";connectRetryCount=0;loginTimeout=5;socketTimeout=45000", properties);
        try (var connection = source.getConnection(); var query = connection.createStatement();
                var result = query.executeQuery("""
                        SELECT DB_NAME(),CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName')),
                          IIF(owner_sid=SUSER_SID(),1,0),compatibility_level,collation_name,
                          (SELECT CONVERT(nvarchar(128),value) FROM sys.extended_properties
                           WHERE class=0 AND name=N'mghp_quality_owner')
                        FROM sys.databases WHERE database_id=DB_ID()
                        """)) {
            if (!result.next()) throw new IllegalStateException("Quality database metadata missing");
            validateTarget(result.getString(1), result.getString(2), result.getInt(3) == 1,
                    result.getInt(4), result.getString(5), result.getString(6));
        }
        catch (java.sql.SQLException failure) {
            throw new IllegalStateException("Cannot verify MGHP quality database", failure);
        }
        return source;
    }

    public static DataSource migrate() {
        var source = source();
        var flyway = Flyway.configure().dataSource(source).cleanDisabled(true).baselineOnMigrate(false)
                .validateMigrationNaming(true).load();
        flyway.migrate();
        flyway.validate();
        return source;
    }
}

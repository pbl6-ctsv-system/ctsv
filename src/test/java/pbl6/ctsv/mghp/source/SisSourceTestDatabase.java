package pbl6.ctsv.mghp.source;

import javax.sql.DataSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

final class SisSourceTestDatabase {
    static final String DATABASE = "ctsv_mghp_sis_test_20261222";

    static DataSource source() {
        String port = System.getenv("MGHP_SIS_SQL_PORT");
        if (port == null || !port.matches("[1-9][0-9]{0,4}") || Integer.parseInt(port) > 65535) {
            throw new IllegalStateException("Verified SQL Server port required for MGHP SIS test DB");
        }
        var source = new DriverManagerDataSource("jdbc:sqlserver://localhost:" + port + ";databaseName=" + DATABASE
                + ";integratedSecurity=true;encrypt=true;trustServerCertificate=true;connectRetryCount=0;loginTimeout=5;socketTimeout=30000");
        var target = new JdbcTemplate(source).queryForMap("""
                SELECT DB_NAME() db,CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName')) instance,
                    IIF(owner_sid=SUSER_SID(),1,0) owned,compatibility_level compatibility,collation_name collation,
                    (SELECT CONVERT(nvarchar(128),value) FROM sys.extended_properties
                     WHERE class=0 AND name=N'mghp_sis_source_owner') marker
                FROM sys.databases WHERE database_id=DB_ID()
                """);
        if (!DATABASE.equals(target.get("db")) || !"DEV2022".equals(target.get("instance"))
                || ((Number) target.get("owned")).intValue() != 1
                || ((Number) target.get("compatibility")).intValue() != 160
                || !"Vietnamese_100_CI_AS_SC".equals(target.get("collation"))
                || !"ctsv-mghp-sis-source-20261222".equals(target.get("marker"))) {
            throw new IllegalStateException("Wrong database/owner/marker for MGHP SIS integration tests");
        }
        return source;
    }

    private SisSourceTestDatabase() {}
}

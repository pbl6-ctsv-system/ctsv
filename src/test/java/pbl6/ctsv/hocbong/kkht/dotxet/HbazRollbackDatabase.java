package pbl6.ctsv.hocbong.kkht.dotxet;

import java.util.Properties;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.springframework.jdbc.datasource.SimpleDriverDataSource;

/** Reuses the owner-created HSI-10 test database for rollback-only HBAZ regression.
 * No arbitrary URL, provisioning, reset, cleanup or fallback to DEV/another test database. */
final class HbazRollbackDatabase {
    static DataSource migrate() throws Exception {
        if (!Boolean.getBoolean("hocbong.hbaz.rollback.test.enabled"))
            throw new IllegalStateException("Explicit HBAZ rollback SQL flag required");
        String port=System.getenv("P00_SQL_PORT");
        if(port==null||!port.matches("[1-9][0-9]{0,4}")||Integer.parseInt(port)>65535)
            throw new IllegalStateException("Verified DEV2022 port required");
        var properties=new Properties();properties.setProperty("integratedSecurity","true");
        properties.setProperty("encrypt","true");properties.setProperty("trustServerCertificate","true");
        var source=new SimpleDriverDataSource(new com.microsoft.sqlserver.jdbc.SQLServerDriver(),
            "jdbc:sqlserver://localhost:"+port+";databaseName=ctsv_hocbong_hsi10_fresh_test;loginTimeout=5;socketTimeout=30000;connectRetryCount=0",properties);
        try(var connection=source.getConnection();var statement=connection.createStatement();var result=statement.executeQuery("""
            SELECT DB_NAME(),CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName')),SUSER_SNAME(owner_sid),
                ORIGINAL_LOGIN(),compatibility_level,collation_name,
                (SELECT CONVERT(nvarchar(128),value) FROM sys.extended_properties
                    WHERE class=0 AND name=N'hoc_bong_hsi10_fresh_owner')
            FROM sys.databases WHERE database_id=DB_ID()
            """)) {
            if(!result.next()||!"ctsv_hocbong_hsi10_fresh_test".equals(result.getString(1))
                ||!"DEV2022".equals(result.getString(2))||!result.getString(3).equals(result.getString(4))
                ||result.getInt(5)!=160||!"Vietnamese_100_CI_AS_SC".equals(result.getString(6))
                ||!"ctsv-hocbong-hsi10-fresh-20261202".equals(result.getString(7)))
                throw new IllegalStateException("HBAZ rollback DB owner/marker/options mismatch");
        }
        var flyway=Flyway.configure().dataSource(source).cleanDisabled(true).baselineOnMigrate(false).load();
        flyway.migrate();flyway.validate();return source;
    }
    private HbazRollbackDatabase(){}
}

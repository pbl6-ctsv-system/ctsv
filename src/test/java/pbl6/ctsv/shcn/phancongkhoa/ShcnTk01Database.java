package pbl6.ctsv.shcn.phancongkhoa;

import java.util.*;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.springframework.jdbc.datasource.SimpleDriverDataSource;

/** A new task needs its own explicit target authorization. Never provisions or migrates a database. */
public final class ShcnTk01Database {
    private static final String NAME="ctsv_shcn_tk01_test_20261203";
    public static DataSource source() throws Exception {
        if(!Boolean.getBoolean("shcn.tk01.test.enabled"))throw new IllegalStateException("SHCN-TK-01 explicit test opt-in required");
        String port=System.getenv("P00_SQL_PORT");
        if(port==null||!port.matches("[1-9][0-9]{0,4}")||Integer.parseInt(port)>65535)throw new IllegalStateException("Verified local SQL port required");
        var props=new Properties();props.setProperty("integratedSecurity","true");props.setProperty("encrypt","true");props.setProperty("trustServerCertificate","true");
        var ds=new SimpleDriverDataSource(new com.microsoft.sqlserver.jdbc.SQLServerDriver(),"jdbc:sqlserver://localhost:"+port+";databaseName="+NAME+";connectRetryCount=0;loginTimeout=5;socketTimeout=30000",props);
        try(var c=ds.getConnection();var s=c.createStatement();var r=s.executeQuery("""
                SELECT DB_NAME(),CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName')),
                  SUSER_SNAME(owner_sid),SUSER_SNAME(),compatibility_level,collation_name,
                  (SELECT CONVERT(nvarchar(128),value) FROM sys.extended_properties WHERE class=0 AND name=N'shcn_tk01_owner')
                FROM sys.databases WHERE database_id=DB_ID()
                """)) {
            if(!r.next()||!NAME.equals(r.getString(1))||!"DEV2022".equals(r.getString(2))
                    ||!Objects.equals(r.getString(3),r.getString(4))||r.getInt(5)!=160
                    ||!"Vietnamese_100_CI_AS_SC".equals(r.getString(6))||!"SHCN-TK-01".equals(r.getString(7)))
                throw new IllegalStateException("SHCN-TK-01 exact target/owner/marker mismatch");
        }
        return ds;
    }
    public static void validateReady(DataSource ds) throws Exception {
        Flyway.configure().dataSource(ds).cleanDisabled(true).baselineOnMigrate(false).load().validate();
        try(var c=ds.getConnection();var s=c.createStatement();var r=s.executeQuery("SELECT COUNT(*) FROM dbo.flyway_schema_history WHERE version='71' AND success=1")) {
            if(!r.next()||r.getInt(1)!=1)throw new IllegalStateException("Owner must apply V71 separately before running SHCN-TK-01 integration tests");
        }
    }
    private ShcnTk01Database() {}
}

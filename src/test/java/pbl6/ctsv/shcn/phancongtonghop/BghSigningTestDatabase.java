package pbl6.ctsv.shcn.phancongtonghop;

import java.util.*;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.springframework.jdbc.datasource.SimpleDriverDataSource;

/** Owner provisions this DB explicitly. No migration, cleanup, reset or DEV fallback. */
final class BghSigningTestDatabase {
    static DataSource source()throws Exception{
        if(!Boolean.getBoolean("shcn.bgh.test.enabled"))throw new IllegalStateException("Explicit -Dshcn.bgh.test.enabled=true required");
        String name=System.getenv("SHCN_BGH_TEST_DATABASE"),port=System.getenv("P00_SQL_PORT");
        if(name==null||!name.matches("ctsv_shcn_bgh_test_[A-Za-z0-9_]+"))throw new IllegalStateException("Owner-authorized SHCN_BGH_TEST_DATABASE required; DEV forbidden");
        if(port==null||!port.matches("[1-9][0-9]{0,4}")||Integer.parseInt(port)>65535)throw new IllegalStateException("Verified P00_SQL_PORT required");
        var properties=new Properties();properties.setProperty("integratedSecurity","true");properties.setProperty("encrypt","true");properties.setProperty("trustServerCertificate","true");
        var ds=new SimpleDriverDataSource(new com.microsoft.sqlserver.jdbc.SQLServerDriver(),"jdbc:sqlserver://localhost:"+port+";databaseName="+name+";connectRetryCount=0;loginTimeout=5;socketTimeout=30000",properties);
        try(var c=ds.getConnection();var s=c.createStatement();var r=s.executeQuery("""
            SELECT DB_NAME(),CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName')),SUSER_SNAME(owner_sid),SUSER_SNAME(),compatibility_level,collation_name,
                (SELECT CONVERT(nvarchar(128),value) FROM sys.extended_properties WHERE class=0 AND name=N'shcn_bgh_owner')
            FROM sys.databases WHERE database_id=DB_ID()
            """)){
            if(!r.next()||!name.equals(r.getString(1))||!"DEV2022".equals(r.getString(2))||!Objects.equals(r.getString(3),r.getString(4))||r.getInt(5)!=160||!"Vietnamese_100_CI_AS_SC".equals(r.getString(6))||!"SHCN-BGH-01".equals(r.getString(7)))throw new IllegalStateException("BGH-01 DB target/owner/marker mismatch");
        }
        Flyway.configure().dataSource(ds).cleanDisabled(true).baselineOnMigrate(false).load().validate();
        try(var c=ds.getConnection();var s=c.createStatement();var r=s.executeQuery("SELECT COUNT(*) FROM dbo.flyway_schema_history WHERE version='77' AND success=1")){if(!r.next()||r.getInt(1)!=1)throw new IllegalStateException("Owner must apply V77 on the separate authorized test DB before BGH SQL testing");}
        return ds;
    }
    private BghSigningTestDatabase(){}
}

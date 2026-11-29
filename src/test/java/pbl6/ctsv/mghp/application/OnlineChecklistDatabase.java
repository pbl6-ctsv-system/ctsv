package pbl6.ctsv.mghp.application;
import java.util.*;import javax.sql.DataSource;
import org.springframework.jdbc.datasource.SimpleDriverDataSource;
import org.flywaydb.core.Flyway;
/** Owner-approved isolated target. No create, clean, drop, reset or DEV fallback. */
public final class OnlineChecklistDatabase {
 public static DataSource migrate()throws Exception{
  if(!Boolean.getBoolean("v1checklist.test.enabled"))throw new IllegalStateException("Checklist opt-in required");
  String port=System.getenv("P00_SQL_PORT");if(port==null||!port.matches("[1-9][0-9]{0,4}"))throw new IllegalStateException("Verified port required");
  var properties=new Properties();properties.setProperty("integratedSecurity","true");properties.setProperty("encrypt","true");properties.setProperty("trustServerCertificate","true");
  var ds=new SimpleDriverDataSource(new com.microsoft.sqlserver.jdbc.SQLServerDriver(),"jdbc:sqlserver://localhost:"+port+";databaseName=ctsv_v1_checklist_test_20261128;connectRetryCount=0;loginTimeout=5;socketTimeout=30000",properties);
  try(var c=ds.getConnection();var s=c.createStatement();var r=s.executeQuery("SELECT DB_NAME(),CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName')),IIF(owner_sid=SUSER_SID(),1,0),collation_name,(SELECT CONVERT(nvarchar(128),value) FROM sys.extended_properties WHERE class=0 AND name=N'v1_checklist_test_owner') FROM sys.databases WHERE database_id=DB_ID()")){
   if(!r.next()||!"ctsv_v1_checklist_test_20261128".equals(r.getString(1))||!"DEV2022".equals(r.getString(2))||r.getInt(3)!=1||!"Vietnamese_100_CI_AS_SC".equals(r.getString(4))||!"ctsv-v1-checklist-20261128".equals(r.getString(5)))throw new IllegalStateException("Checklist target/instance/owner/marker mismatch");
  }
  var flyway=Flyway.configure().dataSource(ds).cleanDisabled(true).baselineOnMigrate(false).load();flyway.migrate();flyway.validate();return ds;
 }
}

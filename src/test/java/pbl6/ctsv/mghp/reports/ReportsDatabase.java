package pbl6.ctsv.mghp.reports;
import java.util.*;import javax.sql.DataSource;
import org.springframework.jdbc.datasource.SimpleDriverDataSource;
import org.flywaydb.core.Flyway;
/** Dedicated owner-approved target. No clean/drop/fallback. */
public final class ReportsDatabase {
 public static DataSource source()throws Exception{
  if(!Boolean.getBoolean("reports.test.enabled"))throw new IllegalStateException("Reports opt-in required");
  String port=System.getenv("P00_SQL_PORT");if(port==null||!port.matches("[1-9][0-9]{0,4}")||Integer.parseInt(port)>65535)throw new IllegalStateException("Verified port required");
  var props=new Properties();props.setProperty("integratedSecurity","true");props.setProperty("encrypt","true");props.setProperty("trustServerCertificate","true");
  boolean delta=Boolean.getBoolean("p14.deltas.test.enabled");String database=delta?"ctsv_p14_deltas_test_20261129":"ctsv_reports_test_20261127",marker=delta?"p14_deltas_test_owner":"reports_test_owner",owner=delta?"ctsv-p14-deltas-20261129":"ctsv-reports-20261127";
  var ds=new SimpleDriverDataSource(new com.microsoft.sqlserver.jdbc.SQLServerDriver(),"jdbc:sqlserver://localhost:"+port+";databaseName="+database+";connectRetryCount=0;loginTimeout=5;socketTimeout=30000",props);
  try(var c=ds.getConnection();var s=c.createStatement();var r=s.executeQuery("SELECT DB_NAME(),CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName')),IIF(owner_sid=SUSER_SID(),1,0),compatibility_level,collation_name,(SELECT CONVERT(nvarchar(128),value) FROM sys.extended_properties WHERE class=0 AND name=N'reports_test_owner') FROM sys.databases WHERE database_id=DB_ID()")){
   if(!r.next()||!database.equals(r.getString(1))||!"DEV2022".equals(r.getString(2))||r.getInt(3)!=1||r.getInt(4)!=160||!"Vietnamese_100_CI_AS_SC".equals(r.getString(5)))throw new IllegalStateException("Reports target/instance/owner/marker mismatch");
   try(var check=c.prepareStatement("SELECT CONVERT(nvarchar(128),value) FROM sys.extended_properties WHERE class=0 AND name=?")){check.setString(1,marker);try(var mark=check.executeQuery()){if(!mark.next()||!owner.equals(mark.getString(1)))throw new IllegalStateException("Reports marker mismatch");}}
  }return ds;
 }
 public static DataSource migrate()throws Exception{var ds=source();var f=Flyway.configure().dataSource(ds).cleanDisabled(true).baselineOnMigrate(false).load();f.migrate();f.validate();return ds;}
}

package pbl6.ctsv.mghp.configuration;
import java.util.*;import javax.sql.DataSource;import org.springframework.jdbc.datasource.SimpleDriverDataSource;import org.flywaydb.core.Flyway;
/** Explicit owner-approved isolated database. Never cleans, drops or falls back to DEV. */
public final class PolicyCatalogDatabase {
 public static DataSource migrate()throws Exception {
  if(!Boolean.getBoolean("policy.crud.test.enabled"))throw new IllegalStateException("Policy test opt-in required");
  String port=System.getenv("P00_SQL_PORT");if(port==null||!port.matches("[1-9][0-9]{0,4}"))throw new IllegalStateException("Verified port required");
  var p=new Properties();p.setProperty("integratedSecurity","true");p.setProperty("encrypt","true");p.setProperty("trustServerCertificate","true");
  var ds=new SimpleDriverDataSource(new com.microsoft.sqlserver.jdbc.SQLServerDriver(),"jdbc:sqlserver://localhost:"+port+";databaseName=ctsv_policy_crud_test_20261128;connectRetryCount=0;loginTimeout=5;socketTimeout=30000",p);
  try(var c=ds.getConnection();var s=c.createStatement();var r=s.executeQuery("SELECT DB_NAME(),CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName')),IIF(owner_sid=SUSER_SID(),1,0),collation_name,(SELECT CONVERT(nvarchar(128),value) FROM sys.extended_properties WHERE class=0 AND name=N'policy_crud_test_owner') FROM sys.databases WHERE database_id=DB_ID()")){
   if(!r.next()||!"ctsv_policy_crud_test_20261128".equals(r.getString(1))||!"DEV2022".equals(r.getString(2))||r.getInt(3)!=1||!"Vietnamese_100_CI_AS_SC".equals(r.getString(4))||!"ctsv-policy-crud-20261128".equals(r.getString(5)))throw new IllegalStateException("Policy test target/instance/owner/marker mismatch");
  }
  var f=Flyway.configure().dataSource(ds).cleanDisabled(true).baselineOnMigrate(false).load();f.migrate();f.validate();return ds;
 }
}

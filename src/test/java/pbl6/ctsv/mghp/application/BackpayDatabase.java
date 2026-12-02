package pbl6.ctsv.mghp.application;

import javax.sql.DataSource;
import java.util.Properties;
import org.springframework.jdbc.datasource.SimpleDriverDataSource;
import org.flywaydb.core.Flyway;

/** Owner-approved backpay clone only; no clean/create/reset/fallback. */
public final class BackpayDatabase {
 public static DataSource source()throws Exception{
  if(!Boolean.getBoolean("backpay.test.enabled"))throw new IllegalStateException("Backpay SQL test opt-in required");
  String port=System.getenv("P00_SQL_PORT");if(port==null||!port.matches("[1-9][0-9]{0,4}")||Integer.parseInt(port)>65535)throw new IllegalStateException("Verified port required");
  var props=new Properties();props.setProperty("integratedSecurity","true");props.setProperty("encrypt","true");props.setProperty("trustServerCertificate","true");
  var ds=new SimpleDriverDataSource(new com.microsoft.sqlserver.jdbc.SQLServerDriver(),"jdbc:sqlserver://localhost:"+port+";databaseName=ctsv_backpay_test_20261202;connectRetryCount=0;loginTimeout=5;socketTimeout=30000",props);
  try(var c=ds.getConnection();var s=c.createStatement();var r=s.executeQuery("SELECT DB_NAME(),CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName')),IIF(owner_sid=SUSER_SID(),1,0),compatibility_level,collation_name,(SELECT CONVERT(nvarchar(128),value) FROM sys.extended_properties WHERE class=0 AND name=N'backpay_test_owner') FROM sys.databases WHERE database_id=DB_ID()")){
   if(!r.next()||!"ctsv_backpay_test_20261202".equals(r.getString(1))||!"DEV2022".equals(r.getString(2))||r.getInt(3)!=1||r.getInt(4)!=160||!"Vietnamese_100_CI_AS_SC".equals(r.getString(5))||!"ctsv-backpay-20261202".equals(r.getString(6)))throw new IllegalStateException("Backpay test DB/instance/owner/marker mismatch");
  }return ds;
 }
 public static DataSource migrate()throws Exception{var ds=source();var f=Flyway.configure().dataSource(ds).cleanDisabled(true).baselineOnMigrate(false).load();f.migrate();f.validate();return ds;}
}

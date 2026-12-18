package pbl6.ctsv.hocbong.kkht.dotxet;

import java.util.Properties;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.springframework.jdbc.datasource.SimpleDriverDataSource;

/** Owner-authorized temporary fresh database only. Does not create, clean, reset or drop it. */
final class Nctdt08TestDatabase {
 static DataSource source()throws Exception{
  if(!Boolean.getBoolean("hocbong.nctdt08.test.enabled"))throw new IllegalStateException("Explicit NCTDT-08 SQL opt-in required");
  String port=System.getenv("P00_SQL_PORT");if(port==null||!port.matches("[1-9][0-9]{0,4}")||Integer.parseInt(port)>65535)throw new IllegalStateException("Verified DEV2022 port required");
  var p=new Properties();p.setProperty("integratedSecurity","true");p.setProperty("encrypt","true");p.setProperty("trustServerCertificate","true");
  var ds=new SimpleDriverDataSource(new com.microsoft.sqlserver.jdbc.SQLServerDriver(),"jdbc:sqlserver://localhost:"+port+";databaseName=ctsv_hocbong_nctdt08_fresh_test;loginTimeout=5;socketTimeout=30000;connectRetryCount=0",p);
  try(var c=ds.getConnection();var s=c.createStatement();var r=s.executeQuery("""
   SELECT DB_NAME(),CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName')),SUSER_SNAME(owner_sid),ORIGINAL_LOGIN(),compatibility_level,collation_name,is_read_committed_snapshot_on,
    (SELECT CONVERT(nvarchar(128),value) FROM sys.extended_properties WHERE class=0 AND name=N'hoc_bong_nctdt08_owner') FROM sys.databases WHERE database_id=DB_ID()
   """)){
   if(!r.next()||!"ctsv_hocbong_nctdt08_fresh_test".equals(r.getString(1))||!"DEV2022".equals(r.getString(2))||!r.getString(3).equals(r.getString(4))||r.getInt(5)!=160||!"Vietnamese_100_CI_AS_SC".equals(r.getString(6))||r.getInt(7)!=0||!"ctsv-hocbong-nctdt08-fresh-20261218".equals(r.getString(8)))throw new IllegalStateException("NCTDT-08 database/owner/marker/options mismatch");
  }
  return ds;
 }
 static DataSource migrate()throws Exception{var ds=source();var f=Flyway.configure().dataSource(ds).cleanDisabled(true).baselineOnMigrate(false).load();f.migrate();f.validate();return ds;}
 private Nctdt08TestDatabase(){}
}

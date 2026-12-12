package pbl6.ctsv.hocbong.kkht.dotxet;

import java.util.Properties;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.springframework.jdbc.datasource.SimpleDriverDataSource;

/** Only the two explicitly authorized NCTDT-07 databases. Never creates/resets/cleans a database. */
public final class Nctdt07TestDatabase {
 public enum Target { FRESH, UPGRADE }
 public static String name(Target target){return target==Target.FRESH?"ctsv_hocbong_nctdt07_fresh_test":"ctsv_hocbong_nctdt07_upgrade_test";}
 public static DataSource source(Target target)throws Exception{
  if(!Boolean.getBoolean("hocbong.nctdt07.test.enabled"))throw new IllegalStateException("Explicit NCTDT-07 SQL opt-in required");
  String port=System.getenv("P00_SQL_PORT");if(port==null||!port.matches("[1-9][0-9]{0,4}")||Integer.parseInt(port)>65535)throw new IllegalStateException("Verified DEV2022 port required");
  var p=new Properties();p.setProperty("integratedSecurity","true");p.setProperty("encrypt","true");p.setProperty("trustServerCertificate","true");
  var ds=new SimpleDriverDataSource(new com.microsoft.sqlserver.jdbc.SQLServerDriver(),"jdbc:sqlserver://localhost:"+port+";databaseName="+name(target)+";loginTimeout=5;socketTimeout=30000;connectRetryCount=0",p);
  try(var c=ds.getConnection();var s=c.createStatement();var r=s.executeQuery("""
    SELECT DB_NAME(),CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName')),SUSER_SNAME(owner_sid),ORIGINAL_LOGIN(),
    compatibility_level,collation_name,is_read_committed_snapshot_on,
    (SELECT CONVERT(nvarchar(128),value) FROM sys.extended_properties WHERE class=0 AND name=N'hoc_bong_nctdt07_owner')
    FROM sys.databases WHERE database_id=DB_ID()
    """)){
   if(!r.next()||!name(target).equals(r.getString(1))||!"DEV2022".equals(r.getString(2))||!r.getString(3).equals(r.getString(4))||r.getInt(5)!=160||!"Vietnamese_100_CI_AS_SC".equals(r.getString(6))||r.getInt(7)!=0||!("ctsv-hocbong-nctdt07-"+target.name().toLowerCase(java.util.Locale.ROOT)+"-20261212").equals(r.getString(8)))throw new IllegalStateException("NCTDT-07 database/owner/marker/options mismatch");
  }
  return ds;
 }
 public static DataSource migrate(Target target,String version)throws Exception{
  var ds=source(target);var configuration=Flyway.configure().dataSource(ds).cleanDisabled(true).baselineOnMigrate(false);
  if(version!=null)configuration.target(version);
  var flyway=configuration.load();flyway.migrate();flyway.validate();return ds;
 }
 private Nctdt07TestDatabase(){}
}

import java.sql.*;
import java.util.*;
import org.flywaydb.core.Flyway;
import org.springframework.jdbc.datasource.SimpleDriverDataSource;
public final class UpgradeV64 {
 static void require(boolean value,String reason){if(!value)throw new IllegalStateException(reason);}
 public static void main(String[] args)throws Exception{
  require(args.length==0,"Fixed authorized clone only");
  var ds=new SimpleDriverDataSource(new com.microsoft.sqlserver.jdbc.SQLServerDriver(),"jdbc:sqlserver://localhost:56826;databaseName=ctsv_upgrade_v64_test_20261202;integratedSecurity=true;encrypt=true;trustServerCertificate=true;loginTimeout=5;connectRetryCount=0",new Properties());
  try(var c=ds.getConnection();var s=c.createStatement();var r=s.executeQuery("SELECT DB_NAME(),CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName')),SUSER_SNAME(owner_sid),ORIGINAL_LOGIN(),(SELECT CONVERT(nvarchar(128),value) FROM sys.extended_properties WHERE class=0 AND name=N'upgrade_v64_owner') FROM sys.databases WHERE database_id=DB_ID()")){
   require(r.next()&&r.getString(1).equals("ctsv_upgrade_v64_test_20261202")&&r.getString(2).equals("DEV2022")&&Objects.equals(r.getString(3),r.getString(4))&&"ctsv-upgrade-v64-20261202".equals(r.getString(5)),"Clone owner/marker mismatch");
  }
  var f=Flyway.configure().dataSource(ds).locations("filesystem:src/main/resources/db/migration").target("64").cleanDisabled(true).baselineOnMigrate(false).validateOnMigrate(true).outOfOrder(false).load();
  require(f.info().current().getVersion().getVersion().equals("55"),"Expected clone55; no replay");
  var pending=Arrays.stream(f.info().pending()).map(m->m.getVersion().getVersion()).toList();
  require(pending.equals(List.of("56","57","58","59","60","61","62","63","64")),"Unexpected pending versions: "+pending);
  var result=f.migrate();require(result.migrationsExecuted==9,"Expected9 applied migrations");f.validate();require(f.info().pending().length==0&&f.info().current().getVersion().getVersion().equals("64"),"Final migration mismatch");
  System.out.println("UPGRADE_CLONE_PASS versions56..64 migrations=9 validate=PASS outOfOrder=false");
 }
}

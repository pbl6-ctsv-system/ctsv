package pbl6.ctsv.hocbong.kkht.dotxet;
import javax.sql.DataSource;
import java.util.Properties;
import org.springframework.jdbc.datasource.SimpleDriverDataSource;
import org.flywaydb.core.Flyway;
/** Separate committed fixture target. Never falls back to test/DEV or provisions a database. */
final class PipelineTestDatabase {
 static DataSource migrate()throws Exception{
  if(!Boolean.getBoolean("hocbong.pipeline.test.enabled"))throw new IllegalStateException("Explicit pipeline SQL flag required");String port=System.getenv("P00_SQL_PORT");
  if(port==null||!port.matches("[1-9][0-9]{0,4}")||Integer.parseInt(port)>65535)throw new IllegalStateException("Verified DEV2022 port required");
  var p=new Properties();p.setProperty("integratedSecurity","true");p.setProperty("encrypt","true");p.setProperty("trustServerCertificate","true");var ds=new SimpleDriverDataSource(new com.microsoft.sqlserver.jdbc.SQLServerDriver(),"jdbc:sqlserver://localhost:"+port+";databaseName=ctsv_hocbong_pipeline_test;loginTimeout=5;socketTimeout=30000;connectRetryCount=0",p);
  try(var c=ds.getConnection();var s=c.createStatement();var r=s.executeQuery("SELECT DB_NAME(),CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName')),SUSER_SNAME(owner_sid),ORIGINAL_LOGIN(),compatibility_level,collation_name,(SELECT CONVERT(nvarchar(128),value) FROM sys.extended_properties WHERE class=0 AND name=N'hoc_bong_pipeline_owner') FROM sys.databases WHERE database_id=DB_ID()")){
   if(!r.next()||!"ctsv_hocbong_pipeline_test".equals(r.getString(1))||!"DEV2022".equals(r.getString(2))||!r.getString(3).equals(r.getString(4))||r.getInt(5)!=160||!"Vietnamese_100_CI_AS_SC".equals(r.getString(6))||!"ctsv-hocbong-pipeline-20261203".equals(r.getString(7)))throw new IllegalStateException("Pipeline DB owner/marker/options mismatch");
  }
  var f=Flyway.configure().dataSource(ds).cleanDisabled(true).baselineOnMigrate(false).load();f.migrate();f.validate();return ds;
 }
 private PipelineTestDatabase() {}
}

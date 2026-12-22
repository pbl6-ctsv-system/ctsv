import java.sql.*;
import java.nio.file.*;
import java.time.*;
import java.util.*;
import org.flywaydb.core.Flyway;
import com.fasterxml.jackson.databind.ObjectMapper;

/** One-time clone-only identity reconciliation. Never re-executes MGHP SQL or edits DEV history. */
public final class ReconcileClone {
 public static void main(String[] args)throws Exception{
  var source=UpgradeAuthz.guardedSource();var mapper=new ObjectMapper();
  var out=Path.of("docs/mghp/main-authz-sync-20261214/clone-v99-reconciliation.json");
  if(Files.exists(out))throw new IllegalStateException("Reconciliation evidence already exists; inspect history instead of replaying");
  var flyway=Flyway.configure().dataSource(source).locations("filesystem:src/main/resources/db/migration").cleanDisabled(true).load();
  var resolved=Arrays.stream(flyway.info().all()).filter(m->"99".equals(m.getVersion().getVersion())).findFirst().orElseThrow();
  if(!"V99__mghp_authz_integration.sql".equals(resolved.getScript())||resolved.getChecksum()==null)throw new IllegalStateException("Expected resolved V99 MGHP SQL");
  try(var c=source.getConnection();var s=c.createStatement()){
   String before;int checksum;
   try(var r=s.executeQuery("SELECT (SELECT * FROM dbo.flyway_schema_history ORDER BY installed_rank FOR JSON PATH, INCLUDE_NULL_VALUES)")){r.next();before=r.getString(1);}
   try(var r=s.executeQuery("SELECT checksum FROM dbo.flyway_schema_history WHERE version='98' AND script='V98__mghp_authz_integration.sql' AND success=1")){if(!r.next())throw new IllegalStateException("Expected exact old clone V98 MGHP history");checksum=r.getInt(1);if(r.next()||checksum!=resolved.getChecksum())throw new IllegalStateException("MGHP SQL checksum differs: stop");}
   try(var r=s.executeQuery("SELECT COUNT(*) FROM dbo.flyway_schema_history WHERE version='99' OR script='V98__authz_m3_users.sql'")){r.next();if(r.getInt(1)!=0)throw new IllegalStateException("Unexpected new history already exists");}
   String directory;try(var r=s.executeQuery("SELECT CONVERT(nvarchar(260),SERVERPROPERTY('InstanceDefaultBackupPath'))")){r.next();directory=r.getString(1);}
   var backup=Path.of(directory,"ctsv_authz_clone_before_v99_"+Instant.now().toEpochMilli()+".bak").toString();String safe=backup.replace("'","''");
   s.setQueryTimeout(240);s.execute("BACKUP DATABASE [ctsv_authz_upgrade_test_20261214] TO DISK=N'"+safe+"' WITH COPY_ONLY,CHECKSUM");
   s.execute("RESTORE VERIFYONLY FROM DISK=N'"+safe+"' WITH CHECKSUM");
   c.setAutoCommit(false);
   try(var q=c.prepareStatement("UPDATE dbo.flyway_schema_history SET version='99',script='V99__mghp_authz_integration.sql' WHERE version='98' AND script='V98__mghp_authz_integration.sql' AND checksum=? AND success=1")){
    q.setInt(1,checksum);if(q.executeUpdate()!=1)throw new IllegalStateException("History CAS mismatch");c.commit();
   }catch(Exception e){c.rollback();throw e;}finally{c.setAutoCommit(true);}
   // Main V98 was concurrently published after the original clone rehearsal. Apply it once;
   // normal launcher/DEV remains outOfOrder=false and will run V77..V99 in numeric order.
   var upgrade=Flyway.configure().dataSource(source).locations("filesystem:src/main/resources/db/migration").cleanDisabled(true).outOfOrder(true).load();
   var result=upgrade.migrate();if(result.migrationsExecuted!=1)throw new IllegalStateException("Expected exactly main V98 once");
   Flyway.configure().dataSource(source).locations("filesystem:src/main/resources/db/migration").cleanDisabled(true).outOfOrder(false).load().validate();
   String after;try(var r=s.executeQuery("SELECT (SELECT * FROM dbo.flyway_schema_history ORDER BY installed_rank FOR JSON PATH, INCLUDE_NULL_VALUES)")){r.next();after=r.getString(1);}
   mapper.writerWithDefaultPrettyPrinter().writeValue(out.toFile(),Map.of("database","ctsv_authz_upgrade_test_20261214","backup",backup,"before",mapper.readTree(before),"after",mapper.readTree(after),"checksumPreserved",checksum,"mghpSqlReplayed",false,"mainV98AppliedOnce",true,"normalOutOfOrder",false));
   System.out.println("PASS clone V99 reconciliation; exact MGHP checksum/installed rank/time retained, MGHP SQL not replayed; main V98 applied once; normal validate PASS.");
  }
 }
}

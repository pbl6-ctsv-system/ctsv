package pbl6.ctsv.hocbong.kkht.dotxet;

import com.fasterxml.jackson.databind.*;
import java.nio.file.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.assertj.core.api.Assertions.*;

/** One-time guarded V93 -> V94 preservation proof on the existing owned upgrade DB.
 * Saves the pre-upgrade baseline before mutation. No reset, history repair or data cleanup. */
class TaiLieuMigrationSqlIT {
 static final ObjectMapper JSON=new ObjectMapper().findAndRegisterModules();
 static final Path RECORD=Path.of("target/t08-1-upgrade-preservation.json");
 record Baseline(Map<String,String> hashes,String history,Map<String,JsonNode> authorization,String backup){}
 static String rows(JdbcTemplate jdbc,String table,String sort){return jdbc.queryForObject("SELECT (SELECT * FROM dbo."+table+" ORDER BY "+sort+" FOR JSON PATH,INCLUDE_NULL_VALUES)",String.class);}
 static String history(JdbcTemplate jdbc){return jdbc.queryForObject("SELECT (SELECT * FROM dbo.flyway_schema_history WHERE TRY_CONVERT(int,version)<=93 ORDER BY installed_rank FOR JSON PATH,INCLUDE_NULL_VALUES)",String.class);}
 @Test void backupDryRunAndUpgradePreserveAllOldRowsAndHistory()throws Exception{
  var ds=Nctdt07TestDatabase.source(Nctdt07TestDatabase.Target.UPGRADE);
  var readSource=new org.springframework.jdbc.datasource.SingleConnectionDataSource(ds.getConnection(),true);
  try{var jdbc=new JdbcTemplate(readSource);
  int version=jdbc.queryForObject("SELECT MAX(TRY_CONVERT(int,version)) FROM dbo.flyway_schema_history WHERE success=1",Integer.class);
  Baseline before;
  if(version==93){
   var oldAuth=new TreeMap<String,JsonNode>();
   oldAuth.put("quyen",JSON.readTree(rows(jdbc,"quyen","id")));
   oldAuth.put("vai_tro_tran_quyen",JSON.readTree(rows(jdbc,"vai_tro_tran_quyen","vai_tro_id,quyen_id,ma_phan_he_ap_dung")));
   oldAuth.put("vai_tro_quyen",JSON.readTree(rows(jdbc,"vai_tro_quyen","vai_tro_id,quyen_id,ma_phan_he_ap_dung")));
   String dir=jdbc.queryForObject("SELECT CONVERT(nvarchar(4000),SERVERPROPERTY('InstanceDefaultBackupPath'))",String.class);
   assertThat(dir).isNotBlank();String backup=dir+(dir.endsWith("\\")?"":"\\")+"ctsv-nctdt-upgrade-pre-t081-"+UUID.randomUUID()+".bak";
   jdbc.execute((org.springframework.jdbc.core.ConnectionCallback<Void>)c->{
    try(var p=c.prepareStatement("BACKUP DATABASE [ctsv_hocbong_nctdt07_upgrade_test] TO DISK=? WITH COPY_ONLY,CHECKSUM")){p.setString(1,backup);p.execute();}
    try(var p=c.prepareStatement("RESTORE VERIFYONLY FROM DISK=? WITH CHECKSUM")){p.setString(1,backup);p.execute();}return null;
   });
   before=new Baseline(Nctdt07UpgradeSqlIT.fingerprints(jdbc),history(jdbc),oldAuth,backup);
   JSON.writeValue(RECORD.toFile(),before);
   String sql=Files.readString(Path.of("src/main/resources/db/migration/V94__hoc_bong_business_pdf_documents.sql"));
   try(var c=ds.getConnection()){c.setAutoCommit(false);try{
    for(String batch:sql.split("(?im)^GO\\s*$"))if(!batch.isBlank())try(var s=c.createStatement()){s.setQueryTimeout(60);s.execute(batch);}
    try(var s=c.createStatement();var r=s.executeQuery("SELECT OBJECT_ID(N'dbo.hb_tai_lieu_nghiep_vu',N'U')")){assertThat(r.next()).isTrue();assertThat(r.getObject(1)).isNotNull();}
   }finally{c.rollback();}}
   assertThat(Nctdt07UpgradeSqlIT.fingerprints(jdbc)).isEqualTo(before.hashes());assertThat(history(jdbc)).isEqualTo(before.history());
  }else{
   assertThat(version).isEqualTo(94);assertThat(RECORD).as("Never synthesize a post-upgrade baseline").exists();before=JSON.readValue(RECORD.toFile(),Baseline.class);
  }
  Nctdt07TestDatabase.migrate(Nctdt07TestDatabase.Target.UPGRADE,null);
  var after=Nctdt07UpgradeSqlIT.fingerprints(jdbc);
  for(var entry:before.hashes().entrySet())if(!Set.of("quyen","vai_tro_tran_quyen","vai_tro_quyen","authz_catalog_meta").contains(entry.getKey()))assertThat(after.get(entry.getKey())).as(entry.getKey()).isEqualTo(entry.getValue());
  assertThat(history(jdbc)).isEqualTo(before.history());
  for(var entry:before.authorization().entrySet()){
   String sort=entry.getKey().equals("quyen")?"id":"vai_tro_id,quyen_id,ma_phan_he_ap_dung";var actual=JSON.readTree(rows(jdbc,entry.getKey(),sort));
   var nodes=new ArrayList<JsonNode>();actual.forEach(nodes::add);entry.getValue().forEach(old->assertThat(nodes).as("Existing "+entry.getKey()).contains(old));
  }
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM sys.foreign_keys WHERE is_disabled=1 OR is_not_trusted=1",Integer.class)).isZero();
  System.out.println("T08_1_UPGRADE PASS: backup+VERIFYONLY, dry-run rollback, "+(before.hashes().size()-4)+" protected tables, old authorization content and 93 history rows preserved; Flyway94 validated.");
  }finally{readSource.destroy();}
 }
}

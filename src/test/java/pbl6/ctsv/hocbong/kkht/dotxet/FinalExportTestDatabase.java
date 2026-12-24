package pbl6.ctsv.hocbong.kkht.dotxet;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.*;
import java.util.*;
import javax.sql.DataSource;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.assertj.core.api.Assertions.*;

/** Existing authorized FRESH database only. No create/drop/reset/restore/repair/out-of-order. */
final class FinalExportTestDatabase {
 static final Path BASELINE=Path.of("target/hb-final-export-test-upgrade.json");
 record Saved(Map<String,List<String>> columns,Map<String,String> hashes,String history,String backup){}
 static DataSource prepare()throws Exception{
  var ds=Nctdt07TestDatabase.source(Nctdt07TestDatabase.Target.FRESH);var j=new JdbcTemplate(ds);var json=new ObjectMapper();
  int version=j.queryForObject("SELECT MAX(TRY_CONVERT(int,version)) FROM dbo.flyway_schema_history WHERE success=1",Integer.class);
  if(version==103){
   var columns=new TreeMap<String,List<String>>();
   for(String table:j.queryForList("SELECT name FROM sys.tables WHERE schema_id=SCHEMA_ID('dbo') AND (name LIKE 'hb[_]%' OR name LIKE 'kkht[_]%' OR name IN('sinh_vien','lop_sinh_hoat','hoc_phi_sinh_vien_ky','hoc_vu_sinh_vien_ky','diem_ky_hoc')) ORDER BY name",String.class))
    columns.put(table,j.queryForList("SELECT name FROM sys.columns WHERE object_id=OBJECT_ID(?) ORDER BY column_id",String.class,"dbo."+table));
   String backup=backup(ds);var saved=new Saved(columns,hashes(j,columns),history(j),backup);json.writeValue(BASELINE.toFile(),saved);
   Nctdt07TestDatabase.migrate(Nctdt07TestDatabase.Target.FRESH,"128");
  }else assertThat(version).isEqualTo(128);
  assertThat(BASELINE).as("Preservation baseline must exist; never recreate after upgrade").exists();var saved=json.readValue(BASELINE.toFile(),Saved.class);
  assertThat(hashes(j,saved.columns())).isEqualTo(saved.hashes());assertThat(history(j)).isEqualTo(saved.history());
  org.flywaydb.core.Flyway.configure().dataSource(ds).cleanDisabled(true).load().validate();return ds;
 }
 static String history(JdbcTemplate j){return j.queryForObject("SELECT (SELECT * FROM dbo.flyway_schema_history WHERE TRY_CONVERT(int,version)<=103 ORDER BY installed_rank FOR JSON PATH,INCLUDE_NULL_VALUES)",String.class);}
 static Map<String,String> hashes(JdbcTemplate j,Map<String,List<String>> tables){
  var result=new TreeMap<String,String>();tables.forEach((table,columns)->{
   assertThat(table).matches("[A-Za-z0-9_]+");var keys=j.queryForList("SELECT c.name FROM sys.indexes i JOIN sys.index_columns k ON k.object_id=i.object_id AND k.index_id=i.index_id JOIN sys.columns c ON c.object_id=k.object_id AND c.column_id=k.column_id WHERE i.object_id=OBJECT_ID(?) AND i.is_primary_key=1 ORDER BY k.key_ordinal",String.class,"dbo."+table);assertThat(keys).isNotEmpty();
   String cols=columns.stream().map(c->"["+c.replace("]","]]")+"]").collect(java.util.stream.Collectors.joining(",")),sort=keys.stream().map(c->"["+c.replace("]","]]")+"]").collect(java.util.stream.Collectors.joining(","));
   result.put(table,j.queryForObject("SELECT CONVERT(varchar(64),HASHBYTES('SHA2_256',(SELECT "+cols+" FROM dbo.["+table+"] ORDER BY "+sort+" FOR JSON PATH,INCLUDE_NULL_VALUES)),2)",String.class));
  });return result;
 }
 static String backup(DataSource ds)throws Exception{
  try(var c=ds.getConnection();var s=c.createStatement();var r=s.executeQuery("SELECT CONVERT(nvarchar(4000),SERVERPROPERTY('InstanceDefaultBackupPath'))")){
   assertThat(r.next()).isTrue();String directory=r.getString(1);assertThat(directory).isNotBlank();String file=directory+(directory.endsWith("\\")?"":"\\")+"ctsv_hb_final_export_fresh_"+UUID.randomUUID()+".bak";r.close();
   for(String sql:List.of("BACKUP DATABASE [ctsv_hocbong_nctdt07_fresh_test] TO DISK=? WITH COPY_ONLY,CHECKSUM","RESTORE VERIFYONLY FROM DISK=? WITH CHECKSUM"))try(var p=c.prepareStatement(sql)){p.setQueryTimeout(120);p.setString(1,file);p.execute();}return file;
  }
 }
}

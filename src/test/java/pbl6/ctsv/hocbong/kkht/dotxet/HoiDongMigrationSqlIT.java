package pbl6.ctsv.hocbong.kkht.dotxet;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.*;
import java.util.*;
import javax.sql.DataSource;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import static org.assertj.core.api.Assertions.*;

/** Exact old-column projections, including old document hashes/references; no history rewrite/reset. */
class HoiDongMigrationSqlIT {
 static final ObjectMapper JSON=new ObjectMapper().findAndRegisterModules();
 static final Nctdt07TestDatabase.Target TARGET=Nctdt07TestDatabase.Target.valueOf(System.getProperty("hocbong.council.preservation.target","UPGRADE"));
 static final Path RECORD=Path.of("target/t08-2-"+TARGET.name().toLowerCase(java.util.Locale.ROOT)+"-preservation.json");
 record Projection(String table,String columns,String sort,String hash){}
 record Baseline(List<Projection> projections,String history,String backup,String scriptHash){}
 static String quote(String name){return "["+name.replace("]","]]")+"]";}
 static String hash(JdbcTemplate j,String table,String columns,String sort){return j.queryForObject("SELECT CONVERT(varchar(64),HASHBYTES('SHA2_256',(SELECT "+columns+" FROM dbo."+quote(table)+" ORDER BY "+sort+" FOR JSON PATH,INCLUDE_NULL_VALUES)),2)",String.class);}
 static List<Projection> capture(JdbcTemplate j){var result=new ArrayList<Projection>();
  for(String table:j.queryForList("SELECT name FROM sys.tables t WHERE schema_id=SCHEMA_ID('dbo') AND name<>'flyway_schema_history' AND EXISTS(SELECT 1 FROM sys.indexes i WHERE i.object_id=t.object_id AND is_primary_key=1) ORDER BY name",String.class)){
   var cols=j.queryForList("SELECT name FROM sys.columns WHERE object_id=OBJECT_ID(?) ORDER BY column_id",String.class,"dbo."+table);
   var keys=j.queryForList("SELECT c.name FROM sys.indexes i JOIN sys.index_columns k ON k.object_id=i.object_id AND k.index_id=i.index_id JOIN sys.columns c ON c.object_id=k.object_id AND c.column_id=k.column_id WHERE i.object_id=OBJECT_ID(?) AND i.is_primary_key=1 ORDER BY k.key_ordinal",String.class,"dbo."+table);
   String c=cols.stream().map(HoiDongMigrationSqlIT::quote).collect(java.util.stream.Collectors.joining(",")),s=keys.stream().map(HoiDongMigrationSqlIT::quote).collect(java.util.stream.Collectors.joining(","));result.add(new Projection(table,c,s,hash(j,table,c,s)));
  }return List.copyOf(result);
 }
 static void verify(JdbcTemplate j,Baseline b){for(var p:b.projections())assertThat(hash(j,p.table(),p.columns(),p.sort())).as(p.table()).isEqualTo(p.hash());assertThat(history(j)).isEqualTo(b.history());}
 static String history(JdbcTemplate j){return j.queryForObject("SELECT (SELECT * FROM dbo.flyway_schema_history WHERE TRY_CONVERT(int,version)<=94 ORDER BY installed_rank FOR JSON PATH,INCLUDE_NULL_VALUES)",String.class);}
 static void dry(DataSource ds)throws Exception{String sql=Files.readString(Path.of("src/main/resources/db/migration/V95__hoc_bong_council_revisions.sql"));try(var c=ds.getConnection()){c.setAutoCommit(false);try{for(String batch:sql.split("(?im)^GO\\s*$"))if(!batch.isBlank())try(var s=c.createStatement()){s.setQueryTimeout(60);s.execute(batch);}try(var s=c.createStatement();var r=s.executeQuery("SELECT OBJECT_ID(N'dbo.hb_ket_qua_cuoi',N'U')")){assertThat(r.next()).isTrue();assertThat(r.getObject(1)).isNotNull();}}finally{c.rollback();}}}
 @Test void correctBase64UrlGuardPreservesV95Data()throws Exception{
  for(var target:Nctdt07TestDatabase.Target.values()){
   var ds=Nctdt07TestDatabase.source(target);var single=new SingleConnectionDataSource(ds.getConnection(),true);
   try{var j=new JdbcTemplate(single);var before=capture(j);String history=j.queryForObject("SELECT (SELECT * FROM dbo.flyway_schema_history WHERE TRY_CONVERT(int,version)<=95 ORDER BY installed_rank FOR JSON PATH,INCLUDE_NULL_VALUES)",String.class);
    var f=org.flywaydb.core.Flyway.configure().dataSource(ds).locations("filesystem:src/main/resources/db/migration").cleanDisabled(true).load();f.migrate();f.validate();
    for(var p:before)assertThat(hash(j,p.table(),p.columns(),p.sort())).as(p.table()).isEqualTo(p.hash());assertThat(j.queryForObject("SELECT (SELECT * FROM dbo.flyway_schema_history WHERE TRY_CONVERT(int,version)<=95 ORDER BY installed_rank FOR JSON PATH,INCLUDE_NULL_VALUES)",String.class)).isEqualTo(history);
    assertThat(j.queryForObject("SELECT CASE WHEN N'_-AZaz09' COLLATE Latin1_General_100_BIN2 LIKE N'%[^-_A-Za-z0-9]%' THEN 1 ELSE 0 END",Integer.class)).isZero();
    System.out.println("T08_2_V96 PASS "+target+" validate; "+before.size()+" projections/history95 unchanged");
   }finally{single.destroy();}
  }
 }
 @Test void candidateDryRunPreservesOldDataAndHistory()throws Exception{var ds=Nctdt07TestDatabase.source(TARGET);var single=new SingleConnectionDataSource(ds.getConnection(),true);try{var j=new JdbcTemplate(single);assertThat(j.queryForObject("SELECT MAX(TRY_CONVERT(int,version)) FROM dbo.flyway_schema_history WHERE success=1",Integer.class)).isEqualTo(94);var b=new Baseline(capture(j),history(j),null,null);dry(ds);verify(j,b);System.out.println("T08_2_DRY_RUN: V95 rolled back; protected "+b.projections().size()+" old tables/history94 unchanged");}finally{single.destroy();}}
 @Test void backupAndUpgradePreserveAllExistingRows()throws Exception{
  var ds=Nctdt07TestDatabase.source(TARGET);var single=new SingleConnectionDataSource(ds.getConnection(),true);try{var j=new JdbcTemplate(single);int version=j.queryForObject("SELECT MAX(TRY_CONVERT(int,version)) FROM dbo.flyway_schema_history WHERE success=1",Integer.class);Baseline b;
   String scriptHash=HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(Path.of("src/main/resources/db/migration/V95__hoc_bong_council_revisions.sql"))));
   if(version==94){String dir=j.queryForObject("SELECT CONVERT(nvarchar(4000),SERVERPROPERTY('InstanceDefaultBackupPath'))",String.class);assertThat(dir).isNotBlank();String backup=dir+(dir.endsWith("\\")?"":"\\")+"ctsv_pre_t082_"+UUID.randomUUID()+".bak";
    j.execute((org.springframework.jdbc.core.ConnectionCallback<Void>)c->{try(var p=c.prepareStatement("BACKUP DATABASE ["+Nctdt07TestDatabase.name(TARGET)+"] TO DISK=? WITH COPY_ONLY,CHECKSUM")){p.setString(1,backup);p.execute();}try(var p=c.prepareStatement("RESTORE VERIFYONLY FROM DISK=? WITH CHECKSUM")){p.setString(1,backup);p.execute();}return null;});
    b=new Baseline(capture(j),history(j),backup,scriptHash);JSON.writeValue(RECORD.toFile(),b);dry(ds);verify(j,b);
    var f=org.flywaydb.core.Flyway.configure().dataSource(ds).locations("filesystem:src/main/resources/db/migration").cleanDisabled(true).load();f.migrate();f.validate();
   }else{assertThat(version).isEqualTo(95);assertThat(RECORD).exists();b=JSON.readValue(RECORD.toFile(),Baseline.class);assertThat(scriptHash).isEqualTo(b.scriptHash());}
   verify(j,b);assertThat(j.queryForObject("SELECT COUNT(*) FROM sys.foreign_keys WHERE is_not_trusted=1 OR is_disabled=1",Integer.class)).isZero();System.out.println("T08_2_UPGRADE PASS backup/VERIFYONLY/dryrollback/V95validate; "+b.projections().size()+" old projections and94history exact");
  }finally{single.destroy();}
 }
}

import java.nio.file.*;import java.nio.charset.*;import java.sql.*;import java.util.*;import java.security.*;import java.util.zip.CRC32;
import javax.sql.DataSource;import org.flywaydb.core.Flyway;import org.springframework.jdbc.datasource.SimpleDriverDataSource;import com.fasterxml.jackson.databind.ObjectMapper;

/** One-off approved migration identity reconciliation. No repair/clean/reset/replay of MGHP SQL. */
public final class V40Reconcile {
 static final Path OUT=Path.of("target/main-v40-reconcile-20261128"),SQL=Path.of("src/main/resources/db/migration");
 static final String DEV="ctsv_dev",CLONE="ctsv_v40_clone_20261128";static final ObjectMapper JSON=new ObjectMapper();
 static final Set<String> APPEND=Set.of("[dbo].[ChucNang]","[dbo].[VaiTro_ChucNang]","[dbo].[NhatKyAuth]");
 static void require(boolean v,String m){if(!v)throw new IllegalStateException(m);}
 static String hash(byte[] b)throws Exception{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(b));}
 static int checksum(Path file)throws Exception{CRC32 crc=new CRC32();var lines=Files.readAllLines(file,StandardCharsets.UTF_8);for(int i=0;i<lines.size();i++){String s=lines.get(i);if(i==0&&s.startsWith("\ufeff"))s=s.substring(1);crc.update(s.getBytes(StandardCharsets.UTF_8));}return (int)crc.getValue();}
 static List<Map<String,Object>> query(Connection c,String sql)throws Exception{try(var s=c.createStatement();var r=s.executeQuery(sql)){var rows=new ArrayList<Map<String,Object>>();while(r.next()){var row=new LinkedHashMap<String,Object>();for(int i=1;i<=r.getMetaData().getColumnCount();i++){Object v=r.getObject(i);if(v instanceof java.sql.Timestamp||v instanceof java.time.temporal.TemporalAccessor)v=v.toString();if(v instanceof byte[] b)v=HexFormat.of().formatHex(b);row.put(r.getMetaData().getColumnLabel(i),v);}rows.add(row);}return rows;}}
 static Object scalar(Connection c,String sql)throws Exception{return query(c,sql).getFirst().values().iterator().next();}
 static void save(String name,Object value)throws Exception{JSON.writerWithDefaultPrettyPrinter().writeValue(OUT.resolve(name).toFile(),value);}
 static DataSource source(String db)throws Exception{
  require(Set.of(DEV,CLONE).contains(db),"Target not allowlisted");String port=System.getenv("P00_SQL_PORT");require(port!=null&&port.matches("[0-9]{1,5}"),"Verified port required");
  var p=new Properties();p.setProperty("integratedSecurity","true");p.setProperty("encrypt","true");p.setProperty("trustServerCertificate","true");
  var ds=new SimpleDriverDataSource(new com.microsoft.sqlserver.jdbc.SQLServerDriver(),"jdbc:sqlserver://localhost:"+port+";databaseName="+db+";connectRetryCount=0;loginTimeout=5;socketTimeout=60000",p);
  try(var c=ds.getConnection()){
   var g=query(c,"SELECT DB_NAME() db,CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName')) instance,IIF(owner_sid=SUSER_SID(),1,0) owned,compatibility_level,collation_name FROM sys.databases WHERE database_id=DB_ID()").getFirst();
   require(db.equals(g.get("db"))&&"DEV2022".equals(g.get("instance"))&&((Number)g.get("owned")).intValue()==1&&((Number)g.get("compatibility_level")).intValue()==160&&"Vietnamese_100_CI_AS_SC".equals(g.get("collation_name")),"DB/instance/owner/options guard");
   String marker=db.equals(DEV)?"ctsv_dev_owner":"v40_clone_owner",value=db.equals(DEV)?"ctsv-local-dev-v1":"ctsv-v40-reconcile-20261128";
   require(value.equals(scalar(c,"SELECT CONVERT(nvarchar(128),value) FROM sys.extended_properties WHERE class=0 AND name=N'"+marker+"'")),"Marker guard");
  }return ds;
 }
 static Flyway flyway(DataSource ds,boolean once){return Flyway.configure().dataSource(ds).locations("filesystem:"+SQL.toAbsolutePath()).cleanDisabled(true).baselineOnMigrate(false).outOfOrder(once).load();}
 static List<Map<String,Object>> history(Connection c)throws Exception{return query(c,"SELECT installed_rank,version,description,type,script,checksum,installed_by,installed_on,execution_time,success FROM dbo.flyway_schema_history ORDER BY installed_rank");}
 static Map<String,Object> snapshot(Connection c)throws Exception{
  var result=new TreeMap<String,Object>();
  for(var t:query(c,"SELECT t.object_id oid,QUOTENAME(s.name)+N'.'+QUOTENAME(t.name) name FROM sys.tables t JOIN sys.schemas s ON s.schema_id=t.schema_id WHERE t.is_ms_shipped=0 AND NOT(s.name=N'dbo' AND t.name=N'flyway_schema_history') ORDER BY s.name,t.name")){
   String name=t.get("name").toString(),id=t.get("oid").toString();
   var rows=query(c,"SELECT CONVERT(varchar(64),HASHBYTES('SHA2_256',(SELECT t.* FOR JSON PATH,WITHOUT_ARRAY_WRAPPER,INCLUDE_NULL_VALUES)),2) digest FROM "+name+" t");
   var digests=rows.stream().map(r->r.get("digest").toString()).sorted().toList();
   var schema=query(c,"SELECT c.column_id,c.name,y.name type,c.max_length,c.precision,c.scale,c.is_nullable,c.is_identity,c.is_computed FROM sys.columns c JOIN sys.types y ON y.user_type_id=c.user_type_id WHERE c.object_id="+id+" ORDER BY c.column_id");
   result.put(name,Map.of("count",digests.size(),"rowDigests",digests,"sha256",hash(JSON.writeValueAsBytes(digests)),"schemaSha256",hash(JSON.writeValueAsBytes(schema))));
  }return result;
 }
 static void preserved(Map<String,Object> before,Map<String,Object> after)throws Exception{
  for(var entry:before.entrySet()){
   require(after.containsKey(entry.getKey()),"Existing table missing: "+entry.getKey());
   if(!APPEND.contains(entry.getKey())){require(entry.getValue().equals(after.get(entry.getKey())),"Existing data/column schema changed: "+entry.getKey());continue;}
   var a=JSON.valueToTree(entry.getValue());var b=JSON.valueToTree(after.get(entry.getKey()));require(a.path("schemaSha256").equals(b.path("schemaSha256")),"Auth table columns changed");
   var remaining=new ArrayList<String>();b.path("rowDigests").forEach(v->remaining.add(v.asText()));for(var v:a.path("rowDigests"))require(remaining.remove(v.asText()),"Existing Auth row changed: "+entry.getKey());
  }
  var added=new HashSet<>(after.keySet());added.removeAll(before.keySet());require(added.equals(Set.of("[shcn].[shcn_lien_ket_van_ban_khoa]","[dbo].[kkht_phien_ban_quy_tac]")),"Unexpected new tables: "+added);
 }
 static void schemaProof(Connection c)throws Exception{
  require(((Number)scalar(c,"SELECT COUNT(*) FROM sys.foreign_keys WHERE name IN(N'fk_shcn_lien_ket_van_ban_danh_sach',N'fk_shcn_lien_ket_van_ban_phien_ban',N'fk_kkht_dot_xet_rule_version') AND is_disabled=0 AND is_not_trusted=0")).intValue()==3,"New FK missing/untrusted");
  require(((Number)scalar(c,"SELECT COUNT(*) FROM sys.indexes WHERE object_id=OBJECT_ID(N'dbo.yeu_cau_ky') AND name=N'uq_shcn_tk02_request_document' AND is_unique=1 AND has_filter=1 AND is_disabled=0")).intValue()==1,"Shared signing filtered unique index missing");
  require(((Number)scalar(c,"SELECT COUNT(*) FROM dbo.ChucNang WHERE MaChucNang IN(N'shcn.phanCongKhoa.sign',N'shcn.phanCongKhoa.submit') AND TrangThai=1")).intValue()==2,"Expected scoped permissions missing");
  require(((Number)scalar(c,"SELECT COUNT(*) FROM sys.triggers WHERE parent_class=1 AND is_disabled=1")).intValue()==0,"Disabled triggers found");
 }
 public static void main(String[] args)throws Exception{
  require(args.length==2&&Set.of("check","apply","verify").contains(args[1]),"database check|apply|verify required");String db=args[0],mode=args[1],prefix=db.equals(DEV)?"dev":"clone";var ds=source(db);
  if(mode.equals("verify")){var f=flyway(ds,false);f.validate();require(f.info().pending().length==0&&f.info().applied().length==40&&!f.getConfiguration().isOutOfOrder(),"Final count/pending/options mismatch");try(var c=ds.getConnection()){schemaProof(c);}System.out.println(db+": normal validate PASS,40 migrations,0 pending,outOfOrder=false");return;}
  var mapping=JSON.readTree(OUT.resolve("migration-map.json").toFile());require(mapping.size()==6,"Six migrations required");
  List<Map<String,Object>> original;Map<String,Object> before;
  try(var c=ds.getConnection()){
   original=history(c);require(original.size()==38&&original.stream().allMatch(r->Boolean.TRUE.equals(r.get("success"))),"Initial history must be38 successful migrations");
   for(var row:original){String version=row.get("version").toString(),script=row.get("script").toString();var m=java.util.stream.StreamSupport.stream(mapping.spliterator(),false).filter(v->v.path("oldVersion").asText().equals(version)).findFirst();
    Path file=m.isPresent()?SQL.resolve(m.get().path("newScript").asText()):SQL.resolve(script);
    if(m.isPresent()){require(script.equals(m.get().path("oldScript").asText()),"Unexpected old migration identity");require(hash(Files.readAllBytes(file)).equals(m.get().path("sha256").asText()),"Renamed SQL content changed");}
    require(Files.exists(file)&&((Number)row.get("checksum")).intValue()==checksum(file),"Checksum mismatch: "+script);
   }
   require(scalar(c,"SELECT OBJECT_ID(N'shcn.shcn_lien_ket_van_ban_khoa',N'U')")==null&&scalar(c,"SELECT OBJECT_ID(N'dbo.kkht_phien_ban_quy_tac',N'U')")==null,"Incoming migration already present; no replay");
   before=snapshot(c);save(prefix+"-history-before.json",original);save(prefix+"-data-before.json",before);
  }
  System.out.println(db+": preflight exact38history/checksums PASS;"+before.size()+" tables captured; no MGHP SQL replay required");if(mode.equals("check"))return;
  var backup=JSON.readTree(OUT.resolve("backup.json").toFile());require(backup.path("verified").asBoolean()&&DEV.equals(backup.path("database").asText()),"Verified backup gate");
  if(db.equals(DEV)){
   var proof=JSON.readTree(OUT.resolve("clone-result.json").toFile());require("PASS".equals(proof.path("result").asText())&&proof.path("migrationsExecuted").asInt()==2,"Clone acceptance required");
   require(JSON.valueToTree(before).equals(JSON.readTree(OUT.resolve("clone-data-before.json").toFile())),"DEV data changed since backup/clone; stop");
   require(JSON.valueToTree(original).equals(JSON.readTree(OUT.resolve("clone-history-before.json").toFile())),"DEV history changed since backup/clone; stop");
  }
  try(var c=ds.getConnection()){
   c.setAutoCommit(false);try{
    try(var s=c.createStatement()){s.executeQuery("SELECT TOP(0) installed_rank FROM dbo.flyway_schema_history WITH(TABLOCKX,HOLDLOCK)").close();s.execute("DECLARE @r int;EXEC @r=sys.sp_getapplock @Resource=N'ctsv-v40-reconcile',@LockMode=N'Exclusive',@LockOwner=N'Transaction',@LockTimeout=0;IF @r<0 THROW 51540,N'Maintenance lock unavailable',1;SELECT TOP(0) installed_rank FROM dbo.flyway_schema_history WITH(TABLOCKX,HOLDLOCK);");}
    require(history(c).equals(original),"Concurrent history change");
    for(int i=mapping.size()-1;i>=0;i--){var m=mapping.get(i);var old=original.stream().filter(r->r.get("version").toString().equals(m.path("oldVersion").asText())).findFirst().orElseThrow();
     try(var s=c.prepareStatement("UPDATE dbo.flyway_schema_history SET version=?,script=? WHERE installed_rank=? AND version=? AND script=? AND checksum=? AND success=1")){s.setString(1,m.path("newVersion").asText());s.setString(2,m.path("newScript").asText());s.setInt(3,((Number)old.get("installed_rank")).intValue());s.setString(4,m.path("oldVersion").asText());s.setString(5,m.path("oldScript").asText());s.setInt(6,((Number)old.get("checksum")).intValue());require(s.executeUpdate()==1,"History CAS failed");}
    }c.commit();
   }catch(Exception e){c.rollback();throw e;}
  }
  // The default option remains false. Only this invocation permits the two lower incoming versions.
  var migrated=flyway(ds,true).migrate();require(migrated.migrationsExecuted==2&&migrated.migrations.stream().map(m->m.version).toList().equals(List.of("33","34")),"Unexpected migration execution; MGHP must not rerun");
  var normal=flyway(ds,false);normal.validate();require(normal.info().pending().length==0&&!normal.getConfiguration().isOutOfOrder(),"Normal final validation failed");
  try(var c=ds.getConnection()){
   var after=snapshot(c);preserved(before,after);schemaProof(c);var h=history(c);require(h.size()==40,"Final history count");
   for(var old:original){var now=h.stream().filter(r->r.get("installed_rank").equals(old.get("installed_rank"))).findFirst().orElseThrow();for(var key:old.keySet())if(!Set.of("version","script").contains(key))require(Objects.equals(old.get(key),now.get(key)),"Provenance modified: "+key);}
   save(prefix+"-history-after.json",h);save(prefix+"-data-after.json",after);var result=Map.of("database",db,"result","PASS","migrationsExecuted",2,"executedVersions",List.of("33","34"),"mgHpReplayed",0,"preservedTables",before.size(),"normalValidate",true,"outOfOrderPersisted",false,"receipts",scalar(c,"SELECT COUNT(*) FROM dbo.bien_nhan_ky"),"signedPdfs",scalar(c,"SELECT COUNT(*) FROM dbo.tep_ket_qua_ky"));save(prefix+"-result.json",result);System.out.println(JSON.writeValueAsString(result));
  }
 }
}

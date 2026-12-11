import java.nio.file.*;
import java.util.*;
import com.fasterxml.jackson.databind.*;

/** Read-only T09.1a guard/preservation. New append-only SYN receipts may be added, existing values may not change. */
public final class BanXuatDatabaseCheck {
 public static void main(String[] args)throws Exception{
  Hsi10RolloutCheck.require(args.length==3&&Set.of("Guard","Capture","Verify").contains(args[1]),"target/mode/port required");
  String target=args[0],mode=args[1];var ds=source(target,args[2]);var json=new ObjectMapper();
  var path=Path.of("target/t091a-"+target.toLowerCase(Locale.ROOT)+"-before.json");boolean capture=mode.equals("Capture");
  if(mode.equals("Guard")){try(var c=ds.getConnection()){System.out.println("T09.1a "+target+" fixed target/owner/marker PASS");}return;}
  Hsi10RolloutCheck.require(capture?!Files.exists(path):Files.isRegularFile(path),"Never overwrite a baseline; Verify requires Capture");
  var before=capture?null:json.readTree(Files.readString(path));var out=new TreeMap<String,Object>();var data=new TreeMap<String,Object>();var maxima=new TreeMap<String,Long>();
  try(var c=ds.getConnection()){
   var tables=new LinkedHashSet<>(QuyDatabaseCheck.DATA);tables.addAll(List.of("kkht_nhom_quy","kkht_phien_quy","kkht_lan_xet","kkht_ket_qua_xet","kkht_kiem_tra_dieu_kien","kkht_lua_chon_xuat","hb_ban_xuat","hb_nhat_ky"));
   long owned=0;
   if(target.equals("Pipeline")){var rows=Hsi10RolloutCheck.rows(c,"SELECT CONVERT(nvarchar(max),value) FROM sys.extended_properties WHERE class=0 AND name=N'hoc_bong_pipeline_fixture'");if(!rows.isEmpty())owned=json.readTree(rows.getFirst().getFirst().toString()).path("round").asLong();}
   if(target.equals("Dev")){var rows=Hsi10RolloutCheck.rows(c,"SELECT d.id FROM dbo.kkht_dot_xet d JOIN dbo.hoc_ky h ON h.id=d.hoc_ky_foundation_id WHERE h.ma=N'9710'");if(rows.size()==1)owned=Long.parseLong(rows.getFirst().getFirst().toString());}
   for(String table:tables){
    if(Hsi10RolloutCheck.rows(c,"SELECT OBJECT_ID(N'dbo."+table+"')").getFirst().getFirst()==null)continue;
    if(!capture&&!before.path("maxima").has(table))continue;
    long max=capture?Long.parseLong(Hsi10RolloutCheck.rows(c,"SELECT COALESCE(MAX(id),0) FROM dbo.["+table+"]").getFirst().getFirst().toString()):before.path("maxima").path(table).asLong();maxima.put(table,max);
    Set<String> skip=table.equals("kkht_dot_xet")&&owned>0?Set.of("phien_ban_ky_thuat"):Set.of();
    data.put(table,Hsi10RolloutCheck.queryFingerprint(c,"SELECT * FROM dbo.["+table+"] WHERE id<="+max+" ORDER BY id",skip));
    if(!skip.isEmpty())data.put("otherRoundVersions",Hsi10RolloutCheck.queryFingerprint(c,"SELECT id,phien_ban_ky_thuat FROM dbo.kkht_dot_xet WHERE id<="+max+" AND id<>"+owned+" ORDER BY id",Set.of()));
   }
   // Excel never writes these tables, including new rows.
   var files=new TreeMap<String,Object>();for(String t:List.of("tep_dinh_kem","luot_tai_tep","lan_kiem_tra_tep"))files.put(t,Hsi10RolloutCheck.tableFingerprint(c,t,Set.of()));
   int rank=capture?Integer.parseInt(Hsi10RolloutCheck.rows(c,"SELECT MAX(installed_rank) FROM dbo.flyway_schema_history").getFirst().getFirst().toString()):before.path("historyMax").asInt();
   out.put("target",target);out.put("maxima",maxima);out.put("data",data);out.put("files",files);out.put("historyMax",rank);out.put("history",Hsi10RolloutCheck.rows(c,"SELECT * FROM dbo.flyway_schema_history WHERE installed_rank<="+rank+" ORDER BY installed_rank"));
  }
  var now=json.readTree(json.writeValueAsBytes(out));if(capture)Files.writeString(path,json.writerWithDefaultPrettyPrinter().writeValueAsString(now));else Hsi10RolloutCheck.require(now.equals(before),"Prior values/file tables/history changed; investigate");
  System.out.println("T09.1a "+target+" "+mode+" "+data.size()+" prior data fingerprints +file tables/history PASS");
 }
 private static javax.sql.DataSource source(String target,String port)throws Exception{
  if(Set.of("Test","Dev").contains(target))return Hsi10RolloutCheck.guardedSource(target,port);
  Hsi10RolloutCheck.require(target.equals("Pipeline")&&port.matches("[1-9][0-9]{0,4}"),"Invalid fixed target/port");
  var p=new Properties();p.setProperty("integratedSecurity","true");p.setProperty("encrypt","true");p.setProperty("trustServerCertificate","true");
  var ds=new org.springframework.jdbc.datasource.SimpleDriverDataSource(new com.microsoft.sqlserver.jdbc.SQLServerDriver(),"jdbc:sqlserver://localhost:"+port+";databaseName=ctsv_hocbong_pipeline_test;loginTimeout=5;socketTimeout=30000;connectRetryCount=0",p);
  try(var c=ds.getConnection()){var r=Hsi10RolloutCheck.rows(c,"SELECT DB_NAME(),CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName')),SUSER_SNAME(owner_sid),ORIGINAL_LOGIN(),compatibility_level,collation_name,(SELECT CONVERT(nvarchar(128),value) FROM sys.extended_properties WHERE class=0 AND name=N'hoc_bong_pipeline_owner') FROM sys.databases WHERE database_id=DB_ID()").getFirst();Hsi10RolloutCheck.require(r.get(0).equals("ctsv_hocbong_pipeline_test")&&r.get(1).equals("DEV2022")&&r.get(2).equals(r.get(3))&&r.get(4).toString().equals("160")&&r.get(5).equals("Vietnamese_100_CI_AS_SC")&&r.get(6).equals("ctsv-hocbong-pipeline-20261203"),"Pipeline owner/marker mismatch");}return ds;
 }
}

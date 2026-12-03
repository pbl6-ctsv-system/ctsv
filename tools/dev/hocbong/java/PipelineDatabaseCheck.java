import java.nio.file.*;
import java.util.*;
import com.fasterxml.jackson.databind.ObjectMapper;
/** T06.2/5.1.4 preserves every prior value; only owned SYN9710 round rowversion may change on publish. */
public final class PipelineDatabaseCheck {
 public static void main(String[] args)throws Exception{
  Hsi10RolloutCheck.require(args.length==3&&Set.of("Guard","Capture","Verify").contains(args[1]),"Expected target/mode/port");
  var ds=source(args[0],args[2]);var json=new ObjectMapper();boolean capture=args[1].equals("Capture");boolean pipeline=args[0].equals("Pipeline");boolean mutableOwnedRoot=pipeline||args[0].equals("Dev");long ownedRound=pipeline?1:6;
  if(args[1].equals("Guard")){try(var c=ds.getConnection()){System.out.println("T06.2/T05.1.4 "+args[0]+" fixed target/owner/marker PASS");}return;}
  var path=Path.of("target/t062-t0514-"+args[0].toLowerCase(Locale.ROOT)+"-before.json");Hsi10RolloutCheck.require(capture?!Files.exists(path):Files.isRegularFile(path),"Never overwrite baseline; Verify requires Capture");
  var before=capture?null:json.readTree(Files.readString(path));var out=new TreeMap<String,Object>();var data=new TreeMap<String,Object>();var maxima=new TreeMap<String,Long>();
  try(var c=ds.getConnection()){
   var tables=new ArrayList<>(QuyDatabaseCheck.DATA);tables.addAll(List.of("kkht_nhom_quy","kkht_phien_quy","kkht_lan_xet","kkht_ket_qua_xet","kkht_kiem_tra_dieu_kien"));
   for(String t:tables){
    long max=capture?Long.parseLong(Hsi10RolloutCheck.rows(c,"SELECT COALESCE(MAX(id),0) FROM dbo.["+t+"]").getFirst().getFirst().toString()):before.path("maxima").path(t).asLong();maxima.put(t,max);
    var cols=Hsi10RolloutCheck.rows(c,"SELECT name FROM sys.columns WHERE object_id=OBJECT_ID('dbo."+t+"') ORDER BY column_id").stream().map(v->v.getFirst().toString()).filter(n->pipeline||!t.equals("kkht_lan_xet")||!n.equals("ket_qua_cong_bo_json")).map(n->"["+n+"]").collect(java.util.stream.Collectors.joining(","));
    data.put(t,Hsi10RolloutCheck.queryFingerprint(c,"SELECT "+cols+" FROM dbo.["+t+"] WHERE id<="+max+" ORDER BY id",t.equals("kkht_dot_xet")&&mutableOwnedRoot?Set.of("phien_ban_ky_thuat"):Set.of()));
    if(t.equals("kkht_lan_xet")&&!capture&&!pipeline)Hsi10RolloutCheck.require(Hsi10RolloutCheck.rows(c,"SELECT COUNT(*) FROM dbo.kkht_lan_xet WHERE id<="+max+" AND ket_qua_cong_bo_json IS NOT NULL").getFirst().getFirst().toString().equals("0"),"Prior unfinished outputs changed");
   }
   if(mutableOwnedRoot){
    Hsi10RolloutCheck.require(Hsi10RolloutCheck.rows(c,"SELECT COUNT(*) FROM dbo.kkht_dot_xet d JOIN dbo.hoc_ky h ON h.id=d.hoc_ky_foundation_id WHERE d.id="+ownedRound+" AND h.ma=N'"+(pipeline?"8810":"9710")+"'").getFirst().getFirst().toString().equals("1"),"Owned SYN fixture context required before allowing its rowversion touch");
    data.put("otherRoundVersions",Hsi10RolloutCheck.queryFingerprint(c,"SELECT id,phien_ban_ky_thuat FROM dbo.kkht_dot_xet WHERE id<="+maxima.get("kkht_dot_xet")+" AND id<>"+ownedRound+" ORDER BY id",Set.of()));
   }
   var auth=new TreeMap<String,Object>();for(String t:QuyDatabaseCheck.AUTH)auth.put(t,Hsi10RolloutCheck.tableFingerprint(c,t,t.equals("TaiKhoan")?Set.of("PhienBanToken","ThoiDiemCapNhat","PhienBan"):Set.of()));
   int history=capture?Integer.parseInt(Hsi10RolloutCheck.rows(c,"SELECT MAX(installed_rank) FROM dbo.flyway_schema_history").getFirst().getFirst().toString()):before.path("historyMax").asInt();
   out.put("task","T06.2-T05.1.4");out.put("target",args[0]);out.put("data",data);out.put("maxima",maxima);out.put("auth",auth);out.put("historyMax",history);out.put("history",Hsi10RolloutCheck.rows(c,"SELECT * FROM dbo.flyway_schema_history WHERE installed_rank<="+history+" ORDER BY installed_rank"));
  }
  var now=json.readTree(json.writeValueAsBytes(out));if(capture)Files.writeString(path,json.writerWithDefaultPrettyPrinter().writeValueAsString(now));else Hsi10RolloutCheck.require(now.equals(before),"Prior data/history changed; investigate");
  System.out.println("T06.2/T05.1.4 "+args[0]+" "+args[1]+": 31 prior table prefixes +12 stable Auth +history PASS; new append-only run outputs allowed");
 }
 private static javax.sql.DataSource source(String target,String port)throws Exception{
  if(!target.equals("Pipeline"))return Hsi10RolloutCheck.guardedSource(target,port);
  Hsi10RolloutCheck.require(port.matches("[1-9][0-9]{0,4}")&&Integer.parseInt(port)<=65535,"Invalid verified port");var p=new Properties();p.setProperty("integratedSecurity","true");p.setProperty("encrypt","true");p.setProperty("trustServerCertificate","true");
  var ds=new org.springframework.jdbc.datasource.SimpleDriverDataSource(new com.microsoft.sqlserver.jdbc.SQLServerDriver(),"jdbc:sqlserver://localhost:"+port+";databaseName=ctsv_hocbong_pipeline_test;loginTimeout=5;socketTimeout=30000;connectRetryCount=0",p);
  try(var c=ds.getConnection()){var v=Hsi10RolloutCheck.rows(c,"SELECT DB_NAME(),CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName')),SUSER_SNAME(owner_sid),ORIGINAL_LOGIN(),compatibility_level,collation_name,(SELECT CONVERT(nvarchar(128),value) FROM sys.extended_properties WHERE class=0 AND name=N'hoc_bong_pipeline_owner') FROM sys.databases WHERE database_id=DB_ID()").getFirst();Hsi10RolloutCheck.require(v.get(0).equals("ctsv_hocbong_pipeline_test")&&v.get(1).equals("DEV2022")&&v.get(2).equals(v.get(3))&&v.get(4).toString().equals("160")&&v.get(5).equals("Vietnamese_100_CI_AS_SC")&&"ctsv-hocbong-pipeline-20261203".equals(v.get(6)),"Pipeline guard mismatch");}
  return ds;
 }
}

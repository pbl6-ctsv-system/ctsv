import java.nio.file.*;
import java.sql.*;
import java.util.*;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.flywaydb.core.Flyway;

/** Task-specific fixed-target guard/checkpoint, never overwrites a baseline or repairs history. */
public final class LanXetDatabaseCheck {
 public static void main(String[] args)throws Exception{
  Hsi10RolloutCheck.require((args.length==3||args.length==4)&&Set.of("Guard","Main","Capture","Verify").contains(args[1]),"Expected target/mode/verified port[/task]");
  String task=args.length==3?"T05.1":args[3];Hsi10RolloutCheck.require(Set.of("T05.1","T05.2-T06.1").contains(task),"Unsupported task");boolean derived=task.equals("T05.2-T06.1");String prefix=derived?"t052-t061":"t051";
  var ds=Hsi10RolloutCheck.guardedSource(args[0],args[2]);var mode=args[1];var json=new ObjectMapper();
  if(mode.equals("Guard")){try(var c=ds.getConnection()){System.out.println(task+" "+args[0]+" fixed target/instance/owner/marker PASS");}return;}
  if(mode.equals("Main")){
   Hsi10RolloutCheck.require(!derived,"Main upgrade helper is only for T05.1");
   var receipt=Path.of("target/t051-"+args[0].toLowerCase(Locale.ROOT)+"-backup.json");
   Hsi10RolloutCheck.require(Files.isRegularFile(receipt),"Verified backup receipt required before main upgrade");
   var b=json.readTree(Files.readString(receipt));Hsi10RolloutCheck.require(b.path("Database").asText().equals(args[0].equals("Test")?"ctsv_hocbong_test":"ctsv_dev")&&b.path("Verify").asText().equals("PASS"),"Wrong backup receipt");
   var f=Flyway.configure().dataSource(ds).cleanDisabled(true).baselineOnMigrate(false).target("71").load();f.migrate();f.validate();System.out.println("T05.1 existing main migrations through V71 applied/validated");return;
  }
  var path=Path.of("target/"+prefix+"-"+args[0].toLowerCase(Locale.ROOT)+"-before.json");boolean capture=mode.equals("Capture");
  Hsi10RolloutCheck.require(capture?!Files.exists(path):Files.isRegularFile(path),"Never overwrite baseline; Verify needs Capture");
  var before=capture?null:json.readTree(Files.readString(path));
  try(var c=ds.getConnection()){
   long auditMax=capture?Long.parseLong(Hsi10RolloutCheck.rows(c,"SELECT COALESCE(MAX(id),0) FROM dbo.hb_nhat_ky").getFirst().getFirst().toString()):before.path("auditMax").asLong();
   int historyMax=capture?Integer.parseInt(Hsi10RolloutCheck.rows(c,"SELECT MAX(installed_rank) FROM dbo.flyway_schema_history").getFirst().getFirst().toString()):before.path("historyMax").asInt();
   var data=new TreeMap<String,Object>();var tables=new ArrayList<>(QuyDatabaseCheck.DATA);tables.addAll(List.of("kkht_nhom_quy","kkht_phien_quy"));
   if(derived){
    for(String t:List.of("kkht_lan_xet","kkht_ket_qua_xet","kkht_kiem_tra_dieu_kien")){
     if(!t.equals("kkht_ket_qua_xet"))data.put(t,Hsi10RolloutCheck.tableFingerprint(c,t,Set.of()));
     else{
      var added=Set.of("dinh_dang_ket_qua","ket_qua_dieu_kien","loai_hoc_bong","he_so_hoc_phi","so_tien_chua_lam_tron","so_tien_tu_dong","phan_loai_json","can_cu_tien_json");
      var columns=Hsi10RolloutCheck.rows(c,"SELECT name FROM sys.columns WHERE object_id=OBJECT_ID('dbo.kkht_ket_qua_xet') ORDER BY column_id").stream().map(v->v.getFirst().toString()).filter(n->!added.contains(n)).map(n->"["+n.replace("]","]]")+"]").collect(java.util.stream.Collectors.joining(","));
      data.put(t,Hsi10RolloutCheck.queryFingerprint(c,"SELECT "+columns+" FROM dbo.kkht_ket_qua_xet ORDER BY id",Set.of()));
      if(!capture)Hsi10RolloutCheck.require(Hsi10RolloutCheck.rows(c,"SELECT COUNT_BIG(*) FROM dbo.kkht_ket_qua_xet WHERE dinh_dang_ket_qua<>1 OR ket_qua_dieu_kien IS NOT NULL OR loai_hoc_bong IS NOT NULL OR he_so_hoc_phi IS NOT NULL OR so_tien_chua_lam_tron IS NOT NULL OR so_tien_tu_dong IS NOT NULL OR phan_loai_json IS NOT NULL OR can_cu_tien_json IS NOT NULL").getFirst().getFirst().toString().equals("0"),"Prior output must retain legacy format/NULL derived fields");
     }
    }
   }
   for(String t:tables)data.put(t,t.equals("hb_nhat_ky")?Hsi10RolloutCheck.queryFingerprint(c,"SELECT * FROM dbo.hb_nhat_ky WHERE id<="+auditMax+" ORDER BY id",Set.of()):Hsi10RolloutCheck.tableFingerprint(c,t,Set.of()));
   var auth=new TreeMap<String,Object>();for(String t:QuyDatabaseCheck.AUTH)auth.put(t,Hsi10RolloutCheck.tableFingerprint(c,t,t.equals("TaiKhoan")?Set.of("PhienBanToken","ThoiDiemCapNhat","PhienBan"):Set.of()));
   var r=new TreeMap<String,Object>();r.put("task",task);r.put("target",args[0]);r.put("auditMax",auditMax);r.put("historyMax",historyMax);r.put("data",data);r.put("auth",auth);
   r.put("history",Hsi10RolloutCheck.rows(c,"SELECT * FROM dbo.flyway_schema_history WHERE installed_rank<="+historyMax+" ORDER BY installed_rank"));
   var now=json.readTree(json.writeValueAsBytes(r));if(capture)Files.writeString(path,json.writerWithDefaultPrettyPrinter().writeValueAsString(now));else Hsi10RolloutCheck.require(now.equals(before),"Prior values/history changed; investigate before writing");
   System.out.println(task+" "+args[0]+" "+mode+": "+(derived?31:28)+" HB/Foundation + 12 stable Auth tables + history prefix PASS");
  }
 }
}

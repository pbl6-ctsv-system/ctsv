import java.nio.file.*;
import java.util.*;
import com.fasterxml.jackson.databind.*;
/** Guarded read-only DEV preservation. Raw columns retired by the reviewed main migrations are excluded explicitly. */
public final class HbazPreservationCheck {
 public static void main(String[] args)throws Exception{
  Hsi10RolloutCheck.require(args.length==2&&Set.of("Capture","Verify").contains(args[0]),"Capture/Verify + verified port required");
  boolean capture=args[0].equals("Capture");var source=Hsi10RolloutCheck.guardedSource("Dev",args[1]);var file=Path.of("target/hbaz-dev-preservation-before.json");
  Hsi10RolloutCheck.require(capture?!Files.exists(file):Files.isRegularFile(file),"Never overwrite baseline; Verify requires Capture");
  var json=new ObjectMapper();var before=capture?null:json.readTree(Files.readString(file));var data=new TreeMap<String,Object>();var out=new TreeMap<String,Object>();
  try(var c=source.getConnection()){
   for(String table:List.of("nguoi_dung","dinh_danh_dang_nhap","phan_quyen_nguoi_dung","kkht_dot_xet","kkht_pham_vi_dot","kkht_nhom_pham_vi","kkht_phien_ban_quy_tac","kkht_nhom_quy","kkht_phien_quy","kkht_lan_xet","kkht_ket_qua_xet","kkht_kiem_tra_dieu_kien","kkht_lua_chon_xuat","hb_ban_xuat","hb_nhat_ky","hoc_ky","khoa_hoc","nganh_quoc_gia","nganh_noi_bo","chuong_trinh_dao_tao","du_lieu_hoc_vu_dong_bo","diem_ky_hoc","hoc_phi_sinh_vien_ky","tep_dinh_kem","luot_tai_tep","lan_kiem_tra_tep"))data.put(table,Hsi10RolloutCheck.tableFingerprint(c,table,Set.of()));
   data.put("studentFacts",Hsi10RolloutCheck.queryFingerprint(c,"SELECT id,mssv,ho_ten,nguoi_dung_id,chuong_trinh_hien_tai_id,khoa_hoc_hien_tai_id,lop_hien_tai_id,he_thong_nguon_id,dang_hien_dien_nguon FROM dbo.sinh_vien ORDER BY id",Set.of()));
   data.put("staffIdentity",Hsi10RolloutCheck.queryFingerprint(c,"SELECT id,ma_cb,ho_ten,nguoi_dung_id FROM dbo.can_bo ORDER BY id",Set.of()));
   boolean presence=Hsi10RolloutCheck.rows(c,"SELECT COL_LENGTH(N'dbo.don_vi',N'dang_hien_dien_nguon')").getFirst().getFirst()!=null;
   String flag=presence?"dang_hien_dien_nguon":"COALESCE(dang_hoat_dong_nguon,dang_hoat_dong,1)";
   data.put("unitFacts",Hsi10RolloutCheck.queryFingerprint(c,"SELECT id,ma,ten,CASE WHEN ("+flag+")=1 THEN 1 ELSE 0 END AS sourcePresence FROM dbo.don_vi ORDER BY id",Set.of()));
   int rank=capture?Integer.parseInt(Hsi10RolloutCheck.rows(c,"SELECT MAX(installed_rank) FROM dbo.flyway_schema_history").getFirst().getFirst().toString()):before.path("historyRank").asInt();
   out.put("data",data);out.put("historyRank",rank);out.put("history",Hsi10RolloutCheck.rows(c,"SELECT * FROM dbo.flyway_schema_history WHERE installed_rank<="+rank+" ORDER BY installed_rank"));
  }
  var now=json.readTree(json.writeValueAsBytes(out));if(capture)Files.writeString(file,json.writerWithDefaultPrettyPrinter().writeValueAsString(now));else Hsi10RolloutCheck.require(now.equals(before),"Prior HB/source values or history changed; investigate");
  System.out.println("HBAZ DEV "+args[0]+" "+data.size()+" fingerprints + prior history PASS");
 }
}

import java.nio.file.*;
import java.sql.*;
import java.util.*;
import com.fasterxml.jackson.databind.ObjectMapper;

/** T03.5 preservation checkpoint. Only SELECTs; reuses the existing guarded JDBC fingerprint format. */
public final class QuyDatabaseCheck {
    static final List<String> DATA=List.of("hb_hoc_ky","hb_anh_xa_ky_nguon","kkht_dot_xet","kkht_pham_vi_dot","kkht_nhom_pham_vi","kkht_phien_ban_quy_tac","hb_nhat_ky","hb_to_hop_dao_tao","hoc_ky","khoa_hoc","don_vi","nganh_noi_bo","nganh_quoc_gia","chuong_trinh_dao_tao","sinh_vien","nguoi_dung","vai_tro","du_lieu_hoc_vu_dong_bo","diem_ky_hoc","hoc_phan","hoc_phi_sinh_vien_ky","hb_lan_dong_bo","kkht_ho_so_ky","kkht_snapshot_sinh_vien","kkht_snapshot_hoc_phan","kkht_hoc_phi_sinh_vien_ky");
    static final List<String> AUTH=List.of("TaiKhoan","VaiTro","ChucNang","TaiKhoan_VaiTro","VaiTro_ChucNang","LienKetHoSo","phan_quyen_nguoi_dung","quyen","vai_tro_tran_quyen","vai_tro_quyen","phan_quyen_nguoi_dung_tu_choi","authz_catalog_meta");
    public static void main(String[] args)throws Exception{
        Hsi10RolloutCheck.require(args.length==3&&Set.of("Capture","Verify").contains(args[1]),"Expected fixed target/mode/port");
        var path=Path.of("target/t035-"+args[0].toLowerCase(Locale.ROOT)+"-before.json");var json=new ObjectMapper();boolean capture=args[1].equals("Capture");
        Hsi10RolloutCheck.require(capture?!Files.exists(path):Files.isRegularFile(path),"Do not overwrite baseline; Verify requires baseline");
        var baseline=capture?null:json.readTree(Files.readString(path));
        try(var c=Hsi10RolloutCheck.guardedSource(args[0],args[2]).getConnection()){
            long auditMax=capture?Long.parseLong(Hsi10RolloutCheck.rows(c,"SELECT COALESCE(MAX(id),0) FROM dbo.hb_nhat_ky").getFirst().getFirst().toString()):baseline.get("auditMax").longValue();
            int historyMax=capture?Integer.parseInt(Hsi10RolloutCheck.rows(c,"SELECT MAX(installed_rank) FROM dbo.flyway_schema_history").getFirst().getFirst().toString()):baseline.get("historyMax").intValue();
            var data=new TreeMap<String,Object>();for(String table:DATA)data.put(table,table.equals("hb_nhat_ky")?Hsi10RolloutCheck.queryFingerprint(c,"SELECT * FROM dbo.hb_nhat_ky WHERE id<="+auditMax+" ORDER BY id",Set.of()):Hsi10RolloutCheck.tableFingerprint(c,table,Set.of()));
            var auth=new TreeMap<String,Object>();for(String table:AUTH)auth.put(table,Hsi10RolloutCheck.tableFingerprint(c,table,table.equals("TaiKhoan")?Set.of("PhienBanToken","ThoiDiemCapNhat","PhienBan"):Set.of()));
            var result=new TreeMap<String,Object>();result.put("task","T03.5");result.put("target",args[0]);result.put("auditMax",auditMax);result.put("historyMax",historyMax);result.put("data",data);result.put("auth",auth);
            result.put("history",Hsi10RolloutCheck.rows(c,"SELECT installed_rank,version,description,type,script,checksum,installed_by,installed_on,execution_time,success FROM dbo.flyway_schema_history WHERE installed_rank<="+historyMax+" ORDER BY installed_rank"));
            // Compare the same persisted JSON types on both sides (small JDBC Long counts parse as IntNode).
            // JsonNode equality ignores object key order but still checks every fingerprint/value exactly.
            var now=json.readTree(json.writeValueAsBytes(result));
            if(capture)Files.writeString(path,json.writerWithDefaultPrettyPrinter().writeValueAsString(now));
            else Hsi10RolloutCheck.require(now.equals(baseline),"Prior history/data/auth changed; inspect before any write");
            System.out.println("T03.5 "+args[0]+" "+args[1]+": 26 data tables + 12 stable Auth tables + history prefix preserved (SHA-256 full values)");
        }
    }
}

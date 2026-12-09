package pbl6.ctsv.shcn.phancongtonghop;

import java.net.URI;
import java.net.http.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

/** SQL/HTTPS acceptance gate, requires the explicitly marked separate database. */
class PhanCongTongHopHttpIT extends TongHopHttpSupport {
    @Test void missingFacultyThenTk01AutoUpdatesDraftAndSubmissionPinsPdf()throws Exception{
        String year=year();sendFaculty(facultyDraft(A,year,L1));long second=facultyDraft(B,year,L2);
        var root=draft(year);var blocked=call("POST",at(root)+"/trinh-pho-phong",cv,command(root));
        error(blocked,409,"SHCN_CHUA_DU_100_PHAN_TRAM_LOP_TOAN_TRUONG");assertThat(blocked.body().path("cacLopThieu").toString()).contains(L2);
        String facultyToken=Base64.getEncoder().encodeToString(jdbc.queryForObject("SELECT phien_ban_ghi FROM shcn.shcn_danh_sach_phan_cong_khoa WHERE id=?",byte[].class,second));
        ok(callPath("POST","/api/shcn/khoa/phan-cong/"+second+"/gui-chuyen-vien",headB,json.createObjectNode().put("expectedVersion",facultyToken)),200);
        var updated=ok(call("GET",at(root),cv,null),200);assertThat(updated.path("version").asText()).isNotEqualTo(root.path("version").asText());assertThat(updated.path("duDieuKienTrinh").asBoolean()).isTrue();
        var preview=preview(updated);assertThat(preview.path("trangThai").asText()).isEqualTo("NHAP");assertThat(preview.path("tepGoc").path("ready").asBoolean()).isTrue();
        root=ok(call("POST",at(preview)+"/trinh-pho-phong",cv,command(preview)),200);assertThat(root.path("trangThai").asText()).isEqualTo("CHO_PHO_PHONG_XAC_NHAN");assertThat(root.path("maHoSoTaiLieu").isTextual()).isTrue();assertThat(root.path("tepGoc").path("id").asText()).isEqualTo(preview.path("tepGoc").path("id").asText());
        long key=root.path("id").asLong();assertThat(count("dbo.phien_ban_van_ban","ma_tham_chieu_nghiep_vu=? AND trang_thai_noi_dung=N'locked'","shcn_danh_sach_phan_cong_tong_hop:"+key)).isEqualTo(1);
        assertThatThrownBy(()->jdbc.update("UPDATE shcn.shcn_tong_hop_nguon_khoa SET ma_khoa=ma_khoa WHERE ma_danh_sach_tong_hop=?",key)).hasMessageContaining("52004");
        var lines=ok(call("GET",at(root)+"/chi-tiet-lop?page=0&size=1",pp,null),200);assertThat(lines.path("totalElements").asInt()).isEqualTo(2);assertThat(lines.path("items").size()).isEqualTo(1);
    }
    @Test void oneDraftPerYearAndHardDeletionRemovesAllLinks()throws Exception{
        String year=year();sendFaculty(facultyDraft(A,year,L1));var root=draft(year);
        error(call("POST","",cv,json.createObjectNode().put("namHoc",year)),409,"SHCN_DA_CO_BAN_DANG_XU_LY");
        long id=root.path("id").asLong();assertThat(count("shcn.shcn_tong_hop_nguon_khoa","ma_danh_sach_tong_hop=?",id)).isEqualTo(1);
        ok(call("DELETE",at(root),cv,command(root)),204);assertThat(count("shcn.shcn_tong_hop_nguon_khoa","ma_danh_sach_tong_hop=?",id)).isZero();assertThat(count("shcn.shcn_danh_sach_phan_cong_tong_hop","id=?",id)).isZero();
        assertThat(draft(year).path("trangThai").asText()).isEqualTo("NHAP");
    }
    @Test void roleAndSchoolScopeAreRequiredForEveryWrite()throws Exception{
        var root=draft(year());error(call("GET","",null,null),401,"UNAUTHENTICATED");
        for(var actor:List.of(head,lecturer,mghp,admin))error(call("GET",at(root),actor,null),403,"FORBIDDEN");
        for(var actor:List.of(pp,bgh)){
            error(call("GET",at(root),actor,null),404,"NOT_FOUND");
            error(call("GET",at(root)+"/chi-tiet-lop",actor,null),404,"NOT_FOUND");
            error(call("GET",at(root)+"/ho-so-ky",actor,null),404,"NOT_FOUND");
            var hidden=ok(call("GET","?trangThai=NHAP&namHoc="+root.path("namHoc").asText(),actor,null),200);assertThat(hidden.path("items").size()).isZero();assertThat(hidden.path("totalElements").asInt()).isZero();
            error(call("POST","",actor,json.createObjectNode().put("namHoc",root.path("namHoc").asText())),403,"FORBIDDEN");
            error(call("PUT",at(root),actor,command(root).putNull("maHocKy").putNull("ghiChu")),403,"FORBIDDEN");error(call("DELETE",at(root),actor,command(root)),403,"FORBIDDEN");error(call("POST",at(root)+"/trinh-pho-phong",actor,command(root)),403,"FORBIDDEN");
        }
    }
    @Test void pdfReadUsesBusinessPermissionForDeputyAndBgh()throws Exception{
        var root=submitted();String path="/api/ctsv/tep/"+root.path("tepGoc").path("id").asText()+"/noi-dung";
        for(var actor:List.of(cv,pp,bgh,head,lecturer)){
            var response=client.send(HttpRequest.newBuilder(URI.create("https://127.0.0.1:"+port+path)).header("Authorization","Bearer "+actor.token()).GET().build(),HttpResponse.BodyHandlers.ofByteArray());
            if(actor==head||actor==lecturer||actor==bgh)assertThat(response.statusCode()).isIn(403,404);else{assertThat(response.statusCode()).isEqualTo(200);assertThat(new String(response.body(),0,5,java.nio.charset.StandardCharsets.US_ASCII)).isEqualTo("%PDF-");}
        }
    }
    @Test void revokedUploaderCannotUseSharedFilesOwnerFallback()throws Exception{
        var root=submitted();String path="/api/ctsv/tep/"+root.path("tepGoc").path("id").asText()+"/noi-dung";
        jdbc.update("UPDATE dbo.phan_quyen_nguoi_dung SET hieu_luc_den='2000-01-01' WHERE nguoi_dung_id=? AND ma_phan_he=N'SHCN'",cv.user());
        try{var response=client.send(HttpRequest.newBuilder(URI.create("https://127.0.0.1:"+port+path)).header("Authorization","Bearer "+cv.token()).GET().build(),HttpResponse.BodyHandlers.discarding());assertThat(response.statusCode()).isEqualTo(404);}
        finally{jdbc.update("UPDATE dbo.phan_quyen_nguoi_dung SET hieu_luc_den=NULL WHERE nguoi_dung_id=? AND ma_phan_he=N'SHCN'",cv.user());}
    }
}

package pbl6.ctsv.shcn.phancongtonghop;

import java.util.List;
import org.junit.jupiter.api.Test;
import static org.assertj.core.api.Assertions.*;

class PhanCongTongHopApprovalIT extends TongHopHttpSupport {
    long documentVersion(com.fasterxml.jackson.databind.JsonNode root){return jdbc.queryForObject("SELECT id FROM dbo.phien_ban_van_ban WHERE ma_tham_chieu_nghiep_vu=?",Long.class,"shcn_danh_sach_phan_cong_tong_hop:"+root.path("id").asText());}
    @Test void rejectRequiresReasonKeepsHistoryAndAllowsNewVersion()throws Exception{
        var root=submitted();long version=documentVersion(root);error(call("POST",at(root)+"/tra-lai",pp,command(root).put("lyDoTraLai","  ")),400,"VALIDATION_ERROR");
        var returned=ok(call("POST",at(root)+"/tra-lai",pp,command(root).put("lyDoTraLai","Khoa cần rà soát GVCN")),200);
        assertThat(returned.path("trangThai").asText()).isEqualTo("BI_TRA_LAI");assertThat(returned.path("lyDoTraLai").asText()).isEqualTo("Khoa cần rà soát GVCN");
        assertThat(count("dbo.ghi_nhan_xem_van_ban","phien_ban_van_ban_id=? AND nguoi_nhan_xet_id=? AND ket_qua_nhan_xet=N'returned'",version,pp.user())).isEqualTo(1);
        assertThat(count("dbo.yeu_cau_ky","phien_ban_van_ban_id=?",version)).isZero();
        error(call("PUT",at(returned),cv,command(returned).putNull("maHocKy").putNull("ghiChu")),409,"SHCN_TRANG_THAI_KHONG_HOP_LE");
        var next=ok(call("POST","",cv,json.createObjectNode().put("namHoc",root.path("namHoc").asText()).put("maDanhSachTruoc",root.path("id").asText())),201);
        assertThat(next.path("phienBan").asInt()).isEqualTo(2);assertThat(next.path("maDanhSachTruoc").asText()).isEqualTo(root.path("id").asText());
        assertThat(ok(call("GET",at(returned),pp,null),200).path("trangThai").asText()).isEqualTo("BI_TRA_LAI");
    }
    @Test void approveCreatesExactlyOnePreparedRequestAndUnassignedWaitingBghStep()throws Exception{
        var root=submitted();long version=documentVersion(root);var approved=ok(call("POST",at(root)+"/xac-nhan",pp,command(root).put("ghiChu","Đồng ý trình BGH")),200);
        assertThat(approved.path("trangThai").asText()).isEqualTo("CHO_BGH_KY");assertThat(approved.path("maNguoiXacNhan").asText()).isEqualTo(pp.account().toString());assertThat(approved.path("ngayXacNhan").isTextual()).isTrue();
        assertThat(count("dbo.ghi_nhan_xem_van_ban","phien_ban_van_ban_id=? AND ket_qua_nhan_xet=N'approved'",version)).isEqualTo(1);
        assertThat(count("dbo.yeu_cau_ky","phien_ban_van_ban_id=? AND trang_thai=N'prepared' AND phien_ban_adapter=N'ctsv-shcn-bgh-pc-v1'",version)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.buoc_ky b JOIN dbo.yeu_cau_ky y ON y.id=b.yeu_cau_ky_id WHERE y.phien_ban_van_ban_id=? AND b.trang_thai=N'waiting' AND b.thu_tu_ky=1 AND b.vai_tro_nguoi_ky=N'pho_hieu_truong' AND b.chuc_danh_nguoi_ky=N'PHÓ HIỆU TRƯỞNG' AND b.nguoi_dung_noi_bo_id IS NULL",Long.class,version)).isEqualTo(1);
        for(String action:List.of("xac-nhan","tra-lai")){var body=command(root);if(action.equals("tra-lai"))body.put("lyDoTraLai","Trùng thao tác");error(call("POST",at(root)+"/"+action,pp,body),409,"VERSION_CONFLICT");}
        assertThat(count("dbo.yeu_cau_ky","phien_ban_van_ban_id=?",version)).isEqualTo(1);
    }
    @Test void auditFailureRollsBackRequestStepReviewAndRootTogether()throws Exception{
        var root=submitted();long version=documentVersion(root);FAIL_AUDIT.set(true);
        try{error(call("POST",at(root)+"/xac-nhan",pp,command(root)),500,"INTERNAL_ERROR");}finally{FAIL_AUDIT.set(false);}
        var after=ok(call("GET",at(root),pp,null),200);assertThat(after.path("trangThai").asText()).isEqualTo("CHO_PHO_PHONG_XAC_NHAN");assertThat(after.path("version").asText()).isEqualTo(root.path("version").asText());
        assertThat(count("dbo.ghi_nhan_xem_van_ban","phien_ban_van_ban_id=?",version)).isZero();assertThat(count("dbo.yeu_cau_ky","phien_ban_van_ban_id=?",version)).isZero();
        ok(call("POST",at(root)+"/xac-nhan",pp,command(root)),200);
    }
    @Test void onlyDeputyCapabilityAtSchoolScopeCanReview()throws Exception{
        var root=submitted();for(var actor:List.of(cv,bgh,head,lecturer,mghp,admin)){
            error(call("POST",at(root)+"/xac-nhan",actor,command(root)),403,"FORBIDDEN");error(call("POST",at(root)+"/tra-lai",actor,command(root).put("lyDoTraLai","Thử phân quyền")),403,"FORBIDDEN");
        }
        var scopedDeputy=actor("shcn_pho_phong",facultyA,"SHCN",List.of("read","confirm"));
        error(call("POST",at(root)+"/xac-nhan",scopedDeputy,command(root)),403,"FORBIDDEN");
    }
}

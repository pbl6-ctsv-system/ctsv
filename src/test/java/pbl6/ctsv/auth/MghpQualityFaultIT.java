package pbl6.ctsv.auth;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.OffsetDateTime;
import java.util.Map;
import org.junit.jupiter.api.Test;

/** Focused signing fault integration. Source metadata is a SQL fixture, not a claimed full Council flow. */
class MghpQualityFaultIT extends MghpQualityHttpIT {
    String requestForFault(String suffix) throws Exception {
        String code=prefix+suffix;
        long term=id("INSERT dbo.hoc_ky(ma,ten) VALUES(?,N'Kỳ fixture kiểm lỗi ký số')",code);
        long round=id("INSERT dbo.mghp_dot_xet(ma_dot_xet,ten,hoc_ky_id,trang_thai) VALUES(?,N'Đợt fixture kiểm lỗi ký số',?,N'closed')",code,term);
        long root=id("INSERT dbo.mghp_quyet_dinh(dot_xet_id,ma_qd,loai_qd,nguoi_tao_id) VALUES(?,?,N'initial',?)",round,code,specialist.userId());
        long version=id("INSERT dbo.mghp_phien_ban_qd(quyet_dinh_id,lan_sua_doi,trang_thai,giai_doan,sha256_tap_du_lieu,so_dong,nguoi_tao_id,thoi_diem_chot) VALUES(?,1,N'locked',N'after_meeting',?,0,?,?)",root,"a".repeat(64),specialist.userId(),OffsetDateTime.now());
        long minutes=id("INSERT dbo.mghp_bien_ban(dot_xet_id,ma_bb,phien_ban_qd_nguon_id,sha256_ds_hop,nguoi_tao_id) VALUES(?,?,?,?,?)",round,code,version,"a".repeat(64),specialist.userId());
        var source=call("GET",MANAGER+"/phien-ban-quyet-dinh/"+version,null,specialist,null).expect(200);
        String file=upload(specialist,samplePdf(),"van-ban").expect(201).json().path("id").asText();
        var document=call("POST",MANAGER+"/bien-ban/"+minutes+"/van-ban",Map.of("fileId",file,"title","Biên bản kiểm lỗi CA có kiểm soát","evidence","Fixture chỉ cho phép thử kỹ thuật ký"),specialist,source.json().path("minutes").path("etag").asText()).expect(201);
        var prepared=call("POST",MANAGER+"/phien-ban-van-ban/"+document.json().path("id").asText()+"/yeu-cau-ky",Map.of(),specialist,null).expect(201);
        return MANAGER+"/yeu-cau-ky/"+prepared.json().path("id").asText();
    }

    @Test void faultsNeverRepeatAnUnknownSignatureOrAdvanceWithoutStoredOutput() throws Exception {
        assertThat(Boolean.getBoolean("mghp.quality.ca-real")).isFalse();
        var provider=(SigningHttpIT.ProviderStub)signingProvider;
        String unknown=requestForFault("-UNKNOWN");
        call("POST",unknown+"/gui-ky",signBody(false),specialist,call("GET",unknown,null,specialist,null).expect(200).tag()).expect(202);
        int before=provider.signs;
        provider.unknownSign=true;
        long requestId=Long.parseLong(unknown.substring(unknown.lastIndexOf('/')+1));
        signingWorker.runRequest(requestId);
        signingWorker.runRequest(requestId);
        var uncertain=call("GET",unknown,null,specialist,null).expect(200);
        assertThat(uncertain.json().path("status").asText()).isEqualTo("needs_support");
        assertThat(jdbc.queryForObject("SELECT trang_thai FROM dbo.yeu_cau_ky WHERE id=?",String.class,requestId)).isEqualTo("unknown");
        assertThat(provider.signs).isEqualTo(before+1);
        assertThat(uncertain.json().path("steps").get(1).path("status").asText()).isEqualTo("waiting");
        call("POST",unknown+"/doi-soat",Map.of("reason","Không được tự ký lại"),specialist,uncertain.tag()).expect(410);
        assertThat(provider.signs).isEqualTo(before+1);

        String failed=requestForFault("-DOWNLOAD");
        call("POST",failed+"/gui-ky",signBody(false),specialist,call("GET",failed,null,specialist,null).expect(200).tag()).expect(202);
        before=provider.signs;
        provider.downloadFails=true;
        try { signingWorker.runRequest(Long.parseLong(failed.substring(failed.lastIndexOf('/')+1))); }
        finally { provider.downloadFails=false; }
        var pending=call("GET",failed,null,specialist,null).expect(200);
        assertThat(pending.json().path("status").asText()).isEqualTo("needs_support");
        assertThat(jdbc.queryForObject("SELECT trang_thai FROM dbo.yeu_cau_ky WHERE id=?",String.class,Long.parseLong(failed.substring(failed.lastIndexOf('/')+1)))).isEqualTo("failed");
        assertThat(pending.json().path("steps").get(1).path("status").asText()).isEqualTo("waiting");
        assertThat(provider.signs).isEqualTo(before+1);
        String support="/api/ctsv/nen-tang/quan-tri/ky-so/mghp/su-co";
        call("GET",support,null,specialist,null).expect(403);
        var incidents=call("GET",support,null,platformAdmin,null).expect(200);
        assertThat(incidents.json().path("items").size()).isGreaterThanOrEqualTo(2);
        String incident=support+"/"+incidents.json().path("items").get(0).path("id").asText();
        var current=call("GET",incident,null,platformAdmin,null).expect(200);
        var started=call("POST",incident+"/bat-dau",Map.of(),platformAdmin,current.tag()).expect(200);
        var noted=call("POST",incident+"/ghi-chu",Map.of("text","Đã đối chiếu receipt, không tự gọi ký lại","reference","QUALITY"),platformAdmin,started.tag()).expect(200);
        var resolved=call("POST",incident+"/ket-thuc",Map.of(),platformAdmin,noted.tag()).expect(200);
        assertThat(resolved.json().path("status").asText()).isEqualTo("resolved");
        assertThat(call("GET",failed,null,specialist,null).expect(200).json().path("status").asText()).isEqualTo("needs_support");
        call("GET","/api/ctsv/nen-tang/quan-tri/ky-so/mghp/tep-luu-cho",null,platformAdmin,null).expect(200);

        String certificates="/api/ctsv/nen-tang/quan-tri/ky-so/mghp/chung-thu";
        call("POST",certificates+"/kiem-tra",Map.of(),platformAdmin,null).expect(200);
        var catalog=call("GET",certificates,null,platformAdmin,null).expect(200);
        assertThat(catalog.json().path("items").size()).isEqualTo(2);
        String certificate=certificates+"/"+catalog.json().path("items").get(0).path("id").asText();
        var good=call("GET",certificate,null,platformAdmin,null).expect(200);
        provider.certificateCheckFails=true;
        try {
            var unavailable=call("POST",certificate+"/kiem-tra",Map.of(),platformAdmin,null).expect(200);
            assertThat(unavailable.json().path("checkFailed").asBoolean()).isTrue();
            assertThat(unavailable.json().path("certificateId")).isEqualTo(good.json().path("certificateId"));
        }
        finally {provider.certificateCheckFails=false;}
        var refreshed=call("GET",certificate,null,platformAdmin,null).expect(200);
        var annotated=call("POST",certificate+"/ghi-chu",Map.of("text","Ghi chú chứng thư trong bộ kiểm thử","reference","QUALITY"),platformAdmin,refreshed.tag()).expect(200);
        int renewalsBefore=provider.renews;
        var renewal=call("POST",certificate+"/gia-han",Map.of("reason","Kiểm gia hạn bằng provider có kiểm soát"),platformAdmin,annotated.tag()).expect(201);
        assertThat(renewal.json().path("renewal").path("status").asText()).isEqualTo("pending");
        call("POST",certificate+"/gia-han",Map.of("reason","Gửi lại khi đang chờ CA"),platformAdmin,renewal.tag()).expect(200);
        assertThat(provider.renews).isEqualTo(renewalsBefore+1);
        provider.renewalState="approved";
        var waitingReplacement=call("POST",certificate+"/kiem-tra-gia-han",Map.of(),platformAdmin,null).expect(200);
        assertThat(waitingReplacement.json().path("state").asText()).isEqualTo("not_ready");
        call("POST",certificate+"/gia-han",Map.of("reason","Chưa nhận chứng thư thay thế"),platformAdmin,waitingReplacement.tag()).expect(409);
        provider.replacement=true;
        var replaced=call("POST",certificate+"/kiem-tra-gia-han",Map.of(),platformAdmin,null).expect(200);
        assertThat(replaced.json().path("certificateId")).isNotEqualTo(good.json().path("certificateId"));
        assertThat(replaced.json().path("state").asText()).isEqualTo("soon");
        assertThat(provider.renews).isEqualTo(renewalsBefore+1);
    }
}

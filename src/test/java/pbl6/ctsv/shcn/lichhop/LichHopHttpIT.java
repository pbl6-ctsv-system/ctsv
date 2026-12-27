package pbl6.ctsv.shcn.lichhop;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.*;
import java.util.*;
import javax.sql.DataSource;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import static org.assertj.core.api.Assertions.*;

/** REAL SQL/HTTPS/Auth gate, not run without newly authorized owner-marked CV-06 DB at V122. */
class LichHopHttpIT extends LichHopHttpSupport {
    @Autowired DataSource source;
    @Autowired pbl6.ctsv.shcn.lichhop.service.LichHopService scheduling;
    @BeforeAll void rooms(){for(String building:List.of("F","H"))jdbc.update("INSERT dbo.phong_hoc(he_thong_nguon_id,ma_dinh_danh_ben_ngoai,ma_phong_nguon,ma_giang_duong_nguon,dang_hien_dien_nguon) VALUES(?,?,?,?,1)",provider,UUID.randomUUID().toString(),building+RUN,building);}
    JsonNode prepared(String day,String mode)throws Exception{
        var f=roundFixture(true);var audience=(ObjectNode)f.input().path("doiTuongApDung").get(0);audience.put("tuNgay",day).put("denNgay",day).put("hinhThuc",mode);
        assertThat(jdbc.update("""
            INSERT dbo.lop_hoc_phan(he_thong_nguon_id,ma_dinh_danh_ben_ngoai,ma_lop_hoc_phan,
                                    hoc_ky_id,can_bo_id,ngay_cap_nhat_nguon,dang_hien_dien_nguon)
            SELECT h.he_thong_nguon_id,?,?,h.id,c.id,SYSUTCDATETIME(),1
            FROM dbo.hoc_ky h JOIN dbo.can_bo c ON c.he_thong_nguon_id=h.he_thong_nguon_id
            WHERE h.he_thong_nguon_id=? AND h.ma=? AND c.ma_cb=?
            """, UUID.randomUUID().toString(), "COURSE-"+f.semester(), provider, f.semester(), GV)).isOne();
        return createRound(f);
    }
    JsonNode listing(JsonNode root)throws Exception{return ok(callPath("GET",roundPath(root)+"/lich-hop",cv,null),200);}
    JsonNode completed(JsonNode root)throws Exception{
        long deadline=System.nanoTime()+java.util.concurrent.TimeUnit.SECONDS.toNanos(25);
        JsonNode result;do{result=listing(root);if(!"DANG_XEP_LICH".equals(result.path("trangThaiXepLichTongHop").asText()))return result;Thread.sleep(50);}while(System.nanoTime()<deadline);
        throw new AssertionError("Scheduling worker did not finish within test deadline");
    }
    ObjectNode manual(JsonNode meeting,String day,int first,int last,String room){var body=command(meeting).put("ngayHop",day).put("tietDau",first).put("tietCuoi",last);if(room==null)body.putNull("maPhong");else body.put("maPhong",room);return body;}
    @Test void roundCreatedByCv03SchedulesOfflineAndHasConsistentProgress()throws Exception{
        var root=prepared("2026-12-14","OFFLINE");var accepted=ok(callPath("POST",roundPath(root)+"/xep-lich",cv,null),202);assertThat(accepted.path("soLopDuaVaoXep").asInt()).isEqualTo(1);
        var result=completed(root);assertThat(result.path("trangThaiXepLichTongHop").asText()).isEqualTo("DU_DIEU_KIEN_TRINH_KY");
        var meeting=result.path("items").get(0);assertThat(meeting.path("maPhong").asText()).startsWith("F");assertThat(meeting.path("version").asText()).isNotBlank();
        assertThat(jdbc.queryForObject("SELECT ma_dat_phong FROM shcn.shcn_lich_hop_lop WHERE id=?",String.class,meeting.path("id").asLong())).startsWith("LOCAL-SHCN-");
        assertThat(ok(callPath("GET",roundPath(root),cv,null),200).path("soLopDaXepLich").asInt()).isEqualTo(1);
    }
    @Test void differentRoundsCannotOverlapTeacherAndManualRejectsTheConflict()throws Exception{
        var first=prepared("2026-12-15","OFFLINE");ok(callPath("POST",roundPath(first)+"/xep-lich",cv,null),202);var a=completed(first).path("items").get(0);
        var second=prepared("2026-12-15","OFFLINE");ok(callPath("POST",roundPath(second)+"/xep-lich",cv,null),202);var b=completed(second).path("items").get(0);
        assertThat(b.path("tietDau").asInt()>a.path("tietCuoi").asInt()||a.path("tietDau").asInt()>b.path("tietCuoi").asInt()).isTrue();
        error(callPath("PUT",roundPath(second)+"/lich-hop/"+b.path("id").asText(),cv,manual(b,"2026-12-15",a.path("tietDau").asInt(),a.path("tietCuoi").asInt(),"H"+RUN)),409,"SHCN_TRUNG_LICH_GVCN");
    }
    @Test void retryKeepsCompletedRowsAndCanExpandOnlyTheFailedWindow()throws Exception{
        var root=prepared("2026-12-16","ONLINE");ok(callPath("POST",roundPath(root)+"/xep-lich",cv,null),202);var done=completed(root).path("items").get(0);
        error(callPath("POST",roundPath(root)+"/xep-lich/chay-lai-loi",cv,json.createObjectNode()),409,"SHCN_KHONG_CO_LOP_LOI");
        var version=done.path("version").asText();assertThat(listing(root).path("items").get(0).path("version").asText()).isEqualTo(version);
        jdbc.update("UPDATE shcn.shcn_lich_hop_lop SET trang_thai_xep_lich='LOI_XEP_LICH',ngay_hop=NULL,tiet_dau=NULL,tiet_cuoi=NULL,loi_xep_lich=N'Synthetic retry error' WHERE id=?",done.path("id").asLong());
        String usage=UUID.randomUUID().toString();String course="COURSE-"+root.path("maHocKy").asText();
        jdbc.update("INSERT dbo.lich_su_dung_phong(he_thong_nguon_id,ma_dinh_danh_ben_ngoai,dang_hien_dien_nguon,ma_lop_hoc_phan_nguon,ngay_su_dung_nguon,tiet_dau_nguon,tiet_cuoi_nguon) VALUES(?,?,1,?,'2026-12-16',1,14)",provider,usage,course);
        ok(callPath("POST",roundPath(root)+"/xep-lich/chay-lai-loi",cv,json.createObjectNode().put("denNgayNoiRong","2026-12-17")),202);
        var retried=completed(root).path("items").get(0);assertThat(retried.path("ngayHop").asText()).isEqualTo("2026-12-17");assertThat(retried.path("ngoaiKhungNgayDoiTuong").asBoolean()).isTrue();
    }
    @Test void manualValidationVersionAndReadOnlyPermissionsAreEnforced()throws Exception{
        var root=prepared("2026-12-18","ONLINE");var meeting=listing(root).path("items").get(0);String path=roundPath(root)+"/lich-hop/"+meeting.path("id").asText();
        error(callPath("PUT",path,cv,manual(meeting,"2026-12-20",11,12,null)),400,"VALIDATION_ERROR");
        error(callPath("PUT",path,cv,manual(meeting,"2026-12-18",11,12,"F"+RUN)),400,"VALIDATION_ERROR");
        var saved=ok(callPath("PUT",path,cv,manual(meeting,"2026-12-18",11,12,null)),200);assertThat(saved.path("hienThiDiaDiem").asText()).isEqualTo("Trực tuyến / Ms Teams");
        error(callPath("PUT",path,cv,manual(meeting,"2026-12-18",13,14,null)),409,"VERSION_CONFLICT");
        error(callPath("GET",roundPath(root)+"/lich-hop",pp,null),404,"NOT_FOUND");
        error(callPath("GET",roundPath(root)+"/phong-trong",pp,null),403,"PERMISSION_DENIED");
        jdbc.update("UPDATE shcn.shcn_dot_sinh_hoat SET trang_thai='BI_TRA_LAI' WHERE id=?",root.path("id").asLong());
        var readOnly=ok(callPath("GET",roundPath(root)+"/lich-hop",pp,null),200);
        assertThat(readOnly.path("canSchedule").asBoolean()).isFalse();
        error(callPath("POST",roundPath(root)+"/xep-lich",pp,null),403,"PERMISSION_DENIED");error(callPath("PUT",path,pp,manual(saved,"2026-12-18",13,14,null)),403,"PERMISSION_DENIED");
        for(var actor:List.of(head,lecturer,bgh,mghp,admin))error(callPath("GET",roundPath(root)+"/lich-hop",actor,null),403,"PERMISSION_DENIED");
    }
    @Test void globalApplicationLockIsExclusiveAcrossPhysicalConnections()throws Exception{
        try(var first=source.getConnection();var second=source.getConnection()){
            first.setAutoCommit(false);second.setAutoCommit(false);
            try{
                try(var statement=first.createStatement();var result=statement.executeQuery("DECLARE @r int;EXEC @r=sys.sp_getapplock @Resource=N'SHCN_SCHEDULING_GLOBAL',@LockMode='Exclusive',@LockOwner='Transaction',@LockTimeout=1000;SELECT @r")){assertThat(result.next()).isTrue();assertThat(result.getInt(1)).isGreaterThanOrEqualTo(0);}
                try(var statement=second.createStatement();var result=statement.executeQuery("DECLARE @r int;EXEC @r=sys.sp_getapplock @Resource=N'SHCN_SCHEDULING_GLOBAL',@LockMode='Exclusive',@LockOwner='Transaction',@LockTimeout=0;SELECT @r")){assertThat(result.next()).isTrue();assertThat(result.getInt(1)).isNegative();}
            }finally{second.rollback();first.rollback();}
        }
    }
    @Test void auditFailureRollsBackStartAndDoesNotLeaveRunningRows()throws Exception{
        var root=prepared("2026-12-19","ONLINE");FAIL_AUDIT.set(true);ok(callPath("POST",roundPath(root)+"/xep-lich",cv,null),500);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM shcn.shcn_lich_hop_lop WHERE ma_dot=? AND trang_thai_xep_lich='DANG_XEP_LICH'",Integer.class,root.path("id").asLong())).isZero();
        assertThat(listing(root).path("items").get(0).path("trangThaiXepLich").asText()).isEqualTo("CHUA_XEP_LICH");
    }
    @Test void runningGuardsRoundChangesAndStaleWatchdogRecoversIt()throws Exception{
        var root=prepared("2026-12-21","ONLINE");String request=UUID.randomUUID().toString();long id=root.path("id").asLong();
        jdbc.update("UPDATE shcn.shcn_lich_hop_lop SET trang_thai_xep_lich='DANG_XEP_LICH',ma_yeu_cau_xep_lich=?,ngay_cap_nhat=SYSUTCDATETIME() WHERE ma_dot=?",request,id);
        error(callPath("POST",roundPath(root)+"/xep-lich",cv,null),409,"SHCN_DANG_XEP_LICH");
        error(callPath("PATCH",roundPath(root),cv,command(root).put("tenDot","Blocked")),409,"SHCN_DANG_XEP_LICH");
        error(callPath("DELETE",roundPath(root),cv,command(root)),409,"SHCN_DANG_XEP_LICH");
        jdbc.update("UPDATE shcn.shcn_lich_hop_lop SET ngay_cap_nhat=DATEADD(minute,-6,SYSUTCDATETIME()) WHERE ma_dot=?",id);scheduling.recoverStale();
        assertThat(listing(root).path("items").get(0).path("trangThaiXepLich").asText()).isEqualTo("LOI_XEP_LICH");
    }
    @Test void strictReadinessAndPhysicalRoomConflictAreVisibleThroughHttp()throws Exception{
        var f=roundFixture(true);var missing=createRound(f);error(callPath("POST",roundPath(missing)+"/xep-lich",cv,null),409,"SHCN_THIEU_DU_LIEU_LOP_HOC_PHAN");
        var root=prepared("2026-12-22","OFFLINE");var meeting=listing(root).path("items").get(0);
        jdbc.update("INSERT dbo.lich_su_dung_phong(he_thong_nguon_id,ma_dinh_danh_ben_ngoai,dang_hien_dien_nguon,ma_phong_tham_chieu,ngay_su_dung_nguon,tiet_dau_nguon,tiet_cuoi_nguon) VALUES(?,?,1,?,'2026-12-29',11,12)",provider,UUID.randomUUID().toString(),"F"+RUN);
        error(callPath("PUT",roundPath(root)+"/lich-hop/"+meeting.path("id").asText(),cv,manual(meeting,"2026-12-29",11,12,"F"+RUN)),409,"SHCN_PHONG_KHONG_KHA_DUNG");
        var available=ok(callPath("GET",roundPath(root)+"/phong-trong?ngayHop=2026-12-29&tietDau=11&tietCuoi=12&lichHopId="+meeting.path("id").asText(),cv,null),200);
        assertThat(available.path("gvcnRanh").asBoolean()).isTrue();assertThat(available.path("phongTrong").findValuesAsText("maPhong")).containsExactly("H"+RUN);
    }
}

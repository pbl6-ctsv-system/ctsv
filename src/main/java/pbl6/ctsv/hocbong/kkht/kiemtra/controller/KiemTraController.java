package pbl6.ctsv.hocbong.kkht.kiemtra.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.hocbong.access.*;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.kiemtra.dto.KiemTraDtos;
import pbl6.ctsv.hocbong.kkht.kiemtra.service.*;
import pbl6.ctsv.hocbong.kkht.kiemtra.validation.KiemTraValidator;
import pbl6.ctsv.hocbong.kkht.hoidong.validation.HoiDongValidator;
import pbl6.ctsv.hocbong.kkht.xet.validation.KetQuaValidator;
import pbl6.ctsv.hocbong.validation.HocBongRequestValidator;
import pbl6.ctsv.hocbong.web.HocBongHttp;

@RestController @ConditionalOnProperty(name="ctsv.foundation.enabled",havingValue="true")
@RequestMapping({HocBongHttp.MANAGEMENT_BASE+"/kkht",HocBongHttp.BASE+"/kkht"})
public final class KiemTraController {
    private static final String CONTEXT="/dot-xet/{roundId}/lan-xet/{runId}/hoi-dong/kiem-tra";
    private final AuthAccess auth;
    private final HocBongAccess access;
    private final KiemTraService service;
    private final KiemTraPdfService pdf;
    private final HocBongHttp http;
    public KiemTraController(AuthAccess auth,HocBongAccess access,KiemTraService service,KiemTraPdfService pdf,ObjectMapper json) {
        this.auth=auth; this.access=access; this.service=service; this.pdf=pdf; this.http=new HocBongHttp(json);
    }
    @GetMapping(CONTEXT) public ResponseEntity<?> context(@PathVariable String roundId,@PathVariable String runId,HttpServletRequest r) {
        var value=access.execute(HocBongHttp.caller(r,auth),QuyenHocBong.DECISION,a -> {
            accept(r); HocBongHttp.getQuery(r); return service.nguCanh(id("roundId",roundId),id("runId",runId),a);
        });
        return response(200).header("ETag",value.workflowEtag()).body(value);
    }
    @PostMapping(CONTEXT) public ResponseEntity<?> submit(@PathVariable String roundId,@PathVariable String runId,HttpServletRequest r) {
        var value=access.execute(HocBongHttp.caller(r,auth),QuyenHocBong.DECISION,a -> {
            accept(r); return service.gui(id("roundId",roundId),id("runId",runId),KiemTraValidator.gui(http.body(r)),HocBongHttp.requestId(r),HocBongHttp.ifMatch(r),a);
        });
        return saved(value,true);
    }
    @GetMapping("/kiem-tra") public ResponseEntity<?> list(HttpServletRequest r) {
        var value=access.executeReviewRead(HocBongHttp.caller(r,auth),a -> {
            accept(r); var q=HocBongHttp.getQuery(r,"page","size","state");
            return service.danhSach(HocBongRequestValidator.page(HocBongHttp.parameter(q,"page"),HocBongHttp.parameter(q,"size")),KiemTraValidator.trangThai(HocBongHttp.parameter(q,"state")),a);
        }); return response(200).body(value);
    }
    @GetMapping("/kiem-tra/lenh/{requestId}") public ResponseEntity<?> receipt(@PathVariable String requestId,HttpServletRequest r) {
        var value=access.executeReviewRead(HocBongHttp.caller(r,auth),a -> {
            accept(r); HocBongHttp.getQuery(r); return service.lenh(HocBongRequestValidator.requestId(requestId),a);
        }); return response(200).body(value);
    }
    @GetMapping("/kiem-tra/moi-nhat") public ResponseEntity<?> latest(HttpServletRequest r) {
        var value=access.executeReviewRead(HocBongHttp.caller(r,auth),a -> {
            accept(r);var q=HocBongHttp.getQuery(r,"page","size","state","academicYear");
            return service.danhSachMoiNhat(HocBongRequestValidator.page(HocBongHttp.parameter(q,"page"),HocBongHttp.parameter(q,"size")),
                    KiemTraValidator.trangThai(HocBongHttp.parameter(q,"state")),pbl6.ctsv.hocbong.web.HocBongListFilters.year(HocBongHttp.parameter(q,"academicYear")),a);
        });return response(200).body(value);
    }
    @GetMapping("/kiem-tra/{reviewId}/lich-su") public ResponseEntity<?> history(@PathVariable String reviewId,HttpServletRequest r) {
        var value=access.executeReviewRead(HocBongHttp.caller(r,auth),a -> {
            accept(r);var q=HocBongHttp.getQuery(r,"page","size");
            return service.lichSu(id("reviewId",reviewId),HocBongRequestValidator.page(HocBongHttp.parameter(q,"page"),HocBongHttp.parameter(q,"size")),a);
        });return response(200).body(value);
    }
    @GetMapping("/kiem-tra/{reviewId}") public ResponseEntity<?> detail(@PathVariable String reviewId,HttpServletRequest r) {
        var value=access.executeReviewRead(HocBongHttp.caller(r,auth),a -> {
            accept(r); HocBongHttp.getQuery(r); return service.doc(id("reviewId",reviewId),a);
        }); return response(200).header("ETag",value.etag()).body(value.body());
    }
    @GetMapping("/kiem-tra/{reviewId}/ket-qua") public ResponseEntity<?> results(@PathVariable String reviewId,HttpServletRequest r) {
        var value=access.executeReviewRead(HocBongHttp.caller(r,auth),a -> {
            accept(r); var q=HocBongHttp.getQuery(r,"page","size","decision","groupId","q"); var group=HocBongHttp.parameter(q,"groupId");
            return service.danhSachKetQua(id("reviewId",reviewId),HocBongRequestValidator.page(HocBongHttp.parameter(q,"page"),HocBongHttp.parameter(q,"size")),HoiDongValidator.decision(HocBongHttp.parameter(q,"decision")),group==null?null:id("groupId",group),KetQuaValidator.tenTimKiem(HocBongHttp.parameter(q,"q")),a);
        }); return response(200).body(value);
    }
    @GetMapping("/kiem-tra/{reviewId}/ket-qua/{resultId}/can-cu") public ResponseEntity<?> evidence(@PathVariable String reviewId,@PathVariable String resultId,HttpServletRequest r) {
        var value=access.executeReviewRead(HocBongHttp.caller(r,auth),a -> {
            accept(r); HocBongHttp.getQuery(r); return service.canCu(id("reviewId",reviewId),id("resultId",resultId),a);
        }); return response(200).body(value);
    }
    @PostMapping("/kiem-tra/{reviewId}/yeu-cau-sua") public ResponseEntity<?> changes(@PathVariable String reviewId,HttpServletRequest r) {
        var value=access.execute(HocBongHttp.caller(r,auth),QuyenHocBong.CONFIRM,a -> {
            accept(r); return service.ketLuan(id("reviewId",reviewId),"changes_requested",KiemTraValidator.yeuCauSua(http.body(r)),HocBongHttp.requestId(r),HocBongHttp.ifMatch(r),a);
        }); return saved(value,false);
    }
    @PostMapping("/kiem-tra/{reviewId}/xac-nhan") public ResponseEntity<?> confirm(@PathVariable String reviewId,HttpServletRequest r) {
        var value=access.execute(HocBongHttp.caller(r,auth),QuyenHocBong.CONFIRM,a -> {
            accept(r); KiemTraValidator.xacNhan(http.body(r)); return service.ketLuan(id("reviewId",reviewId),"confirmed",null,HocBongHttp.requestId(r),HocBongHttp.ifMatch(r),a);
        }); return saved(value,false);
    }
    @GetMapping("/kiem-tra/{reviewId}/bien-ban/noi-dung") public ResponseEntity<byte[]> pdf(@PathVariable String reviewId,HttpServletRequest r) {
        var value=pdf.doc(HocBongHttp.caller(r,auth),() -> { if (!Collections.list(r.getHeaders("Accept")).equals(java.util.List.of("application/pdf"))) throw HocBongFailure.invalid("Accept"); HocBongHttp.getQuery(r); return id("reviewId",reviewId); });
        var bytes=value.bytes(); return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(MediaType.APPLICATION_PDF).contentLength(bytes.length)
                .header(HttpHeaders.CONTENT_DISPOSITION,ContentDisposition.attachment().filename(value.name(),StandardCharsets.UTF_8).build().toString()).body(bytes);
    }
    private static ResponseEntity<?> saved(KiemTraDtos.DaGui value,boolean created) {
        return response(created&&!value.replayed()?201:200).header("ETag",value.view().etag()).header("Idempotency-Replayed",Boolean.toString(value.replayed()))
                .location(URI.create(HocBongHttp.MANAGEMENT_BASE+"/kkht/kiem-tra/"+value.view().body().review().id())).body(value.view().body());
    }
    private static void accept(HttpServletRequest r) { if (!Collections.list(r.getHeaders("Accept")).equals(java.util.List.of(KiemTraDtos.MEDIA_TYPE))) throw HocBongFailure.invalid("Accept"); }
    private static long id(String field,String value) { return HocBongRequestValidator.id(field,value); }
    private static ResponseEntity.BodyBuilder response(int status) { return ResponseEntity.status(status).contentType(MediaType.parseMediaType(KiemTraDtos.MEDIA_TYPE)).cacheControl(CacheControl.noStore()).varyBy("Accept"); }
}

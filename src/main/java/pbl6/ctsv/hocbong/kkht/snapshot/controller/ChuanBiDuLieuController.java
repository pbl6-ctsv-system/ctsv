package pbl6.ctsv.hocbong.kkht.snapshot.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.util.UUID;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.hocbong.access.HocBongAccess;
import pbl6.ctsv.hocbong.kkht.hocphi.dto.HocPhiChuanBiDtos.Preview;
import pbl6.ctsv.hocbong.kkht.snapshot.dto.DuLieuChuanBiDtos;
import pbl6.ctsv.hocbong.kkht.snapshot.dto.SnapshotHocVuDtos;
import pbl6.ctsv.hocbong.kkht.snapshot.service.*;
import pbl6.ctsv.hocbong.kkht.snapshot.validation.*;
import pbl6.ctsv.hocbong.validation.HocBongRequestValidator;
import pbl6.ctsv.hocbong.web.HocBongHttp;

@RestController
@RequestMapping({HocBongHttp.BASE+"/kkht/dot-xet/{idDotXet}",HocBongHttp.MANAGEMENT_BASE+"/kkht/dot-xet/{idDotXet}"})
@ConditionalOnProperty(name="ctsv.foundation.enabled",havingValue="true")
public class ChuanBiDuLieuController {
    private final AuthAccess auth;private final HocBongAccess access;private final ChuanBiDuLieuFacade facade;private final ChotDuLieuService service;private final HocPhiRequestReader reader;
    public ChuanBiDuLieuController(AuthAccess auth,HocBongAccess access,ChuanBiDuLieuFacade facade,ChotDuLieuService service,ObjectMapper json){this.auth=auth;this.access=access;this.facade=facade;this.service=service;reader=new HocPhiRequestReader(json);}
    @PostMapping("/hoc-phi/xem-truoc")
    public ResponseEntity<Preview> preview(@PathVariable String idDotXet,HttpServletRequest request){
        var p=authorizeBody(request);long round=id("idDotXet",idDotXet);
        return ok(facade.xem(p.principal(),round,null,null));
    }
    @PostMapping("/hoc-phi/xac-nhan")
    public ResponseEntity<DuLieuChuanBiDtos.Receipt> confirm(@PathVariable String idDotXet,HttpServletRequest request){
        var p=authorizeBody(request);long round=id("idDotXet",idDotXet);var key=HocBongHttp.requestId(request);
        access.execute(p,true,a->{service.yeuCauReplay(round,key,a);return null;});var body=reader.read(request,true);
        var result=facade.xacNhan(p.principal(),round,HocBongHttp.ifMatch(request),key,body);
        return ResponseEntity.ok().header(HttpHeaders.LOCATION,HocBongHttp.BASE+"/kkht/dot-xet/"+round+"/du-lieu-chuan-bi/"+result.body().preparedInput().id()).cacheControl(CacheControl.noStore()).contentType(MediaType.APPLICATION_JSON).body(result.body());
    }
    @GetMapping("/hoc-phi/yeu-cau/{requestId}")
    public ResponseEntity<DuLieuChuanBiDtos.Receipt> receipt(@PathVariable String idDotXet,@PathVariable String requestId,HttpServletRequest request){
        return ok(access.execute(HocBongHttp.caller(request,auth),pbl6.ctsv.hocbong.access.QuyenHocBong.READ,a->{HocBongHttp.getQuery(request);return service.timYeuCau(id("idDotXet",idDotXet),HocBongRequestValidator.requestId(requestId),a);}));
    }
    @GetMapping("/du-lieu-chuan-bi")
    public ResponseEntity<DuLieuChuanBiDtos.Current> current(@PathVariable String idDotXet,HttpServletRequest request){return ok(access.execute(HocBongHttp.caller(request,auth),pbl6.ctsv.hocbong.access.QuyenHocBong.READ,a->{HocBongHttp.getQuery(request);return service.hienHanh(id("idDotXet",idDotXet));}));}
    @GetMapping("/du-lieu-chuan-bi/{id}")
    public ResponseEntity<DuLieuChuanBiDtos.Header> detail(@PathVariable String idDotXet,@PathVariable String id,HttpServletRequest request){return ok(access.execute(HocBongHttp.caller(request,auth),pbl6.ctsv.hocbong.access.QuyenHocBong.READ,a->{HocBongHttp.getQuery(request);return service.doc(id("idDotXet",idDotXet),id("id",id));}));}
    @GetMapping("/du-lieu-chuan-bi/{id}/sinh-vien")
    public ResponseEntity<SnapshotHocVuDtos.Page<DuLieuChuanBiDtos.SinhVien>> students(@PathVariable String idDotXet,@PathVariable String id,HttpServletRequest request){return ok(access.execute(HocBongHttp.caller(request,auth),pbl6.ctsv.hocbong.access.QuyenHocBong.READ,a->{var q=HocBongHttp.getQuery(request,"page","size");return service.sinhVien(id("idDotXet",idDotXet),id("id",id),HocBongRequestValidator.page(HocBongHttp.parameter(q,"page"),HocBongHttp.parameter(q,"size")));}));}
    @GetMapping("/du-lieu-chuan-bi/{id}/sinh-vien/{student}/hoc-phan")
    public ResponseEntity<SnapshotHocVuDtos.Page<SnapshotHocVuDtos.HocPhan>> courses(@PathVariable String idDotXet,@PathVariable String id,@PathVariable String student,HttpServletRequest request){return ok(access.execute(HocBongHttp.caller(request,auth),pbl6.ctsv.hocbong.access.QuyenHocBong.READ,a->{var q=HocBongHttp.getQuery(request,"page","size");return service.hocPhan(id("idDotXet",idDotXet),id("id",id),id("student",student),HocBongRequestValidator.page(HocBongHttp.parameter(q,"page"),HocBongHttp.parameter(q,"size")));}));}
    @ExceptionHandler(DuLieuHocPhiFailure.class)
    public ResponseEntity<ProblemDetail> incomplete(DuLieuHocPhiFailure e,HttpServletRequest request){
        var p=ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_ENTITY,"Học phí cần dùng chưa đầy đủ hoặc hợp lệ");p.setType(URI.create("about:blank"));p.setInstance(URI.create(request.getRequestURI()));
        p.setProperty("code","TUITION_DATA_INCOMPLETE");p.setProperty("traceId",UUID.randomUUID().toString());p.setProperty("errorCount",e.count());p.setProperty("errors",e.errors());
        return ResponseEntity.unprocessableEntity().cacheControl(CacheControl.noStore()).contentType(MediaType.APPLICATION_PROBLEM_JSON).body(p);
    }
    private HocBongAccess.Caller authorizeBody(HttpServletRequest request){var p=HocBongHttp.caller(request,auth);access.execute(p,true,a->null);return p;}
    private static long id(String field,String value){return HocBongRequestValidator.id(field,value);}
    private static <T> ResponseEntity<T> ok(T body){return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(MediaType.APPLICATION_JSON).body(body);}
}

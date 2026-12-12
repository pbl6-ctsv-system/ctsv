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
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.snapshot.dto.SnapshotHocVuDtos.*;
import pbl6.ctsv.hocbong.kkht.snapshot.service.SnapshotHocVuService;
import pbl6.ctsv.hocbong.kkht.snapshot.validation.DuLieuHocVuFailure;
import pbl6.ctsv.hocbong.validation.HocBongRequestValidator;
import pbl6.ctsv.hocbong.web.HocBongHttp;

@RestController
@RequestMapping({HocBongHttp.BASE+"/kkht/dot-xet/{idDotXet}/snapshot-hoc-vu",HocBongHttp.MANAGEMENT_BASE+"/kkht/dot-xet/{idDotXet}/snapshot-hoc-vu"})
@ConditionalOnProperty(name="ctsv.foundation.enabled",havingValue="true")
public class SnapshotHocVuController {
    private final AuthAccess auth;private final HocBongAccess access;private final HocBongHttp http;private final SnapshotHocVuService service;
    public SnapshotHocVuController(AuthAccess auth,HocBongAccess access,ObjectMapper json,SnapshotHocVuService service){this.auth=auth;this.access=access;this.http=new HocBongHttp(json);this.service=service;}
    @PostMapping
    public ResponseEntity<Header> chup(@PathVariable String idDotXet,HttpServletRequest request){
        var created=access.execute(HocBongHttp.caller(request,auth),true,actor->{
            var body=http.body(request);if(!body.isObject()||!body.isEmpty())throw HocBongFailure.invalid("body");
            return service.chup(id("idDotXet",idDotXet),HocBongHttp.ifMatch(request),HocBongHttp.requestId(request),actor);
        });
        return ResponseEntity.ok().header(HttpHeaders.LOCATION,request.getRequestURI()+"/"+created.body().id())
            .cacheControl(CacheControl.noStore()).contentType(MediaType.APPLICATION_JSON).body(created.body());
    }
    @GetMapping("/yeu-cau/{requestId}")
    public ResponseEntity<Header> receipt(@PathVariable String idDotXet,@PathVariable String requestId,HttpServletRequest request){
        return ok(access.execute(HocBongHttp.caller(request,auth),pbl6.ctsv.hocbong.access.QuyenHocBong.READ,actor->{HocBongHttp.getQuery(request);return service.receipt(id("idDotXet",idDotXet),HocBongRequestValidator.requestId(requestId),actor);}));
    }
    @GetMapping("/{idSnapshot}")
    public ResponseEntity<Header> doc(@PathVariable String idDotXet,@PathVariable String idSnapshot,HttpServletRequest request){
        return ok(access.execute(HocBongHttp.caller(request,auth),pbl6.ctsv.hocbong.access.QuyenHocBong.READ,actor->{HocBongHttp.getQuery(request);return service.doc(id("idDotXet",idDotXet),id("idSnapshot",idSnapshot));}));
    }
    @GetMapping("/{idSnapshot}/sinh-vien")
    public ResponseEntity<Page<SinhVien>> sinhVien(@PathVariable String idDotXet,@PathVariable String idSnapshot,HttpServletRequest request){
        return ok(access.execute(HocBongHttp.caller(request,auth),pbl6.ctsv.hocbong.access.QuyenHocBong.READ,actor->{
            var q=HocBongHttp.getQuery(request,"page","size","khongXet");String raw=HocBongHttp.parameter(q,"khongXet");
            if(raw!=null&&!raw.equals("true")&&!raw.equals("false"))throw HocBongFailure.invalid("khongXet");
            return service.sinhVien(id("idDotXet",idDotXet),id("idSnapshot",idSnapshot),raw==null?null:Boolean.valueOf(raw),HocBongRequestValidator.page(HocBongHttp.parameter(q,"page"),HocBongHttp.parameter(q,"size")));
        }));
    }
    @GetMapping("/{idSnapshot}/sinh-vien/{idSinhVien}/hoc-phan")
    public ResponseEntity<Page<HocPhan>> hocPhan(@PathVariable String idDotXet,@PathVariable String idSnapshot,@PathVariable String idSinhVien,HttpServletRequest request){
        return ok(access.execute(HocBongHttp.caller(request,auth),pbl6.ctsv.hocbong.access.QuyenHocBong.READ,actor->{
            var q=HocBongHttp.getQuery(request,"page","size");
            return service.hocPhan(id("idDotXet",idDotXet),id("idSnapshot",idSnapshot),id("idSinhVien",idSinhVien),HocBongRequestValidator.page(HocBongHttp.parameter(q,"page"),HocBongHttp.parameter(q,"size")));
        }));
    }
    @ExceptionHandler(DuLieuHocVuFailure.class)
    public ResponseEntity<ProblemDetail> duLieu(DuLieuHocVuFailure failure,HttpServletRequest request){
        var p=ProblemDetail.forStatusAndDetail(HttpStatus.UNPROCESSABLE_ENTITY,"Dữ liệu học vụ cần dùng chưa đầy đủ hoặc hợp lệ");
        p.setType(URI.create("about:blank"));p.setInstance(URI.create(request.getRequestURI()));p.setProperty("code","ACADEMIC_DATA_INCOMPLETE");
        p.setProperty("traceId",UUID.randomUUID().toString());p.setProperty("errorCount",failure.errorCount());p.setProperty("errors",failure.errors());
        return ResponseEntity.unprocessableEntity().cacheControl(CacheControl.noStore()).contentType(MediaType.APPLICATION_PROBLEM_JSON).body(p);
    }
    private static long id(String field,String value){return HocBongRequestValidator.id(field,value);}
    private static <T> ResponseEntity<T> ok(T body){return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(MediaType.APPLICATION_JSON).body(body);}
}

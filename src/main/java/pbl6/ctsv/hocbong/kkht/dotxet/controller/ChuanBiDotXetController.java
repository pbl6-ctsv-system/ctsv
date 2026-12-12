package pbl6.ctsv.hocbong.kkht.dotxet.controller;

import jakarta.servlet.http.HttpServletRequest;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.hocbong.access.HocBongAccess;
import pbl6.ctsv.hocbong.kkht.dotxet.dto.ChuanBiDotXetDtos;
import pbl6.ctsv.hocbong.kkht.dotxet.service.ChuanBiDotXetService;
import pbl6.ctsv.hocbong.validation.HocBongRequestValidator;
import pbl6.ctsv.hocbong.web.HocBongHttp;

@RestController
@RequestMapping({DotXetController.BASE+"/kkht/dot-xet",HocBongHttp.MANAGEMENT_BASE+"/kkht/dot-xet"})
@ConditionalOnProperty(name="ctsv.foundation.enabled",havingValue="true")
public class ChuanBiDotXetController {
    private final AuthAccess auth;
    private final HocBongAccess access;
    private final ChuanBiDotXetService service;
    private final org.springframework.beans.factory.ObjectProvider<ChuanBiNhomHttp> nhom;
    public ChuanBiDotXetController(AuthAccess auth,HocBongAccess access,ChuanBiDotXetService service,org.springframework.beans.factory.ObjectProvider<ChuanBiNhomHttp> nhom){
        this.auth=auth;this.access=access;this.service=service;this.nhom=nhom;
    }
    @GetMapping("/{idDotXet}/ngu-canh-chuan-bi")
    public ResponseEntity<?> doc(@PathVariable("idDotXet") String id,HttpServletRequest request){
        if(DotXetNhomHttp.duocYeuCau(request))return nhom(request).context(id,request);
        var view=access.execute(HocBongHttp.caller(request,auth),pbl6.ctsv.hocbong.access.QuyenHocBong.READ,actor->{
            HocBongHttp.getQuery(request);
            return service.doc(HocBongRequestValidator.id("idDotXet",id));
        });
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(MediaType.APPLICATION_JSON)
            .eTag(view.etag()).body(view.body());
    }
    @GetMapping("/{idDotXet}/kiem-tra-du-lieu")
    public ResponseEntity<?> kiemTra(@PathVariable("idDotXet") String id,HttpServletRequest request){return nhom(request).check(id,request);}
    private ChuanBiNhomHttp nhom(HttpServletRequest request){
        var handler=nhom==null?null:nhom.getIfAvailable();if(handler!=null)return handler;
        access.execute(HocBongHttp.caller(request,auth),pbl6.ctsv.hocbong.access.QuyenHocBong.READ,a->null);
        throw new pbl6.ctsv.hocbong.exception.HocBongFailure(503,"DEPENDENCY_UNAVAILABLE");
    }
}

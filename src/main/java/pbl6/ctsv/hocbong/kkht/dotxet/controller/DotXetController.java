package pbl6.ctsv.hocbong.kkht.dotxet.controller;

import pbl6.ctsv.hocbong.access.HocBongAccess;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.dotxet.dto.DotXetDtos;
import pbl6.ctsv.hocbong.kkht.dotxet.service.DauVaoDotXetService;
import pbl6.ctsv.hocbong.kkht.dotxet.service.TruyVanDotXetService;
import pbl6.ctsv.hocbong.kkht.dotxet.validation.DauVaoDotXetValidator;
import pbl6.ctsv.hocbong.kkht.hocky.dto.HocKyDtos;
import pbl6.ctsv.hocbong.kkht.hocky.service.HocKyService;
import pbl6.ctsv.hocbong.kkht.phamvi.dto.PhamViDtos;
import pbl6.ctsv.hocbong.kkht.phamvi.service.PhamViService;
import pbl6.ctsv.hocbong.validation.HocBongRequestValidator;
import pbl6.ctsv.hocbong.web.HocBongHttp;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import pbl6.ctsv.auth.AuthAccess;

import static pbl6.ctsv.hocbong.web.HocBongHttp.parameter;

@RestController
@RequestMapping({DotXetController.BASE,HocBongHttp.MANAGEMENT_BASE})
@ConditionalOnProperty(name = "ctsv.foundation.enabled", havingValue = "true")
public class DotXetController {
    public static final String BASE = "/api/ctsv/hoc-bong";
    private static final String ROUNDS = "/kkht/dot-xet";

    private final AuthAccess auth;
    private final HocBongAccess access;
    private final TruyVanDotXetService service;
    private final HocKyService hocKy;
    private final HocBongHttp http;
    private final DauVaoDotXetService dauVaoDotXet;
    private final PhamViService phamVi;
    private final org.springframework.beans.factory.ObjectProvider<DotXetFoundationHttp> foundation;
    private final org.springframework.beans.factory.ObjectProvider<DotXetNhomHttp> nhom;

    public DotXetController(AuthAccess auth, HocBongAccess access, TruyVanDotXetService service,HocKyService hocKy, ObjectMapper json,DauVaoDotXetService dauVaoDotXet,PhamViService phamVi,org.springframework.beans.factory.ObjectProvider<DotXetFoundationHttp> foundation,org.springframework.beans.factory.ObjectProvider<DotXetNhomHttp> nhom) {
        this.auth = auth;
        this.access = access;
        this.service = service;this.hocKy=hocKy;
        this.http = new HocBongHttp(json);
        this.dauVaoDotXet=dauVaoDotXet;this.phamVi=phamVi;
        this.foundation=foundation;this.nhom=nhom;
    }

    @GetMapping("/toi/nhom-chuc-nang")
    public ResponseEntity<DotXetDtos.Groups> groups(HttpServletRequest request) {
        var body = access.execute(HocBongHttp.caller(request,auth), false, actor -> {
            HocBongHttp.getQuery(request);
            return new DotXetDtos.Groups(actor.studentId() != null, access.hasManagementAccess(actor.userId()));
        });
        return response(HttpStatus.OK).body(body);
    }

    @GetMapping("/hoc-ky-nguon")
    public ResponseEntity<HocKyDtos.Page<HocKyDtos.HocKyNguonDto>> timHocKyNguon(HttpServletRequest request) {
        var body = access.execute(HocBongHttp.caller(request,auth),pbl6.ctsv.hocbong.access.QuyenHocBong.READ, actor -> {
            var query = HocBongHttp.getQuery(request, "q", "page", "size");
            return hocKy.timHocKyNguon(HocBongRequestValidator.queryText(parameter(query, "q")),
                    HocBongRequestValidator.page(parameter(query, "page"), parameter(query, "size")));
        });
        return response(HttpStatus.OK).body(body);
    }

    @GetMapping("/hoc-ky-nguon/mac-dinh")
    public ResponseEntity<HocKyDtos.HocKyMacDinh> hocKyMacDinh(HttpServletRequest request) {
        var body = access.executeConsistentRead(HocBongHttp.caller(request,auth), actor -> {
            HocBongHttp.getQuery(request);
            return hocKy.hocKyMacDinh();
        });
        return response(HttpStatus.OK).body(body);
    }

    @GetMapping("/hoc-ky-nguon/{sourceSemesterId}")
    public ResponseEntity<HocKyDtos.HocKyNguonDto> layHocKyNguon(
            @PathVariable("sourceSemesterId") String hocKyNguonId, HttpServletRequest request) {
        var body = access.execute(HocBongHttp.caller(request,auth),pbl6.ctsv.hocbong.access.QuyenHocBong.READ, actor -> {
            HocBongHttp.getQuery(request);
            return hocKy.layHocKyNguon(HocBongRequestValidator.id("sourceSemesterId", hocKyNguonId));
        });
        return response(HttpStatus.OK).body(body);
    }

    @GetMapping(ROUNDS)
    public ResponseEntity<?> list(HttpServletRequest request){if(DotXetNhomHttp.duocYeuCau(request))return nhom(request).list(request);return retired(request,pbl6.ctsv.hocbong.access.QuyenHocBong.READ);}

    @PostMapping(ROUNDS)
    public ResponseEntity<?> create(HttpServletRequest request){if(DotXetNhomHttp.duocYeuCau(request))return nhom(request).create(request);return retired(request,pbl6.ctsv.hocbong.access.QuyenHocBong.MANAGE);}

    @GetMapping(ROUNDS + "/{idDotXet}")
    public ResponseEntity<?> detail(@PathVariable("idDotXet") String id,HttpServletRequest request){if(DotXetNhomHttp.duocYeuCau(request))return nhom(request).detail(id,request);return retired(request,pbl6.ctsv.hocbong.access.QuyenHocBong.READ);}

    @PutMapping(ROUNDS + "/{idDotXet}")
    public ResponseEntity<?> update(@PathVariable("idDotXet") String id,HttpServletRequest request){if(DotXetNhomHttp.duocYeuCau(request))return nhom(request).update(id,request);return retired(request,pbl6.ctsv.hocbong.access.QuyenHocBong.MANAGE);}

    @GetMapping("/kkht/pham-vi-nguon")
    public ResponseEntity<?> scopeCatalog(HttpServletRequest request){if(DotXetNhomHttp.duocYeuCau(request))return nhom(request).catalog(request);return retired(request,pbl6.ctsv.hocbong.access.QuyenHocBong.READ);}
    private ResponseEntity<?> retired(HttpServletRequest request,String permission){return access.execute(HocBongHttp.caller(request,auth),permission,actor->{throw new HocBongFailure(409,"CONTRACT_UPGRADE_REQUIRED");});}

    private DotXetNhomHttp nhom(HttpServletRequest request){
        var handler=nhom==null?null:nhom.getIfAvailable();
        if(handler==null)return access.execute(HocBongHttp.caller(request,auth),true,actor->{throw new HocBongFailure(503,"DEPENDENCY_UNAVAILABLE");});
        return handler;
    }
    private DotXetFoundationHttp foundation(HttpServletRequest request){
        var handler=foundation==null?null:foundation.getIfAvailable();
        if(handler==null)return access.execute(HocBongHttp.caller(request,auth),true,actor->{throw new HocBongFailure(503,"DEPENDENCY_UNAVAILABLE");});
        return handler;
    }

    @GetMapping(ROUNDS+"/{idDotXet}/pham-vi")
    public ResponseEntity<?> phamVi(@PathVariable("idDotXet") String id,HttpServletRequest request){if(DotXetNhomHttp.duocYeuCau(request))return nhom(request).scope(id,request);return retired(request,pbl6.ctsv.hocbong.access.QuyenHocBong.READ);}

    @GetMapping("/kkht/lenh-tao-dot/{requestId}")
    public ResponseEntity<DotXetDtos.CreationLookup> creationLookup(@PathVariable("requestId") String key,HttpServletRequest request) {
        var result=access.execute(HocBongHttp.caller(request,auth),pbl6.ctsv.hocbong.access.QuyenHocBong.READ,actor->{
            HocBongHttp.getQuery(request);return service.lookup(DauVaoDotXetValidator.lookupId(key),actor);
        });
        return response(HttpStatus.OK).body(result);
    }

    private static ResponseEntity.BodyBuilder response(HttpStatus status) {
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).contentType(MediaType.APPLICATION_JSON).varyBy("Accept");
    }
}

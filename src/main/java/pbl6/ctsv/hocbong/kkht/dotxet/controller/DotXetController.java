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
@RequestMapping(DotXetController.BASE)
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
        var body = access.execute(HocBongHttp.principal(request, auth), false, actor -> {
            HocBongHttp.getQuery(request);
            return new DotXetDtos.Groups(actor.studentId() != null, actor.roleId() != null);
        });
        return response(HttpStatus.OK).body(body);
    }

    @GetMapping("/hoc-ky-nguon")
    public ResponseEntity<HocKyDtos.Page<HocKyDtos.HocKyNguonDto>> timHocKyNguon(HttpServletRequest request) {
        var body = access.execute(HocBongHttp.principal(request, auth), true, actor -> {
            var query = HocBongHttp.getQuery(request, "q", "page", "size");
            return hocKy.timHocKyNguon(HocBongRequestValidator.queryText(parameter(query, "q")),
                    HocBongRequestValidator.page(parameter(query, "page"), parameter(query, "size")));
        });
        return response(HttpStatus.OK).body(body);
    }

    @GetMapping("/hoc-ky-nguon/mac-dinh")
    public ResponseEntity<HocKyDtos.HocKyMacDinh> hocKyMacDinh(HttpServletRequest request) {
        var body = access.executeConsistentRead(HocBongHttp.principal(request, auth), actor -> {
            HocBongHttp.getQuery(request);
            return hocKy.hocKyMacDinh();
        });
        return response(HttpStatus.OK).body(body);
    }

    @GetMapping("/hoc-ky-nguon/{sourceSemesterId}")
    public ResponseEntity<HocKyDtos.HocKyNguonDto> layHocKyNguon(
            @PathVariable("sourceSemesterId") String hocKyNguonId, HttpServletRequest request) {
        var body = access.execute(HocBongHttp.principal(request, auth), true, actor -> {
            HocBongHttp.getQuery(request);
            return hocKy.layHocKyNguon(HocBongRequestValidator.id("sourceSemesterId", hocKyNguonId));
        });
        return response(HttpStatus.OK).body(body);
    }

    @GetMapping(ROUNDS)
    public ResponseEntity<?> list(HttpServletRequest request) {
        if(DotXetNhomHttp.duocYeuCau(request))return nhom(request).list(request);
        if(DotXetFoundationHttp.duocYeuCau(request))return foundation(request).list(request);
        var body = access.execute(HocBongHttp.principal(request, auth), true, actor -> {
            var query = HocBongHttp.getQuery(request, "semesterId", "sourceSemesterId", "number", "page", "size");
            String hocKy = parameter(query, "semesterId");
            String source = parameter(query, "sourceSemesterId");
            if (hocKy != null && source != null) {
                throw HocBongFailure.invalid("sourceSemesterId");
            }
            Long hocKyId = hocKy == null ? null : HocBongRequestValidator.id("semesterId", hocKy);
            Long sourceId = source == null ? null : HocBongRequestValidator.id("sourceSemesterId", source);
            return service.list(hocKyId, sourceId, roundNumber(parameter(query, "number")),
                    HocBongRequestValidator.page(parameter(query, "page"), parameter(query, "size")));
        });
        return response(HttpStatus.OK).body(body);
    }

    @PostMapping(ROUNDS)
    public ResponseEntity<?> create(HttpServletRequest request) {
        if(DotXetNhomHttp.duocYeuCau(request))return nhom(request).create(request);
        if(DotXetFoundationHttp.duocYeuCau(request))return foundation(request).create(request);
        var result = access.execute(HocBongHttp.principal(request, auth), true, actor -> {
            HocBongHttp.ifMatch(request);
            var body=http.body(request);var key=HocBongHttp.requestId(request);
            return DauVaoDotXetValidator.hasConfiguration(body)?dauVaoDotXet.tao(DauVaoDotXetValidator.tao(body),key,actor):dauVaoDotXet.create(DauVaoDotXetValidator.create(body),key,actor);
        });
        var view=result.view();
        return response(result.replayed()?HttpStatus.OK:HttpStatus.CREATED)
                .header("Idempotency-Replayed",Boolean.toString(result.replayed()))
                .location(URI.create(BASE + ROUNDS + "/" + view.body().id()))
                .eTag(view.etag())
                .body(view.body());
    }

    @GetMapping(ROUNDS + "/{idDotXet}")
    public ResponseEntity<?> detail(
            @PathVariable("idDotXet") String idDotXet, HttpServletRequest request) {
        if(DotXetNhomHttp.duocYeuCau(request))return nhom(request).detail(idDotXet,request);
        if(DotXetFoundationHttp.duocYeuCau(request))return foundation(request).detail(idDotXet,request);
        var view = access.execute(HocBongHttp.principal(request, auth), true, actor -> {
            HocBongHttp.getQuery(request);
            return service.detail(HocBongRequestValidator.id("idDotXet", idDotXet));
        });
        return response(HttpStatus.OK).eTag(view.etag()).body(view.body());
    }

    @PutMapping(ROUNDS + "/{idDotXet}")
    public ResponseEntity<?> update(
            @PathVariable("idDotXet") String idDotXet, HttpServletRequest request) {
        if(DotXetNhomHttp.duocYeuCau(request))return nhom(request).update(idDotXet,request);
        if(DotXetFoundationHttp.duocYeuCau(request))return foundation(request).update(idDotXet,request);
        var view = access.execute(HocBongHttp.principal(request, auth), true, actor -> {
            long id = HocBongRequestValidator.id("idDotXet", idDotXet);
            String ifMatch = HocBongHttp.ifMatch(request);
            var body=http.body(request);
            return DauVaoDotXetValidator.hasConfiguration(body)?dauVaoDotXet.capNhat(id,DauVaoDotXetValidator.capNhat(body),ifMatch,actor):dauVaoDotXet.update(id, DauVaoDotXetValidator.update(body), ifMatch, actor);
        });
        return response(HttpStatus.OK).eTag(view.etag()).body(view.body());
    }

    @GetMapping("/kkht/pham-vi-nguon")
    public ResponseEntity<?> scopeCatalog(HttpServletRequest request) {
        if(DotXetNhomHttp.duocYeuCau(request))return nhom(request).catalog(request);
        if(DotXetFoundationHttp.duocYeuCau(request))return foundation(request).catalog(request);
        var result=access.executeConsistentRead(HocBongHttp.principal(request,auth),actor->{
            var query=HocBongHttp.getQuery(request,"sourceSemesterId","nationalMajorId","programId","q","page","size");
            String major=parameter(query,"nationalMajorId"),program=parameter(query,"programId");
            return phamVi.catalog(HocBongRequestValidator.id("sourceSemesterId",parameter(query,"sourceSemesterId")),
                major==null?null:HocBongRequestValidator.id("nationalMajorId",major),
                program==null?null:HocBongRequestValidator.id("programId",program),
                HocBongRequestValidator.queryText(parameter(query,"q")),HocBongRequestValidator.page(parameter(query,"page"),parameter(query,"size")));
        });
        return response(HttpStatus.OK).body(result);
    }
    private DotXetNhomHttp nhom(HttpServletRequest request){
        var handler=nhom==null?null:nhom.getIfAvailable();
        if(handler==null)return access.execute(HocBongHttp.principal(request,auth),true,actor->{throw new HocBongFailure(503,"DEPENDENCY_UNAVAILABLE");});
        return handler;
    }
    private DotXetFoundationHttp foundation(HttpServletRequest request){
        var handler=foundation==null?null:foundation.getIfAvailable();
        if(handler==null)return access.execute(HocBongHttp.principal(request,auth),true,actor->{throw new HocBongFailure(503,"DEPENDENCY_UNAVAILABLE");});
        return handler;
    }

    @GetMapping(ROUNDS+"/{idDotXet}/pham-vi")
    public ResponseEntity<?> phamVi(@PathVariable("idDotXet") String id,HttpServletRequest request) {
        if(DotXetNhomHttp.duocYeuCau(request))return nhom(request).scope(id,request);
        var result=access.execute(HocBongHttp.principal(request,auth),true,actor->{
            HocBongHttp.getQuery(request);return service.phamVi(HocBongRequestValidator.id("idDotXet",id));
        });
        return response(HttpStatus.OK).body(result);
    }

    @GetMapping("/kkht/lenh-tao-dot/{requestId}")
    public ResponseEntity<DotXetDtos.CreationLookup> creationLookup(@PathVariable("requestId") String key,HttpServletRequest request) {
        var result=access.execute(HocBongHttp.principal(request,auth),true,actor->{
            HocBongHttp.getQuery(request);return service.lookup(DauVaoDotXetValidator.lookupId(key),actor);
        });
        return response(HttpStatus.OK).body(result);
    }

    private static Integer roundNumber(String value) {
        if (value == null) {
            return null;
        }
        long number = HocBongRequestValidator.id("number", value);
        if (number > Integer.MAX_VALUE) {
            throw HocBongFailure.invalid("number");
        }
        return (int) number;
    }

    private static ResponseEntity.BodyBuilder response(HttpStatus status) {
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).contentType(MediaType.APPLICATION_JSON).varyBy("Accept");
    }
}

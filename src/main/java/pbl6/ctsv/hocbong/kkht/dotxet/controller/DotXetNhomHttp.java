package pbl6.ctsv.hocbong.kkht.dotxet.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.util.Collections;
import org.springframework.http.*;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.hocbong.access.HocBongAccess;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.dotxet.dto.DotXetNhomDtos;
import pbl6.ctsv.hocbong.kkht.dotxet.service.DotXetNhomService;
import pbl6.ctsv.hocbong.kkht.dotxet.validation.DauVaoNhomValidator;
import pbl6.ctsv.hocbong.kkht.phamvi.service.PhamViNhomService;
import pbl6.ctsv.hocbong.validation.HocBongRequestValidator;
import pbl6.ctsv.hocbong.web.HocBongHttp;
import static pbl6.ctsv.hocbong.web.HocBongHttp.parameter;

/** Explicit groups-1 dispatch: wildcard requests cannot accidentally change their representation. */
public final class DotXetNhomHttp {
    private final AuthAccess auth;private final HocBongAccess access;private final DotXetNhomService service;
    private final PhamViNhomService scope;private final HocBongHttp http;
    public DotXetNhomHttp(AuthAccess auth,HocBongAccess access,DotXetNhomService service,PhamViNhomService scope,ObjectMapper json){
        this.auth=auth;this.access=access;this.service=service;this.scope=scope;this.http=new HocBongHttp(json);
    }
    public static boolean duocYeuCau(HttpServletRequest request){return Collections.list(request.getHeaders(HttpHeaders.ACCEPT)).stream().anyMatch(v->v.contains(DotXetNhomDtos.MEDIA_TYPE));}
    private static void contract(HttpServletRequest request){var values=Collections.list(request.getHeaders(HttpHeaders.ACCEPT));if(values.size()!=1||!DotXetNhomDtos.MEDIA_TYPE.equals(values.getFirst()))throw HocBongFailure.invalid("Accept");}
    public ResponseEntity<?> lookup(String key,HttpServletRequest request) {
        var value=access.execute(HocBongHttp.caller(request,auth),pbl6.ctsv.hocbong.access.QuyenHocBong.READ,actor->{
            HocBongHttp.getQuery(request);return service.lookup(pbl6.ctsv.hocbong.kkht.dotxet.validation.DauVaoDotXetValidator.lookupId(key),actor);
        });
        return ResponseEntity.ok().contentType(MediaType.APPLICATION_JSON).cacheControl(CacheControl.noStore()).varyBy(HttpHeaders.ACCEPT).body(value);
    }
    public ResponseEntity<?> list(HttpServletRequest request) {
        var value=access.executeConsistentRead(HocBongHttp.caller(request,auth),actor->{
            contract(request);var q=HocBongHttp.getQuery(request,"semesterId","page","size");
            return service.danhSach(HocBongRequestValidator.id("semesterId",parameter(q,"semesterId")),HocBongRequestValidator.page(parameter(q,"page"),parameter(q,"size")));
        });return response(HttpStatus.OK).body(value);
    }
    public ResponseEntity<?> detail(String id,HttpServletRequest request) {
        var view=access.execute(HocBongHttp.caller(request,auth),pbl6.ctsv.hocbong.access.QuyenHocBong.READ,actor->{contract(request);HocBongHttp.getQuery(request);return service.doc(HocBongRequestValidator.id("idDotXet",id));});
        return response(HttpStatus.OK).eTag(view.etag()).body(view.body());
    }
    public ResponseEntity<?> scope(String id,HttpServletRequest request) {
        var view=access.execute(HocBongHttp.caller(request,auth),pbl6.ctsv.hocbong.access.QuyenHocBong.READ,actor->{contract(request);HocBongHttp.getQuery(request);return service.doc(HocBongRequestValidator.id("idDotXet",id));});
        if(!(view.body() instanceof DotXetNhomDtos.DotXet body))throw new HocBongFailure(409,"CONTRACT_UPGRADE_REQUIRED");
        return response(HttpStatus.OK).eTag(view.etag()).body(body.scope());
    }
    public ResponseEntity<?> create(HttpServletRequest request) {
        var created=access.execute(HocBongHttp.caller(request,auth),true,actor->{contract(request);HocBongHttp.ifMatch(request);
            return service.tao(DauVaoNhomValidator.tao(http.body(request)),HocBongHttp.requestId(request),actor);});
        return response(created.replayed()?HttpStatus.OK:HttpStatus.CREATED).location(URI.create(HocBongHttp.BASE+"/kkht/dot-xet/"+created.view().body().id()))
            .header("Idempotency-Replayed",Boolean.toString(created.replayed())).eTag(created.view().etag()).body(created.view().body());
    }
    public ResponseEntity<?> update(String id,HttpServletRequest request) {
        var view=access.execute(HocBongHttp.caller(request,auth),true,actor->{contract(request);long round=HocBongRequestValidator.id("idDotXet",id);String tag=HocBongHttp.ifMatch(request);
            return service.capNhat(round,DauVaoNhomValidator.sua(http.body(request)),tag,actor);});
        return response(HttpStatus.OK).eTag(view.etag()).body(view.body());
    }
    public ResponseEntity<?> catalog(HttpServletRequest request) {
        var value=access.executeConsistentRead(HocBongHttp.caller(request,auth),actor->{
            contract(request);var q=HocBongHttp.getQuery(request,"semesterId","roundId","cohortId","facultyId","nationalMajorId","q","page","size");
            long period=HocBongRequestValidator.id("semesterId",parameter(q,"semesterId"));
            Long round=id(q,"roundId");if(round!=null)service.yeuCauCungKy(round,period);
            return scope.catalog(period,id(q,"cohortId"),id(q,"facultyId"),id(q,"nationalMajorId"),HocBongRequestValidator.queryText(parameter(q,"q")),
                HocBongRequestValidator.page(parameter(q,"page"),parameter(q,"size")),round);
        });return response(HttpStatus.OK).body(value);
    }
    private static Long id(java.util.Map<String,String[]> q,String name){String value=parameter(q,name);return value==null?null:HocBongRequestValidator.id(name,value);}
    private static ResponseEntity.BodyBuilder response(HttpStatus status){return ResponseEntity.status(status).contentType(MediaType.parseMediaType(DotXetNhomDtos.MEDIA_TYPE)).cacheControl(CacheControl.noStore()).varyBy(HttpHeaders.ACCEPT);}
}

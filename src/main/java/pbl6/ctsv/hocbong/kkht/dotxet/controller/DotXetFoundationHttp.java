package pbl6.ctsv.hocbong.kkht.dotxet.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.util.Collections;
import org.springframework.http.*;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.hocbong.access.HocBongAccess;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.dotxet.dto.DotXetFoundationDtos;
import pbl6.ctsv.hocbong.kkht.dotxet.service.DotXetFoundationService;
import pbl6.ctsv.hocbong.kkht.dotxet.validation.DauVaoFoundationValidator;
import pbl6.ctsv.hocbong.kkht.phamvi.service.PhamViFoundationService;
import pbl6.ctsv.hocbong.validation.HocBongRequestValidator;
import pbl6.ctsv.hocbong.web.HocBongHttp;
import static pbl6.ctsv.hocbong.web.HocBongHttp.parameter;

/** Explicit opt-in representation dispatched by the existing controller, never Spring's wildcard Accept negotiation. */
public final class DotXetFoundationHttp {
    private final AuthAccess auth;private final HocBongAccess access;private final DotXetFoundationService service;private final PhamViFoundationService scope;private final HocBongHttp http;
    public DotXetFoundationHttp(AuthAccess auth,HocBongAccess access,DotXetFoundationService service,PhamViFoundationService scope,ObjectMapper json){this.auth=auth;this.access=access;this.service=service;this.scope=scope;this.http=new HocBongHttp(json);}
    public static boolean duocYeuCau(HttpServletRequest request){return Collections.list(request.getHeaders(HttpHeaders.ACCEPT)).stream().anyMatch(v->v.contains(DotXetFoundationDtos.MEDIA_TYPE));}
    private static void contract(HttpServletRequest request){var values=Collections.list(request.getHeaders(HttpHeaders.ACCEPT));if(values.size()!=1||!DotXetFoundationDtos.MEDIA_TYPE.equals(values.getFirst()))throw HocBongFailure.invalid("Accept");}
    public ResponseEntity<?> list(HttpServletRequest request){
        var body=access.executeConsistentRead(HocBongHttp.principal(request,auth),actor->{
            contract(request);var q=HocBongHttp.getQuery(request,"semesterId","number","page","size");
            String n=parameter(q,"number");Integer number=null;
            if(n!=null){try{number=Integer.valueOf(n);if(!n.matches("[1-9][0-9]{0,9}"))throw new NumberFormatException();}catch(NumberFormatException e){throw HocBongFailure.invalid("number");}}
            return service.danhSach(HocBongRequestValidator.id("semesterId",parameter(q,"semesterId")),number,HocBongRequestValidator.page(parameter(q,"page"),parameter(q,"size")));
        });return response(HttpStatus.OK).body(body);
    }
    public ResponseEntity<?> detail(String id,HttpServletRequest request){var view=access.execute(HocBongHttp.principal(request,auth),true,actor->{contract(request);HocBongHttp.getQuery(request);return service.doc(HocBongRequestValidator.id("idDotXet",id));});return response(HttpStatus.OK).eTag(view.etag()).body(view.body());}
    public ResponseEntity<?> create(HttpServletRequest request){
        var created=access.execute(HocBongHttp.principal(request,auth),true,actor->{contract(request);HocBongHttp.ifMatch(request);return service.tao(DauVaoFoundationValidator.tao(http.body(request)),HocBongHttp.requestId(request),actor);});
        return response(created.replayed()?HttpStatus.OK:HttpStatus.CREATED).header("Idempotency-Replayed",""+created.replayed()).location(URI.create(HocBongHttp.BASE+"/kkht/dot-xet/"+created.view().body().id())).eTag(created.view().etag()).body(created.view().body());
    }
    public ResponseEntity<?> update(String id,HttpServletRequest request){var view=access.execute(HocBongHttp.principal(request,auth),true,actor->{contract(request);long round=HocBongRequestValidator.id("idDotXet",id);String tag=HocBongHttp.ifMatch(request);return service.capNhat(round,DauVaoFoundationValidator.capNhat(http.body(request)),tag,actor);});return response(HttpStatus.OK).eTag(view.etag()).body(view.body());}
    public ResponseEntity<?> catalog(HttpServletRequest request){
        var body=access.executeConsistentRead(HocBongHttp.principal(request,auth),actor->{
            contract(request);var q=HocBongHttp.getQuery(request,"semesterId","roundId","nationalMajorId","programId","q","page","size");
            long period=HocBongRequestValidator.id("semesterId",parameter(q,"semesterId"));
            String current=parameter(q,"roundId"),major=parameter(q,"nationalMajorId"),program=parameter(q,"programId");
            Long round=current==null?null:HocBongRequestValidator.id("roundId",current);if(round!=null)service.yeuCauCungKy(round,period);
            return scope.catalog(period,major==null?null:HocBongRequestValidator.id("nationalMajorId",major),program==null?null:HocBongRequestValidator.id("programId",program),HocBongRequestValidator.queryText(parameter(q,"q")),HocBongRequestValidator.page(parameter(q,"page"),parameter(q,"size")),round);
        });return response(HttpStatus.OK).body(body);
    }
    private static ResponseEntity.BodyBuilder response(HttpStatus status){return ResponseEntity.status(status).contentType(MediaType.parseMediaType(DotXetFoundationDtos.MEDIA_TYPE)).cacheControl(CacheControl.noStore()).varyBy(HttpHeaders.ACCEPT);}
}

package pbl6.ctsv.hocbong.kkht.dotxet.controller;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Collections;
import org.springframework.http.*;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.hocbong.access.HocBongAccess;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.dotxet.dto.DotXetNhomDtos;
import pbl6.ctsv.hocbong.kkht.dotxet.service.ChuanBiNhomService;
import pbl6.ctsv.hocbong.kkht.hocvu.service.DuLieuTheoKyService;
import pbl6.ctsv.hocbong.validation.HocBongRequestValidator;
import pbl6.ctsv.hocbong.web.HocBongHttp;

public final class ChuanBiNhomHttp {
    private final AuthAccess auth;private final HocBongAccess access;private final ChuanBiNhomService contexts;private final DuLieuTheoKyService facts;
    public ChuanBiNhomHttp(AuthAccess auth,HocBongAccess access,ChuanBiNhomService contexts,DuLieuTheoKyService facts){this.auth=auth;this.access=access;this.contexts=contexts;this.facts=facts;}
    public ResponseEntity<?> context(String id,HttpServletRequest request){
        var view=access.execute(HocBongHttp.caller(request,auth),pbl6.ctsv.hocbong.access.QuyenHocBong.READ,a->{contract(request);HocBongHttp.getQuery(request);return contexts.doc(HocBongRequestValidator.id("idDotXet",id));});
        return response().eTag(view.etag()).body(view.body());
    }
    public ResponseEntity<?> check(String id,HttpServletRequest request){
        var value=access.docDuLieu(auth,HocBongHttp.caller(request,auth).principal(),()->{contract(request);var query=HocBongHttp.getQuery(request,"page","size","notAssessed");
            String filter=HocBongHttp.parameter(query,"notAssessed");if(filter!=null&&!SetValues.BOOLEANS.contains(filter))throw HocBongFailure.invalid("notAssessed");
            return facts.doc(HocBongRequestValidator.id("idDotXet",id),HocBongHttp.ifMatch(request),HocBongRequestValidator.page(HocBongHttp.parameter(query,"page"),HocBongHttp.parameter(query,"size")),filter==null?null:Boolean.valueOf(filter));});
        return response().body(value);
    }
    private static void contract(HttpServletRequest request){var values=Collections.list(request.getHeaders(HttpHeaders.ACCEPT));if(values.size()!=1||!DotXetNhomDtos.MEDIA_TYPE.equals(values.getFirst()))throw HocBongFailure.invalid("Accept");}
    private static ResponseEntity.BodyBuilder response(){return ResponseEntity.ok().contentType(MediaType.parseMediaType(DotXetNhomDtos.MEDIA_TYPE)).cacheControl(CacheControl.noStore()).varyBy(HttpHeaders.ACCEPT);}
    private static final class SetValues{static final java.util.Set<String> BOOLEANS=java.util.Set.of("true","false");}
}

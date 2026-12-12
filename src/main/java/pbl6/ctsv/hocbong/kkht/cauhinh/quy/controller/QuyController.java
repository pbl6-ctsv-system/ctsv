package pbl6.ctsv.hocbong.kkht.cauhinh.quy.controller;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import java.util.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.hocbong.access.HocBongAccess;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.cauhinh.quy.service.QuyService;
import pbl6.ctsv.hocbong.kkht.dotxet.dto.DotXetNhomDtos;
import pbl6.ctsv.hocbong.validation.HocBongRequestValidator;
import pbl6.ctsv.hocbong.web.HocBongHttp;

@RestController
@ConditionalOnProperty(name="ctsv.foundation.enabled",havingValue="true")
@RequestMapping({HocBongHttp.BASE+"/kkht/dot-xet/{idDotXet}/quy",HocBongHttp.MANAGEMENT_BASE+"/kkht/dot-xet/{idDotXet}/quy"})
public final class QuyController {
    private final AuthAccess auth;private final HocBongAccess access;private final QuyService service;private final HocBongHttp http;
    public QuyController(AuthAccess auth,HocBongAccess access,QuyService service,ObjectMapper json){this.auth=auth;this.access=access;this.service=service;this.http=new HocBongHttp(json);}
    @GetMapping public ResponseEntity<?> list(@PathVariable String idDotXet,HttpServletRequest request){
        var result=access.execute(HocBongHttp.caller(request,auth),pbl6.ctsv.hocbong.access.QuyenHocBong.READ,a->{contract(request);HocBongHttp.getQuery(request);return service.danhSach(id("idDotXet",idDotXet));});
        return response().body(result);
    }
    @PostMapping("/{cohortId}/{internalMajorId}/xem-truoc")
    public ResponseEntity<?> preview(@PathVariable String idDotXet,@PathVariable String cohortId,@PathVariable String internalMajorId,HttpServletRequest request){
        var result=access.execute(HocBongHttp.caller(request,auth),true,a->{contract(request);var body=body(request,"roundEtag");
            return service.xemTruoc(id("idDotXet",idDotXet),id("cohortId",cohortId),id("internalMajorId",internalMajorId),text(body,"roundEtag"));});
        return response().body(result);
    }
    @PutMapping("/{cohortId}/{internalMajorId}")
    public ResponseEntity<?> save(@PathVariable String idDotXet,@PathVariable String cohortId,@PathVariable String internalMajorId,HttpServletRequest request){
        var result=access.execute(HocBongHttp.caller(request,auth),true,a->{contract(request);var body=body(request,"roundEtag","previewRevision");var revision=text(body,"previewRevision");
            if(!revision.matches("[A-Za-z0-9_-]{43}"))throw HocBongFailure.invalid("previewRevision");
            return service.luu(id("idDotXet",idDotXet),id("cohortId",cohortId),id("internalMajorId",internalMajorId),text(body,"roundEtag"),HocBongHttp.ifMatch(request),revision,a);});
        return response().eTag(result.fundEtag()).body(result);
    }
    @GetMapping("/{cohortId}/{internalMajorId}/phien")
    public ResponseEntity<?> history(@PathVariable String idDotXet,@PathVariable String cohortId,@PathVariable String internalMajorId,HttpServletRequest request){
        var result=access.execute(HocBongHttp.caller(request,auth),pbl6.ctsv.hocbong.access.QuyenHocBong.READ,a->{contract(request);var q=HocBongHttp.getQuery(request,"page","size");
            return service.lichSu(id("idDotXet",idDotXet),id("cohortId",cohortId),id("internalMajorId",internalMajorId),HocBongRequestValidator.page(HocBongHttp.parameter(q,"page"),HocBongHttp.parameter(q,"size")));});
        return response().body(result);
    }
    @GetMapping("/{cohortId}/{internalMajorId}/phien/{idPhien}")
    public ResponseEntity<?> version(@PathVariable String idDotXet,@PathVariable String cohortId,@PathVariable String internalMajorId,@PathVariable String idPhien,HttpServletRequest request){
        var result=access.execute(HocBongHttp.caller(request,auth),pbl6.ctsv.hocbong.access.QuyenHocBong.READ,a->{contract(request);HocBongHttp.getQuery(request);
            return service.phien(id("idDotXet",idDotXet),id("cohortId",cohortId),id("internalMajorId",internalMajorId),id("idPhien",idPhien));});
        return response().eTag(result.etag()).body(result.body());
    }
    private JsonNode body(HttpServletRequest request,String... fields){
        var body=http.body(request);var allowed=Set.of(fields);body.fieldNames().forEachRemaining(f->{if(!allowed.contains(f))throw HocBongFailure.invalid(f);});
        for(var field:fields)text(body,field);return body;
    }
    private static String text(JsonNode body,String field){var value=body.get(field);if(value==null||!value.isTextual()||value.textValue().isBlank()||value.textValue().length()>128)throw HocBongFailure.invalid(field);return value.textValue();}
    private static long id(String field,String value){return HocBongRequestValidator.id(field,value);}
    private static void contract(HttpServletRequest request){var values=Collections.list(request.getHeaders(HttpHeaders.ACCEPT));if(values.size()!=1||!DotXetNhomDtos.MEDIA_TYPE.equals(values.getFirst()))throw HocBongFailure.invalid("Accept");}
    private static ResponseEntity.BodyBuilder response(){return ResponseEntity.ok().contentType(MediaType.parseMediaType(DotXetNhomDtos.MEDIA_TYPE)).cacheControl(CacheControl.noStore()).varyBy(HttpHeaders.ACCEPT);}
}

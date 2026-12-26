package pbl6.ctsv.hocbong.forms;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.util.*;
import java.util.function.Function;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.hocbong.access.HocBongAccess;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.validation.HocBongRequestValidator;
import pbl6.ctsv.hocbong.web.HocBongHttp;
import static pbl6.ctsv.hocbong.forms.FormDtos.*;

@RestController @ConditionalOnProperty(name="ctsv.foundation.enabled",havingValue="true")
@RequestMapping(FormController.BASE)
public class FormController {
    public static final String BASE=HocBongHttp.MANAGEMENT_BASE+"/bieu-mau";
    private final AuthAccess auth;
    private final HocBongAccess access;
    private final FormService service;
    private final HocBongHttp http;
    public FormController(AuthAccess auth,HocBongAccess access,FormService service,ObjectMapper json) {
        this.auth=auth; this.access=access; this.service=service; this.http=new HocBongHttp(json);
    }
    private <T> T run(HttpServletRequest request,Function<HocBongAccess.Actor,T> action) {
        return access.execute(HocBongHttp.caller(request,auth),null,actor -> {
            service.requireAny(actor);
            if (!Collections.list(request.getHeaders("Accept")).equals(List.of(MEDIA))) throw HocBongFailure.invalid("Accept");
            return action.apply(actor);
        });
    }
    @GetMapping public ResponseEntity<?> list(HttpServletRequest request) {
        return response(HttpStatus.OK).body(run(request,actor -> {
            var query=HocBongHttp.getQuery(request,"kind","page","size");
            var page=HocBongRequestValidator.page(HocBongHttp.parameter(query,"page"),HocBongHttp.parameter(query,"size"));
            if (page[1]>50) throw HocBongFailure.invalid("size");
            return service.list(FormSchema.kind(HocBongHttp.parameter(query,"kind")),page[0],page[1],actor);
        }));
    }
    @GetMapping("/{id}") public ResponseEntity<?> get(@PathVariable String id,HttpServletRequest request) {
        var result=run(request,actor -> { HocBongHttp.getQuery(request); return service.get(HocBongRequestValidator.id("id",id),actor); });
        return response(HttpStatus.OK).eTag(result.etag()).body(result);
    }
    @GetMapping("/lenh/{key}") public ResponseEntity<?> lookup(@PathVariable String key,HttpServletRequest request) {
        return response(HttpStatus.OK).body(run(request,actor -> {
            var query=HocBongHttp.getQuery(request,"kind");
            return service.lookup(FormSchema.kind(HocBongHttp.parameter(query,"kind")),HocBongRequestValidator.requestId(key),actor);
        }));
    }
    @PostMapping public ResponseEntity<?> create(HttpServletRequest request) {
        var result=run(request,actor -> {
            if (HocBongHttp.ifMatch(request)!=null) throw HocBongFailure.invalid("If-Match");
            var node=http.body(request);
            FormSchema.only(node,"body","kind","code","name","fields");
            var kind=FormSchema.kind(FormSchema.text(node.get("kind"),"kind",32));String name=FormSchema.text(node.get("name"),"name",200);
            if(node.has("code"))return service.create(new Create(kind,FormSchema.code(node.get("code"),"code"),name,FormSchema.fields(node.get("fields"))),HocBongHttp.requestId(request),actor);
            return service.create(new NewCreate(kind,name,FormSchema.inputFields(node.get("fields"))),HocBongHttp.requestId(request),actor);
        });
        return written(result,HttpStatus.CREATED);
    }
    @PutMapping("/{id}") public ResponseEntity<?> update(@PathVariable String id,HttpServletRequest request) {
        var result=run(request,actor -> {
            var node=http.body(request); FormSchema.only(node,"body","name","fields");
            var fields=FormSchema.inputFields(node.get("fields"));String name=FormSchema.text(node.get("name"),"name",200);
            if(fields.stream().allMatch(f->f.clientId()==null))return service.update(HocBongRequestValidator.id("id",id),new Edit(name,fields.stream().map(InputField::field).toList()),HocBongHttp.requestId(request),HocBongHttp.ifMatch(request),actor);
            return service.update(HocBongRequestValidator.id("id",id),new NewEdit(name,fields),HocBongHttp.requestId(request),HocBongHttp.ifMatch(request),actor);
        });
        return written(result,HttpStatus.OK);
    }
    @DeleteMapping("/{id}") public ResponseEntity<?> delete(@PathVariable String id,HttpServletRequest request) {
        var result=run(request,actor->{HocBongHttp.getQuery(request);return service.delete(HocBongRequestValidator.id("id",id),HocBongHttp.requestId(request),HocBongHttp.ifMatch(request),actor);});
        return response(HttpStatus.OK).eTag(result.detail().etag()).header("Idempotency-Replayed",String.valueOf(result.replayed())).body(result.detail());
    }
    @PostMapping("/{id}/phat-hanh") public ResponseEntity<?> release(@PathVariable String id,HttpServletRequest request) {
        return written(run(request,actor -> {
            FormSchema.only(http.body(request),"body");
            return service.release(HocBongRequestValidator.id("id",id),HocBongHttp.requestId(request),HocBongHttp.ifMatch(request),actor);
        }),HttpStatus.OK);
    }
    @PostMapping("/{id}/ke-thua") public ResponseEntity<?> inherit(@PathVariable String id,HttpServletRequest request) {
        return written(run(request,actor -> {
            FormSchema.only(http.body(request),"body");
            return service.inherit(HocBongRequestValidator.id("id",id),HocBongHttp.requestId(request),HocBongHttp.ifMatch(request),actor);
        }),HttpStatus.CREATED);
    }
    @PostMapping("/xem-truoc") public ResponseEntity<?> preview(HttpServletRequest request) {
        return response(HttpStatus.OK).body(run(request,actor -> {
            var node=http.body(request); FormSchema.only(node,"body","kind","fields","answers");
            return service.previewInput(FormSchema.kind(FormSchema.text(node.get("kind"),"kind",32)),FormSchema.inputFields(node.get("fields")),node.get("answers"),actor);
        }));
    }
    private static ResponseEntity<?> written(Written value,HttpStatus status) {
        return response(status).location(URI.create(BASE+"/"+value.detail().id())).eTag(value.detail().etag())
                .header("Idempotency-Replayed",String.valueOf(value.replayed())).body(value.detail());
    }
    private static ResponseEntity.BodyBuilder response(HttpStatus status) {
        return ResponseEntity.status(status).contentType(MediaType.parseMediaType(MEDIA)).cacheControl(CacheControl.noStore())
                .varyBy("Accept").header("X-Content-Type-Options","nosniff");
    }
}

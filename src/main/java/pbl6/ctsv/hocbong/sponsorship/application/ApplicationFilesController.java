package pbl6.ctsv.hocbong.sponsorship.application;

import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.function.Function;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.*;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.FoundationAccess;
import pbl6.ctsv.hocbong.access.HocBongAccess.Actor;
import pbl6.ctsv.hocbong.api.TepHocBongAccess;
import pbl6.ctsv.hocbong.files.TepHocBongService;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.validation.HocBongRequestValidator;
import pbl6.ctsv.hocbong.web.HocBongHttp;
import pbl6.ctsv.shared.files.*;
import static pbl6.ctsv.hocbong.sponsorship.application.ApplicationDtos.*;

/** Shared storage owns bytes/ledger. Online authorization is repeated after all network I/O. */
@RestController("hbttApplicationFilesController") @ConditionalOnProperty(name="ctsv.foundation.enabled",havingValue="true")
@RequestMapping(ApplicationController.BASE+"/tep")
public class ApplicationFilesController {
    private final AuthAccess auth;private final FoundationAccess identities;private final ApplicationService service;
    private final TepHocBongAccess binding;private final ObjectProvider<ManagedFiles> files;private final TransactionTemplate tx;
    public ApplicationFilesController(AuthAccess auth,FoundationAccess identities,ApplicationService service,TepHocBongAccess binding,ObjectProvider<ManagedFiles> files,PlatformTransactionManager manager){this.auth=auth;this.identities=identities;this.service=service;this.binding=binding;this.files=files;this.tx=new TransactionTemplate(manager);tx.setTimeout(10);}
    private ManagedFiles files(){var f=files.getIfAvailable();if(f==null)throw FileProblem.unavailable();return f;}
    private <T>T local(AuthAccess.Principal p,boolean write,Function<Actor,T> action){return tx.execute(s->{var i=identities.identify(p,false);var a=new Actor(i.userId(),i.studentId(),null);service.require(a,write);return action.apply(a);});}
    private AuthAccess.Principal principal(HttpServletRequest r){var p=HocBongHttp.principal(r,auth);auth.requireCtsvAccess(p,p.accountId());return p;}
    private void same(Actor a,Actor b){if(a.userId()!=b.userId()||!Objects.equals(a.studentId(),b.studentId()))throw new HocBongFailure(403,"FORBIDDEN");}
    @PostMapping public ResponseEntity<?> upload(HttpServletRequest r)throws IOException{
        var p=principal(r);var before=local(p,true,a->a);ApplicationController.accept(r,MEDIA);if(r.getQueryString()!=null)throw HocBongFailure.invalid("query");var key=HocBongHttp.requestId(r);
        var result=files().uploadEvidence(TepHocBongService.SCOPE,key,before.userId(),TepHocBongService.multipartRequest(r));
        auth.requireCtsvAccess(p,p.accountId());var file=local(p,true,a->{same(before,a);return binding.describeForStudent(a,result.file().id());});
        return ResponseEntity.status(result.replay()?200:201).cacheControl(CacheControl.noStore()).contentType(MediaType.parseMediaType(MEDIA)).header("Idempotency-Replayed",Boolean.toString(result.replay())).body(file);
    }
    @GetMapping("/lenh-tai/{key}") public ResponseEntity<?> lookup(@PathVariable String key,HttpServletRequest r){
        var p=principal(r);return ApplicationController.response().body(local(p,true,a->{ApplicationController.accept(r,MEDIA);HocBongHttp.getQuery(r);var v=files().operation(TepHocBongService.SCOPE,HocBongRequestValidator.requestId(key),a.userId());return new TepHocBongService.Lenh(v.requestId(),v.state(),v.file()==null?null:binding.describeForStudent(a,v.file().id()));}));
    }
    @GetMapping("/{id}/noi-dung") public ResponseEntity<byte[]> read(@PathVariable String id,HttpServletRequest r){
        var p=principal(r);long fileId=HocBongRequestValidator.id("fileId",id);ApplicationController.accept(r,"application/pdf");HocBongHttp.getQuery(r);
        var before=local(p,false,a->{binding.describeForStudent(a,fileId);return a;});var pdf=files().read(fileId);
        auth.requireCtsvAccess(p,p.accountId());local(p,false,a->{same(before,a);var f=binding.describeForStudent(a,fileId);if(!f.sha256().equals(pdf.sha256()))throw new HocBongFailure(502,"FILE_INTEGRITY_FAILED");return null;});
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).contentType(MediaType.APPLICATION_PDF).contentLength(pdf.bytes().length).header(HttpHeaders.CONTENT_DISPOSITION,ContentDisposition.attachment().filename(pdf.name(),StandardCharsets.UTF_8).build().toString()).body(pdf.bytes());
    }
}

package pbl6.ctsv.hocbong.kkht.thongke;

import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.hocbong.access.HocBongAccess;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.web.HocBongHttp;
import static pbl6.ctsv.hocbong.kkht.thongke.ThongKeDtos.*;

@RestController @ConditionalOnProperty(name="ctsv.foundation.enabled",havingValue="true")
@RequestMapping({HocBongHttp.MANAGEMENT_BASE+"/kkht/thong-ke",HocBongHttp.BASE+"/kkht/thong-ke"})
public final class ThongKeController {
    private final AuthAccess auth;private final HocBongAccess access;private final ThongKeService service;private final ThongKeExcel excel;
    public ThongKeController(AuthAccess auth,HocBongAccess access,ThongKeService service,ThongKeExcel excel){this.auth=auth;this.access=access;this.service=service;this.excel=excel;}
    @GetMapping("/danh-muc") public ResponseEntity<?> catalogue(HttpServletRequest r){
        var result=access.executeStatisticsRead(HocBongHttp.caller(r,auth),actor->{accept(r);var q=HocBongHttp.getQuery(r,"academicYear");return service.catalogue(ThongKeQuery.year(HocBongHttp.parameter(q,"academicYear")));});return response(result);
    }
    @GetMapping public ResponseEntity<?> report(HttpServletRequest r){
        var result=access.executeStatisticsRead(HocBongHttp.caller(r,auth),actor->{accept(r);return service.report(ThongKeQuery.parse(HocBongHttp.getQuery(r,"academicYear","semesterId","roundId","cohortId","facultyId","groupId","programmeId")));});return response(result);
    }
    @GetMapping("/trang") public ResponseEntity<?> page(HttpServletRequest r){
        return response(access.executeStatisticsRead(HocBongHttp.caller(r,auth),actor->{
            accept(r);
            var q=HocBongHttp.getQuery(r,"academicYear","semesterId","roundId","cohortId","facultyId","groupId","programmeId","page","sort","direction","revision");
            var order=new ThongKeExcel.Order(HocBongHttp.parameter(q,"sort"),HocBongHttp.parameter(q,"direction"));
            var value=HocBongHttp.parameter(q,"page");
            var revision=HocBongHttp.parameter(q,"revision");
            if(value!=null&&(!value.matches("0|[1-9][0-9]{0,4}")||Integer.parseInt(value)>50000))throw HocBongFailure.invalid("page");
            if(revision!=null&&!revision.matches("[a-zA-Z0-9_-]{43}"))throw HocBongFailure.invalid("revision");
            return service.page(ThongKeQuery.parse(q),value==null?0:Integer.parseInt(value),order,revision);
        }));
    }
    private record Export(HocBongAccess.Actor actor,Report report,ThongKeExcel.Order order){}
    @GetMapping("/chi-tiet.xlsx") public ResponseEntity<byte[]> download(HttpServletRequest r){
        var caller=HocBongHttp.caller(r,auth);
        var data=access.executeStatisticsRead(caller,actor->{
            if(!Collections.list(r.getHeaders("Accept")).equals(List.of(ThongKeExcel.MEDIA)))throw HocBongFailure.invalid("Accept");
            var q=HocBongHttp.getQuery(r,"academicYear","semesterId","roundId","cohortId","facultyId","groupId","programmeId","sort","direction");
            var order=new ThongKeExcel.Order(HocBongHttp.parameter(q,"sort"),HocBongHttp.parameter(q,"direction"));
            return new Export(actor,service.report(ThongKeQuery.parse(q)),order);
        });
        final byte[] file;try{file=excel.render(data.report(),data.order());}catch(IOException e){throw new HocBongFailure(503,"DEPENDENCY_UNAVAILABLE");}
        access.reauthorizeRead(auth,caller,data.actor(),()->true);
        return ResponseEntity.ok().contentType(MediaType.parseMediaType(ThongKeExcel.MEDIA)).cacheControl(CacheControl.noStore()).varyBy("Accept")
            .header("X-Content-Type-Options","nosniff").header(HttpHeaders.CONTENT_DISPOSITION,ContentDisposition.attachment().filename("ThongKe_KKHT_"+data.report().filters().academicYear()+".xlsx",StandardCharsets.UTF_8).build().toString()).contentLength(file.length).body(file);
    }
    private static void accept(HttpServletRequest r){if(!Collections.list(r.getHeaders("Accept")).equals(List.of(MEDIA)))throw HocBongFailure.invalid("Accept");}
    private static ResponseEntity<?> response(Object result){return ResponseEntity.ok().contentType(MediaType.parseMediaType(MEDIA)).cacheControl(CacheControl.noStore()).varyBy("Accept").header("X-Content-Type-Options","nosniff").body(result);}
}

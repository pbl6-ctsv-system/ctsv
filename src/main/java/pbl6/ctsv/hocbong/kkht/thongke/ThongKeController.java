package pbl6.ctsv.hocbong.kkht.thongke;

import jakarta.servlet.http.HttpServletRequest;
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
    private final AuthAccess auth;private final HocBongAccess access;private final ThongKeService service;
    public ThongKeController(AuthAccess auth,HocBongAccess access,ThongKeService service){this.auth=auth;this.access=access;this.service=service;}
    @GetMapping("/danh-muc") public ResponseEntity<?> catalogue(HttpServletRequest r){
        var result=access.executeStatisticsRead(HocBongHttp.caller(r,auth),actor->{accept(r);var q=HocBongHttp.getQuery(r,"academicYear");return service.catalogue(ThongKeQuery.year(HocBongHttp.parameter(q,"academicYear")));});return response(result);
    }
    @GetMapping public ResponseEntity<?> report(HttpServletRequest r){
        var result=access.executeStatisticsRead(HocBongHttp.caller(r,auth),actor->{accept(r);return service.report(ThongKeQuery.parse(HocBongHttp.getQuery(r,"academicYear","semesterId","roundId","cohortId","facultyId","groupId","programmeId")));});return response(result);
    }
    private static void accept(HttpServletRequest r){if(!Collections.list(r.getHeaders("Accept")).equals(List.of(MEDIA)))throw HocBongFailure.invalid("Accept");}
    private static ResponseEntity<?> response(Object result){return ResponseEntity.ok().contentType(MediaType.parseMediaType(MEDIA)).cacheControl(CacheControl.noStore()).varyBy("Accept").header("X-Content-Type-Options","nosniff").body(result);}
}

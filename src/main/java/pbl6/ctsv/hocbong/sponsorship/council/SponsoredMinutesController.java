package pbl6.ctsv.hocbong.sponsorship.council;
import com.fasterxml.jackson.databind.ObjectMapper;import pbl6.ctsv.auth.AuthAccess;import pbl6.ctsv.hocbong.kkht.kysobienban.*;import pbl6.ctsv.hocbong.web.HocBongHttp;import org.springframework.web.bind.annotation.*;import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
@RestController("hbttMinutesController") @ConditionalOnProperty(name="ctsv.foundation.enabled",havingValue="true") @RequestMapping(HocBongHttp.MANAGEMENT_BASE+"/tai-tro/ky-bien-ban")
public class SponsoredMinutesController extends SponsoredSigningController {
 public SponsoredMinutesController(CouncilConfiguration.Signing s,AuthAccess auth,ObjectMapper json){super(s.minutes(),auth,json,"application/vnd.ctsv.hocbong.sponsored-minutes-signing-1+json");}
}

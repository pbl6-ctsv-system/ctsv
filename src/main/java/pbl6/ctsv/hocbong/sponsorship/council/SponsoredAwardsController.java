package pbl6.ctsv.hocbong.sponsorship.council;
import com.fasterxml.jackson.databind.ObjectMapper;import pbl6.ctsv.auth.AuthAccess;import pbl6.ctsv.hocbong.web.HocBongHttp;import org.springframework.web.bind.annotation.*;import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
@RestController("hbttAwardsController") @ConditionalOnProperty(name="ctsv.foundation.enabled",havingValue="true") @RequestMapping(HocBongHttp.MANAGEMENT_BASE+"/tai-tro/ky-danh-sach")
public class SponsoredAwardsController extends SponsoredSigningController {
 public SponsoredAwardsController(CouncilConfiguration.Signing s,AuthAccess auth,ObjectMapper json){super(s.awards(),auth,json,"application/vnd.ctsv.hocbong.sponsored-awards-signing-1+json");}
}

package pbl6.ctsv.hocbong.sponsorship.review;
import com.fasterxml.jackson.databind.ObjectMapper;import jakarta.persistence.EntityManager;import java.time.Clock;
import org.springframework.context.annotation.*;import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;import org.springframework.jdbc.core.JdbcTemplate;
import pbl6.ctsv.hocbong.sponsorship.application.*;import pbl6.ctsv.hocbong.api.ThongBaoTaiTroAccess;import pbl6.ctsv.foundation.api.FoundationRoleAccess;import pbl6.ctsv.hocbong.nhatky.NhatKyHocBongWriter;
@Configuration(value="hbttReviewConfiguration",proxyBeanMethods=false) @ConditionalOnProperty(name="ctsv.foundation.enabled",havingValue="true")
public class ReviewConfiguration {
 @Bean("hbttAwardLedgerRepository") pbl6.ctsv.hocbong.sponsorship.award.AwardLedgerRepository ledger(JdbcTemplate jdbc){return new pbl6.ctsv.hocbong.sponsorship.award.AwardLedgerRepository(jdbc);}
 @Bean("hbttReviewRepository") ReviewRepository repository(EntityManager em,JdbcTemplate jdbc,ObjectMapper json){return new ReviewRepository(em,jdbc,json);}
 @Bean("hbttReviewService") ReviewService service(ReviewRepository r,ApplicationRepository a,SupplementRepository root,ApplicationService v,SupplementService s,ThongBaoTaiTroAccess n,FoundationRoleAccess roles,NhatKyHocBongWriter audit,ObjectMapper j,pbl6.ctsv.hocbong.sponsorship.award.AwardLedgerRepository ledger,SponsoredAcademicReader reader){return new ReviewService(r,a,root,v,s,n,roles,audit,j,Clock.systemUTC(),ledger,reader);}
}

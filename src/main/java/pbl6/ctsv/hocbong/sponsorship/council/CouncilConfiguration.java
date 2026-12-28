package pbl6.ctsv.hocbong.sponsorship.council;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import java.nio.file.Path;
import java.time.Clock;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.*;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.transaction.PlatformTransactionManager;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.*;
import pbl6.ctsv.hocbong.api.ThongBaoTaiTroAccess;
import pbl6.ctsv.hocbong.kkht.kysobienban.*;
import pbl6.ctsv.hocbong.nhatky.NhatKyHocBongWriter;
import pbl6.ctsv.shared.ca.*;
import pbl6.ctsv.shared.files.ManagedFiles;

@Configuration(value="hbttCouncilConfiguration",proxyBeanMethods=false) @ConditionalOnProperty(name="ctsv.foundation.enabled",havingValue="true")
public class CouncilConfiguration {
 @Bean("hbttCouncilRepository") CouncilRepository repository(JdbcTemplate jdbc,EntityManager em,ObjectMapper json){return new CouncilRepository(jdbc,em,json);}
 @Bean("hbttCouncilService") CouncilService service(CouncilRepository r,ThongBaoTaiTroAccess n,FoundationRoleAccess roles,NhatKyHocBongWriter audit,ObjectMapper json){return new CouncilService(r,n,roles,audit,json);}
 public record Signing(SponsoredSigningService minutes,SponsoredSigningService awards){}
 @Bean("hbttSigning") Signing signing(EntityManager em,JdbcTemplate jdbc,CouncilRepository councils,FoundationAccess identities,FoundationRoleAccess roles,FoundationAuthzPort authz,AuthAccess auth, pbl6.ctsv.foundation.api.SigningIdentityPort signingIdentity,Environment env,ObjectProvider<ManagedFiles> files,ObjectProvider<CaDutClient> ca,ObjectMapper json,NhatKyHocBongWriter audit,PlatformTransactionManager manager){return new Signing(engine(KyHoSoPlan.SPONSORED_MINUTES,em,jdbc,councils,identities,roles,authz,auth,signingIdentity,env,files,ca,json,audit,manager),engine(KyHoSoPlan.SPONSORED_AWARDS,em,jdbc,councils,identities,roles,authz,auth,signingIdentity,env,files,ca,json,audit,manager));}
 private SponsoredSigningService engine(KyHoSoPlan plan,EntityManager em,JdbcTemplate jdbc,CouncilRepository councils,FoundationAccess identities,FoundationRoleAccess roles,FoundationAuthzPort authz,AuthAccess auth, pbl6.ctsv.foundation.api.SigningIdentityPort signingIdentity,Environment env,ObjectProvider<ManagedFiles> files,ObjectProvider<CaDutClient> ca,ObjectMapper json,NhatKyHocBongWriter audit,PlatformTransactionManager manager){return new SponsoredSigningService(new SponsoredSigningRepository(em,jdbc,plan,councils),new KyBienBanAccess(identities,roles,authz,auth,signingIdentity,plan),new KyBienBanOptions(env),files,ca,json,audit,manager,authz);}
 @Bean("hbttSigningScheduler") @ConditionalOnProperty(name="ctsv.hocbong.signing.worker.enabled",havingValue="true",matchIfMissing=true) Scheduler scheduler(Signing signing,Environment env,ObjectMapper json){String local=System.getenv("LOCALAPPDATA");var fallback=Path.of(local==null?System.getProperty("user.home"):local,"CTSV","hocbong-signing","receipts");var checkpoint=new CaSigningCheckpoint(Path.of(env.getProperty("ctsv.hocbong.signing.checkpoint-directory",fallback.toString())),json);return new Scheduler(new KyBienBanWorker(signing.minutes(),checkpoint,Clock.systemUTC()),new KyBienBanWorker(signing.awards(),checkpoint,Clock.systemUTC()));}
 public record Scheduler(KyBienBanWorker minutes,KyBienBanWorker awards){@Scheduled(fixedDelayString="${ctsv.hocbong.signing.worker.delay-ms:5000}") public void tick(){minutes.tick();awards.tick();}}
}

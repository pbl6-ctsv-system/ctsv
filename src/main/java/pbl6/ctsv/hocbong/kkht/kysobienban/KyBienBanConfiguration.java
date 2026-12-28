package pbl6.ctsv.hocbong.kkht.kysobienban;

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
import pbl6.ctsv.hocbong.nhatky.NhatKyHocBongWriter;
import pbl6.ctsv.shared.ca.*;
import pbl6.ctsv.shared.files.ManagedFiles;

@Configuration(proxyBeanMethods=false) @ConditionalOnProperty(name="ctsv.foundation.enabled",havingValue="true")
public class KyBienBanConfiguration {
    @Bean KyBienBanRepository kyBienBanRepository(EntityManager em,JdbcTemplate jdbc,pbl6.ctsv.hocbong.kkht.hocky.service.HocKyHeThongService semesters) { return new KyBienBanRepository(em,jdbc,KyHoSoPlan.MINUTES,semesters); }
    @Bean KyBienBanOptions kyBienBanOptions(Environment env) { return new KyBienBanOptions(env); }
    @Bean KyBienBanAccess kyBienBanAccess(FoundationAccess identities,FoundationRoleAccess roles,FoundationAuthzPort authz,AuthAccess auth, pbl6.ctsv.foundation.api.SigningIdentityPort signingIdentity) { return new KyBienBanAccess(identities,roles,authz,auth,signingIdentity); }
    @Bean KyBienBanService kyBienBanService(KyBienBanRepository r,KyBienBanAccess a,KyBienBanOptions o,ObjectProvider<ManagedFiles> f,ObjectProvider<CaDutClient> ca,ObjectMapper json,NhatKyHocBongWriter audit,PlatformTransactionManager manager) {
        return new KyBienBanService(r,a,o,f,ca,json,audit,manager);
    }
    @Bean @ConditionalOnProperty(name="ctsv.hocbong.signing.worker.enabled",havingValue="true",matchIfMissing=true)
    KyBienBanWorker kyBienBanWorker(KyBienBanService s,Environment env,ObjectMapper json) {
        String local=System.getenv("LOCALAPPDATA");var fallback=Path.of(local==null?System.getProperty("user.home"):local,"CTSV","hocbong-signing","receipts");
        var root=Path.of(env.getProperty("ctsv.hocbong.signing.checkpoint-directory",fallback.toString()));
        return new KyBienBanWorker(s,new CaSigningCheckpoint(root,json),Clock.systemUTC());
    }
    @Bean @ConditionalOnProperty(name="ctsv.hocbong.signing.worker.enabled",havingValue="true",matchIfMissing=true)
    Scheduler kyBienBanScheduler(KyBienBanWorker worker) { return new Scheduler(worker); }
    public static class Scheduler {
        private final KyBienBanWorker worker;
        Scheduler(KyBienBanWorker worker) { this.worker=worker; }
        @Scheduled(fixedDelayString="${ctsv.hocbong.signing.worker.delay-ms:5000}") public void tick() { worker.tick(); }
    }
}

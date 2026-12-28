package pbl6.ctsv.hocbong.kkht.kysobienban;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import java.time.Clock;
import java.nio.file.Path;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.*;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.*;
import pbl6.ctsv.hocbong.api.PhienHoiDongAccess;
import pbl6.ctsv.hocbong.files.TepHocBongService;
import pbl6.ctsv.hocbong.tailieu.service.TaiLieuService;
import pbl6.ctsv.hocbong.nhatky.NhatKyHocBongWriter;
import pbl6.ctsv.shared.ca.*;
import pbl6.ctsv.shared.files.ManagedFiles;

@Configuration(proxyBeanMethods=false) @ConditionalOnProperty(name="ctsv.foundation.enabled",havingValue="true")
public class KyDanhSachConfiguration {
    @Bean KyDanhSachService kyDanhSachService(EntityManager em,JdbcTemplate jdbc,FoundationAccess identities,FoundationRoleAccess roles,FoundationAuthzPort authz,AuthAccess auth, pbl6.ctsv.foundation.api.SigningIdentityPort signingIdentity,
        KyBienBanOptions options,ObjectProvider<ManagedFiles> files,ObjectProvider<CaDutClient> ca,ObjectMapper json,NhatKyHocBongWriter audit,PlatformTransactionManager manager,TaiLieuService documents,TepHocBongService uploads,PhienHoiDongAccess councils,pbl6.ctsv.hocbong.kkht.hocky.service.HocKyHeThongService semesters){
        var repo=new KyBienBanRepository(em,jdbc,KyHoSoPlan.AWARDS,semesters);var access=new KyBienBanAccess(identities,roles,authz,auth,signingIdentity,KyHoSoPlan.AWARDS);
        var engine=new KyBienBanService(repo,access,options,files,ca,json,audit,manager);
        return new KyDanhSachService(engine,jdbc,documents,uploads,authz,identities,auth,councils);
    }
    @Bean @ConditionalOnProperty(name="ctsv.hocbong.signing.worker.enabled",havingValue="true",matchIfMissing=true)
    KyBienBanConfiguration.Scheduler kyDanhSachScheduler(KyDanhSachService service,Environment env,ObjectMapper json){
        String local=System.getenv("LOCALAPPDATA");var fallback=Path.of(local==null?System.getProperty("user.home"):local,"CTSV","hocbong-signing","receipts");
        return new KyBienBanConfiguration.Scheduler(new KyBienBanWorker(service.signing,new CaSigningCheckpoint(Path.of(env.getProperty("ctsv.hocbong.signing.checkpoint-directory",fallback.toString())),json),Clock.systemUTC()));
    }
}

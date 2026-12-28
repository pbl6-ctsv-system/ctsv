package pbl6.ctsv.hocbong.kkht.xet.config;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import java.util.List;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.beans.factory.annotation.Value;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.*;
import pbl6.ctsv.hocbong.api.QuyTacApDungAccess;
import pbl6.ctsv.hocbong.kkht.cauhinh.quy.config.QuyConfiguration;
import pbl6.ctsv.hocbong.kkht.cauhinh.quy.service.QuyService;
import pbl6.ctsv.hocbong.kkht.dotxet.repository.DotXetRepository;
import pbl6.ctsv.hocbong.kkht.dotxet.service.DotXetNhomService;
import pbl6.ctsv.hocbong.kkht.phamvi.service.PhamViNhomService;
import pbl6.ctsv.hocbong.kkht.xet.repository.LanXetRepository;
import pbl6.ctsv.hocbong.kkht.xet.repository.KetQuaRepository;
import pbl6.ctsv.hocbong.kkht.xet.service.*;
import pbl6.ctsv.hocbong.nhatky.NhatKyHocBongWriter;
@Configuration(proxyBeanMethods=false) @ConditionalOnProperty(name="ctsv.foundation.enabled",havingValue="true")
@Import(QuyConfiguration.class)
public class LanXetConfiguration {
 @Bean public LanXetRepository lanXetRepository(EntityManager em,JdbcTemplate jdbc){return new LanXetRepository(em,jdbc);}
 @Bean public KetQuaRepository ketQuaRepository(EntityManager em,JdbcTemplate jdbc){return new KetQuaRepository(em,jdbc);}
 @Bean public pbl6.ctsv.hocbong.kkht.xet.repository.LuaChonXuatRepository luaChonXuatRepository(EntityManager em){return new pbl6.ctsv.hocbong.kkht.xet.repository.LuaChonXuatRepository(em);}
 @Bean public KetQuaService ketQuaService(LanXetRepository runs,KetQuaRepository results,pbl6.ctsv.hocbong.kkht.xet.repository.LuaChonXuatRepository selections,DotXetRepository roots,QuyTacApDungAccess rules,KetQuaHoanTatService proofs,ObjectMapper json,NhatKyHocBongWriter audit,pbl6.ctsv.foundation.api.StudentClassSource classes){return new KetQuaService(runs,results,selections,roots,rules,proofs,json,audit,classes);}
 @Bean public HoanTatQuyTrinh hoanTatQuyTrinh(PlatformTransactionManager manager,LanXetRepository runs,KetQuaRepository results,DotXetRepository roots,DotXetNhomService rounds,QuyTacApDungAccess rules,QuyService funds,
  AuthAccess auth,FoundationAccess identities,FoundationAuthzPort authz,HocVuHocBongTheoKySource source,ObjectMapper json,NhatKyHocBongWriter audit){return new HoanTatLanXetService(manager,runs,results,roots,rounds,rules,funds,auth,identities,authz,source,json,audit);}
 @Bean public LanXetGuard lanXetGuard(LanXetRepository repo,ObjectMapper json){return new LanXetGuard(repo,json);}
 @Bean public ChinhSachThuLai chinhSachThuLai(@Value("${ctsv.hocbong.run.max-attempts:3}") int maxAttempts,
  @Value("${ctsv.hocbong.run.lease-seconds:120}") int lease,@Value("${ctsv.hocbong.run.heartbeat-seconds:30}") int heartbeat,
  @Value("${ctsv.hocbong.run.deadline-seconds:1800}") int deadline){return new ChinhSachThuLai(1,maxAttempts,lease,heartbeat,deadline);}
 @Bean public LanXetService lanXetService(LanXetRepository repo,DotXetRepository roots,DotXetNhomService rounds,QuyTacApDungAccess rules,QuyService funds,
  PhamViNhomService catalogue,HocVuHocBongTheoKySource source,ObjectMapper json,NhatKyHocBongWriter audit,List<HoanTatQuyTrinh> pipelines,ChinhSachThuLai retry,
  org.springframework.beans.factory.ObjectProvider<LanXetWorker> worker){return new LanXetService(repo,roots,rounds,rules,funds,catalogue,source,json,audit,pipelines,retry,()->{var w=worker.getIfAvailable();return w!=null&&w.sanSang();});}
 @Bean public ThucThiLanXet thucThiLanXet(PlatformTransactionManager manager,LanXetRepository repo,DotXetRepository roots,DotXetNhomService rounds,LanXetService service,
  QuyTacApDungAccess rules,QuyService funds,AuthAccess auth,FoundationAccess identities,FoundationAuthzPort authz,HocVuHocBongTheoKySource source,ObjectMapper json,NhatKyHocBongWriter audit,List<HoanTatQuyTrinh> pipelines){
  return new ThucThiLanXet(manager,repo,roots,rounds,service,rules,funds,auth,identities,authz,source,json,audit,pipelines);
 }
 @Bean
 @ConditionalOnProperty(name = "ctsv.hocbong.run.worker.enabled", havingValue = "true", matchIfMissing = true)
 public LanXetWorker lanXetWorker(ThucThiLanXet work){return new LanXetWorker(work);}
}

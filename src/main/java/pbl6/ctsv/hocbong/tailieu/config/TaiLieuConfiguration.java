package pbl6.ctsv.hocbong.tailieu.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import java.time.Clock;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.hocbong.api.TepHocBongAccess;
import pbl6.ctsv.hocbong.kkht.phamvi.repository.PhamViRepository;
import pbl6.ctsv.hocbong.kkht.xet.repository.LanXetRepository;
import pbl6.ctsv.hocbong.nhatky.NhatKyHocBongWriter;
import pbl6.ctsv.hocbong.tailieu.repository.TaiLieuRepository;
import pbl6.ctsv.hocbong.tailieu.service.TaiLieuService;
import pbl6.ctsv.shared.files.ManagedFiles;

@Configuration(proxyBeanMethods=false)
@ConditionalOnProperty(name="ctsv.foundation.enabled",havingValue="true")
public class TaiLieuConfiguration {
 @Bean TaiLieuRepository taiLieuRepository(EntityManager em,JdbcTemplate jdbc){return new TaiLieuRepository(em,jdbc);}
 @Bean TaiLieuService taiLieuService(TaiLieuRepository repo,LanXetRepository runs,PhamViRepository scopes,ObjectProvider<TepHocBongAccess> bind,ObjectProvider<ManagedFiles> files,FoundationAuthzPort authz,ObjectMapper json,NhatKyHocBongWriter audit,ObjectProvider<pbl6.ctsv.hocbong.api.PhienHoiDongAccess> councils){return new TaiLieuService(repo,runs,scopes,bind,files,authz,json,audit,Clock.systemUTC(),councils);}
}

package pbl6.ctsv.hocbong.kkht.hoidong.config;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.hocbong.api.QuyTacApDungAccess;
import pbl6.ctsv.hocbong.kkht.banxuat.service.BanXuatService;
import pbl6.ctsv.hocbong.kkht.dotxet.repository.DotXetRepository;
import pbl6.ctsv.hocbong.kkht.hoidong.repository.HoiDongRepository;
import pbl6.ctsv.hocbong.kkht.hoidong.service.HoiDongService;
import pbl6.ctsv.hocbong.kkht.xet.repository.LanXetRepository;
import pbl6.ctsv.hocbong.kkht.xet.service.KetQuaHoanTatService;
import pbl6.ctsv.hocbong.nhatky.NhatKyHocBongWriter;

@Configuration(proxyBeanMethods=false) @ConditionalOnProperty(name="ctsv.foundation.enabled",havingValue="true")
public class HoiDongConfiguration {
 @Bean HoiDongRepository hoiDongRepository(EntityManager em,JdbcTemplate jdbc,pbl6.ctsv.foundation.api.StudentClassSource classes){return new HoiDongRepository(em,jdbc,classes);}
 @Bean HoiDongService hoiDongService(HoiDongRepository repo,LanXetRepository runs,DotXetRepository rounds,QuyTacApDungAccess rules,KetQuaHoanTatService proofs,BanXuatService exports,FoundationAuthzPort authz,ObjectMapper json,NhatKyHocBongWriter audit){return new HoiDongService(repo,runs,rounds,rules,proofs,exports,authz,json,audit);}
}

package pbl6.ctsv.hocbong.kkht.hocphi.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import pbl6.ctsv.hocbong.kkht.hocphi.nhapfile.HocPhiExcelParser;
import pbl6.ctsv.hocbong.kkht.hocphi.service.DoiChieuHocPhiService;
import pbl6.ctsv.hocbong.kkht.hocphi.service.HocPhiPreviewService;
import pbl6.ctsv.hocbong.kkht.hocphi.service.HocPhiPhienService;
import pbl6.ctsv.hocbong.kkht.hocphi.repository.HocPhiPhienRepository;

/** File preview only; a finance adapter is registered only after its actual contract exists. */
@Configuration(proxyBeanMethods=false)
@ConditionalOnProperty(name="ctsv.foundation.enabled",havingValue="true")
public class HocPhiConfiguration {
    @Bean public HocPhiExcelParser hocPhiExcelParser(){return new HocPhiExcelParser();}
    @Bean public DoiChieuHocPhiService doiChieuHocPhiService(ObjectMapper json){return new DoiChieuHocPhiService(json);}
    @Bean public HocPhiPreviewService hocPhiPreviewService(ObjectMapper json){return new HocPhiPreviewService(json);}
    @Bean public HocPhiPhienRepository hocPhiPhienRepository(jakarta.persistence.EntityManager em){return new HocPhiPhienRepository(em);}
    @Bean public HocPhiPhienService hocPhiPhienService(HocPhiPhienRepository repo){return new HocPhiPhienService(repo,java.time.Clock.systemUTC());}
}

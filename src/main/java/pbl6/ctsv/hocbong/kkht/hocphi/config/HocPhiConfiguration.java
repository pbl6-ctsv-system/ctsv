package pbl6.ctsv.hocbong.kkht.hocphi.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import pbl6.ctsv.hocbong.kkht.hocphi.nhapfile.HocPhiExcelParser;
import pbl6.ctsv.hocbong.kkht.hocphi.service.DoiChieuHocPhiService;

/** File preview only; a finance adapter is registered only after its actual contract exists. */
@Configuration(proxyBeanMethods=false)
@ConditionalOnProperty(name="ctsv.foundation.enabled",havingValue="true")
public class HocPhiConfiguration {
    @Bean public HocPhiExcelParser hocPhiExcelParser(){return new HocPhiExcelParser();}
    @Bean public DoiChieuHocPhiService doiChieuHocPhiService(ObjectMapper json){return new DoiChieuHocPhiService(json);}
}

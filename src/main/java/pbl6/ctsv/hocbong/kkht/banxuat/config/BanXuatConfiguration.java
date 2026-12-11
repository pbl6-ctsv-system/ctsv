package pbl6.ctsv.hocbong.kkht.banxuat.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.*;
import pbl6.ctsv.hocbong.api.QuyTacApDungAccess;
import pbl6.ctsv.hocbong.kkht.banxuat.repository.BanXuatRepository;
import pbl6.ctsv.hocbong.kkht.banxuat.service.*;
import pbl6.ctsv.hocbong.kkht.dotxet.repository.DotXetRepository;
import pbl6.ctsv.hocbong.kkht.xet.repository.*;
import pbl6.ctsv.hocbong.kkht.xet.service.*;
import pbl6.ctsv.hocbong.nhatky.NhatKyHocBongWriter;

@Configuration(proxyBeanMethods=false) @ConditionalOnProperty(name="ctsv.foundation.enabled",havingValue="true")
public class BanXuatConfiguration {
 @Bean public BanXuatRepository banXuatRepository(EntityManager em){return new BanXuatRepository(em);}
 @Bean public BanXuatExcel banXuatExcel(){return new BanXuatExcel();}
 @Bean public BanXuatService banXuatService(BanXuatRepository exports,LanXetRepository runs,KetQuaRepository rows,KetQuaService results,KetQuaHoanTatService proofs,DotXetRepository roots,QuyTacApDungAccess rules,NhatKyHocBongWriter audit,ObjectMapper json){return new BanXuatService(exports,runs,rows,results,proofs,roots,rules,audit,json);}
}

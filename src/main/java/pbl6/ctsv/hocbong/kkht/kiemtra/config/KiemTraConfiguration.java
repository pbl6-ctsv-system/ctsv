package pbl6.ctsv.hocbong.kkht.kiemtra.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.hocbong.api.QuyTacApDungAccess;
import pbl6.ctsv.hocbong.kkht.cauhinh.nhomctdt.repository.NhomCtdtRepository;
import pbl6.ctsv.hocbong.kkht.dotxet.repository.DotXetRepository;
import pbl6.ctsv.hocbong.kkht.hoidong.repository.HoiDongRepository;
import pbl6.ctsv.hocbong.kkht.hoidong.service.HoiDongService;
import pbl6.ctsv.hocbong.kkht.kiemtra.repository.KiemTraRepository;
import pbl6.ctsv.hocbong.kkht.kiemtra.service.KiemTraService;
import pbl6.ctsv.hocbong.kkht.xet.service.*;
import pbl6.ctsv.hocbong.nhatky.NhatKyHocBongWriter;
import pbl6.ctsv.hocbong.tailieu.repository.TaiLieuRepository;
import pbl6.ctsv.hocbong.tailieu.service.TaiLieuService;

@Configuration(proxyBeanMethods=false) @ConditionalOnProperty(name="ctsv.foundation.enabled",havingValue="true")
public class KiemTraConfiguration {
    @Bean KiemTraRepository kiemTraRepository(EntityManager em, JdbcTemplate jdbc,pbl6.ctsv.hocbong.kkht.hocky.service.HocKyHeThongService semesters) { return new KiemTraRepository(em,jdbc,semesters); }
    @Bean KiemTraService kiemTraService(KiemTraRepository repo,HoiDongRepository revisions,HoiDongService council,
                                     DotXetRepository rounds,QuyTacApDungAccess rules,NhomCtdtRepository groups,
                                     TaiLieuRepository documents,TaiLieuService documentService,KetQuaHoanTatService proofs,
                                     KetQuaService automatic,FoundationAuthzPort authz,ObjectMapper json,NhatKyHocBongWriter audit) {
        return new KiemTraService(repo,revisions,council,rounds,rules,groups,documents,documentService,proofs,automatic,authz,json,audit);
    }
}

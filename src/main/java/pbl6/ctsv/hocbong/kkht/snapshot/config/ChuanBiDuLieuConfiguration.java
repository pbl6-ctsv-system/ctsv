package pbl6.ctsv.hocbong.kkht.snapshot.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import java.time.Clock;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;
import pbl6.ctsv.foundation.api.*;
import pbl6.ctsv.hocbong.access.HocBongAccess;
import pbl6.ctsv.hocbong.api.QuyTacApDungAccess;
import pbl6.ctsv.hocbong.kkht.dotxet.repository.DotXetRepository;
import pbl6.ctsv.hocbong.kkht.dotxet.service.TruyVanDotXetService;
import pbl6.ctsv.hocbong.kkht.hocvu.service.HocVuService;
import pbl6.ctsv.hocbong.kkht.hocphi.nhapfile.HocPhiExcelParser;
import pbl6.ctsv.hocbong.kkht.hocphi.service.*;
import pbl6.ctsv.hocbong.kkht.snapshot.repository.*;
import pbl6.ctsv.hocbong.kkht.snapshot.service.*;
import pbl6.ctsv.hocbong.nhatky.NhatKyHocBongWriter;

@Configuration(proxyBeanMethods=false)
@ConditionalOnProperty(name="ctsv.foundation.enabled",havingValue="true")
public class ChuanBiDuLieuConfiguration {
    @Bean public DuLieuChuanBiRepository duLieuChuanBiRepository(EntityManager em,JdbcTemplate jdbc){return new DuLieuChuanBiRepository(em,jdbc);}
    @Bean public NguCanhHocPhiService nguCanhHocPhiService(HocVuService academic,HocVuHocBongSource raw,AcademicSemesterSource semesters,SnapshotHocVuRepository repo,QuyTacApDungAccess rules,HocPhiPhienService fees,ObjectMapper json){return new NguCanhHocPhiService(academic,raw,semesters,repo,rules,fees,json);}
    @Bean public ChotDuLieuService chotDuLieuService(DotXetRepository rounds,TruyVanDotXetService query,QuyTacApDungAccess rules,SnapshotHocVuRepository snapshots,DuLieuChuanBiRepository repo,NguCanhHocPhiService context,HocPhiPreviewService preview,HocPhiPhienService fees,NhatKyHocBongWriter audit,ObjectMapper json){return new ChotDuLieuService(rounds,query,rules,snapshots,repo,context,preview,fees,audit,json,Clock.systemUTC());}
    @Bean public ChuanBiDuLieuFacade chuanBiDuLieuFacade(HocBongAccess access,NguCanhHocPhiService context,HocPhiExcelParser parser,HocPhiPreviewService preview,ChotDuLieuService writer){return new ChuanBiDuLieuFacade(access,context,parser,preview,writer);}
}

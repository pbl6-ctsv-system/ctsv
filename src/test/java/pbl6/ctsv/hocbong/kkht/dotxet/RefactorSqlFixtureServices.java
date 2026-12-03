package pbl6.ctsv.hocbong.kkht.dotxet;
import pbl6.ctsv.hocbong.api.KetQuaXetHoanTatAccess;
import pbl6.ctsv.hocbong.kkht.dotxet.config.DotXetConfiguration;
import pbl6.ctsv.hocbong.kkht.hocky.repository.HocKyRepository;
import pbl6.ctsv.hocbong.kkht.hocky.service.HocKyService;
import pbl6.ctsv.hocbong.kkht.phamvi.repository.PhamViRepository;
import pbl6.ctsv.hocbong.kkht.phamvi.service.PhamViService;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import java.time.Clock;
import org.springframework.jdbc.core.JdbcTemplate;
import pbl6.ctsv.foundation.api.ScholarshipScopeSource;
import pbl6.ctsv.foundation.repository.FoundationRepository;
import pbl6.ctsv.foundation.repository.ScholarshipScopeRepository;

/** Test composition only; caller supplies its guarded datasource/EntityManager and transaction. */
public final class RefactorSqlFixtureServices {
    /** Reconstruct a legacy pointer without upgrading its inputs; preserve the original CAS contract. */
    public static void ganPhamViLichSu(EntityManager em,JdbcTemplate jdbc,long id,byte[] version,long phamViId){
        em.flush();
        int changed=jdbc.update("UPDATE dbo.kkht_dot_xet SET pham_vi_hien_tai_id=? WHERE id=? AND phien_ban_ky_thuat=?",phamViId,id,version);
        if(changed!=1)throw new pbl6.ctsv.hocbong.exception.HocBongFailure(412,"VERSION_CONFLICT");
        em.clear();
    }
    public static PhamViService phamVi(EntityManager em,JdbcTemplate jdbc,ObjectMapper json){
        var source=new FoundationRepository(em,jdbc);
        return phamVi(em,new HocKyService(new HocKyRepository(em),source,Clock.systemUTC()),new ScholarshipScopeRepository(jdbc,source,json),new DotXetConfiguration().ketQuaXetHoanTatAccess(em,jdbc,new pbl6.ctsv.hocbong.kkht.dotxet.repository.DotXetRepository(em,jdbc),json),json);
    }
    public static PhamViService phamVi(EntityManager em,HocKyService hocKy,ScholarshipScopeSource source,KetQuaXetHoanTatAccess completed,ObjectMapper json){
        return new PhamViService(new PhamViRepository(em),hocKy,source,completed,json);
    }
    private RefactorSqlFixtureServices(){}
}

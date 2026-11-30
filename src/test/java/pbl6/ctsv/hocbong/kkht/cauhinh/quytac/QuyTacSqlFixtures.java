package pbl6.ctsv.hocbong.kkht.cauhinh.quytac;
import pbl6.ctsv.hocbong.kkht.cauhinh.quytac.dto.QuyTacDtos;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.jdbc.core.JdbcTemplate;

/** Synthetic history fixture only. Caller owns rollback; this never substitutes a production API. */
public final class QuyTacSqlFixtures {
    private QuyTacSqlFixtures(){}
    public static long bootstrap(JdbcTemplate jdbc){
        try(var in=QuyTacSqlFixtures.class.getResourceAsStream("/fixtures/hocbong/rules/bootstrap-v2.json")){
            var json=new ObjectMapper();var n=json.readTree(in);var calc=QuyTacDtos.calculation();
            String priority=json.writeValueAsString(new QuyTacDtos.Priority(calc.levelOrder(),calc.rankingOrder(),calc.fallback()));
            String tuition=json.writeValueAsString(new QuyTacDtos.TuitionBasis(calc.tuitionBasis(),calc.rounding()));
            return jdbc.queryForObject("""
                DECLARE @ids TABLE(id bigint);INSERT dbo.kkht_phien_ban_quy_tac(phien_ban,can_cu,hieu_luc_tu,dieu_kien_json,muc_abc_json,thu_tu_uu_tien_json,can_cu_hoc_phi_json,trang_thai,dinh_dang_quy_tac,so_quyet_dinh)
                OUTPUT INSERTED.id INTO @ids SELECT COALESCE(MAX(phien_ban),0)+1,N'SYN-HB-EFG bootstrap','2094-01-01',?,?,?,?,N'draft',2,N'1414/QĐ-ĐHBK' FROM dbo.kkht_phien_ban_quy_tac;SELECT id FROM @ids
                """,Long.class,n.get("conditions").toString(),n.get("levels").toString(),priority,tuition);
        }catch(java.io.IOException e){throw new AssertionError(e);}
    }
}

package pbl6.ctsv.hocbong.kkht.cauhinh.quytac;
import pbl6.ctsv.hocbong.kkht.cauhinh.quytac.dto.QuyTacDtos;
import pbl6.ctsv.hocbong.kkht.round.ScholarshipTestDatabase;

import java.nio.charset.StandardCharsets;
import java.util.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import static org.assertj.core.api.Assertions.*;

/** Real module migrations against fresh/legacy isolated schema, transactional rollback.
 * Parent Foundation/root tables are stubs. This is NOT full Flyway on a fresh database. */
class QuyTacDotXetUpgradeSqlIT {
    @ParameterizedTest @ValueSource(booleans={false,true})
    void actualScopeRuleAndInputMigrationsPreserveHistoryAndAcceptCompleteNewInputs(boolean legacy) throws Exception {
        try(var connection=ScholarshipTestDatabase.source().getConnection()){
            connection.setAutoCommit(false);
            try{
                var jdbc=new JdbcTemplate(new SingleConnectionDataSource(connection,true));String schema="hb_efg_"+UUID.randomUUID().toString().replace("-","");
                jdbc.execute("CREATE SCHEMA "+schema);
                for(String t:List.of("nguoi_dung","khoa_hoc","nganh_noi_bo","nganh_quoc_gia","chuong_trinh_dao_tao","hoc_ky")){jdbc.execute("CREATE TABLE "+schema+"."+t+"(id bigint NOT NULL PRIMARY KEY)");jdbc.execute("INSERT "+schema+"."+t+" VALUES(1),(2)");}
                jdbc.execute("CREATE TABLE "+schema+".kkht_dot_xet(id bigint NOT NULL PRIMARY KEY,nguoi_tao_id bigint NOT NULL,quy_tac_id bigint NULL)");jdbc.execute("INSERT "+schema+".kkht_dot_xet VALUES(1,1,NULL)");
                script(jdbc,"V19__hoc_bong_round_scope.sql",schema);script(jdbc,"V34__hoc_bong_rule_versions.sql",schema);
                Map<String,Object> oldRule=null;byte[] oldVersion=null;
                if(legacy){
                    var c=QuyTacFixtures.command();
                    jdbc.update("INSERT "+schema+".kkht_phien_ban_quy_tac(phien_ban,can_cu,hieu_luc_tu,dieu_kien_json,muc_abc_json,thu_tu_uu_tien_json,can_cu_hoc_phi_json,quy_tac_bang_diem_json,ty_le_suat_cuoi,cach_cap_suat_cuoi,trang_thai) VALUES(7,N'SYN legacy preserved','2094-01-01',?,?,?,?,?,0.5000000000,N'REMAINING_FUND',N'draft')",json(c.conditions()),json(c.levels()),json(c.priority()),json(c.tuitionBasis()),json(c.tiePolicy()));
                    jdbc.execute("UPDATE "+schema+".kkht_dot_xet SET quy_tac_id=1 WHERE id=1");
                    oldRule=jdbc.queryForMap("SELECT * FROM "+schema+".kkht_phien_ban_quy_tac");oldVersion=(byte[])oldRule.remove("phien_ban_ky_thuat");
                    assertThat(oldRule.get("da_su_dung_luc")).isNotNull();
                }
                for(String name:List.of("V41__hoc_bong_scope_formats.sql","V42__hoc_bong_programme_scope.sql","V43__hoc_bong_rule_decision_formats.sql","V44__hoc_bong_round_input_configuration.sql","V45__hoc_bong_rule_immutability_error_classification.sql","V46__hoc_bong_round_policy_readiness_guard.sql"))script(jdbc,name,schema);
                if(legacy){var after=jdbc.queryForMap("SELECT * FROM "+schema+".kkht_phien_ban_quy_tac WHERE id=1");assertThat((byte[])after.remove("phien_ban_ky_thuat")).isEqualTo(oldVersion);assertThat(after).containsAllEntriesOf(oldRule).containsEntry("dinh_dang_quy_tac",(short)1).containsEntry("so_quyet_dinh",null);}
                var root=jdbc.queryForMap("SELECT phien_ban_dau_vao,ap_dung_dieu_kien_tot_nghiep,loc_loai_ctdt FROM "+schema+".kkht_dot_xet");assertThat(root).containsEntry("phien_ban_dau_vao",0).containsEntry("ap_dung_dieu_kien_tot_nghiep",null).containsEntry("loc_loai_ctdt",null);
                var n=QuyTacFixtures.bodyV2();var calc=QuyTacDtos.calculation();
                jdbc.update("INSERT "+schema+".kkht_phien_ban_quy_tac(phien_ban,can_cu,hieu_luc_tu,dieu_kien_json,muc_abc_json,thu_tu_uu_tien_json,can_cu_hoc_phi_json,trang_thai,dinh_dang_quy_tac,so_quyet_dinh) VALUES(8,N'SYN programme policy','2094-01-01',?,?,?,?,N'draft',2,N'1414/QĐ-ĐHBK')",n.get("conditions").toString(),n.get("levels").toString(),json(new QuyTacDtos.Priority(calc.levelOrder(),calc.rankingOrder(),calc.fallback())),json(new QuyTacDtos.TuitionBasis(calc.tuitionBasis(),calc.rounding())));
                long policy=jdbc.queryForObject("SELECT id FROM "+schema+".kkht_phien_ban_quy_tac WHERE dinh_dang_quy_tac=2",Long.class);
                jdbc.execute("INSERT "+schema+".kkht_pham_vi_dot(dot_xet_id,phien_ban,cach_chon,phien_nguon,phien_thanh_vien_nguon,tao_boi,tao_luc,dinh_dang_pham_vi) VALUES(1,1,N'all','"+"A".repeat(43)+"','"+"B".repeat(42)+"A',1,'2094-01-01T00:00:00+00:00',3)");
                jdbc.execute("INSERT "+schema+".kkht_nhom_pham_vi(pham_vi_id,nganh_quoc_gia_id,chuong_trinh_dao_tao_id,so_sv_nguon,dinh_dang_pham_vi,hoc_ky_bat_dau_ctdt_id,ma_ky_bat_dau_ctdt_snapshot) VALUES(1,1,1,2,3,1,'2510')");
                jdbc.update("UPDATE "+schema+".kkht_dot_xet SET quy_tac_id=?,pham_vi_hien_tai_id=1,ap_dung_dieu_kien_tot_nghiep=0,loc_loai_ctdt=N'KHONG_LOC',phien_ban_dau_vao=1 WHERE id=1",policy);
                assertThat(jdbc.queryForObject("SELECT trang_thai FROM "+schema+".kkht_phien_ban_quy_tac WHERE id=?",String.class,policy)).isEqualTo("used");
                if(legacy)assertThat(jdbc.queryForObject("SELECT CONVERT(nvarchar(max),dieu_kien_json) FROM "+schema+".kkht_phien_ban_quy_tac WHERE id=1",String.class)).isEqualTo(oldRule.get("dieu_kien_json"));
            }finally{connection.rollback();}
        }
    }
    private String json(Object value) throws Exception{return QuyTacFixtures.JSON.writeValueAsString(value);}
    private void script(JdbcTemplate jdbc,String file,String schema) throws Exception {
        try(var input=getClass().getResourceAsStream("/db/migration/"+file)){assertThat(input).as(file).isNotNull();String sql=new String(input.readAllBytes(),StandardCharsets.UTF_8).replace("dbo.",schema+".");for(String batch:sql.split("(?im)^\\s*GO\\s*$"))if(!batch.isBlank())jdbc.execute(batch);}
    }
}

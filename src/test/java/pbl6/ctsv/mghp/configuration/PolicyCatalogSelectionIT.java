package pbl6.ctsv.mghp.configuration;

import org.junit.jupiter.api.Test;
import pbl6.ctsv.mghp.HandlerException.ConfigFailure;
import pbl6.ctsv.mghp.repository.configuration.ConfigurationRepository;
import pbl6.ctsv.mghp.repository.configuration.PolicyCatalogRepository;


import org.junit.jupiter.api.condition.EnabledIfSystemProperty;import org.springframework.jdbc.core.JdbcTemplate;import com.fasterxml.jackson.databind.ObjectMapper;import java.util.UUID;import static org.assertj.core.api.Assertions.*;
@EnabledIfSystemProperty(named="policy.crud.test.enabled",matches="true")
class PolicyCatalogSelectionIT {
 @Test void legacyIncompleteRevisionIsNotSelectableByDirectRoundCommand()throws Exception{
  var j=new JdbcTemplate(PolicyCatalogDatabase.migrate());String code="SYN-UNREADY-"+UUID.randomUUID();
  long root=j.queryForObject("INSERT dbo.mghp_chinh_sach(ma,ten,dang_hoat_dong) VALUES(?,N'SYNTHETIC legacy incomplete',1);SELECT CAST(SCOPE_IDENTITY() AS bigint)",Long.class,code);
  j.update("INSERT dbo.mghp_policy_catalog_root(policy_id,rule_code,next_business_number,next_physical_number) VALUES(?,N'STANDARD',2,2)",root);
  long physical=j.queryForObject("INSERT dbo.mghp_phien_ban_chinh_sach(chinh_sach_id,phien_ban,ten_tai_thoi_diem_chot,ty_le_giam,ma_pham_vi,trang_thai) VALUES(?,1,N'SYNTHETIC incomplete',0.5,N'hoc_phi_chuong_trinh_chinh',N'draft');SELECT CAST(SCOPE_IDENTITY() AS bigint)",Long.class,root);
  long config=j.queryForObject("INSERT dbo.mghp_policy_version_config(policy_id,business_number,current_physical_id,content_revision,active) VALUES(?,1,?,1,1);SELECT CAST(SCOPE_IDENTITY() AS bigint)",Long.class,root,physical);
  j.update("INSERT dbo.mghp_policy_content_revision(physical_id,configuration_id,content_revision,code_snapshot,rule_code_snapshot) VALUES(?,?,1,?,N'STANDARD')",physical,config,code);
  var repo=new PolicyCatalogRepository(new ConfigurationRepository(j,new ObjectMapper(),null));
  assertThatThrownBy(()->repo.requireCurrent(physical)).isInstanceOf(ConfigFailure.class).hasFieldOrPropertyWithValue("code","POLICY_NOT_READY");
 }
}

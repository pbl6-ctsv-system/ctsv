package pbl6.ctsv.mghp.configuration;
import org.junit.jupiter.api.Test;import org.junit.jupiter.api.condition.EnabledIfSystemProperty;import org.springframework.jdbc.core.JdbcTemplate;import static org.assertj.core.api.Assertions.*;
@EnabledIfSystemProperty(named="policy.crud.test.enabled",matches="true")
class PolicyCatalogMigrationIT {
 @Test void managementDefinitionsBackfilledAndHistoricalVersionsKept()throws Exception {
  var j=new JdbcTemplate(PolicyCatalogDatabase.migrate());
  assertThat(j.queryForObject("SELECT COUNT(*) FROM dbo.mghp_policy_catalog_root",Integer.class)).isGreaterThanOrEqualTo(9);
  assertThat(j.queryForObject("SELECT COUNT(*) FROM dbo.mghp_phien_ban_chinh_sach p LEFT JOIN dbo.mghp_policy_content_revision r ON r.physical_id=p.id WHERE r.physical_id IS NULL",Integer.class)).isZero();
  assertThat(j.queryForObject("SELECT COUNT(*) FROM sys.triggers WHERE is_disabled=1 AND parent_id=OBJECT_ID(N'dbo.mghp_phien_ban_chinh_sach')",Integer.class)).isZero();
 }
}

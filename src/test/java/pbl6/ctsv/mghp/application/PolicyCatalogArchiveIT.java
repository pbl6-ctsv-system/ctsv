package pbl6.ctsv.mghp.application;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import pbl6.ctsv.mghp.repository.intake.IntakeRepository;
import pbl6.ctsv.mghp.repository.round.RoundArchiveRepository;
import pbl6.ctsv.mghp.service.evaluation.BenefitService;


import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import static org.assertj.core.api.Assertions.*;
/** Executes the actual archive projections on SQL Server, including the no-data case. */
@EnabledIfSystemProperty(named="policy.crud.test.enabled",matches="true")
class PolicyCatalogArchiveIT {
 @Test void physicalPolicySnapshotQueryBindsTheVersionAlias()throws Exception{
  var repo=new RoundArchiveRepository(new IntakeRepository(new JdbcTemplate(pbl6.ctsv.mghp.configuration.PolicyCatalogDatabase.migrate())));
  assertThat(repo.policies(Long.MAX_VALUE)).isEmpty();
 }
 @Test void historicalApplicationProjectionStillCompilesWithSnapshotCode()throws Exception{
  var repo=new RoundArchiveRepository(new IntakeRepository(new JdbcTemplate(pbl6.ctsv.mghp.configuration.PolicyCatalogDatabase.migrate())));
  assertThat(repo.cases(Long.MAX_VALUE,null)).isEmpty();
 }
 @Test void benefitReviewAcceptsCustomDisplayCodeAndReturnsTheAvailableCodes()throws Exception{
  var jdbc=new JdbcTemplate(pbl6.ctsv.mghp.configuration.PolicyCatalogDatabase.migrate());
  Long semester=jdbc.queryForObject("SELECT MIN(id) FROM dbo.hoc_ky",Long.class);
  if(semester==null)semester=jdbc.queryForObject("INSERT dbo.hoc_ky(ma,ten) VALUES(N'POL-CODE-SYNTHETIC',N'SYNTHETIC filter semester'); SELECT CAST(SCOPE_IDENTITY() AS bigint)",Long.class);
  var service=new BenefitService(null, null, new IntakeRepository(jdbc), null, null);
  var result=(java.util.Map<?,?>)service.review(semester,"CUSTOM-POLICY",0,20);
  assertThat(result.get("policyCodes")).isInstanceOf(java.util.List.class);
 }
}


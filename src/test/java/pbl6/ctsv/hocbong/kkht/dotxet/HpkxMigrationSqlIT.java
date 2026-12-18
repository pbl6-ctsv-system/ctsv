package pbl6.ctsv.hocbong.kkht.dotxet;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Path;
import java.util.*;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.assertj.core.api.Assertions.*;

/** Explicit TEST upgrade only. No DEV, reset, repair, clean or database creation. */
class HpkxMigrationSqlIT {
 @Test void upgrade108To109PreservesEveryScholarshipRowAndHistory()throws Exception{
  if(!Boolean.getBoolean("hocbong.hpkx.test.enabled"))throw new IllegalStateException("Explicit HPKX migration TEST opt-in required");
  var ds=Nctdt07TestDatabase.source(Nctdt07TestDatabase.Target.UPGRADE);var j=new JdbcTemplate(ds);
  var tables=j.queryForList("SELECT name FROM sys.tables WHERE name LIKE 'hb[_]%' OR name LIKE 'kkht[_]%' ORDER BY name",String.class);
  var before=Nctdt08MigrationSqlIT.fingerprints(j,tables);
  String history=j.queryForObject("SELECT (SELECT * FROM dbo.flyway_schema_history WHERE TRY_CONVERT(int,version)<=108 ORDER BY installed_rank FOR JSON PATH,INCLUDE_NULL_VALUES)",String.class);
  int current=j.queryForObject("SELECT MAX(TRY_CONVERT(int,version)) FROM dbo.flyway_schema_history WHERE success=1",Integer.class);
  assertThat(current).isIn(108,109);
  // Re-run after rollback suites against the original pre-upgrade gold, when present in this workspace.
  var gold=Path.of("target/hpkx-upgrade-preservation.json");
  if(current==109&&java.nio.file.Files.exists(gold)){
   var saved=new ObjectMapper().readTree(gold.toFile());
   assertThat(saved.path("database").asText()).isEqualTo(Nctdt07TestDatabase.name(Nctdt07TestDatabase.Target.UPGRADE));
   com.fasterxml.jackson.databind.JsonNode capturedRows=new ObjectMapper().valueToTree(before);
   assertThat(capturedRows).isEqualTo(saved.path("rows"));assertThat(history).isEqualTo(saved.path("history108").asText());
  }
  if(current==108){
   String backup=Nctdt07UpgradeSqlIT.backup(ds);
   new ObjectMapper().writeValue(Path.of("target/hpkx-upgrade-preservation.json").toFile(),Map.of("database",Nctdt07TestDatabase.name(Nctdt07TestDatabase.Target.UPGRADE),"backup",backup,"rows",before,"history108",history));
   Flyway.configure().dataSource(ds).target("109").cleanDisabled(true).baselineOnMigrate(false).load().migrate();
  }
  Flyway.configure().dataSource(ds).cleanDisabled(true).load().validate();
  assertThat(Nctdt08MigrationSqlIT.fingerprints(j,tables)).isEqualTo(before);
  assertThat(j.queryForObject("SELECT (SELECT * FROM dbo.flyway_schema_history WHERE TRY_CONVERT(int,version)<=108 ORDER BY installed_rank FOR JSON PATH,INCLUDE_NULL_VALUES)",String.class)).isEqualTo(history);
  assertThat(j.queryForObject("SELECT COUNT(*) FROM dbo.flyway_schema_history WHERE success=1 AND TRY_CONVERT(int,version) BETWEEN 1 AND 109",Integer.class)).isEqualTo(109);
  assertThat(j.queryForObject("SELECT COUNT(*) FROM sys.foreign_keys WHERE is_disabled=1 OR is_not_trusted=1",Integer.class)).isZero();
  assertThat(j.queryForObject("SELECT COUNT(*) FROM sys.check_constraints WHERE is_disabled=1 OR is_not_trusted=1",Integer.class)).isZero();
  for(String budget:List.of("0","0.000000000001","-0.000000000001","10.125","-10.125","99999999999999999999999999.999999999999","-99999999999999999999999999.999999999999"))
   for(String total:List.of("0","1","10","9999999999999999999","99999999999999999999999999999999999999")){
    String expected=new java.math.BigDecimal(budget).subtract(new java.math.BigDecimal(total)).stripTrailingZeros().toPlainString();
    assertThat(j.queryForObject("SELECT dbo.fn_hpkx_remaining(CONVERT(decimal(38,12),?),CONVERT(decimal(38,0),?))",String.class,budget,total)).as("budget=%s total=%s",budget,total).isEqualTo(expected);
   }
  System.out.println("HPKX_UPGRADE: preserved "+tables.size()+" scholarship tables and complete history <=108; TEST only");
 }
}

package pbl6.ctsv.hocbong.kkht.dotxet;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.*;
import java.util.*;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.assertj.core.api.Assertions.*;
/** Owner-authorized TEST upgrade only; no DEV, clean/reset, repair or database creation. */
class OpeningBalanceMigrationSqlIT {
 @Test void upgrade111To111PreservesRowsAndHistoricalChecksums()throws Exception{
  if(!Boolean.getBoolean("hocbong.opening.balance.test.enabled"))throw new IllegalStateException("Explicit opening-balance TEST opt-in required");
  var ds=Nctdt07TestDatabase.source(Nctdt07TestDatabase.Target.UPGRADE);var j=new JdbcTemplate(ds);
  var tables=j.queryForList("SELECT name FROM sys.tables WHERE name LIKE 'hb[_]%' OR name LIKE 'kkht[_]%' ORDER BY name",String.class);
  var before=Nctdt08MigrationSqlIT.fingerprints(j,tables);String history=history(j);
  int current=j.queryForObject("SELECT MAX(TRY_CONVERT(int,version)) FROM dbo.flyway_schema_history WHERE success=1",Integer.class);assertThat(current).isIn(110,111);
  var gold=Path.of("target/opening-balance-preservation.json");var json=new ObjectMapper();
  if(current==110){String backup=Nctdt07UpgradeSqlIT.backup(ds);json.writeValue(gold.toFile(),Map.of("database",Nctdt07TestDatabase.name(Nctdt07TestDatabase.Target.UPGRADE),"backup",backup,"rows",before,"history110",history));
   Flyway.configure().dataSource(ds).target("111").cleanDisabled(true).baselineOnMigrate(false).load().migrate();
  }else if(Files.exists(gold)){var saved=json.readTree(gold.toFile());assertThat(saved.path("database").asText()).isEqualTo(Nctdt07TestDatabase.name(Nctdt07TestDatabase.Target.UPGRADE));com.fasterxml.jackson.databind.JsonNode rows=json.valueToTree(before);assertThat(rows).isEqualTo(saved.path("rows"));assertThat(history).isEqualTo(saved.path("history110").asText());}
  Flyway.configure().dataSource(ds).cleanDisabled(true).load().validate();
  assertThat(Nctdt08MigrationSqlIT.fingerprints(j,tables)).isEqualTo(before);assertThat(history(j)).isEqualTo(history);
  assertThat(j.queryForObject("SELECT COUNT(*) FROM dbo.flyway_schema_history WHERE success=1 AND TRY_CONVERT(int,version) BETWEEN 1 AND 111",Integer.class)).isEqualTo(111);
  assertThat(j.queryForObject("SELECT COUNT(*) FROM sys.foreign_keys WHERE is_disabled=1 OR is_not_trusted=1",Integer.class)).isZero();
  assertThat(j.queryForObject("SELECT COUNT(*) FROM sys.check_constraints WHERE is_disabled=1 OR is_not_trusted=1",Integer.class)).isZero();
  System.out.println("OPENING_BALANCE_UPGRADE: preserved "+tables.size()+" scholarship tables and history <=110; TEST only");
 }
 private static String history(JdbcTemplate j){return j.queryForObject("SELECT (SELECT * FROM dbo.flyway_schema_history WHERE TRY_CONVERT(int,version)<=110 ORDER BY installed_rank FOR JSON PATH,INCLUDE_NULL_VALUES)",String.class);}
}

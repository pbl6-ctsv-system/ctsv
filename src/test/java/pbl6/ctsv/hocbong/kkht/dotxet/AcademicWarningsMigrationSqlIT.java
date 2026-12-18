package pbl6.ctsv.hocbong.kkht.dotxet;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.*;
import java.util.*;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.assertj.core.api.Assertions.*;
/** Owner-authorized TEST upgrade only; no DEV, clean/reset, repair or database creation. */
class AcademicWarningsMigrationSqlIT {
 @Test void upgrade109To110PreservesRowsAndHistoricalChecksums()throws Exception{
  if(!Boolean.getBoolean("hocbong.academic.warnings.test.enabled"))throw new IllegalStateException("Explicit academic-warnings TEST opt-in required");
  var ds=Nctdt07TestDatabase.source(Nctdt07TestDatabase.Target.UPGRADE);var j=new JdbcTemplate(ds);
  var tables=j.queryForList("SELECT name FROM sys.tables WHERE name LIKE 'hb[_]%' OR name LIKE 'kkht[_]%' ORDER BY name",String.class);
  var before=Nctdt08MigrationSqlIT.fingerprints(j,tables);String history=history(j);
  int current=j.queryForObject("SELECT MAX(TRY_CONVERT(int,version)) FROM dbo.flyway_schema_history WHERE success=1",Integer.class);assertThat(current).isIn(109,110);
  var gold=Path.of("target/academic-warnings-preservation.json");var json=new ObjectMapper();
  if(current==109){String backup=Nctdt07UpgradeSqlIT.backup(ds);json.writeValue(gold.toFile(),Map.of("database",Nctdt07TestDatabase.name(Nctdt07TestDatabase.Target.UPGRADE),"backup",backup,"rows",before,"history109",history));
   Flyway.configure().dataSource(ds).target("110").cleanDisabled(true).baselineOnMigrate(false).load().migrate();
  }else if(Files.exists(gold)){var saved=json.readTree(gold.toFile());assertThat(saved.path("database").asText()).isEqualTo(Nctdt07TestDatabase.name(Nctdt07TestDatabase.Target.UPGRADE));com.fasterxml.jackson.databind.JsonNode rows=json.valueToTree(before);assertThat(rows).isEqualTo(saved.path("rows"));assertThat(history).isEqualTo(saved.path("history109").asText());}
  Flyway.configure().dataSource(ds).cleanDisabled(true).load().validate();
  assertThat(Nctdt08MigrationSqlIT.fingerprints(j,tables)).isEqualTo(before);assertThat(history(j)).isEqualTo(history);
  assertThat(j.queryForObject("SELECT COUNT(*) FROM dbo.flyway_schema_history WHERE success=1 AND TRY_CONVERT(int,version) BETWEEN 1 AND 110",Integer.class)).isEqualTo(110);
  assertThat(j.queryForObject("SELECT COUNT(*) FROM sys.foreign_keys WHERE is_disabled=1 OR is_not_trusted=1",Integer.class)).isZero();
  assertThat(j.queryForObject("SELECT COUNT(*) FROM sys.check_constraints WHERE is_disabled=1 OR is_not_trusted=1",Integer.class)).isZero();
  System.out.println("ACADEMIC_WARNINGS_UPGRADE: preserved "+tables.size()+" scholarship tables and history <=109; TEST only");
 }
 private static String history(JdbcTemplate j){return j.queryForObject("SELECT (SELECT * FROM dbo.flyway_schema_history WHERE TRY_CONVERT(int,version)<=109 ORDER BY installed_rank FOR JSON PATH,INCLUDE_NULL_VALUES)",String.class);}
}

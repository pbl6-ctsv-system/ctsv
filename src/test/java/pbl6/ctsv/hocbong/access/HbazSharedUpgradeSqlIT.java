package pbl6.ctsv.hocbong.access;
import java.util.*;
import java.nio.file.*;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import com.fasterxml.jackson.databind.ObjectMapper;
import pbl6.ctsv.hocbong.kkht.round.ScholarshipTestDatabase;
import static org.assertj.core.api.Assertions.*;
/** One-time reviewed main V83-86 upgrade after HBAZ was already installed as V87. Fixed guarded TEST only. */
class HbazSharedUpgradeSqlIT {
 @Test void appliesOnlyMissingReviewedMainMigrationsPreservingHbHistoryAndSourceFacts()throws Exception{
  if(!Boolean.getBoolean("hocbong.hbaz.shared.upgrade.enabled"))throw new IllegalStateException("Explicit reviewed main-upgrade flag required");
  var backup=new ObjectMapper().readTree(Files.readString(Path.of("target/hbaz-shared-upgrade-test-backup.json")));
  assertThat(backup.path("Database").asText()).isEqualTo("ctsv_hocbong_test");assertThat(backup.path("Verify").asText()).isEqualTo("PASS");
  var source=ScholarshipTestDatabase.source();var j=new JdbcTemplate(source);
  var history=j.queryForList("SELECT * FROM dbo.flyway_schema_history ORDER BY installed_rank");int rank=j.queryForObject("SELECT MAX(installed_rank) FROM dbo.flyway_schema_history",Integer.class);
  assertThat(j.queryForObject("SELECT checksum FROM dbo.flyway_schema_history WHERE version='87' AND script=N'V87__hoc_bong_authz_integration.sql' AND success=1",Integer.class)).isEqualTo(2114576444);
  var preserved=new LinkedHashMap<String,List<Map<String,Object>>>();
  for(String table:List.of("nguoi_dung","phan_quyen_nguoi_dung","kkht_dot_xet","kkht_pham_vi_dot","kkht_nhom_pham_vi","kkht_phien_ban_quy_tac","kkht_nhom_quy","kkht_phien_quy","kkht_lan_xet","kkht_ket_qua_xet","kkht_kiem_tra_dieu_kien","kkht_lua_chon_xuat","hb_ban_xuat","hb_nhat_ky","sinh_vien","du_lieu_hoc_vu_dong_bo","diem_ky_hoc","hoc_phi_sinh_vien_ky"))preserved.put(table,j.queryForList("SELECT * FROM dbo.["+table+"] ORDER BY id"));
  for(String table:List.of("tien_do_sinh_vien","diem_mien"))if(j.queryForObject("SELECT OBJECT_ID(?)",Long.class,"dbo."+table)!=null)assertThat(j.queryForObject("SELECT COUNT_BIG(*) FROM dbo.["+table+"]",Long.class)).as("Retired source tables must be empty before reviewed DROP").isZero();
  var f=Flyway.configure().dataSource(source).cleanDisabled(true).baselineOnMigrate(false).outOfOrder(true).load();var pending=Arrays.stream(f.info().pending()).map(m->m.getVersion().toString()).collect(java.util.stream.Collectors.toSet());
  assertThat(pending).isSubsetOf(Set.of("83","84","85","86"));var result=f.migrate();assertThat(result.success).isTrue();assertThat(result.migrationsExecuted).isEqualTo(pending.size());f.validate();
  assertThat(j.queryForList("SELECT * FROM dbo.flyway_schema_history WHERE installed_rank<=? ORDER BY installed_rank",rank)).usingRecursiveComparison().isEqualTo(history);
  preserved.forEach((table,rows)->assertThat(j.queryForList("SELECT * FROM dbo.["+table+"] ORDER BY id")).as(table+" unchanged by shared upgrade").usingRecursiveComparison().isEqualTo(rows));
 }
}

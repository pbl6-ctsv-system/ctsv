package pbl6.ctsv.hocbong.kkht.dotxet;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Path;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.assertj.core.api.Assertions.*;

/** Real SQL only on guarded TEST databases. Retains existing upgrade rows; fresh DB is owner-provisioned. */
class Nctdt08MigrationSqlIT {
 @Test void freshChainAndTrustedConstraints()throws Exception{
  var j=new JdbcTemplate(Nctdt08TestDatabase.migrate());
  assertThat(j.queryForObject("SELECT COUNT(*) FROM dbo.flyway_schema_history WHERE success=1 AND TRY_CONVERT(int,version) BETWEEN 1 AND 108",Integer.class)).isEqualTo(108);
  assertThat(j.queryForObject("SELECT is_nullable FROM sys.columns WHERE object_id=OBJECT_ID('dbo.hb_nhom_ctdt') AND name='nganh_quoc_gia_id'",Boolean.class)).isTrue();
  assertThat(j.queryForObject("SELECT COUNT(*) FROM sys.foreign_keys WHERE is_disabled=1 OR is_not_trusted=1",Integer.class)).isZero();
  assertThat(j.queryForObject("SELECT COUNT(*) FROM sys.check_constraints WHERE is_disabled=1 OR is_not_trusted=1",Integer.class)).isZero();
  for(String value:List.of("2024","2024-08-21","2024-02-29"))assertThat(j.queryForObject("SELECT dbo.fn_hb_programme_start_year(?)",Integer.class,value)).isEqualTo(2024);
  for(String value:List.of("2024-02-30","2023-02-29","2024-13-01","2024-8-21","24","2024-08-21junk",""))assertThat(j.queryForObject("SELECT dbo.fn_hb_programme_start_year(?)",Integer.class,value)).isNull();
 }
 @Test void upgradePreservesExistingHistoryAndPriorFlywayRows()throws Exception{
  var ds=Nctdt07TestDatabase.migrate(Nctdt07TestDatabase.Target.UPGRADE,"107");var j=new JdbcTemplate(ds);
  var tables=j.queryForList("SELECT name FROM sys.tables WHERE (name LIKE 'hb[_]%' OR name LIKE 'kkht[_]%') AND name<>'hb_nhom_ctdt' ORDER BY name",String.class);
  var before=fingerprints(j,tables);String history=history(j),groups=groups(j);
  String backup=Nctdt07UpgradeSqlIT.backup(ds);
  new ObjectMapper().writeValue(Path.of("target/nctdt08-upgrade-preservation.json").toFile(),Map.of("backup",backup,"fingerprints",before,"groups",groups,"history107",history));
  Nctdt07TestDatabase.migrate(Nctdt07TestDatabase.Target.UPGRADE,"108");
  assertThat(fingerprints(j,tables)).isEqualTo(before);assertThat(groups(j)).isEqualTo(groups);assertThat(history(j)).isEqualTo(history);
  assertThat(j.queryForObject("SELECT COUNT(*) FROM dbo.hb_nhom_ctdt g WHERE g.da_xoa=0 AND EXISTS(SELECT 1 FROM dbo.kkht_nhom_pham_vi s WHERE s.nhom_ctdt_id=g.id) AND (SELECT COUNT(DISTINCT s.don_vi_id) FROM dbo.kkht_nhom_pham_vi s WHERE s.nhom_ctdt_id=g.id)=1 AND NOT EXISTS(SELECT 1 FROM dbo.kkht_nhom_pham_vi s WHERE s.nhom_ctdt_id=g.id AND s.don_vi_id=g.don_vi_id)",Integer.class)).isZero();
  System.out.println("NCTDT08_UPGRADE: immutable tables="+tables.size()+", groups="+j.queryForObject("SELECT COUNT(*) FROM dbo.hb_nhom_ctdt",Integer.class)+", backup="+backup);
 }
 static Map<String,String> fingerprints(JdbcTemplate j,List<String> tables)throws Exception{
  var result=new TreeMap<String,String>();for(String table:tables){
   String order=j.queryForObject("SELECT COUNT(*) FROM sys.columns WHERE object_id=OBJECT_ID(?) AND name='id'",Integer.class,"dbo."+table)>0?" ORDER BY id":"";
   String json=j.queryForObject("SELECT COALESCE((SELECT * FROM dbo.["+table+"]"+order+" FOR JSON PATH,INCLUDE_NULL_VALUES),N'[]')",String.class);
   result.put(table,HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(json.getBytes(StandardCharsets.UTF_8))));
  }return result;
 }
 static String history(JdbcTemplate j){return j.queryForObject("SELECT COALESCE((SELECT * FROM dbo.flyway_schema_history WHERE TRY_CONVERT(int,version)<=107 ORDER BY installed_rank FOR JSON PATH,INCLUDE_NULL_VALUES),N'[]')",String.class);}
 static String groups(JdbcTemplate j){return j.queryForObject("SELECT COALESCE((SELECT id,ten,khoa_hoc_id,nganh_quoc_gia_id,phien_thanh_vien,da_xoa,khoa_thanh_vien_luc,nguoi_tao_id,tao_luc,sua_luc,request_id,request_hash FROM dbo.hb_nhom_ctdt ORDER BY id FOR JSON PATH,INCLUDE_NULL_VALUES),N'[]')",String.class);}
}

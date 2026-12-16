package pbl6.ctsv.hocbong.kkht.dotxet;

import java.util.*;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import pbl6.ctsv.hocbong.kkht.round.ScholarshipTestDatabase;
import static org.assertj.core.api.Assertions.*;

/** Guarded upgrade on the existing HB test DB. No fixtures, data edits, history repair or reset. */
class HocPhiTachUpgradeSqlIT {
 @Test void additiveMigrationPreservesExistingDataAndFlywayPrefix()throws Exception{
  var ds=Boolean.getBoolean("hocbong.nctdt07.test.enabled")
      ? Nctdt07TestDatabase.source(Nctdt07TestDatabase.Target.FRESH) : ScholarshipTestDatabase.source();
  var jdbc=new JdbcTemplate(ds);
  var history=jdbc.queryForList("SELECT installed_rank,version,description,type,script,checksum,installed_by,installed_on,execution_time,success FROM dbo.flyway_schema_history ORDER BY installed_rank");
  var tables=List.of("hoc_phi_sinh_vien_ky","kkht_ket_qua_xet","kkht_lan_xet","kkht_lua_chon_xuat","hb_ban_xuat","nguoi_dung","auth_account","hb_nhat_ky");
  var before=new HashMap<String,String>();
  for(String table:tables)if(jdbc.queryForObject("SELECT OBJECT_ID(?)",Integer.class,"dbo."+table)!=null)
   before.put(table,jdbc.queryForObject("SELECT CONVERT(varchar(64),HASHBYTES('SHA2_256',(SELECT * FROM dbo."+table+" ORDER BY 1 FOR JSON PATH)),2)",String.class));
  var flyway=Flyway.configure().dataSource(ds).cleanDisabled(true).baselineOnMigrate(false).load();flyway.migrate();flyway.validate();
  for(var entry:before.entrySet())assertThat(jdbc.queryForObject("SELECT CONVERT(varchar(64),HASHBYTES('SHA2_256',(SELECT * FROM dbo."+entry.getKey()+" ORDER BY 1 FOR JSON PATH)),2)",String.class)).as(entry.getKey()+" data unchanged").isEqualTo(entry.getValue());
  var after=jdbc.queryForList("SELECT installed_rank,version,description,type,script,checksum,installed_by,installed_on,execution_time,success FROM dbo.flyway_schema_history ORDER BY installed_rank");
  assertThat(after.subList(0,history.size())).isEqualTo(history);
  for(String table:List.of("hoc_phi_sinh_vien_ky","kkht_ket_qua_xet")){
   var column=jdbc.queryForMap("SELECT precision,scale,is_nullable FROM sys.columns WHERE object_id=OBJECT_ID(?) AND name='hoc_phi'","dbo."+table);
   assertThat(((Number)column.get("precision")).intValue()).isEqualTo(28);assertThat(((Number)column.get("scale")).intValue()).isEqualTo(10);assertThat(column.get("is_nullable")).isEqualTo(true);
  }
 }
}

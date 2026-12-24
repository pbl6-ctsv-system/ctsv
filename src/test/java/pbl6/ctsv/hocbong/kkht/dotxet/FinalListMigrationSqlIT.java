package pbl6.ctsv.hocbong.kkht.dotxet;

import java.util.*;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.assertj.core.api.Assertions.*;

/** Owner-marked TEST only. Upgrade preserves all preexisting HB and shared signing rows. */
class FinalListMigrationSqlIT {
    @Test void upgrade129PreservesBusinessAndSharedHistory()throws Exception{
        if(!Boolean.getBoolean("hocbong.final.awards.test.enabled"))throw new IllegalStateException("Explicit final-list TEST opt-in required");
        var verified=Nctdt07TestDatabase.source(Nctdt07TestDatabase.Target.FRESH);
        // Keep the verified TEST connection for metadata fingerprints instead of repeated native logons.
        var ds=new org.springframework.jdbc.datasource.SingleConnectionDataSource(verified.getConnection(),true);var j=new JdbcTemplate(ds);
        try{
        var version=j.queryForObject("SELECT MAX(TRY_CONVERT(int,version)) FROM dbo.flyway_schema_history WHERE success=1",Integer.class);assertThat(version).isIn(128,129);
        var tables=j.queryForList("SELECT name FROM sys.tables WHERE name LIKE 'hb[_]%' OR name LIKE 'kkht[_]%' OR name IN('yeu_cau_ky','buoc_ky','lan_goi_dich_vu_ky','bien_nhan_ky','tep_ket_qua_ky','van_ban','phien_ban_van_ban','tep_dinh_kem') ORDER BY name",String.class);
        var before=Nctdt08MigrationSqlIT.fingerprints(j,tables);var history=SharedMinutesSigningMigrationSqlIT.history(j,128);
        if(version==128){
            try(var c=ds.getConnection();var q=c.createStatement();var r=q.executeQuery("SELECT CONVERT(nvarchar(4000),SERVERPROPERTY('InstanceDefaultBackupPath'))")){
                assertThat(r.next()).isTrue();String file=java.nio.file.Path.of(r.getString(1),"hb-final-list-v128-"+UUID.randomUUID()+".bak").toString();
                for(String sql:List.of("BACKUP DATABASE [ctsv_hocbong_nctdt07_fresh_test] TO DISK=? WITH COPY_ONLY,CHECKSUM","RESTORE VERIFYONLY FROM DISK=? WITH CHECKSUM"))try(var p=c.prepareStatement(sql)){p.setQueryTimeout(60);p.setString(1,file);p.execute();}
                System.out.println("FINAL_LIST_TEST_BACKUP_VERIFIED="+file);
            }
            Flyway.configure().dataSource(ds).cleanDisabled(true).target("129").load().migrate();
        }
        Flyway.configure().dataSource(ds).cleanDisabled(true).load().validate();
        assertThat(Nctdt08MigrationSqlIT.fingerprints(j,tables)).isEqualTo(before);
        assertThat(SharedMinutesSigningMigrationSqlIT.history(j,128)).isEqualTo(history);
        assertThat(j.queryForObject("SELECT OBJECT_ID('dbo.hb_cong_bo','U')",Long.class)).isNotNull();
        assertThat(j.queryForObject("SELECT COUNT(*) FROM sys.foreign_keys WHERE is_disabled=1 OR is_not_trusted=1",Integer.class)).isZero();
        assertThat(j.queryForObject("SELECT COUNT(*) FROM sys.check_constraints WHERE is_disabled=1 OR is_not_trusted=1",Integer.class)).isZero();
        System.out.println("FINAL_LIST_UPGRADE_128_129_PRESERVED_TABLES="+tables.size());
        }finally{ds.destroy();}
    }
}

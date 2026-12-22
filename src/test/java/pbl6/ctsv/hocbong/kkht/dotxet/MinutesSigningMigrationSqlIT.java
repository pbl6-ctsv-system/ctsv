package pbl6.ctsv.hocbong.kkht.dotxet;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Path;
import java.util.*;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.assertj.core.api.Assertions.*;

/** Existing owner-marked TEST only. Backup/upgrade without reset, DEV connection or old migration edits. */
class MinutesSigningMigrationSqlIT {
    @Test void upgradesExistingTestTo121AndPreservesScholarshipRowsAndHistory()throws Exception {
        if(!Boolean.getBoolean("hocbong.minutes.signing.test.enabled"))throw new IllegalStateException("Explicit minutes signing TEST opt-in required");
        var ds=Nctdt07TestDatabase.source(Nctdt07TestDatabase.Target.UPGRADE);var jdbc=new JdbcTemplate(ds);
        var tables=jdbc.queryForList("SELECT name FROM sys.tables WHERE name LIKE 'hb[_]%' OR name LIKE 'kkht[_]%' ORDER BY name",String.class);
        tables=new ArrayList<>(tables);tables.removeAll(List.of("hb_ky_bien_ban","hb_buoc_ky_bien_ban"));
        var before=Nctdt08MigrationSqlIT.fingerprints(jdbc,tables);String history=history(jdbc);
        int version=jdbc.queryForObject("SELECT MAX(TRY_CONVERT(int,version)) FROM dbo.flyway_schema_history WHERE success=1",Integer.class);
        assertThat(version).isIn(111,119,120,121);
        if(version<121){
            String backup=Nctdt07UpgradeSqlIT.backup(ds);
            new ObjectMapper().writeValue(Path.of("target/hb-minutes-signing-preservation.json").toFile(),Map.of("database",Nctdt07TestDatabase.name(Nctdt07TestDatabase.Target.UPGRADE),"backup",backup,"rows",before,"history111",history));
            Flyway.configure().dataSource(ds).cleanDisabled(true).baselineOnMigrate(false).target("121").load().migrate();
        }
        Flyway.configure().dataSource(ds).cleanDisabled(true).load().validate();
        assertThat(Nctdt08MigrationSqlIT.fingerprints(jdbc,tables)).isEqualTo(before);assertThat(history(jdbc)).isEqualTo(history);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.flyway_schema_history WHERE success=1 AND TRY_CONVERT(int,version) BETWEEN 1 AND 121",Integer.class)).isEqualTo(121);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM sys.foreign_keys WHERE is_disabled=1 OR is_not_trusted=1",Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM sys.check_constraints WHERE is_disabled=1 OR is_not_trusted=1",Integer.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.vai_tro_quyen t JOIN dbo.vai_tro r ON r.id=t.vai_tro_id JOIN dbo.quyen p ON p.id=t.quyen_id WHERE p.ma=N'hocbong.kkht.signing.sign' AND t.ma_phan_he_ap_dung=N'HOC_BONG' AND r.ma IN(N'cv_ctsv',N'pho_truong_phong',N'pho_hieu_truong')",Integer.class)).isEqualTo(3);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.vai_tro_tran_quyen t JOIN dbo.vai_tro r ON r.id=t.vai_tro_id JOIN dbo.quyen p ON p.id=t.quyen_id WHERE p.ma=N'hocbong.kkht.decision.confirm' AND r.ma=N'pho_hieu_truong' AND t.ma_phan_he_ap_dung=N'HOC_BONG'",Integer.class)).isZero();
        System.out.println("MINUTES_SIGNING_UPGRADE: TEST V121 validated; preserved "+tables.size()+" scholarship tables/history <=111, three role templates, no PHT confirmation.");
    }
    private static String history(JdbcTemplate jdbc){return jdbc.queryForObject("SELECT (SELECT * FROM dbo.flyway_schema_history WHERE TRY_CONVERT(int,version)<=111 ORDER BY installed_rank FOR JSON PATH,INCLUDE_NULL_VALUES)",String.class);}
}

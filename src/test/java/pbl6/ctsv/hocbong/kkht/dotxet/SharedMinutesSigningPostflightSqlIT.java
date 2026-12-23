package pbl6.ctsv.hocbong.kkht.dotxet;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.file.Path;
import java.util.Map;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.assertj.core.api.Assertions.*;

/** Compares with the recorded pre-upgrade baseline, never one reconstructed after migration. */
class SharedMinutesSigningPostflightSqlIT {
    @Test void originalScholarshipRowsAndHistoryRemainExactAfterRollbackTests()throws Exception {
        if(!Boolean.getBoolean("hocbong.minutes.signing.test.enabled"))throw new IllegalStateException("Explicit signing TEST opt-in required");
        var ds=Nctdt07TestDatabase.source(Nctdt07TestDatabase.Target.UPGRADE);var j=new JdbcTemplate(ds);
        var path=Path.of("target/hb-shared-signing-v128-preservation.json");assertThat(path).exists();
        var json=new ObjectMapper();var baseline=json.readTree(path.toFile());
        Map<String,String> rows=json.convertValue(baseline.get("rows"),new TypeReference<>(){});
        assertThat(Nctdt08MigrationSqlIT.fingerprints(j,rows.keySet().stream().sorted().toList())).isEqualTo(rows);
        assertThat(SharedMinutesSigningMigrationSqlIT.history(j,121)).isEqualTo(baseline.get("history121").asText());
        Flyway.configure().dataSource(ds).cleanDisabled(true).load().validate();
        assertThat(j.queryForObject("SELECT MAX(TRY_CONVERT(int,version)) FROM dbo.flyway_schema_history WHERE success=1",Integer.class)).isEqualTo(128);
        assertThat(j.queryForObject("SELECT COUNT(*) FROM dbo.flyway_schema_history WHERE success=0 OR version='127'",Integer.class)).isZero();
        assertThat(j.queryForObject("SELECT COUNT(*) FROM sys.foreign_keys WHERE is_disabled=1 OR is_not_trusted=1",Integer.class)).isZero();
        assertThat(j.queryForObject("SELECT COUNT(*) FROM sys.check_constraints WHERE is_disabled=1 OR is_not_trusted=1",Integer.class)).isZero();
        var factory=new org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean();factory.setDataSource(ds);
        factory.setPackagesToScan("pbl6.ctsv");factory.setJpaVendorAdapter(new org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter());
        factory.getJpaPropertyMap().put("hibernate.hbm2ddl.auto","validate");factory.getJpaPropertyMap().put("hibernate.hbm2ddl.jdbc_metadata_extraction_strategy","individually");
        try {
            factory.afterPropertiesSet();
            var entities=factory.getObject().getMetamodel().getEntities();
            assertThat(entities.stream().map(jakarta.persistence.metamodel.EntityType::getName)).doesNotContain("HbKyBienBan","HbBuocKyBienBan");
            System.out.println("HB_SHARED_SIGNING_ALL_ENTITIES: Hibernate validate "+entities.size()+" source entities including MGHP/SHCN/DRL.");
        }finally{factory.destroy();}
        System.out.println("HB_SHARED_SIGNING_POSTFLIGHT: "+rows.size()+" original HB tables and history<=121 exact; V128 valid; V127 absent as reserved.");
    }
}

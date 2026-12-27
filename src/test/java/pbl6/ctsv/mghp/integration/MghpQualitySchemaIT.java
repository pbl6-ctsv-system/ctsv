package pbl6.ctsv.mghp.integration;

import static org.assertj.core.api.Assertions.*;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import pbl6.ctsv.mghp.testsupport.QualityDatabase;

class MghpQualitySchemaIT {
    @Test void currentMigrationsApplyToAnEmptyGuardedDatabaseAndValidateWithoutRepair() {
        var source = QualityDatabase.migrate();
        var flyway = Flyway.configure().dataSource(source).cleanDisabled(true).load();
        assertThat(flyway.validateWithResult().validationSuccessful).isTrue();
        assertThat(flyway.info().pending()).isEmpty();
        var jdbc = new JdbcTemplate(source);
        assertThat(jdbc.queryForObject("SELECT DB_NAME()", String.class)).isEqualTo(QualityDatabase.NAME);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.flyway_schema_history WHERE success=0", Integer.class)).isZero();
        for (String table : new String[] {"mghp_ho_so", "mghp_dot_xet", "mghp_danh_gia_dieu_kien", "mghp_quyet_dinh"}) {
            assertThat(jdbc.queryForObject("SELECT OBJECT_ID(?)", Integer.class, "dbo." + table)).as(table).isNotNull();
        }
    }
}

package pbl6.ctsv.hocbong.kkht.cauhinh.quytac;
import pbl6.ctsv.hocbong.kkht.round.ScholarshipTestDatabase;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.assertj.core.api.Assertions.*;

/** HB04-059; guard must succeed before read/migration. No reset, no DEV connection. */
class QuyTacFormatSchemaSqlIT {
    @Test void schemaHasRuleDecisionFormatColumns() throws Exception {
        var jdbc=new JdbcTemplate(ScholarshipTestDatabase.source());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM sys.columns WHERE object_id=OBJECT_ID(N'dbo.kkht_phien_ban_quy_tac') AND name IN(N'dinh_dang_quy_tac',N'so_quyet_dinh',N'ke_thua_tu_id')",Integer.class)).isEqualTo(3);
    }
}

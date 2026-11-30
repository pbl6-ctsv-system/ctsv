package pbl6.ctsv.hocbong.kkht.dotxet;
import pbl6.ctsv.hocbong.kkht.round.ScholarshipTestDatabase;

import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.assertj.core.api.Assertions.*;

/** HB04-064: retirement changes application ownership only, never V28/table/FKs/history. */
class ToHopDaNgungSchemaSqlIT {
    @Test void historicalTableAndFoundationReferencesRemainWithoutAnOrmEntity() throws Exception {
        var ds=ScholarshipTestDatabase.source();Flyway.configure().dataSource(ds).cleanDisabled(true).load().validate();var jdbc=new JdbcTemplate(ds);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM sys.tables WHERE object_id=OBJECT_ID(N'dbo.hb_to_hop_dao_tao')",Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM sys.columns WHERE object_id=OBJECT_ID(N'dbo.hb_to_hop_dao_tao')",Integer.class)).isEqualTo(14);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM sys.foreign_keys WHERE parent_object_id=OBJECT_ID(N'dbo.hb_to_hop_dao_tao') AND is_disabled=0 AND is_not_trusted=0 AND delete_referential_action=0",Integer.class)).isEqualTo(3);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM sys.triggers WHERE parent_id=OBJECT_ID(N'dbo.hb_to_hop_dao_tao') AND name=N'tr_hb_to_hop_no_overlap' AND is_disabled=0",Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM sys.indexes WHERE object_id=OBJECT_ID(N'dbo.hb_to_hop_dao_tao') AND name=N'uq_hb_to_hop_key' AND is_unique=1 AND is_disabled=0",Integer.class)).isEqualTo(1);
        assertThatThrownBy(()->Class.forName("pbl6.ctsv.hocbong.kkht.configuration.combination.entity.TrainingCombination")).isInstanceOf(ClassNotFoundException.class);
    }
}

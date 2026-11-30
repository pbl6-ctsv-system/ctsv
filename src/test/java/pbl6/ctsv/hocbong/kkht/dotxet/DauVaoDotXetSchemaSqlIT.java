package pbl6.ctsv.hocbong.kkht.dotxet;
import pbl6.ctsv.hocbong.kkht.round.ScholarshipTestDatabase;

import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import static org.assertj.core.api.Assertions.*;

class DauVaoDotXetSchemaSqlIT {
    @Test void roundHasExplicitChoicesAndIndependentInputRevision() throws Exception {
        var jdbc=new JdbcTemplate(ScholarshipTestDatabase.source());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM sys.columns WHERE object_id=OBJECT_ID(N'dbo.kkht_dot_xet') AND name IN(N'ap_dung_dieu_kien_tot_nghiep',N'loc_loai_ctdt',N'phien_ban_dau_vao')",Integer.class)).isEqualTo(3);
    }
}

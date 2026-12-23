package pbl6.ctsv.mghp.source;

import static org.assertj.core.api.Assertions.*;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

class SisSourceMigrationIT {
    @Test void newSourcesDoNotRequireAProcessAndHaveImmutableTrainingSnapshots() {
        var jdbc = new JdbcTemplate(SisSourceTestDatabase.source());
        for (String table : List.of("mghp_ho_so", "mghp_danh_gia_dieu_kien", "mghp_quyen_huong",
                "mghp_dong_qd", "mghp_ung_vien_phien_ban_qd", "mghp_ket_qua_hoc_ky", "mghp_nguon_chot_dot")) {
            assertThat(jdbc.queryForObject("SELECT is_nullable FROM sys.columns WHERE object_id=OBJECT_ID(?) AND name=N'qua_trinh_hoc_id'",
                    Boolean.class, "dbo." + table)).as(table).isTrue();
        }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM sys.columns WHERE object_id=OBJECT_ID('dbo.mghp_phien_ban_ho_so') AND name=N'du_lieu_dao_tao_nguon'", Integer.class)).isEqualTo(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM sys.columns WHERE object_id=OBJECT_ID('dbo.mghp_danh_gia_dieu_kien') AND name IN(N'du_lieu_dao_tao_nguon',N'xac_minh_du_lieu_dao_tao')", Integer.class)).isEqualTo(2);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM sys.triggers WHERE name=N'tr_mghp_sis_submission_snapshot' AND is_disabled=0", Integer.class)).isEqualTo(1);
    }
}

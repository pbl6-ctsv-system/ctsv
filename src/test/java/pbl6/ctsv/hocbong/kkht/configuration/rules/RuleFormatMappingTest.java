package pbl6.ctsv.hocbong.kkht.configuration.rules;

import jakarta.persistence.Column;
import java.util.Arrays;
import org.junit.jupiter.api.Test;
import pbl6.ctsv.hocbong.kkht.configuration.rules.entity.RuleVersion;
import static org.assertj.core.api.Assertions.*;

/** HB04-039/059: mapping delta, separate from real SQL preservation/constraint checks. */
class RuleFormatMappingTest {
    @Test void mapsFormatDecisionAndParentWithoutInventingLegacyPolicyValues() {
        var columns=Arrays.stream(RuleVersion.class.getDeclaredFields()).filter(f->f.isAnnotationPresent(Column.class))
            .collect(java.util.stream.Collectors.toMap(f->f.getAnnotation(Column.class).name(),f->f.getAnnotation(Column.class)));
        assertThat(columns).containsKeys("dinh_dang_quy_tac","so_quyet_dinh","ke_thua_tu_id");
        assertThat(columns.get("dinh_dang_quy_tac").nullable()).isFalse();
        assertThat(columns.get("so_quyet_dinh").length()).isEqualTo(128);
        for(String name:new String[]{"so_quyet_dinh","ke_thua_tu_id","quy_tac_bang_diem_json","ty_le_suat_cuoi","cach_cap_suat_cuoi"})
            assertThat(columns.get(name).nullable()).as(name+" has conditional SQL checks by format").isTrue();
    }
}

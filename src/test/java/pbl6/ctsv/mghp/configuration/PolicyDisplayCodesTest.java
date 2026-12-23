package pbl6.ctsv.mghp.configuration;

import org.junit.jupiter.api.Test;
import pbl6.ctsv.mghp.validator.policy.PolicyDisplayCodes;


import static org.assertj.core.api.Assertions.*;
class PolicyDisplayCodesTest {
 @Test void filtersAcceptCustomAndRenamedCodes(){for(String code:new String[]{"M1","M10","HỖ-TRỢ-2026","M3-RENAMED","UNMAPPED"})assertThat(PolicyDisplayCodes.valid(code)).isTrue();}
 @Test void absentFilterAllowedButBlankOrOversizedRejected(){assertThat(PolicyDisplayCodes.valid(null)).isTrue();for(String code:new String[]{"","   ","X".repeat(129)})assertThat(PolicyDisplayCodes.valid(code)).isFalse();}
}

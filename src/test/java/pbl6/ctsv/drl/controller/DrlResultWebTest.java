package pbl6.ctsv.drl.controller;

import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import pbl6.ctsv.drl.dto.DrlPaging;
import pbl6.ctsv.drl.dto.results.DrlResults.Page;
import pbl6.ctsv.drl.exception.DrlProblemAdvice;
import pbl6.ctsv.drl.service.results.DrlProgressService;
import pbl6.ctsv.drl.service.results.DrlResultService;
import pbl6.ctsv.drl.service.scoring.DrlScoring;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.UserIdentity;
import pbl6.ctsv.foundation.api.FoundationAuthzRequestContext;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class DrlResultWebTest {
    private final DrlResultService results = mock(DrlResultService.class);
    private final DrlProgressService progress = mock(DrlProgressService.class);
    private final UserIdentity user = new UserIdentity(11, null, 7L);
    private static final String ACTOR = FoundationAuthzRequestContext.IDENTITY_ATTRIBUTE;
    private static final String BASE = "/api/ctsv/drl/";

    @Test
    void facultyFilterNeverBindsCallerSuppliedRepresentative() throws Exception {
        var mvc = MockMvcBuilders.standaloneSetup(new DrlResultController(results, progress))
                .setControllerAdvice(new DrlProblemAdvice()).build();
        when(progress.progress(user, null, 42L, null, 0, 20)).thenReturn(new Page<>(List.of(),
                DrlPaging.of(0, 20, 0), List.of(), Map.of("moduleCode", "DRL", "scope", "DON_VI")));
        mvc.perform(get(BASE + "don-vi/tien-do?facultyRoundId=42").requestAttr(ACTOR, user))
                .andExpect(status().isOk()).andExpect(jsonPath("$.meta.scope").value("DON_VI"));
        mvc.perform(get(BASE + "don-vi/tien-do?staffId=9").requestAttr(ACTOR, user)).andExpect(status().isBadRequest());
        verify(progress).progress(user, null, 42L, null, 0, 20);
        mvc.perform(get(BASE + "don-vi/tien-do?roundId=7").requestAttr(ACTOR, user)).andExpect(status().isOk());
        verify(progress).unitProgress(user, 7L, null, null, 0, 20);
        mvc.perform(get(BASE + "don-vi/dot").requestAttr(ACTOR, user)).andExpect(status().isOk());
        verify(progress).rounds(user);
        mvc.perform(get(BASE + "don-vi/dot?staffId=9").requestAttr(ACTOR, user)).andExpect(status().isBadRequest());
        verifyNoMoreInteractions(progress);
    }

    @Test
    void managementReadRejectsMissingIdentityAndNumericOverflow() throws Exception {
        var mvc = MockMvcBuilders.standaloneSetup(new DrlResultController(results, progress))
                .setControllerAdvice(new DrlProblemAdvice()).build();
        mvc.perform(get(BASE + "quan-ly/ket-qua/hoc-ky/7")).andExpect(status().isForbidden());
        mvc.perform(get(BASE + "quan-ly/ket-qua/hoc-ky/9223372036854775808").requestAttr(ACTOR, user))
                .andExpect(status().isBadRequest());
        mvc.perform(get(BASE + "quan-ly/ket-qua/hoc-ky/7/thong-ke")).andExpect(status().isForbidden());
        mvc.perform(get(BASE + "quan-ly/ket-qua/hoc-ky/7?classId=0").requestAttr(ACTOR, user))
                .andExpect(status().isBadRequest());
        mvc.perform(get(BASE + "quan-ly/ket-qua/hoc-ky/7/thong-ke?actor=1").requestAttr(ACTOR, user))
                .andExpect(status().isBadRequest());
        verifyNoInteractions(results);
    }

    @Test
    void zeroDenominatorIsUndefinedAndRoundingUsesHalfUpOnce() {
        assertThat(DrlScoring.percentage(0, 0)).isNull();
        assertThat(DrlScoring.percentage(0, 1)).isEqualTo("0.0");
        assertThat(DrlScoring.percentage(1, 16)).isEqualTo("6.3");
    }
}

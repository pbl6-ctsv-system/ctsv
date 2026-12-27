package pbl6.ctsv.mghp.controller;

import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.mghp.HandlerException.IntakeErrors;
import pbl6.ctsv.mghp.HandlerException.IntakeProblem;
import pbl6.ctsv.mghp.controller.intake.ApplicationController;
import pbl6.ctsv.mghp.dto.intake.SubmissionAccepted;
import pbl6.ctsv.mghp.service.intake.ApplicationService;
import pbl6.ctsv.mghp.service.intake.ApplicationUseCases;

/** Isolates HTTP parsing/serialization. Business validation and persistence are exercised by SQL HTTP IT. */
class ApplicationControllerContractTest {
    static final String PERSONAL="/api/ctsv/mghp/ca-nhan/ho-so";
    final AuthAccess auth=mock(AuthAccess.class);
    final ApplicationService writes=mock(ApplicationService.class);
    final ApplicationUseCases useCases=mock(ApplicationUseCases.class);
    final AuthAccess.Principal principal=new AuthAccess.Principal("unit-issuer",UUID.randomUUID(),0);
    MockMvc mvc;

    @BeforeEach void setup() {
        when(auth.verifyAccessToken("test")).thenReturn(principal);
        when(writes.received()).thenReturn(Instant.parse("2026-12-26T00:00:00Z"));
        when(useCases.submit(eq(principal),isNull(),any(),any(),any()))
                .thenReturn(new SubmissionAccepted("9007199254740993","9007199254740995",Map.of("applicationId","9007199254740993","submissionId","9007199254740995"),false));
        mvc=MockMvcBuilders.standaloneSetup(new ApplicationController(auth,writes,useCases,new ObjectMapper()))
                .setControllerAdvice(new IntakeErrors()).build();
    }

    @ParameterizedTest @ValueSource(strings={"{","{\"roundId\":\"1\",\"roundId\":\"2\"}","{} {}","{\"roundId\":}"})
    void malformedDuplicateAndTrailingJsonNeverReachTheUseCase(String body) throws Exception {
        mvc.perform(post(PERSONAL).header("Authorization","Bearer test").contentType("application/json").content(body))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
        verifyNoInteractions(useCases);
    }

    @ParameterizedTest @ValueSource(strings={"text/plain","application/xml","multipart/form-data"})
    void unsupportedMediaNeverReachesTheUseCase(String type) throws Exception {
        mvc.perform(post(PERSONAL).header("Authorization","Bearer test").contentType(type).content("{}"))
                .andExpect(status().isUnsupportedMediaType());
        verifyNoInteractions(useCases);
    }

    @ParameterizedTest @ValueSource(ints={1048575,1048576,1048577})
    void oneMegabyteTransportLimitHasExplicitBoundaryCases(int size) throws Exception {
        // This checks the transport limit with a mocked use case; it is not a valid dossier fixture.
        String body="{\"padding\":\""+"a".repeat(size-14)+"\"}";
        org.assertj.core.api.Assertions.assertThat(body.getBytes(java.nio.charset.StandardCharsets.UTF_8)).hasSize(size);
        var response=mvc.perform(post(PERSONAL).header("Authorization","Bearer test").contentType("application/json").content(body));
        if(size>1048576){response.andExpect(status().isPayloadTooLarge());verifyNoInteractions(useCases);}
        else response.andExpect(status().isCreated());
    }

    @Test void idsBeyondJavascriptSafeIntegerStayStringsAndLocationIsUnchanged() throws Exception {
        mvc.perform(post(PERSONAL).header("Authorization","Bearer test").contentType("application/json").content("{}"))
                .andExpect(status().isCreated()).andExpect(header().string("Cache-Control","no-store"))
                .andExpect(header().string("Location",PERSONAL+"/9007199254740993/phien-ban/9007199254740995"))
                .andExpect(jsonPath("$.applicationId").value("9007199254740993"));
    }

    @Test void replayHasNoCreatedLocationAndReturnsOk() throws Exception {
        when(useCases.submit(eq(principal),isNull(),any(),any(),any())).thenReturn(new SubmissionAccepted("1","2",Map.of("applicationId","1","submissionId","2"),true));
        mvc.perform(post(PERSONAL).header("Authorization","Bearer test").contentType("application/json").content("{}"))
                .andExpect(status().isOk()).andExpect(header().doesNotExist("Location"));
    }

    @Test void businessPreconditionFailureKeepsItsErrorCode() throws Exception {
        when(useCases.submit(eq(principal),isNull(),any(),any(),any())).thenThrow(new IntakeProblem(412,"VERSION_CONFLICT","If-Match"));
        mvc.perform(post(PERSONAL).header("Authorization","Bearer test").contentType("application/json").content("{}"))
                .andExpect(status().isPreconditionFailed()).andExpect(jsonPath("$.code").value("VERSION_CONFLICT"));
    }

    @Test void missingAuthorizationAndUnknownQueryDoNotCallBusinessCode() throws Exception {
        mvc.perform(get(PERSONAL)).andExpect(status().isUnauthorized());
        mvc.perform(get(PERSONAL).header("Authorization","Bearer test").param("ownerId","99")).andExpect(status().isBadRequest());
        verifyNoInteractions(useCases);
    }
}

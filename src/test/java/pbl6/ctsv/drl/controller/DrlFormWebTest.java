package pbl6.ctsv.drl.controller;

import java.util.UUID;
import javax.sql.DataSource;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import pbl6.ctsv.drl.fixture.DrlFormFixture;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.AuthorizationDecision;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.DenialReason;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static pbl6.ctsv.drl.fixture.DrlFormWebFixture.PATH;
import static pbl6.ctsv.drl.fixture.DrlFormWebFixture.as;
import static pbl6.ctsv.drl.fixture.DrlFormWebFixture.webContext;
import static pbl6.ctsv.foundation.api.FoundationAuthzPort.SubsystemCode.DRL;

class DrlFormWebTest {
    private static final DataSource DATA = mock(DataSource.class);
    private static final FoundationAuthzPort ACCESS = mock(FoundationAuthzPort.class);
    private static AnnotationConfigWebApplicationContext context;
    private static MockMvc mvc;


    @BeforeAll
    static void start() {
        context = webContext(DATA, ACCESS);
        mvc = MockMvcBuilders.webAppContextSetup(context).build();
    }

    @AfterAll
    static void close() {
        if (context != null) {
            context.close();
        }
    }

    @BeforeEach
    void allowManagement() {
        when(ACCESS.checkManagement(17, DRL, "drl.round.manage")).thenReturn(AuthorizationDecision.allow());
    }


    private static MockHttpServletRequestBuilder write(String path) {
        return post(path).contentType(MediaType.APPLICATION_JSON).header("Idempotency-Key", UUID.randomUUID().toString());
    }

    @ParameterizedTest
    @ValueSource(strings = {"PERMISSION_DENIED", "PERMISSION_REVOKED_OR_CHANGED", "FEATURE_DISABLED_BY_KILLSWITCH"})
    void deniesAllFourRoutesBeforeAccessToAnyFormOrReceipt(String reason) throws Exception {
        var decision = AuthorizationDecision.deny(DenialReason.valueOf(reason));
        when(ACCESS.checkManagement(17, DRL, "drl.round.manage")).thenReturn(decision);
        for (var request : new MockHttpServletRequestBuilder[] {
                get(PATH), get(PATH + "/123"), write(PATH).content("{}"), write(PATH + "/123/phien-ban").content("{}")}) {
            mvc.perform(as(17, request))
                    .andExpect(status().isForbidden())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                    .andExpect(header().string("Cache-Control", "no-store, private"))
                    .andExpect(jsonPath("$.errorCode").value(reason))
                    .andExpect(jsonPath("$.authzAction").value(decision.authzAction()));
        }
        verifyNoInteractions(DATA);
    }

    @Test
    void redactsDatabaseFailuresDuringTheLivePermissionCheck() throws Exception {
        when(ACCESS.checkManagement(18, DRL, "drl.round.manage"))
                .thenThrow(new DataAccessResourceFailureException("SELECT private_grants FROM dbo.internal"));
        for (var request : new MockHttpServletRequestBuilder[] {
                get(PATH), get(PATH + "/1"), write(PATH).content(DrlFormFixture.createPayload("FORM"))}) {
            mvc.perform(as(18, request))
                    .andExpect(status().isInternalServerError())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                    .andExpect(header().string("Cache-Control", "no-store, private"))
                    .andExpect(jsonPath("$.errorCode").value("INTERNAL_ERROR"))
                    .andExpect(jsonPath("$.authzAction").value("NONE"))
                    .andExpect(jsonPath("$.traceId").isNotEmpty())
                    .andExpect(jsonPath("$.errors").isEmpty())
                    .andExpect(content().string(not(containsString("private_grants"))));
        }
        verifyNoInteractions(DATA);
    }

    @Test
    void doesNotAcceptTheActorFromRequestParameters() throws Exception {
        mvc.perform(get(PATH).param("actorUserId", "17")).andExpect(status().isForbidden());
        verifyNoInteractions(DATA);
    }

    @ParameterizedTest
    @ValueSource(strings = {"/0", "/-1", "/1.0", "/9223372036854775808", "?page=-1", "?size=0", "?size=101",
            "?page=1&size=2&size=3", "?page=2147483648", "?cursor=1", "?keyword=", "?keyword=a&keyword=b", "?formCode=", "?actorId=2", "/1?page=0"})
    void rejectsInvalidPathAndQueryBeforeQueryingSql(String suffix) throws Exception {
        mvc.perform(as(17, get(PATH + suffix)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[0].scope").value("FIELD"));
        verifyNoInteractions(DATA);
    }

    @Test
    void rejectsBlankOrOverlongFormCodeUnexpectedWriteQueryAndMalformedKey() throws Exception {
        for (String formCode : new String[] {"  \t\u00a0", "A".repeat(65)}) {
            mvc.perform(as(17, get(PATH).param("formCode", formCode)))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"))
                    .andExpect(jsonPath("$.errors[0].field").value("formCode"));
        }
        mvc.perform(as(17, write(PATH).param("extra", "1").content("{}")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[0].field").value("query"));
        mvc.perform(as(17, post(PATH).contentType(MediaType.APPLICATION_JSON)
                        .header("Idempotency-Key", "NOT-A-UUID-V4").content("{}")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[0].field").value("Idempotency-Key"));
        verifyNoInteractions(DATA);
    }

    @Test
    void enforcesJsonMediaTypeSizeKeyAndEncodingBeforeStartingATransaction() throws Exception {
        mvc.perform(as(17, post(PATH).contentType(MediaType.APPLICATION_JSON).content("{}")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("Idempotency-Key"));
        for (String type : new String[]{"text/plain", "application/json;charset=ISO-8859-1"}) {
            mvc.perform(as(17, write(PATH).contentType(type).content("{}")))
                    .andExpect(status().isUnsupportedMediaType())
                    .andExpect(jsonPath("$.errorCode").value("UNSUPPORTED_MEDIA_TYPE"));
        }
        mvc.perform(as(17, write(PATH).content(new byte[1_048_577])))
                .andExpect(status().isPayloadTooLarge()).andExpect(jsonPath("$.errorCode").value("PAYLOAD_TOO_LARGE"));
        mvc.perform(as(17, write(PATH).content(new byte[]{(byte) 0xC3, 0x28})))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"));
        verifyNoInteractions(DATA);
    }

    @Test
    void reportsOriginalArrayPathWithoutTrustingClientIds() throws Exception {
        String valid = DrlFormFixture.createPayload("FORM");
        mvc.perform(as(17, write(PATH + "/1/phien-ban").content(DrlFormFixture.derivePayload().replace("8.1", "8.15"))))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[0].field").value("ratingThresholds[1].minScore"));
        mvc.perform(as(17, write(PATH).content(valid.replace("\"7.2\"", "7.2"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("groups[0].criteria[2].maxScore"));
        mvc.perform(as(17, write(PATH).content(valid.replace("\"title\":", "\"actorUserId\":\"17\",\"title\":"))))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"));
        mvc.perform(as(17, write(PATH + "/1/phien-ban").content(valid)))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"));
        verifyNoInteractions(DATA);
    }

    @Test
    void checksAuthorizationBeforeReadingLargeBodyOrValidatingQueryAndHeaders() throws Exception {
        when(ACCESS.checkManagement(19, DRL, "drl.round.manage"))
                .thenReturn(AuthorizationDecision.deny(DenialReason.PERMISSION_DENIED));
        for (var request : new MockHttpServletRequestBuilder[] {
                get(PATH + "?page=-1&unknown=1"),
                get(PATH + "/0"),
                post(PATH).contentType(MediaType.TEXT_PLAIN).content(new byte[1_048_577]),
                post(PATH + "/0/phien-ban").contentType(MediaType.APPLICATION_JSON).content(new byte[1_048_577])}) {
            mvc.perform(as(19, request))
                    .andExpect(status().isForbidden())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                    .andExpect(jsonPath("$.errorCode").value("PERMISSION_DENIED"));
        }
        verifyNoInteractions(DATA);
    }
}

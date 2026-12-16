package pbl6.ctsv.drl.web;

import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import pbl6.ctsv.drl.roster.DrlRosterCommands;
import pbl6.ctsv.drl.roster.DrlRosterModels.ClassAssignment;
import pbl6.ctsv.drl.roster.DrlRosterModels.Command;
import pbl6.ctsv.drl.roster.DrlRosterModels.FacultyAssignment;
import pbl6.ctsv.drl.roster.DrlRosterModels.Filter;
import pbl6.ctsv.drl.roster.DrlRosterModels.FilterKind;
import pbl6.ctsv.drl.roster.DrlRosterModels.Mode;
import pbl6.ctsv.drl.roster.DrlRosterModels.Role;
import pbl6.ctsv.drl.roster.DrlRosterModels.Selection;
import pbl6.ctsv.drl.roster.DrlRosterQueries;
import pbl6.ctsv.drl.round.DrlRoundReader.Paging;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.AuthorizationDecision;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.DenialReason;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.UserIdentity;
import pbl6.ctsv.foundation.api.FoundationAuthzRequestContext;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static pbl6.ctsv.foundation.api.FoundationAuthzPort.SubsystemCode.DRL;

class DrlRosterWebTest {
    private static final String PATH = "/api/ctsv/drl/quan-ly/dot/19/danh-sach-xet";
    private static final String KEY = "89207800-4377-4851-be46-61cc097477a8";
    private static final String EMPTY_SELECTION = """
            {"selection":{"mode":"ALL_FILTERED","filter":{}}}
            """;
    private final DrlRosterQueries queries = mock(DrlRosterQueries.class);
    private final DrlRosterCommands commands = mock(DrlRosterCommands.class);
    private final FoundationAuthzPort authz = mock(FoundationAuthzPort.class);
    private MockMvc mvc;

    @BeforeEach
    void setup() {
        when(authz.checkManagement(17, DRL, "drl.round.manage")).thenReturn(AuthorizationDecision.allow());
        mvc = MockMvcBuilders.standaloneSetup(new DrlRosterController(queries, commands, authz))
                .setControllerAdvice(new DrlProblemAdvice()).build();
    }

    @Test
    void rejectsAnUnknownPreviewFilterBeforeQueryingItsSource() throws Exception {
        mvc.perform(asManager(get(PATH + "/ung-vien").param("semesterId", "2")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[0].scope").value("FIELD"));
        verifyNoInteractions(queries, commands);
    }

    @ParameterizedTest
    @ValueSource(strings = {"PERMISSION_DENIED", "PERMISSION_REVOKED_OR_CHANGED", "FEATURE_DISABLED_BY_KILLSWITCH"})
    void rejectsAllRoutesBeforeReadingRosterSourceOrReceipt(String reason) throws Exception {
        var denial = AuthorizationDecision.deny(DenialReason.valueOf(reason));
        when(authz.checkManagement(17, DRL, "drl.round.manage")).thenReturn(denial);
        for (var request : List.of(get(PATH), get(PATH + "/ung-vien"), get(PATH + "/bo-loc"), get(PATH + "/tong-hop-lop"),
                post(PATH + "/kiem-tra"), get(PATH + "/lua-chon-phan-cong"), post(PATH), get(PATH + "/bien-nhan"))) {
            mvc.perform(asManager(request))
                    .andExpect(status().isForbidden())
                    .andExpect(header().string("Cache-Control", "no-store, private"))
                    .andExpect(jsonPath("$.errorCode").value(reason))
                    .andExpect(jsonPath("$.authzAction").value(denial.authzAction()));
        }
        verifyNoInteractions(queries, commands);
    }

    @Test
    void doesNotAcceptAnActorFromRequestParameters() throws Exception {
        mvc.perform(get(PATH + "/bien-nhan").param("actorId", "17").header("Idempotency-Key", KEY))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("PERMISSION_DENIED"));
        verifyNoInteractions(authz, queries, commands);
    }

    @Test
    void keepsAReceiptLookupReadOnlyAndUsesIdentityAndKeyFromTheApprovedLocations() throws Exception {
        String receipt = """
                {"roundId":"19","committedAt":"2026-12-16T12:00:00Z","consideredCount":0,"addedCount":0,"skippedCount":0,"skippedByReason":{}}
                """.strip();
        when(commands.receipt(17, 19, UUID.fromString(KEY))).thenReturn(receipt);
        mvc.perform(asManager(get(PATH + "/bien-nhan").header("Idempotency-Key", KEY)))
                .andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store, private"))
                .andExpect(header().string("Vary", "Authorization"))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(content().string(receipt))
                .andExpect(header().doesNotExist("Idempotency-Replayed"));
        verifyNoInteractions(queries);
    }

    @Test
    void returnsTheUnchangedCommittedReceiptForCanonicalStudentSetWithoutAnEtag() throws Exception {
        String expected = """
                {"roundId":"19","committedAt":"2026-12-16T12:00:00Z","consideredCount":2,"addedCount":0,"skippedCount":2,"skippedByReason":{"ALREADY_IN_ROUND":2}}
                """.strip();
        var command = new Command(new Selection(Mode.STUDENTS, null, List.of(), List.of(2L, 10L)),
                Map.of(42L, new ClassAssignment(10L, null)), Map.of(9L, new FacultyAssignment(33L)));
        when(commands.add(17, 19, UUID.fromString(KEY), command)).thenReturn(new DrlRosterCommands.Saved(expected, true));
        mvc.perform(asManager(json(PATH).header("Idempotency-Key", KEY).content("""
                {"selection":{"mode":"STUDENTS","studentIds":["10","2","10"]},
                 "classAssignments":{"42":{"advisorStaffId":null,"leaderStudentId":"10"},"47":{}},
                 "facultyAssignments":{"9":{"representativeStaffId":"33"},"12":null}}
                """)))
                .andExpect(status().isOk())
                .andExpect(header().string("Idempotency-Replayed", "true"))
                .andExpect(content().string(expected));
    }

    @Test
    void checksSelectionWithoutIdempotencyAndBindsTheClassListAndFilterSeparately() throws Exception {
        var selection = new Selection(Mode.CLASSES_IN_FILTER, new Filter(9L, 2L, null, "CN"),
                List.of(2L, 10L), List.of());
        when(queries.check(17, 19, selection)).thenReturn(new DrlRosterQueries.Check(
                1, 0, 1, Map.of("ACADEMIC_DATA_MISSING", 1L), List.of(), List.of()));
        mvc.perform(asManager(json(PATH + "/kiem-tra").content("""
                {"selection":{"mode":"CLASSES_IN_FILTER","filter":{"facultyId":"9","evaluationClassId":"2",
                "cohortId":null,"curriculumType":"CN"},"evaluationClassIds":["10","2","10"]}}
                """)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.skippedByReason.ACADEMIC_DATA_MISSING").value(1))
                .andExpect(jsonPath("$.classScopes").isEmpty());
        verifyNoInteractions(commands);
    }

    @Test
    void bindsPaginationFiltersAndScopeToTheAuthorizedRound() throws Exception {
        var meta = new DrlRosterQueries.Meta("DRL", "QUAN_LY", "19", Map.of("ELIGIBLE", 7L));
        when(queries.preview(17, 19, new Filter(9L, null, 10L, "KS"), null, 1, 5))
                .thenReturn(new DrlRosterQueries.Collection<>(List.of(), new Paging(1, 5, 7, 2), List.of("create"), meta));
        mvc.perform(asManager(get(PATH + "/ung-vien").param("facultyId", "9").param("cohortId", "10")
                        .param("curriculumType", "KS").param("page", "1").param("size", "5")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(7))
                .andExpect(jsonPath("$.allowedActions[0]").value("create"))
                .andExpect(jsonPath("$.meta.roundId").value("19"))
                .andExpect(jsonPath("$.meta.countsByReason.ELIGIBLE").value(7));

        var optionList = new DrlRosterQueries.Collection<DrlRosterQueries.Option>(List.of(),
                new Paging(0, 20, 0, 0), List.of(), new DrlRosterQueries.Meta("DRL", "QUAN_LY", "19", null));
        when(queries.filters(17, 19, FilterKind.FACULTY, new Filter(null, 42L, null, null), 0, 20)).thenReturn(optionList);
        when(queries.choices(17, 19, Role.ADVISOR, 42, "Nguyễn", 0, 20)).thenReturn(optionList);
        mvc.perform(asManager(get(PATH + "/bo-loc").param("kind", "FACULTY").param("evaluationClassId", "42")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.size").value(20))
                .andExpect(jsonPath("$.items").isEmpty());
        mvc.perform(asManager(get(PATH + "/lua-chon-phan-cong").param("role", "ADVISOR")
                        .param("scopeId", "42").param("keyword", " Nguyễn ")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.meta.roundId").value("19"))
                .andExpect(jsonPath("$.items").isEmpty());
    }

    @ParameterizedTest
    @CsvSource(delimiter = '|', textBlock = """
            selection.filter|"selection":{"mode":"ALL_FILTERED"}
            selection.filter|"selection":{"mode":"STUDENTS","filter":null,"studentIds":["2"]}
            selection.studentIds[0]|"selection":{"mode":"STUDENTS","studentIds":[2]}
            selection.studentIds[0]|"selection":{"mode":"STUDENTS","studentIds":["9223372036854775808"]}
            selection.studentIds|"selection":{"mode":"STUDENTS","studentIds":[]}
            selection.filter.curriculumType|"selection":{"mode":"ALL_FILTERED","filter":{"curriculumType":4}}
            classAssignments.42.advisorStaffId|"selection":{"mode":"ALL_FILTERED","filter":{}},"classAssignments":{"42":{"advisorStaffId":4}}
            classAssignments|"selection":{"mode":"ALL_FILTERED","filter":{}},"classAssignments":{"042":{}}
            actorId|"selection":{"mode":"ALL_FILTERED","filter":{}},"actorId":"18"
            """)
    void pinpointsInvalidSelectionAndAssignmentFields(String field, String body) throws Exception {
        mvc.perform(asManager(json(PATH).header("Idempotency-Key", KEY).content("{" + body + "}")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value(field));
        verifyNoInteractions(queries, commands);
    }

    @Test
    void rejectsDuplicateAndOversizeBodiesAndMissingIdempotencyKey() throws Exception {
        mvc.perform(asManager(json(PATH).content(EMPTY_SELECTION)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("Idempotency-Key"));
        mvc.perform(asManager(get(PATH + "/bien-nhan").header("Idempotency-Key", KEY, KEY)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("Idempotency-Key"));
        mvc.perform(asManager(json(PATH + "/kiem-tra").content("""
                {"selection":{"mode":"ALL_FILTERED","mode":"STUDENTS","studentIds":["2"]}}
                """)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].scope").value("REQUEST"));
        mvc.perform(asManager(json(PATH + "/kiem-tra").content(new byte[4 * 1024 * 1024 + 1])))
                .andExpect(status().isPayloadTooLarge())
                .andExpect(jsonPath("$.errorCode").value("PAYLOAD_TOO_LARGE"));
        verifyNoInteractions(queries, commands);
    }

    @Test
    void appliesTheSelectionLimitBeforeRemovingDuplicateIds() throws Exception {
        String body = "{\"selection\":{\"mode\":\"STUDENTS\",\"studentIds\":["
                + "\"2\",".repeat(10_000) + "\"2\"]}}";
        mvc.perform(asManager(json(PATH + "/kiem-tra").content(body)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("selection.studentIds"));
        verifyNoInteractions(queries, commands);
    }

    private static MockHttpServletRequestBuilder asManager(MockHttpServletRequestBuilder request) {
        return request.requestAttr(FoundationAuthzRequestContext.IDENTITY_ATTRIBUTE, new UserIdentity(17, null, 42L));
    }

    private static MockHttpServletRequestBuilder json(String path) {
        return post(path).contentType(MediaType.APPLICATION_JSON);
    }
}

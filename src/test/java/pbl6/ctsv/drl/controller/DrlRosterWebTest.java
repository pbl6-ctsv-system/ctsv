package pbl6.ctsv.drl.controller;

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
import pbl6.ctsv.drl.dto.DrlPaging;
import pbl6.ctsv.drl.dto.roster.DrlRosterFilter.AdvisorScope;
import pbl6.ctsv.drl.dto.roster.DrlRosterFilter.ClassType;
import pbl6.ctsv.drl.dto.roster.DrlRosterFilter.Filter;
import pbl6.ctsv.drl.dto.roster.DrlRosterFilter.FilterKind;
import pbl6.ctsv.drl.dto.roster.DrlRosterFilter.Role;
import pbl6.ctsv.drl.dto.roster.DrlRosterRequest.ClassAssignment;
import pbl6.ctsv.drl.dto.roster.DrlRosterRequest.Command;
import pbl6.ctsv.drl.dto.roster.DrlRosterRequest.Edit;
import pbl6.ctsv.drl.dto.roster.DrlRosterRequest.FacultyAssignment;
import pbl6.ctsv.drl.dto.roster.DrlRosterRequest.Mode;
import pbl6.ctsv.drl.dto.roster.DrlRosterRequest.Selection;
import pbl6.ctsv.drl.dto.roster.DrlRosterResponse.Check;
import pbl6.ctsv.drl.dto.roster.DrlRosterResponse.Collection;
import pbl6.ctsv.drl.dto.roster.DrlRosterResponse.Meta;
import pbl6.ctsv.drl.dto.roster.DrlRosterResponse.Option;
import pbl6.ctsv.drl.dto.roster.DrlRosterResponse.Saved;
import pbl6.ctsv.drl.exception.DrlProblemAdvice;
import pbl6.ctsv.drl.service.roster.DrlRosterCommands;
import pbl6.ctsv.drl.service.roster.DrlRosterQueries;
import pbl6.ctsv.drl.service.roster.DrlSavedRosterReader;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.AuthorizationDecision;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.DenialReason;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;

import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static pbl6.ctsv.drl.fixture.DrlFormWebFixture.as;
import static pbl6.ctsv.foundation.api.FoundationAuthzPort.SubsystemCode.DRL;

class DrlRosterWebTest {
    private static final String PATH = "/api/ctsv/drl/quan-ly/dot/19/danh-sach-xet";
    private static final String KEY = "89207800-4377-4851-be46-61cc097477a8";
    private static final String EMPTY_SELECTION = """
            {"selection":{"mode":"ALL_FILTERED","filter":{}}}
            """;
    private final DrlSavedRosterReader savedRoster = mock(DrlSavedRosterReader.class);
    private final DrlRosterQueries queries = mock(DrlRosterQueries.class);
    private final DrlRosterCommands commands = mock(DrlRosterCommands.class);
    private final FoundationAuthzPort authz = mock(FoundationAuthzPort.class);
    private MockMvc mvc;

    @BeforeEach
    void setup() {
        when(authz.checkManagement(17, DRL, "drl.round.manage")).thenReturn(AuthorizationDecision.allow());
        mvc = MockMvcBuilders.standaloneSetup(new DrlRosterController(savedRoster, queries, commands, authz))
                .setControllerAdvice(new DrlProblemAdvice()).build();
    }

    @Test
    void reportsExactFieldForRepeatedAllowedQueryAndFallbackForMisplacedParam() throws Exception {
        mvc.perform(as(17, get(PATH + "/ung-vien").param("classType", "REGULAR", "COMBINED")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("classType"));
        mvc.perform(as(17, get(PATH + "/lua-chon-phan-cong")
                        .param("role", "ADVISOR").param("scopeId", "42")
                        .param("advisorScope", "MANAGING_FACULTY", "ALL_FACULTIES")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("advisorScope"));
        mvc.perform(as(17, get(PATH + "/ung-vien").param("advisorScope", "MANAGING_FACULTY")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("query"));
        verifyNoInteractions(queries, commands);
    }

    @Test
    void rejectsRepeatedClassTypeBeforeInterpretingTheSelection() throws Exception {
        mvc.perform(as(17, json(PATH + "/kiem-tra").content("""
                {"selection":{"mode":"ALL_FILTERED","filter":{"classType":"REGULAR","classType":"COMBINED"}}}
                """)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].scope").value("REQUEST"))
                .andExpect(jsonPath("$.errors[0].field").value("request"));
        verifyNoInteractions(queries, commands);
    }

    @Test
    void rejectsAnUnknownPreviewFilterBeforeQueryingItsSource() throws Exception {
        mvc.perform(as(17, get(PATH + "/ung-vien").param("semesterId", "2")))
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
                post(PATH + "/kiem-tra"), get(PATH + "/lua-chon-phan-cong"), post(PATH), patch(PATH),
                get(PATH + "/tong-hop"), get(PATH + "/bien-nhan"))) {
            mvc.perform(as(17, request))
                    .andExpect(status().isForbidden())
                    .andExpect(header().string("Cache-Control", "no-store, private"))
                    .andExpect(jsonPath("$.errorCode").value(reason))
                    .andExpect(jsonPath("$.authzAction").value(denial.authzAction()));
        }
        verifyNoInteractions(queries, commands, savedRoster);
    }

    @Test
    void confirmsTheReviewedChangeInTheBodyWithoutARosterEtagOrReason() throws Exception {
        String token = "a2".repeat(32);
        var edit = new Edit(List.of(), List.of(38L), null);
        when(commands.edit(17, 19, UUID.fromString(KEY), token, edit))
                .thenReturn(new Saved("{\"removedCount\":1}", false));
        mvc.perform(as(17, patch(PATH).header("Idempotency-Key", KEY)
                        .contentType(MediaType.APPLICATION_JSON).content("""
                        {"addStudentIds":[],"removeBallotIds":["38"],"changeToken":"%s"}
                        """.formatted(token))))
                .andExpect(status().isOk())
                .andExpect(header().string("Idempotency-Replayed", "false"))
                .andExpect(jsonPath("$.removedCount").value(1));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", ",\"changeToken\":null", ",\"changeToken\":1", ",\"changeToken\":\"ab\"",
            ",\"changeToken\":\"ABCDEF0123456789ABCDEF0123456789ABCDEF0123456789ABCDEF0123456789\""})
    void rejectsMissingOrMalformedChangeTokenBeforeWriting(String field) throws Exception {
        mvc.perform(as(17, patch(PATH).header("Idempotency-Key", KEY)
                        .contentType(MediaType.APPLICATION_JSON).content("""
                        {"addStudentIds":["3"],"removeBallotIds":[]%s}
                        """.formatted(field))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"))
                .andExpect(jsonPath("$.errors[0].field").value("changeToken"));
        verifyNoInteractions(queries, commands, savedRoster);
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
        mvc.perform(as(17, get(PATH + "/bien-nhan").header("Idempotency-Key", KEY)))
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
        when(commands.add(17, 19, UUID.fromString(KEY), command)).thenReturn(new Saved(expected, true));
        mvc.perform(as(17, json(PATH).header("Idempotency-Key", KEY).content("""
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
        var selection = new Selection(Mode.CLASSES_IN_FILTER, new Filter(9L, 2L, null, "CN", ClassType.COMBINED),
                List.of(2L, 10L), List.of());
        when(queries.check(17, 19, selection)).thenReturn(new Check(
                1, 0, 1, Map.of("UNAVAILABLE_FOR_ROUND", 1L), List.of(), List.of()));
        mvc.perform(as(17, json(PATH + "/kiem-tra").content("""
                {"selection":{"mode":"CLASSES_IN_FILTER","filter":{"facultyId":"9","evaluationClassId":"2",
                "cohortId":null,"curriculumType":"CN","classType":"COMBINED"},"evaluationClassIds":["10","2","10"]}}
                """)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.skippedByReason.UNAVAILABLE_FOR_ROUND").value(1))
                .andExpect(jsonPath("$.classScopes").isEmpty());
        verifyNoInteractions(commands);
    }

    @Test
    void bindsPaginationFiltersAndScopeToTheAuthorizedRound() throws Exception {
        var meta = new Meta("DRL", "QUAN_LY", "19", Map.of("ELIGIBLE", 7L));
        when(queries.preview(17, 19, new Filter(9L, null, 10L, "KS", null), null, 1, 5))
                .thenReturn(new Collection<>(List.of(), new DrlPaging(1, 5, 7, 2), List.of("create"), meta));
        mvc.perform(as(17, get(PATH + "/ung-vien").param("facultyId", "9").param("cohortId", "10")
                        .param("curriculumType", "KS").param("page", "1").param("size", "5")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.totalElements").value(7))
                .andExpect(jsonPath("$.allowedActions[0]").value("create"))
                .andExpect(jsonPath("$.meta.roundId").value("19"))
                .andExpect(jsonPath("$.meta.countsByReason.ELIGIBLE").value(7));

        when(queries.preview(17, 19, new Filter(null, null, null, "UNSPECIFIED", null), null, 0, 20))
                .thenReturn(new Collection<>(List.of(), new DrlPaging(0, 20, 0, 0), List.of("create"), meta));
        mvc.perform(as(17, get(PATH + "/ung-vien").param("curriculumType", "UNSPECIFIED")))
                .andExpect(status().isOk());
        mvc.perform(as(17, json(PATH + "/kiem-tra").content("""
                {"selection":{"mode":"ALL_FILTERED","filter":{"curriculumType":"UNSPECIFIED","classType":null}}}
                """))).andExpect(status().isOk());
        verify(queries).check(17, 19, new Selection(Mode.ALL_FILTERED,
                new Filter(null, null, null, "UNSPECIFIED", null), List.of(), List.of()));

        var optionList = new Collection<Option>(List.of(),
                new DrlPaging(0, 20, 0, 0), List.of(), new Meta("DRL", "QUAN_LY", "19", null));
        when(queries.filters(17, 19, FilterKind.FACULTY, new Filter(null, 42L, null, null, null), 0, 20))
                .thenReturn(optionList);
        when(queries.choices(17, 19, Role.ADVISOR, 42, AdvisorScope.MANAGING_FACULTY, "Nguyễn", 0, 20))
                .thenReturn(optionList);
        mvc.perform(as(17, get(PATH + "/bo-loc").param("kind", "FACULTY").param("evaluationClassId", "42")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.page.size").value(20))
                .andExpect(jsonPath("$.items").isEmpty());
        mvc.perform(as(17, get(PATH + "/lua-chon-phan-cong").param("role", "ADVISOR")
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
            selection.filter.curriculumType|"selection":{"mode":"ALL_FILTERED","filter":{"curriculumType":"OTHER"}}
            selection.filter.classType|"selection":{"mode":"ALL_FILTERED","filter":{"classType":"ALL"}}
            selection.filter.classType|"selection":{"mode":"ALL_FILTERED","filter":{"classType":""}}
            selection.classType|"selection":{"mode":"STUDENTS","classType":"REGULAR","studentIds":["2"]}
            classAssignments.42.advisorStaffId|"selection":{"mode":"ALL_FILTERED","filter":{}},"classAssignments":{"42":{"advisorStaffId":4}}
            classAssignments|"selection":{"mode":"ALL_FILTERED","filter":{}},"classAssignments":{"042":{}}
            actorId|"selection":{"mode":"ALL_FILTERED","filter":{}},"actorId":"18"
            """)
    void pinpointsInvalidSelectionAndAssignmentFields(String field, String body) throws Exception {
        mvc.perform(as(17, json(PATH).header("Idempotency-Key", KEY).content("{" + body + "}")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value(field));
        verifyNoInteractions(queries, commands);
    }

    @Test
    void rejectsDuplicateAndOversizeBodiesAndMissingIdempotencyKey() throws Exception {
        mvc.perform(as(17, json(PATH).content(EMPTY_SELECTION)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("Idempotency-Key"));
        mvc.perform(as(17, patch(PATH).contentType(MediaType.APPLICATION_JSON).content("""
                {"addStudentIds":["3"],"removeBallotIds":[],"changeToken":"%s"}
                """.formatted("a".repeat(64)))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("Idempotency-Key"));
        mvc.perform(as(17, get(PATH + "/bien-nhan").header("Idempotency-Key", KEY, KEY)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("Idempotency-Key"));
        mvc.perform(as(17, json(PATH + "/kiem-tra").content("""
                {"selection":{"mode":"ALL_FILTERED","mode":"STUDENTS","studentIds":["2"]}}
                """)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].scope").value("REQUEST"));
        mvc.perform(as(17, json(PATH + "/kiem-tra").content(new byte[4 * 1024 * 1024 + 1])))
                .andExpect(status().isPayloadTooLarge())
                .andExpect(jsonPath("$.errorCode").value("PAYLOAD_TOO_LARGE"));
        verifyNoInteractions(queries, commands);
    }

    @ParameterizedTest
    @CsvSource({"STUDENTS,studentIds,20000", "CLASSES_IN_FILTER,evaluationClassIds,10000"})
    void appliesSeparateLimitsBeforeRemovingDuplicateIds(Mode mode, String field, int limit) throws Exception {
        String prefix = "{\"selection\":{\"mode\":\"" + mode + "\","
                + (mode == Mode.STUDENTS ? "" : "\"filter\":{},") + "\"" + field + "\":[";
        String tail = "\"2\",".repeat(limit - 1) + "\"2\"]}}";
        mvc.perform(as(17, json(PATH + "/kiem-tra").content(prefix + tail)))
                .andExpect(status().isOk());
        var expected = mode == Mode.STUDENTS
                ? new Selection(mode, null, List.of(), List.of(2L))
                : new Selection(mode, new Filter(null, null, null, null, null), List.of(2L), List.of());
        verify(queries).check(17, 19, expected);
        mvc.perform(as(17, json(PATH + "/kiem-tra").content(prefix + "\"2\"," + tail)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("selection." + field));
        verifyNoInteractions(commands);
    }

    @Test
    void acceptsClassTypeOnCandidateReadsAndFilteredSelection() throws Exception {
        for (var read : List.of(get(PATH + "/ung-vien"), get(PATH + "/tong-hop-lop"),
                get(PATH + "/bo-loc").param("kind", "COHORT"))) {
            mvc.perform(as(17, read.param("classType", "REGULAR"))).andExpect(status().isOk());
        }
        mvc.perform(as(17, json(PATH + "/kiem-tra").content("""
                {"selection":{"mode":"ALL_FILTERED","filter":{"classType":"COMBINED"}}}
                """))).andExpect(status().isOk());
        var regular = new Filter(null, null, null, null, ClassType.REGULAR);
        var combined = new Filter(null, null, null, null, ClassType.COMBINED);
        verify(queries).preview(17, 19, regular, null, 0, 20);
        verify(queries).summary(17, 19, regular);
        verify(queries).filters(17, 19, FilterKind.COHORT, regular, 0, 20);
        verify(queries).check(17, 19, new Selection(Mode.ALL_FILTERED, combined, List.of(), List.of()));
    }

    @ParameterizedTest
    @ValueSource(strings = {"", "ALL", "regular"})
    void rejectsBlankAndUnsupportedScopes(String value) throws Exception {
        mvc.perform(as(17, get(PATH + "/ung-vien").param("classType", value)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("classType"));
        mvc.perform(as(17, get(PATH + "/lua-chon-phan-cong").param("role", "ADVISOR")
                        .param("scopeId", "42").param("advisorScope", value)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("advisorScope"));
        verifyNoInteractions(queries, commands);
    }

    @Test
    void advisorScopeIsOnlyAvailableForAdvisorChoices() throws Exception {
        String path = PATH + "/lua-chon-phan-cong";
        var source = new Option("7", "A", "A", List.of(), true);
        var other = new Option("8", "B", "B", List.of());
        when(queries.choices(17, 19, Role.ADVISOR, 42, AdvisorScope.ALL_FACULTIES, null, 0, 20))
                .thenReturn(new Collection<>(List.of(source, other), new DrlPaging(0, 20, 2, 1),
                        List.of(), new Meta("DRL", "QUAN_LY", "19", null)));
        mvc.perform(as(17, get(path).param("role", "ADVISOR").param("scopeId", "42")
                        .param("advisorScope", "ALL_FACULTIES")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].sourceAssigned").value(true))
                .andExpect(jsonPath("$.items[1].sourceAssigned").doesNotHaveJsonPath());
        mvc.perform(as(17, get(path).param("role", "LEADER").param("scopeId", "42")
                        .param("advisorScope", "MANAGING_FACULTY")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("advisorScope"));
    }

    private static MockHttpServletRequestBuilder json(String path) {
        return post(path).contentType(MediaType.APPLICATION_JSON);
    }
}

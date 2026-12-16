package pbl6.ctsv.drl.web;

import com.microsoft.sqlserver.jdbc.SQLServerError;
import com.microsoft.sqlserver.jdbc.SQLServerException;
import jakarta.servlet.Filter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.test.context.TestComponent;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import pbl6.ctsv.drl.authz.DrlAccessPolicy;
import pbl6.ctsv.drl.authz.DrlAccessPolicy.Assignment;
import pbl6.ctsv.drl.authz.DrlAccessPolicy.RoundState;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.AuthorizationDecision;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.DenialReason;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.UserIdentity;
import pbl6.ctsv.foundation.api.FoundationAuthzRequestContext;
import pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor.DynamicScope;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

class DrlContractTest {

    private static final String PATH = "/api/ctsv/drl/{scope}/contract-test";
    private static final String DRIVER_DETAIL = "private SQL and confidential constraint name";

    @ParameterizedTest
    @CsvSource({
            "51701, dbo.TR_RLDot_PhienBan, 409, DRL_ROUND_CHANGE_FORBIDDEN",
            "51702, TR_RLDot_PhienBan, 409, DRL_ROUND_RATING_SCALE_INVALID",
            "51703, TR_RLDot_PhienBan, 409, DRL_PUBLICATION_NOT_READY",
            "51704, TR_RLBieuMau_DaGhim, 409, DRL_FORM_IMMUTABLE",
            "51704, TR_RLNhomTieuChi_DaGhim, 409, DRL_FORM_IMMUTABLE",
            "51704, TR_RLBieuMauCT_Nhom, 409, DRL_FORM_IMMUTABLE",
            "51704, TR_RLXepLoai_DaGhim, 409, DRL_FORM_IMMUTABLE",
            "51705, TR_RLBieuMauCT_Nhom, 400, DRL_GUIDANCE_PARENT_INVALID",
            "51706, TR_RLKhoaDot_PhamVi, 409, DRL_FACULTY_SCOPE_LOCKED",
            "51707, TR_RLLopDot_PhamVi, 409, DRL_CLASS_SCOPE_LOCKED",
            "51708, TR_RLLopDot_PhamVi, 409, DRL_CLASS_ALREADY_IN_ROUND",
            "51709, TR_RLKhoaDot_PhamVi, 409, DRL_PUBLISHED_ROSTER_LOCKED",
            "51709, TR_RLLopDot_PhamVi, 409, DRL_PUBLISHED_ROSTER_LOCKED",
            "51709, TR_RLPhieu_PhamVi, 409, DRL_PUBLISHED_ROSTER_LOCKED",
            "51710, TR_RLPhieu_PhamVi, 409, DRL_BALLOT_CHANGE_FORBIDDEN",
            "51711, TR_RLPhieu_PhamVi, 409, DRL_STUDENT_BALLOT_EXISTS_IN_SEMESTER",
            "51712, TR_RLPhieuDiemCT_Diem, 409, DRL_SCORES_CLOSED",
            "51713, TR_RLPhieuDiemCT_Diem, 409, DRL_INDIVIDUAL_SCORE_CONFIRMED",
            "51714, TR_RLPhieuDiemCT_Diem, 400, DRL_SCORE_DETAIL_INVALID",
            "51715, TR_RLPhieuDiemCT_Diem, 400, DRL_SCORE_TOTAL_EXCEEDED",
            "51716, TR_RLLopDot_HoSo, 409, DRL_DOSSIER_STATE_CONFLICT",
            "51716, TR_RLHopLop_HoSo, 409, DRL_DOSSIER_STATE_CONFLICT",
            "51716, TR_RLPhieu_HoSo, 409, DRL_DOSSIER_STATE_CONFLICT",
            "51716, TR_RLVanBanKy_HoSo, 409, DRL_DOSSIER_STATE_CONFLICT",
            "51717, TR_RLPhieuDiemCT_Diem, 409, DRL_STUDENT_NOT_CONFIRMED",
            "51718, TR_RLLopDot_ChotLop, 409, DRL_CLASS_RESULT_LOCKED",
            "51718, TR_RLPhieu_HanVaChotLop, 409, DRL_CLASS_RESULT_LOCKED",
            "51719, TR_RLDot_BaoVeLich, 409, DRL_PERSONAL_DEADLINE_CONFLICT",
            "51719, TR_RLLopDot_ChotLop, 409, DRL_PERSONAL_DEADLINE_CONFLICT",
            "51719, TR_RLPhieu_HanVaChotLop, 409, DRL_PERSONAL_DEADLINE_CONFLICT",
            "51725, TR_RLBieuMau_DaGhim, 409, DRL_FORM_IMMUTABLE",
            "51725, TR_RLNhomTieuChi_DaGhim, 409, DRL_FORM_IMMUTABLE",
            "51725, TR_RLBieuMauCT_Nhom, 409, DRL_FORM_IMMUTABLE",
            "51725, TR_RLXepLoai_DaGhim, 409, DRL_FORM_IMMUTABLE",
            "51725, TR_RLDot_PhienBan, 409, DRL_FORM_IMMUTABLE",
            "51705, dbo.RL_TaoBieuMau, 400, DRL_GUIDANCE_PARENT_INVALID",
            "51726, RL_TaoBieuMau, 400, VALIDATION_ERROR",
            "51727, RL_TaoBieuMau, 409, DRL_FORM_CODE_EXISTS",
            "51728, RL_TaoBieuMau, 404, RESOURCE_NOT_FOUND"
    })
    void mapsVerifiedDrlTriggerAndProcedureErrors(int sqlCode, String trigger, int httpStatus, String publicCode)
            throws Exception {
        var mvc = mvc(() -> {
            throw DrlProblemAdvice.rejectedWrite(sqlFailure(sqlCode, trigger));
        });

        assertProblem(mvc, "quan-ly", httpStatus, publicCode, "NONE");
    }

    @ParameterizedTest
    @CsvSource(value = {
            "51701, TR_SHCN_DotNguon",
            "51706, TR_MGHP_DotXet",
            "51701, other.TR_RLDot_PhienBan",
            "51701, TR_RLPhieuDiemCT_Diem",
            "51717, TR_RLDot_BaoVeLich",
            "51720, TR_RLPhieu_HanVaChotLop",
            "51725, RL_TaoBieuMau",
            "51726, other.RL_TaoBieuMau",
            "51727, TR_RLBieuMau_DaGhim",
            "547, TR_RLLopDot_PhamVi",
            "51701, ''",
            "51701, NULL"
    }, nullValues = "NULL")
    void rejectsUnverifiedAndFutureSqlErrorsWithoutLeakingDriverDetails(int sqlCode, String trigger) throws Exception {
        var mvc = mvc(() -> {
            throw DrlProblemAdvice.rejectedWrite(sqlFailure(sqlCode, trigger));
        });

        assertProblem(mvc, "quan-ly", 500, "INTERNAL_ERROR", "NONE")
                .andExpect(jsonPath("$.errors", hasSize(0)));
    }

    @Test
    void resolvesVerifiedTriggerMetadataFromTheJdbcNextException() throws Exception {
        var batch = new SQLException(DRIVER_DETAIL);
        batch.setNextException(driverFailure(51703, "TR_RLDot_PhienBan"));
        var mvc = mvc(() -> {
            throw DrlProblemAdvice.rejectedWrite(new DataIntegrityViolationException(DRIVER_DETAIL, batch));
        });

        assertProblem(mvc, "quan-ly", 409, "DRL_PUBLICATION_NOT_READY", "NONE");
    }

    @ParameterizedTest
    @CsvSource({"51705, TR_RLBieuMauCT_Nhom, REQUEST, request",
            "51714, TR_RLPhieuDiemCT_Diem, FIELD, scores",
            "51715, TR_RLPhieuDiemCT_Diem, FIELD, scores"})
    void reportsOnlySafeFallbackLocations(int sqlCode, String trigger, String scope, String field) throws Exception {
        var mvc = mvc(() -> {
            throw DrlProblemAdvice.rejectedWrite(sqlFailure(sqlCode, trigger));
        });

        mvc.perform(post(PATH, "lop"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors", hasSize(1)))
                .andExpect(jsonPath("$.errors[0].scope").value(scope))
                .andExpect(jsonPath("$.errors[0].field").value(field))
                .andExpect(jsonPath("$.errors[0].code").isNotEmpty())
                .andExpect(jsonPath("$.errors[0].message").isNotEmpty())
                .andExpect(jsonPath("$.errors[0].ballotId").doesNotExist())
                .andExpect(jsonPath("$.errors[0].criterionId").doesNotExist());
    }

    @ParameterizedTest
    @CsvSource({"PERMISSION_DENIED, NONE", "PERMISSION_REVOKED_OR_CHANGED, RELOAD_CAPABILITIES",
            "FEATURE_DISABLED_BY_KILLSWITCH, RELOAD_CAPABILITIES"})
    void preservesFoundationDenialSemantics(DenialReason reason, String action) throws Exception {
        var mvc = mvc(() -> {
            throw DrlProblemAdvice.forbidden(AuthorizationDecision.deny(reason));
        });

        assertProblem(mvc, "don-vi", 403, reason.name(), action)
                .andExpect(jsonPath("$.errors", hasSize(0)));
    }

    @Test
    void concealsAnUnreachableObjectAndPreservesExistingVaryHeader() throws Exception {
        var mvc = mvc(() -> {
            throw DrlProblemAdvice.notFound();
        });

        assertProblem(mvc, "ca-nhan", 404, "RESOURCE_NOT_FOUND", "NONE")
                .andExpect(jsonPath("$.errors", hasSize(0)))
                .andExpect(result -> assertThat(String.join(",", result.getResponse().getHeaders(HttpHeaders.VARY))
                        .split("\\s*,\\s*")).containsExactlyInAnyOrder("Origin", "Authorization"));
    }

    @ParameterizedTest
    @CsvSource({"ca-nhan, CA_NHAN, 101,", "lop, LOP, 111,", "don-vi, DON_VI,, 301"})
    void filtersCollectionsAndConcealsCrossScopeDetail(String slug, String expectedScope, Long studentId, Long staffId)
            throws Exception {
        var mvc = MockMvcBuilders.standaloneSetup(new ScopeFixture())
                .setControllerAdvice(new DrlProblemAdvice())
                .build();
        var identity = new UserIdentity(901, studentId, staffId);
        String identityKey = FoundationAuthzRequestContext.IDENTITY_ATTRIBUTE;

        mvc.perform(get(PATH + "/{id}", slug, 9007199254740993L).requestAttr(identityKey, identity))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").isString())
                .andExpect(jsonPath("$.id").value("9007199254740993"))
                .andExpect(jsonPath("$.allowedActions", hasSize(0)));

        mvc.perform(get(PATH + "/{id}", slug, 9007199254740994L).requestAttr(identityKey, identity))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("RESOURCE_NOT_FOUND"));

        mvc.perform(get(PATH, slug).requestAttr(identityKey, identity).queryParam("id", "9007199254740994"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(0)))
                .andExpect(jsonPath("$.page.totalElements").value(0))
                .andExpect(jsonPath("$.allowedActions", hasSize(0)))
                .andExpect(jsonPath("$.meta.moduleCode").value("DRL"))
                .andExpect(jsonPath("$.meta.scope").value(expectedScope));
    }

    @Test
    void anUnknownDynamicSlugDoesNotResolveAnObject() throws Exception {
        var mvc = MockMvcBuilders.standaloneSetup(new ScopeFixture())
                .setControllerAdvice(new DrlProblemAdvice())
                .build();

        mvc.perform(get(PATH + "/{id}", "unknown", 9007199254740993L)
                        .requestAttr(FoundationAuthzRequestContext.IDENTITY_ATTRIBUTE, new UserIdentity(901, 101L, 201L)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("RESOURCE_NOT_FOUND"));
    }

    private static ResultActions assertProblem(MockMvc mvc, String scope, int httpStatus, String code, String authzAction)
            throws Exception {
        return mvc.perform(post(PATH, scope).queryParam("privateValue", "hidden-from-instance"))
                .andExpect(status().is(httpStatus))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store, private"))
                .andExpect(jsonPath("$.status").value(httpStatus))
                .andExpect(jsonPath("$.errorCode").value(code))
                .andExpect(jsonPath("$.authzAction").value(authzAction))
                .andExpect(jsonPath("$.code").doesNotExist())
                .andExpect(jsonPath("$.type").isNotEmpty())
                .andExpect(jsonPath("$.title").isNotEmpty())
                .andExpect(jsonPath("$.detail").isNotEmpty())
                .andExpect(jsonPath("$.instance").value("/api/ctsv/drl/" + scope + "/contract-test"))
                .andExpect(jsonPath("$.traceId").isNotEmpty())
                .andExpect(jsonPath("$.timestamp").isNotEmpty())
                .andExpect(jsonPath("$.errors").isArray())
                .andExpect(content().string(not(containsString(DRIVER_DETAIL))));
    }

    private static MockMvc mvc(Runnable action) {
        Filter existingVary = (request, response, chain) -> {
            ((HttpServletResponse) response).addHeader(HttpHeaders.VARY, "Origin");
            chain.doFilter(request, response);
        };
        return MockMvcBuilders.standaloneSetup(new TestEndpoint(action))
                .addFilters(existingVary)
                .setControllerAdvice(new DrlProblemAdvice())
                .build();
    }

    private static RuntimeException sqlFailure(int sqlCode, String trigger) {
        return new DataIntegrityViolationException(DRIVER_DETAIL, driverFailure(sqlCode, trigger));
    }

    private static SQLServerException driverFailure(int sqlCode, String trigger) {
        var exception = mock(SQLServerException.class);
        when(exception.getErrorCode()).thenReturn(sqlCode);
        when(exception.getMessage()).thenReturn(DRIVER_DETAIL);
        if (trigger != null) {
            var metadata = mock(SQLServerError.class);
            when(metadata.getProcedureName()).thenReturn(trigger);
            when(exception.getSQLServerError()).thenReturn(metadata);
        }
        return exception;
    }

    @RestController
    @TestComponent
    static final class TestEndpoint {
        private final Runnable action;

        TestEndpoint(Runnable action) {
            this.action = action;
        }

        @PostMapping(PATH)
        void execute() {
            action.run();
        }
    }

    @RestController
    @TestComponent
    static final class ScopeFixture {
        private final Map<Long, Assignment> objects = Map.of(
                9007199254740993L, new Assignment(RoundState.OPEN, 101L, 111L, 201L, 301L),
                9007199254740994L, new Assignment(RoundState.OPEN, 102L, 112L, 202L, 302L));

        @GetMapping(PATH + "/{id}")
        Item read(@PathVariable String scope, @PathVariable long id, HttpServletRequest request) {
            if (!visible(requireDynamicScope(scope), id, request)) {
                throw DrlProblemAdvice.notFound();
            }
            return item(id);
        }

        @GetMapping(PATH)
        Map<String, Object> list(@PathVariable String scope, @RequestParam long id, HttpServletRequest request) {
            var dynamicScope = requireDynamicScope(scope);
            List<Item> items = visible(dynamicScope, id, request) ? List.of(item(id)) : List.of();
            return Map.of("items", items, "page", Map.of("number", 0, "size", 20,
                            "totalElements", items.size(), "totalPages", items.isEmpty() ? 0 : 1),
                    "allowedActions", List.of(), "meta", Map.of("moduleCode", "DRL", "scope", dynamicScope.name()));
        }

        private static DynamicScope requireDynamicScope(String slug) {
            return Stream.of(DynamicScope.values())
                    .filter(scope -> scope.urlSlug().equals(slug))
                    .findFirst()
                    .orElseThrow(DrlProblemAdvice::notFound);
        }

        private boolean visible(DynamicScope scope, long id, HttpServletRequest request) {
            var object = objects.get(id);
            return object != null && DrlAccessPolicy.resolve(
                    FoundationAuthzRequestContext.requireIdentity(request), scope, object).visible();
        }

        private static Item item(long id) {
            return new Item(Long.toString(id), List.of());
        }
    }

    record Item(String id, List<String> allowedActions) {}
}

package pbl6.ctsv.drl.controller;

import com.microsoft.sqlserver.jdbc.SQLServerError;
import com.microsoft.sqlserver.jdbc.SQLServerException;
import jakarta.servlet.Filter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.test.context.TestComponent;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.util.TestPropertyValues;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockServletContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.context.support.AnnotationConfigWebApplicationContext;
import org.springframework.web.servlet.config.annotation.EnableWebMvc;
import pbl6.ctsv.drl.authz.DrlAccess;
import pbl6.ctsv.drl.authz.DrlAccessPolicy.Assignment;
import pbl6.ctsv.drl.authz.DrlAccessPolicy;
import pbl6.ctsv.drl.dto.DrlWire.RoundStatus;
import pbl6.ctsv.drl.exception.DrlPathErrorResolver;
import pbl6.ctsv.drl.exception.DrlProblem.ErrorLocation;
import pbl6.ctsv.drl.exception.DrlProblem;
import pbl6.ctsv.drl.exception.DrlProblemAdvice;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.AuthorizationDecision;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.DenialReason;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.UserIdentity;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.foundation.api.FoundationAuthzRequestContext;
import pbl6.ctsv.foundation.api.FoundationSyncReadPort.ReadUnavailable;
import pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor.DynamicRoleCode;
import pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor.DynamicScope;
import pbl6.ctsv.foundation.authz.AuthzWebAdvice.AuthzException;
import pbl6.ctsv.foundation.authz.AuthzWebAdvice;
import pbl6.ctsv.foundation.authz.PermissionCatalogCache;
import pbl6.ctsv.hocbong.web.HocBongErrors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.not;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static pbl6.ctsv.foundation.api.FoundationAuthzPort.SubsystemCode.DRL;

class DrlContractTest {

    private static final String PATH = "/api/ctsv/drl/{scope}/contract-test";
    private static final String DRIVER_DETAIL = "private SQL and confidential constraint name";

    @ParameterizedTest
    @CsvSource({
            "51701, dbo.TR_RLDot_PhienBan, 409, DRL_ROUND_CHANGE_FORBIDDEN",
            "51702, TR_RLDot_PhienBan, 409, DRL_ROUND_RATING_SCALE_INVALID",
            "51703, TR_RLDot_PhienBan, 409, DRL_PUBLICATION_NOT_READY",
            "51705, TR_RLBieuMauCT_Nhom, 400, DRL_GUIDANCE_PARENT_INVALID",
            "51706, TR_RLKhoaDot_PhamVi, 409, DRL_FACULTY_SCOPE_LOCKED",
            "51707, TR_RLLopDot_PhamVi, 409, DRL_CLASS_SCOPE_LOCKED",
            "51708, TR_RLLopDot_PhamVi, 409, DRL_CLASS_ALREADY_IN_ROUND",
            "51709, TR_RLKhoaDot_PhamVi, 409, DRL_PUBLISHED_ROSTER_LOCKED",
            "51709, TR_RLLopDot_PhamVi, 409, DRL_PUBLISHED_ROSTER_LOCKED",
            "51709, TR_RLPhieu_PhamVi, 409, DRL_PUBLISHED_ROSTER_LOCKED",
            "51710, TR_RLPhieu_PhamVi, 409, DRL_BALLOT_CHANGE_FORBIDDEN",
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
            throw DrlProblem.rejectedWrite(sqlFailure(sqlCode, trigger));
        });

        assertProblem(mvc, "quan-ly", httpStatus, publicCode, "NONE");
    }

    @ParameterizedTest
    @CsvSource({
            "2627, dbo.RLPhieu, UQ_RLPhieu_HocKy_SinhVien, 409, DRL_STUDENT_BALLOT_EXISTS_IN_SEMESTER",
            "2601, dbo.RLPhieu, UQ_RLPhieu_SV, 409, DRL_STUDENT_BALLOT_EXISTS_IN_SEMESTER",
            "2627, dbo.RLPhieu, UQ_RLPhieu_SV, 409, DRL_STUDENT_BALLOT_EXISTS_IN_SEMESTER",
            "2627, dbo.RLPhieu, UQ_RLPhieu_SV_Other, 500, INTERNAL_ERROR",
            "2601, other.RLPhieu, UQ_RLPhieu_HocKy_SinhVien, 500, INTERNAL_ERROR",
            "547, dbo.RLPhieu, UQ_RLPhieu_HocKy_SinhVien, 500, INTERNAL_ERROR"
    })
    void mapsOnlyKnownBallotKeysAfterRollback(int sqlCode, String table, String key, int status, String publicCode)
            throws Exception {
        var sql = driverFailure(sqlCode, null);
        // SQL Server reports the constraint first for 2627 and the table first for 2601.
        String names = sqlCode == 2627 ? "'" + key + "' on '" + table + "'" : "'" + table + "' index '" + key + "'";
        when(sql.getMessage()).thenReturn(DRIVER_DETAIL + " " + names);
        var batch = new SQLException(DRIVER_DETAIL);
        batch.setNextException(sql);
        var failure = new DataIntegrityViolationException(DRIVER_DETAIL, batch);
        var problem = DrlProblem.rejectedWrite(failure);
        assertThat(problem.getCause()).isSameAs(failure);
        var mvc = mvc(() -> { throw problem; });
        assertProblem(mvc, "quan-ly", status, publicCode, "NONE")
                .andExpect(content().string(not(containsString(key))));
    }

    @Test
    void ignoresBallotKeyNamesInDuplicateValues() throws Exception {
        var sql = driverFailure(2627, null);
        when(sql.getMessage()).thenReturn("Violation of UNIQUE KEY constraint 'UQ_Other' on 'dbo.Other'. "
                + "The duplicate key value is ('UQ_RLPhieu_SV', 'dbo.RLPhieu').");
        var mvc = mvc(() -> {
            throw DrlProblem.rejectedWrite(new DataIntegrityViolationException(DRIVER_DETAIL, sql));
        });
        assertProblem(mvc, "quan-ly", 500, "INTERNAL_ERROR", "NONE");
    }

    @Test
    void onlyRoundCreationCanLocateAnInvalidRatingScaleOnTheSubmittedForm() throws Exception {
        var roundCreate = mvc(() -> {
            throw DrlProblem.rejectedRoundCreate(sqlFailure(51702, "TR_RLDot_PhienBan"));
        });
        assertProblem(roundCreate, "quan-ly", 409, "DRL_ROUND_RATING_SCALE_INVALID", "NONE")
                .andExpect(jsonPath("$.errors", hasSize(1)))
                .andExpect(jsonPath("$.errors[0].scope").value("FIELD"))
                .andExpect(jsonPath("$.errors[0].field").value("formVersionId"))
                .andExpect(jsonPath("$.errors[0].code").value("DRL_ROUND_RATING_SCALE_INVALID"));

        var otherWrite = mvc(() -> {
            throw DrlProblem.rejectedWrite(sqlFailure(51702, "TR_RLDot_PhienBan"));
        });
        assertProblem(otherWrite, "quan-ly", 409, "DRL_ROUND_RATING_SCALE_INVALID", "NONE")
                .andExpect(jsonPath("$.errors", hasSize(0)));

        var otherConflict = mvc(() -> {
            throw DrlProblem.rejectedRoundCreate(sqlFailure(51701, "TR_RLDot_PhienBan"));
        });
        assertProblem(otherConflict, "quan-ly", 409, "DRL_ROUND_CHANGE_FORBIDDEN", "NONE")
                .andExpect(jsonPath("$.errors", hasSize(0)));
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
            throw DrlProblem.rejectedWrite(sqlFailure(sqlCode, trigger));
        });

        assertProblem(mvc, "quan-ly", 500, "INTERNAL_ERROR", "NONE")
                .andExpect(jsonPath("$.errors", hasSize(0)));
    }

    @Test
    void resolvesVerifiedTriggerMetadataFromTheJdbcNextException() throws Exception {
        var batch = new SQLException(DRIVER_DETAIL);
        batch.setNextException(driverFailure(51703, "TR_RLDot_PhienBan"));
        var mvc = mvc(() -> {
            throw DrlProblem.rejectedWrite(new DataIntegrityViolationException(DRIVER_DETAIL, batch));
        });

        assertProblem(mvc, "quan-ly", 409, "DRL_PUBLICATION_NOT_READY", "NONE");
    }

    @ParameterizedTest
    @CsvSource({"51705, TR_RLBieuMauCT_Nhom, REQUEST, request",
            "51714, TR_RLPhieuDiemCT_Diem, FIELD, scores",
            "51715, TR_RLPhieuDiemCT_Diem, FIELD, scores",
            "51726, RL_TaoBieuMau, REQUEST, request"})
    void reportsOnlySafeFallbackLocations(int sqlCode, String trigger, String scope, String field) throws Exception {
        var mvc = mvc(() -> {
            throw DrlProblem.rejectedWrite(sqlFailure(sqlCode, trigger));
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
            throw DrlProblem.forbidden(AuthorizationDecision.deny(reason));
        });

        assertProblem(mvc, "don-vi", 403, reason.name(), action)
                .andExpect(jsonPath("$.errors", hasSize(0)));
    }

    @Test
    void concealsAnUnreachableObjectAndPreservesExistingVaryHeader() throws Exception {
        var mvc = mvc(() -> {
            throw DrlProblem.notFound();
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
        var mvc = scopeMvc(dynamicReadPermissions());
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
    void assignmentAloneDoesNotGrantReadAccessToClassDetailOrCollection() throws Exception {
        var authz = dynamicReadPermissions();
        when(authz.checkDynamic(DynamicRoleCode.LOP_TRUONG, DRL, "drl.class.read"))
                .thenReturn(AuthorizationDecision.deny(DenialReason.PERMISSION_DENIED));
        var mvc = scopeMvc(authz);
        String identityKey = FoundationAuthzRequestContext.IDENTITY_ATTRIBUTE;
        var leader = new UserIdentity(901, 111L, null);

        mvc.perform(get(PATH + "/{id}", "lop", 9007199254740993L).requestAttr(identityKey, leader))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("PERMISSION_DENIED"))
                .andExpect(jsonPath("$.authzAction").value("NONE"));

        mvc.perform(get(PATH, "lop").queryParam("id", "9007199254740993").requestAttr(identityKey, leader))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("PERMISSION_DENIED"));
    }

    @ParameterizedTest
    @CsvSource({"LOP_TRUONG, 111,", "GVCN,, 201"})
    void eitherActiveClassRoleSufficesOnlyForTheAssignedClass(DynamicRoleCode inactive, Long student, Long staff)
            throws Exception {
        var authz = dynamicReadPermissions();
        when(authz.checkDynamic(inactive, DRL, "drl.class.read"))
                .thenReturn(AuthorizationDecision.deny(DenialReason.FEATURE_DISABLED_BY_KILLSWITCH));
        var mvc = scopeMvc(authz);
        var bothRoles = new UserIdentity(901, 111L, 201L);
        String identityKey = FoundationAuthzRequestContext.IDENTITY_ATTRIBUTE;

        mvc.perform(get(PATH + "/{id}", "lop", 9007199254740994L).requestAttr(identityKey, bothRoles))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("RESOURCE_NOT_FOUND"));
        verifyNoInteractions(authz);

        mvc.perform(get(PATH + "/{id}", "lop", 9007199254740993L)
                        .requestAttr(identityKey, new UserIdentity(902, student, staff)))
                .andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("FEATURE_DISABLED_BY_KILLSWITCH"))
                .andExpect(jsonPath("$.authzAction").value("RELOAD_CAPABILITIES"));

        mvc.perform(get(PATH + "/{id}", "lop", 9007199254740993L).requestAttr(identityKey, bothRoles))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value("9007199254740993"));
    }

    @ParameterizedTest
    @CsvSource({"ca-nhan, CA_NHAN, 101,", "lop, LOP, 111,", "don-vi, DON_VI,, 301"})
    void hidesDraftRoundAcrossAllDynamicScopesAndAllowsPublishedReadOnly(
            String slug, String expectedScope, Long studentId, Long staffId) throws Exception {
        var authz = dynamicReadPermissions();
        var mvc = scopeMvc(authz);
        var identity = new UserIdentity(901, studentId, staffId);
        String identityKey = FoundationAuthzRequestContext.IDENTITY_ATTRIBUTE;

        mvc.perform(get(PATH + "/{id}", slug, 9007199254740995L).requestAttr(identityKey, identity))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("RESOURCE_NOT_FOUND"));
        mvc.perform(get(PATH, slug).requestAttr(identityKey, identity).queryParam("id", "9007199254740995"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(0)))
                .andExpect(jsonPath("$.page.totalElements").value(0))
                .andExpect(jsonPath("$.meta.scope").value(expectedScope));
        verifyNoInteractions(authz);

        mvc.perform(get(PATH + "/{id}", slug, 9007199254740996L).requestAttr(identityKey, identity))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value("9007199254740996"))
                .andExpect(jsonPath("$.allowedActions", hasSize(0)));
    }

    @Test
    void managementGuardEnforcesAllowAndDenialDecisions() {
        var authz = mock(FoundationAuthzPort.class);
        when(authz.checkManagement(17L, DRL, DrlAccess.MANAGE)).thenReturn(AuthorizationDecision.allow());
        DrlAccess.requireManage(authz, 17L);

        for (var reason : List.of(DenialReason.PERMISSION_DENIED, DenialReason.PERMISSION_REVOKED_OR_CHANGED,
                DenialReason.FEATURE_DISABLED_BY_KILLSWITCH)) {
            var denial = AuthorizationDecision.deny(reason);
            when(authz.checkManagement(18L, DRL, DrlAccess.MANAGE)).thenReturn(denial);
            assertThatThrownBy(() -> DrlAccess.requireManage(authz, 18L))
                    .isInstanceOf(DrlProblem.class)
                    .satisfies(error -> {
                        var problem = (DrlProblem) error;
                        assertThat(problem.status().value()).isEqualTo(403);
                        assertThat(problem.errorCode()).isEqualTo(denial.errorCode());
                        assertThat(problem.authzAction()).isEqualTo(denial.authzAction());
                    });
        }
    }

    @Test
    void genericProblemFactoriesPreserveStatusCodeTitleAndLocations() throws Exception {
        var conflictMvc = mvc(() -> {
            throw DrlProblem.conflict("DRL_SAMPLE_CONFLICT", "Xung đột nghiệp vụ", "Không thể thực hiện.",
                    List.of(new ErrorLocation("FIELD", "sample", "DRL_SAMPLE_CONFLICT", "Chi tiết.")));
        });
        assertProblem(conflictMvc, "quan-ly", 409, "DRL_SAMPLE_CONFLICT", "NONE")
                .andExpect(jsonPath("$.title").value("Xung đột nghiệp vụ"))
                .andExpect(jsonPath("$.errors", hasSize(1)))
                .andExpect(jsonPath("$.errors[0].field").value("sample"));

        var unprocessableMvc = mvc(() -> {
            throw DrlProblem.unprocessable("DRL_SAMPLE_UNPROCESSABLE", "Chưa đủ điều kiện", "Thiếu dữ liệu.");
        });
        assertProblem(unprocessableMvc, "quan-ly", 422, "DRL_SAMPLE_UNPROCESSABLE", "NONE")
                .andExpect(jsonPath("$.title").value("Chưa đủ điều kiện"))
                .andExpect(jsonPath("$.errors", hasSize(0)));

        var tooLargeMvc = mvc(() -> {
            throw DrlProblem.payloadTooLarge("Giới hạn 32 KiB.");
        });
        assertProblem(tooLargeMvc, "quan-ly", 413, "PAYLOAD_TOO_LARGE", "NONE")
                .andExpect(jsonPath("$.detail").value("Giới hạn 32 KiB."));
    }

    private static MockMvc scopeMvc(FoundationAuthzPort authz) {
        return MockMvcBuilders.standaloneSetup(new ScopeFixture(authz))
                .setControllerAdvice(new DrlProblemAdvice())
                .build();
    }

    private static FoundationAuthzPort dynamicReadPermissions() {
        var authz = mock(FoundationAuthzPort.class);
        var allow = AuthorizationDecision.allow();
        when(authz.checkDynamic(DynamicRoleCode.SINH_VIEN, DRL, "drl.self.read")).thenReturn(allow);
        when(authz.checkDynamic(DynamicRoleCode.LOP_TRUONG, DRL, "drl.class.read")).thenReturn(allow);
        when(authz.checkDynamic(DynamicRoleCode.GVCN, DRL, "drl.class.read")).thenReturn(allow);
        when(authz.checkDynamic(DynamicRoleCode.KHOA, DRL, "drl.unit.read")).thenReturn(allow);
        return authz;
    }

    @Test
    void anUnknownDynamicSlugDoesNotResolveAnObject() throws Exception {
        var mvc = scopeMvc(dynamicReadPermissions());

        mvc.perform(get(PATH + "/{id}", "unknown", 9007199254740993L)
                        .requestAttr(FoundationAuthzRequestContext.IDENTITY_ATTRIBUTE, new UserIdentity(901, 101L, 201L)))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.errorCode").value("RESOURCE_NOT_FOUND"));
    }

    @Test
    void handlesReadUnavailableRuntimeIoNotAcceptableAndMethodNotAllowedAsProblemDetail() throws Exception {
        assertThatThrownBy(() -> DrlProblem.forbidden(null))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> DrlProblem.forbidden(AuthorizationDecision.allow()))
                .isInstanceOf(IllegalArgumentException.class);

        var unavailableMvc = mvc(() -> {
            throw new ReadUnavailable("SYNC_IN_PROGRESS", DRIVER_DETAIL);
        });
        assertProblem(unavailableMvc, "quan-ly", 503, "SYNC_IN_PROGRESS", "NONE")
                .andExpect(jsonPath("$.errors", hasSize(0)));

        var runtimeMvc = mvc(() -> {
            throw new IllegalStateException(DRIVER_DETAIL);
        });
        assertProblem(runtimeMvc, "quan-ly", 500, "INTERNAL_ERROR", "NONE")
                .andExpect(jsonPath("$.errors", hasSize(0)));

        try (var app = new AnnotationConfigWebApplicationContext()) {
            app.setServletContext(new MockServletContext());
            TestPropertyValues.of("ctsv.foundation.enabled=true", "ctsv.auth.enabled=true").applyTo(app);
            app.register(CoexistenceWebConfig.class);
            app.refresh();
            var sharedMvc = MockMvcBuilders.webAppContextSetup(app).build();

            var authzContext = new AuthzWebAdvice.AuthzRequestContext(
                    null, new UserIdentity(901L, null, 42L), List.of(), 7L, 12L);
            String authzAttr = AuthzWebAdvice.AuthzRequestContext.REQUEST_ATTRIBUTE;

            sharedMvc.perform(get(PATH, "quan-ly").requestAttr(authzAttr, authzContext))
                    .andExpect(status().isOk())
                    .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store, private"))
                    .andExpect(header().string(HttpHeaders.VARY, containsString(HttpHeaders.AUTHORIZATION)))
                    .andExpect(header().string(AuthzWebAdvice.HEADER_REVISION, "c7-u12"));

            sharedMvc.perform(post(PATH, "quan-ly").requestAttr(authzAttr, authzContext))
                    .andExpect(status().isInternalServerError())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                    .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store, private"))
                    .andExpect(header().string(AuthzWebAdvice.HEADER_REVISION, "c7-u12"))
                    .andExpect(jsonPath("$.errorCode").value("INTERNAL_ERROR"))
                    .andExpect(content().string(not(containsString(DRIVER_DETAIL))));

            sharedMvc.perform(get(PATH, "quan-ly").accept(MediaType.APPLICATION_XML))
                    .andExpect(status().isNotAcceptable())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                    .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store, private"))
                    .andExpect(header().string(HttpHeaders.VARY, containsString(HttpHeaders.AUTHORIZATION)))
                    .andExpect(jsonPath("$.errorCode").value("NOT_ACCEPTABLE"))
                    .andExpect(jsonPath("$.code").doesNotExist());

            sharedMvc.perform(delete(PATH, "quan-ly"))
                    .andExpect(status().isMethodNotAllowed())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                    .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store, private"))
                    .andExpect(header().string(HttpHeaders.VARY, containsString(HttpHeaders.AUTHORIZATION)))
                    .andExpect(header().exists(HttpHeaders.ALLOW))
                    .andExpect(jsonPath("$.errorCode").value("METHOD_NOT_ALLOWED"))
                    .andExpect(jsonPath("$.code").doesNotExist());

            // Foundation AuthzException (503 DEPENDENCY_UNAVAILABLE) must pass through to AuthzWebAdvice.
            sharedMvc.perform(get(PATH + "/authz-down", "quan-ly").requestAttr(authzAttr, authzContext))
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                    .andExpect(header().string(HttpHeaders.CACHE_CONTROL, "no-store, private"))
                    .andExpect(header().string(AuthzWebAdvice.HEADER_REVISION, "c7-u12"))
                    .andExpect(jsonPath("$.errorCode").value("DEPENDENCY_UNAVAILABLE"));

            // Teammate HocBong 405 must still be handled by HocBongErrors.MethodErrors without DRL shadowing.
            sharedMvc.perform(delete("/api/ctsv/hoc-bong/contract-probe"))
                    .andExpect(status().isMethodNotAllowed())
                    .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                    .andExpect(header().exists(HttpHeaders.ALLOW))
                    .andExpect(jsonPath("$.errorCode").value("METHOD_NOT_ALLOWED"))
                    .andExpect(jsonPath("$.title").value("Method Not Allowed"));

            // Non-DRL 406 must not be intercepted by DRL's path-scoped resolver.
            sharedMvc.perform(get("/api/ctsv/hoc-bong/contract-probe").accept(MediaType.APPLICATION_XML))
                    .andExpect(status().isNotAcceptable())
                    .andExpect(content().string(""));
        }
    }

    @TestConfiguration(proxyBeanMethods = false)
    @EnableWebMvc
    @Import({DrlProblemAdvice.class, DrlPathErrorResolver.class, HocBongErrors.MethodErrors.class,
            IoEndpoint.class, HocBongProbeEndpoint.class})
    static class CoexistenceWebConfig {
        @Bean
        AuthzWebAdvice authzWebAdvice() {
            return new AuthzWebAdvice((PermissionCatalogCache) null);
        }
    }

    @RestController
    @TestComponent
    static final class IoEndpoint {
        @PostMapping(value = PATH, produces = MediaType.APPLICATION_JSON_VALUE)
        Map<String, String> failIo() throws IOException {
            throw new IOException(DRIVER_DETAIL);
        }

        @GetMapping(value = PATH, produces = MediaType.APPLICATION_JSON_VALUE)
        Map<String, String> jsonOnly() {
            return Map.of("ok", "true");
        }

        @GetMapping(value = PATH + "/authz-down", produces = MediaType.APPLICATION_JSON_VALUE)
        Map<String, String> authzUnavailable() {
            throw AuthzException.unavailable();
        }
    }

    @RestController
    @TestComponent
    static final class HocBongProbeEndpoint {
        @GetMapping(value = "/api/ctsv/hoc-bong/contract-probe", produces = MediaType.APPLICATION_JSON_VALUE)
        Map<String, String> read() {
            return Map.of("module", "hocbong");
        }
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
        private final FoundationAuthzPort authz;
        private final Map<Long, Assignment> objects = Map.of(
                9007199254740993L, new Assignment(RoundStatus.OPEN, 101L, 111L, 201L, 301L),
                9007199254740994L, new Assignment(RoundStatus.OPEN, 102L, 112L, 202L, 302L),
                9007199254740995L, new Assignment(RoundStatus.DRAFT, 101L, 111L, 201L, 301L),
                9007199254740996L, new Assignment(RoundStatus.PUBLISHED, 101L, 111L, 201L, 301L));

        ScopeFixture(FoundationAuthzPort authz) {
            this.authz = authz;
        }

        @GetMapping(PATH + "/{id}")
        Item read(@PathVariable String scope, @PathVariable long id, HttpServletRequest request) {
            if (!visible(requireDynamicScope(scope), id, request)) {
                throw DrlProblem.notFound();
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
                    .orElseThrow(DrlProblem::notFound);
        }

        private boolean visible(DynamicScope scope, long id, HttpServletRequest request) {
            var object = objects.get(id);
            if (object == null) {
                return false;
            }
            var access = DrlAccessPolicy.resolve(FoundationAuthzRequestContext.requireIdentity(request), scope, object);
            if (!access.visible()) {
                return false;
            }
            String permission = switch (scope) {
                case CA_NHAN -> "drl.self.read";
                case LOP -> "drl.class.read";
                case DON_VI -> "drl.unit.read";
            };
            AuthorizationDecision decision = null;
            for (var role : access.roles()) {
                decision = authz.checkDynamic(role, DRL, permission);
                if (decision.allowed()) {
                    return true;
                }
            }
            throw DrlProblem.forbidden(decision);
        }

        private static Item item(long id) {
            return new Item(Long.toString(id), List.of());
        }
    }

    record Item(String id, List<String> allowedActions) {}
}

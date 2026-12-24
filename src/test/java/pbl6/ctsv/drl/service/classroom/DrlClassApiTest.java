package pbl6.ctsv.drl.service.classroom;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import pbl6.ctsv.drl.controller.DrlClassController;
import pbl6.ctsv.drl.dto.DrlWire.RoundStatus;
import pbl6.ctsv.drl.exception.DrlProblemAdvice;
import pbl6.ctsv.drl.repository.classroom.DrlClassRepository;
import pbl6.ctsv.drl.repository.classroom.DrlClassRepository.AssignmentRoles;
import pbl6.ctsv.drl.repository.classroom.DrlClassRepository.Ballot;
import pbl6.ctsv.drl.repository.classroom.DrlClassRepository.Cell;
import pbl6.ctsv.drl.repository.form.DrlFormRepository;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.AuthorizationDecision;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.DenialReason;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.UserIdentity;
import pbl6.ctsv.foundation.api.FoundationAuthzRequestContext;
import pbl6.ctsv.foundation.api.StaffReferenceSource;
import pbl6.ctsv.foundation.api.StudentReferenceSource;

import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.argThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static pbl6.ctsv.drl.service.classroom.DrlClassServiceTest.NOW;
import static pbl6.ctsv.drl.service.classroom.DrlClassServiceTest.ballot;
import static pbl6.ctsv.drl.service.classroom.DrlClassServiceTest.classroom;
import static pbl6.ctsv.drl.service.classroom.DrlClassServiceTest.form;
import static pbl6.ctsv.foundation.api.FoundationAuthzPort.SubsystemCode.DRL;
import static pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor.DynamicRoleCode.LOP_TRUONG;

class DrlClassApiTest {
    private static final String PATH = "/api/ctsv/drl/lop/lop-dot";
    private DrlClassRepository store;
    private DrlFormRepository forms;
    private FoundationAuthzPort authz;
    private MockMvc mvc;

    @BeforeEach
    void setup() {
        store = mock(DrlClassRepository.class);
        forms = mock(DrlFormRepository.class);
        authz = mock(FoundationAuthzPort.class);
        var transactions = mock(PlatformTransactionManager.class);
        when(transactions.getTransaction(any())).thenReturn(mock(TransactionStatus.class));
        when(authz.checkDynamic(any(), eq(DRL), anyString())).thenReturn(AuthorizationDecision.allow());
        var row = classroom(NOW.minusSeconds(10), null);
        when(store.find(31)).thenReturn(Optional.of(row));
        when(store.assignedRoles(any(), any())).thenReturn(new AssignmentRoles(false, false));
        when(store.assignedRoles(21L, null)).thenReturn(new AssignmentRoles(true, false));
        when(store.assignedRoles(21L, 121L)).thenReturn(new AssignmentRoles(true, true));
        when(store.serverTime()).thenReturn(NOW);
        when(store.ballots(31)).thenReturn(List.of(ballot(true, false)));
        when(store.findBallot(31, 41)).thenReturn(Optional.of(ballot(true, false)));
        when(store.assigned(21L, null, true, false, RoundStatus.OPEN)).thenReturn(List.of(row));
        when(store.scoredRoster(31)).thenReturn(List.of(new Ballot(41, 31, 21, true, NOW.minusSeconds(100),
                null, false, null, null, null, "2.4", null, null, null, null)));
        when(store.ballotCells(31, 41)).thenReturn(List.of(new Cell(41, "101", "2.4", null)));
        when(forms.load(71)).thenReturn(form());
        var students = mock(StudentReferenceSource.class);
        when(students.studentIdentities(any())).thenReturn(Map.of(21L,
                new StudentReferenceSource.StudentIdentity(21, "00123", "Sinh viên kiểm thử", 81L)));
        mvc = MockMvcBuilders.standaloneSetup(new DrlClassController(new DrlClassService(
                        store, forms, transactions, authz, students, mock(StaffReferenceSource.class))))
                .setControllerAdvice(new DrlProblemAdvice()).build();
    }

    @Test
    void assignedListUsesCollectionHeadersAndWholeClassCountsWithoutLoadingCriterionRows() throws Exception {
        mvc.perform(as(21L, null, get(PATH))).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control", "no-store, private"))
                .andExpect(header().string("Vary", "Authorization"))
                .andExpect(jsonPath("$.items", hasSize(1)))
                .andExpect(jsonPath("$.items[0].classRoundId").value("31"))
                .andExpect(jsonPath("$.items[0].studentCount").value(1))
                .andExpect(jsonPath("$.items[0].selfConfirmedCount").value(1))
                .andExpect(jsonPath("$.items[0].blockerCount").value(1))
                .andExpect(jsonPath("$.items[0].lockOverviewAvailable").value(true))
                .andExpect(jsonPath("$.items[0].allowedActions", hasSize(0)))
                .andExpect(jsonPath("$.page.totalElements").value(1))
                .andExpect(jsonPath("$.meta.scope").value("LOP"));
        verify(store, never()).cells(anyLong());
        verify(store, never()).ballotCells(anyLong(), anyLong());
        verifyNoInteractions(forms);
    }

    @Test
    void detailIsFlatAndShowsOnlyConfirmedSelfAndActualSavedClassScores() throws Exception {
        mvc.perform(as(21L, null, get(PATH + "/31/phieu/41"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.ballotId").value("41"))
                .andExpect(jsonPath("$.ballot").doesNotExist())
                .andExpect(jsonPath("$.studentCode").value("00123"))
                .andExpect(jsonPath("$.selfTotal").value("2.4"))
                .andExpect(jsonPath("$.classTotal", nullValue()))
                .andExpect(jsonPath("$.classScored").value(false))
                .andExpect(jsonPath("$.scores[0].selfScore").value("2.4"))
                .andExpect(jsonPath("$.scores[0].classScore", nullValue()))
                .andExpect(jsonPath("$.form.formVersionId").value("71"))
                .andExpect(jsonPath("$.classContext.classRoundId").value("31"))
                .andExpect(jsonPath("$.allowedActions[0]").value("update"));
    }

    @Test
    void advisorReadsWithoutWriteActionsAndCannotSaveEvenWithGlobalPermissions() throws Exception {
        mvc.perform(as(null, 121L, get(PATH + "/31/phieu/41"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.allowedActions", hasSize(0)))
                .andExpect(jsonPath("$.classContext.lockOverviewAvailable").value(false));
        mvc.perform(as(null, 121L, put(PATH + "/31/phieu/41/diem").contentType(MediaType.TEXT_PLAIN).content("broken")))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.errorCode").value("PERMISSION_DENIED"));
        verify(store, never()).save(anyLong(), any(), any(), any());
    }

    @Test
    void advisorPermissionStillReadsWhenTheSameActorsLeaderPermissionIsDenied() throws Exception {
        when(authz.checkDynamic(LOP_TRUONG, DRL, "drl.class.read"))
                .thenReturn(AuthorizationDecision.deny(DenialReason.PERMISSION_DENIED));
        when(store.assigned(21L, 121L, false, true, RoundStatus.OPEN))
                .thenReturn(List.of(classroom(NOW.minusSeconds(10), null)));
        mvc.perform(as(21L, 121L, get(PATH))).andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(1)));
    }

    @Test
    void profilesWithoutAnOpenOrPublishedClassAssignmentAreForbiddenEvenWhenCatalogPermissionsAllow() throws Exception {
        mvc.perform(as(null, 121L, get(PATH))).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("PERMISSION_DENIED"))
                .andExpect(jsonPath("$.authzAction").value("NONE"));
        mvc.perform(as(22L, null, get(PATH))).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("PERMISSION_DENIED"));
        verifyNoInteractions(authz);
    }

    @Test
    void anUnassignedAdvisorProfileDoesNotOverrideTheAssignedLeadersDeniedReadPermission() throws Exception {
        when(store.assignedRoles(21L, 121L)).thenReturn(new AssignmentRoles(true, false));
        when(authz.checkDynamic(LOP_TRUONG, DRL, "drl.class.read"))
                .thenReturn(AuthorizationDecision.deny(DenialReason.PERMISSION_REVOKED_OR_CHANGED));
        mvc.perform(as(21L, 121L, get(PATH))).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("PERMISSION_REVOKED_OR_CHANGED"))
                .andExpect(jsonPath("$.authzAction").value("RELOAD_CAPABILITIES"));
    }

    @Test
    void aHistoricalAssigneeCanReadAnEmptyActiveListWithoutLosingTheirClassIdentity() throws Exception {
        when(store.assigned(21L, null, true, false, RoundStatus.OPEN)).thenReturn(List.of());
        mvc.perform(as(21L, null, get(PATH))).andExpect(status().isOk())
                .andExpect(jsonPath("$.items", hasSize(0)))
                .andExpect(jsonPath("$.page.totalElements").value(0))
                .andExpect(jsonPath("$.meta.scope").value("LOP"));
    }

    @Test
    void foreignClassAndWrongBallotReturn404BeforePermissionOrMalformedPayload() throws Exception {
        mvc.perform(as(22L, null, put(PATH + "/31/phieu/41/diem").contentType(MediaType.TEXT_PLAIN).content("bad")))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.errorCode").value("RESOURCE_NOT_FOUND"));
        mvc.perform(as(21L, null, put(PATH + "/31/phieu/999/diem").contentType(MediaType.TEXT_PLAIN).content("bad")))
                .andExpect(status().isNotFound()).andExpect(jsonPath("$.errorCode").value("RESOURCE_NOT_FOUND"));
        verifyNoInteractions(authz);
    }

    @Test
    void beforeClassStartRosterHidesAllScoresAndRejectsClassFiltersAndDirectDetail() throws Exception {
        when(store.find(31)).thenReturn(Optional.of(classroom(NOW.plusSeconds(1), null)));
        mvc.perform(as(21L, null, get(PATH + "/31/phieu"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.items[0].selfConfirmed").value(true))
                .andExpect(jsonPath("$.items[0].selfTotal", nullValue()))
                .andExpect(jsonPath("$.items[0].classScored", nullValue()))
                .andExpect(jsonPath("$.items[0].classTotal", nullValue()))
                .andExpect(jsonPath("$.items[0].lockedClassTotal", nullValue()))
                .andExpect(jsonPath("$.items[0].blockingReasons", hasSize(0)));
        mvc.perform(as(21L, null, get(PATH + "/31/phieu").queryParam("status", "CLASS_SAVED")))
                .andExpect(status().isForbidden()).andExpect(jsonPath("$.authzAction").value("NONE"));
        mvc.perform(as(21L, null, get(PATH + "/31/phieu/41"))).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.errorCode").value("ACTION_FORBIDDEN_IN_STATE"));
        verify(store, never()).cells(anyLong());
        verify(store, never()).ballotCells(anyLong(), anyLong());
        verify(store, never()).scoredRoster(anyLong());
        verifyNoInteractions(forms);
    }

    @Test
    void staleWriteChecksLockedStateBeforeUnconfirmedStudentAndMalformedBody() throws Exception {
        when(store.find(31)).thenReturn(Optional.of(classroom(NOW.minusSeconds(10), NOW)));
        when(store.ballots(31)).thenReturn(List.of(ballot(false, false)));
        when(store.findBallot(31, 41)).thenReturn(Optional.of(ballot(false, false)));
        mvc.perform(as(21L, null, put(PATH + "/31/phieu/41/diem").contentType(MediaType.TEXT_PLAIN).content("bad")))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.errorCode").value("DRL_CLASS_RESULT_LOCKED"));
    }

    @Test
    void saveNormalizesTheWholeClassColumnAndReturns204WithoutPreconditionHeaders() throws Exception {
        mvc.perform(as(21L, null, put(PATH + "/31/phieu/41/diem").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"scores\":[{\"criterionId\":\"101\",\"classScore\":\"2.35\"}]}")))
                .andExpect(status().isNoContent()).andExpect(content().string(""))
                .andExpect(header().doesNotExist("ETag"));
        verify(store).save(eq(11L), any(Ballot.class), argThat(score -> score.total().equals("2.4")
                && score.scores().getFirst().value().equals("2.4")), eq(NOW));
    }

    @Test
    void writePermissionIsIndependentAndFoundationRevocationActionIsPreserved() throws Exception {
        when(authz.checkDynamic(LOP_TRUONG, DRL, "drl.class.read"))
                .thenReturn(AuthorizationDecision.deny(DenialReason.PERMISSION_REVOKED_OR_CHANGED));
        mvc.perform(as(21L, null, get(PATH + "/31"))).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.authzAction").value("RELOAD_CAPABILITIES"));
        mvc.perform(as(21L, null, put(PATH + "/31/phieu/41/diem").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"scores\":[{\"criterionId\":\"101\",\"classScore\":null}]}")))
                .andExpect(status().isNoContent());
    }

    @Test
    void missingCriterionAndInvalidValueErrorsIdentifyTheAuthorizedClassCell() throws Exception {
        mvc.perform(as(21L, null, put(PATH + "/31/phieu/41/diem").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"scores\":[]}"))).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errorCode").value("DRL_SCORE_DETAIL_INVALID"))
                .andExpect(jsonPath("$.errors[0].ballotId").value("41"))
                .andExpect(jsonPath("$.errors[0].criterionId").value("101"))
                .andExpect(jsonPath("$.errors[0].column").value("CLASS"));
        mvc.perform(as(21L, null, put(PATH + "/31/phieu/41/diem").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"scores\":[{\"criterionId\":\"101\",\"classScore\":\"2.300\"}]}")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errorCode").value("DRL_SCORE_DETAIL_INVALID"));
        verify(store, never()).save(anyLong(), any(), any(), any());
    }

    @Test
    void invalidJsonTypesUnknownAndDuplicateQueryAndUnsupportedSortAreRejected() throws Exception {
        mvc.perform(as(21L, null, put(PATH + "/31/phieu/41/diem").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"scores\":[{\"criterionId\":101,\"classScore\":\"2\"}]}")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"));
        mvc.perform(as(21L, null, get(PATH).queryParam("page", "0", "1"))).andExpect(status().isBadRequest());
        mvc.perform(as(21L, null, get(PATH).queryParam("studentId", "21"))).andExpect(status().isBadRequest());
        mvc.perform(as(21L, null, get(PATH).queryParam("roundLifecycle", "ALL"))).andExpect(status().isBadRequest());
        mvc.perform(as(21L, null, get(PATH + "/31/phieu").queryParam("sort", "classTotal")))
                .andExpect(status().isBadRequest());
        mvc.perform(as(21L, null, get(PATH + "/031"))).andExpect(status().isBadRequest());
    }

    @Test
    void scorePayloadEnforcesJsonUtf8AndOneMiBLimit() throws Exception {
        mvc.perform(as(21L, null, put(PATH + "/31/phieu/41/diem").contentType(MediaType.TEXT_PLAIN).content("{}")))
                .andExpect(status().isUnsupportedMediaType());
        mvc.perform(as(21L, null, put(PATH + "/31/phieu/41/diem").contentType("application/json;charset=UTF-16").content("{}")))
                .andExpect(status().isUnsupportedMediaType());
        mvc.perform(as(21L, null, put(PATH + "/31/phieu/41/diem").contentType(MediaType.APPLICATION_JSON)
                        .content(" ".repeat(1024 * 1024 + 1))))
                .andExpect(status().isPayloadTooLarge()).andExpect(jsonPath("$.errorCode").value("PAYLOAD_TOO_LARGE"));
    }

    @Test
    void closeAcceptsNoBodyOrEmptyObjectAndRejectsBusinessFields() throws Exception {
        when(store.ballots(31)).thenReturn(List.of(ballot(false, false)));
        mvc.perform(as(21L, null, post(PATH + "/31/chot-diem"))).andExpect(status().isNoContent())
                .andExpect(content().string(""));
        mvc.perform(as(21L, null, post(PATH + "/31/chot-diem").contentType(MediaType.APPLICATION_JSON).content("{}")))
                .andExpect(status().isNoContent());
        mvc.perform(as(21L, null, post(PATH + "/31/chot-diem").contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"x\"}"))).andExpect(status().isBadRequest());
    }

    @Test
    void closeBlockerErrorDoesNotReturnTheRosterOrStudentIdentity() throws Exception {
        mvc.perform(as(21L, null, post(PATH + "/31/chot-diem"))).andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("DRL_CLASS_LOCK_NOT_READY"))
                .andExpect(jsonPath("$.studentCode").doesNotExist())
                .andExpect(jsonPath("$.items").doesNotExist())
                .andExpect(jsonPath("$.errors", hasSize(0)));
        verify(store, never()).close(anyLong(), any(), any(), any());
    }

    private static MockHttpServletRequestBuilder as(Long studentId, Long staffId,
                                                    MockHttpServletRequestBuilder request) {
        return request.requestAttr(FoundationAuthzRequestContext.IDENTITY_ATTRIBUTE, new UserIdentity(11, studentId, staffId));
    }
}

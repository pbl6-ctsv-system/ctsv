package pbl6.ctsv.drl.dossier;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionStatus;
import pbl6.ctsv.drl.controller.DrlDossierController;
import pbl6.ctsv.drl.dto.DrlWire.RoundStatus;
import pbl6.ctsv.drl.dto.dossier.DrlDossierCommands.Meeting;
import pbl6.ctsv.drl.exception.DrlProblemAdvice;
import pbl6.ctsv.drl.reference.DrlReferenceData;
import pbl6.ctsv.drl.repository.classroom.DrlClassRepository;
import pbl6.ctsv.drl.repository.classroom.DrlClassRepository.Classroom;
import pbl6.ctsv.drl.repository.dossier.DrlDossierRepository;
import pbl6.ctsv.drl.repository.dossier.DrlDossierRepository.*;
import pbl6.ctsv.drl.repository.form.DrlFormRepository;
import pbl6.ctsv.drl.service.dossier.DrlDossierService;
import pbl6.ctsv.drl.service.dossier.pdf.DrlDossierPdfRenderer;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.*;
import pbl6.ctsv.foundation.api.FoundationAuthzRequestContext;
import pbl6.ctsv.foundation.api.StaffReferenceSource;
import pbl6.ctsv.foundation.api.StudentReferenceSource;
import pbl6.ctsv.shared.documents.ManagedDocuments;
import pbl6.ctsv.shared.files.ManagedFiles;

import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.nullValue;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;
import static pbl6.ctsv.foundation.api.FoundationAuthzPort.SubsystemCode.DRL;
import static pbl6.ctsv.foundation.api.SubsystemContextualRoleContributor.DynamicRoleCode.LOP_TRUONG;

/** Real HTTP/parser/application rules; SQL, transactions and public source/storage boundaries are MOCK. */
class DrlDossierApiTest {
    private static final String PATH = "/api/ctsv/drl/lop/lop-dot/31";
    private static final Instant NOW = Instant.parse("2026-12-22T00:00:00Z");
    private DrlClassRepository classes;
    private DrlDossierRepository store;
    private FoundationAuthzPort authz;
    private ManagedDocuments documents;
    private ManagedFiles files;
    private MockMvc mvc;

    @BeforeEach
    void setup() {
        classes = mock(DrlClassRepository.class);
        store = mock(DrlDossierRepository.class);
        authz = mock(FoundationAuthzPort.class);
        documents = mock(ManagedDocuments.class);
        files = mock(ManagedFiles.class);
        var manager = mock(PlatformTransactionManager.class);
        when(manager.getTransaction(any())).thenReturn(mock(TransactionStatus.class));
        when(classes.find(31)).thenReturn(Optional.of(classroom(NOW.minusSeconds(10))));
        when(classes.serverTime()).thenReturn(NOW);
        when(authz.checkDynamic(any(), eq(DRL), anyString())).thenReturn(AuthorizationDecision.allow());
        when(store.state(31)).thenReturn(state(null));
        when(store.meeting(31)).thenReturn(Meeting.EMPTY);
        when(store.ballots(31)).thenReturn(List.of(new Ballot(41, 21, 81L, false, false, "0.0",
                "KHONG_TU_DANH_GIA", null)));
        var students = mock(StudentReferenceSource.class);
        when(students.studentIdentities(any())).thenReturn(Map.of(21L,
                new StudentReferenceSource.StudentIdentity(21, "00123", "Sinh viên kiểm thử", 99L)));
        var staff = mock(StaffReferenceSource.class);
        when(staff.staffIdentities(any())).thenReturn(Map.of());
        var beans = new StaticListableBeanFactory(Map.of("files", files, "documents", documents));
        var service = new DrlDossierService(classes, store, mock(DrlFormRepository.class), manager, authz, students, staff,
                mock(DrlReferenceData.class), beans.getBeanProvider(ManagedFiles.class),
                beans.getBeanProvider(ManagedDocuments.class), new DrlDossierPdfRenderer());
        mvc = MockMvcBuilders.standaloneSetup(new DrlDossierController(service))
                .setControllerAdvice(new DrlProblemAdvice()).build();
    }

    @Test
    void assignedLeaderCanOpenAnIncompleteMeetingWithoutCreatingIt() throws Exception {
        mvc.perform(as(21L, null, get(PATH + "/hop"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.meeting.startedAt", nullValue()))
                .andExpect(jsonPath("$.attendanceSummary.unmarkedCount").value(1))
                .andExpect(jsonPath("$.allowedActions[0]").value("update"))
                .andExpect(header().string("Cache-Control", "no-store, private"));
        verify(store, never()).saveMeeting(anyLong(), any(), any(), anyLong());
        verifyNoInteractions(files, documents);
    }

    @Test
    void meetingPatchMergesBeforeValidatingAndKeepsNullAndMissingDistinct() throws Exception {
        var start = NOW.minusSeconds(60);
        when(store.meeting(31)).thenReturn(new Meeting(start, NOW, "Cũ", "Nội dung", "Đề nghị"));
        mvc.perform(as(21L, null, patch(PATH + "/hop").contentType("application/json")
                        .content("{\"location\":\"  Pho\\u0300ng\\r\\nA  \",\"recommendations\":null}")))
                .andExpect(status().isNoContent());
        verify(store).saveMeeting(eq(31L), any(), argThat(next -> next.location().equals("Phòng\nA")
                && next.startedAt().equals(start) && next.content().equals("Nội dung") && next.recommendations() == null), eq(11L));
        mvc.perform(as(21L, null, patch(PATH + "/hop").contentType("application/json")
                        .content("{\"endedAt\":\"2026-12-21T00:00:00Z\"}")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.errors[0].field").value("endedAt"));
    }

    @Test
    void afterScoreLockAttendanceRemainsEditableButADossierLocksBothSections() throws Exception {
        mvc.perform(as(21L, null, patch(PATH + "/diem-danh").contentType("application/json")
                        .content("{\"items\":[{\"ballotId\":\"41\",\"attendanceStatus\":\"PRESENT\"}]}")))
                .andExpect(status().isNoContent());
        when(store.state(31)).thenReturn(state(NOW));
        mvc.perform(as(21L, null, patch(PATH + "/hop").contentType("text/plain").content("bad")))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.errorCode").value("DRL_DOSSIER_STATE_CONFLICT"));
        mvc.perform(as(21L, null, patch(PATH + "/diem-danh").contentType("application/json").content("{}")))
                .andExpect(status().isConflict());
    }

    @Test
    void wrongClassAndAdvisorWriteAreRejectedBeforeMalformedPayload() throws Exception {
        mvc.perform(as(22L, null, patch(PATH + "/hop").contentType("text/plain").content("bad")))
                .andExpect(status().isNotFound());
        mvc.perform(as(null, 121L, patch(PATH + "/hop").contentType("text/plain").content("bad")))
                .andExpect(status().isForbidden());
        verify(store, never()).saveMeeting(anyLong(), any(), any(), anyLong());
    }

    @Test
    void rosterShowsNullAttendanceAndCannotBeFilteredByPrivateScores() throws Exception {
        mvc.perform(as(21L, null, get(PATH + "/diem-danh").queryParam("status", "UNMARKED")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.items[0].studentCode").value("00123"))
                .andExpect(jsonPath("$.items[0].attendanceStatus", nullValue()))
                .andExpect(jsonPath("$.items[0].selfScore").doesNotExist())
                .andExpect(jsonPath("$.page.totalElements").value(1));
        mvc.perform(as(21L, null, get(PATH + "/diem-danh").queryParam("sort", "selfScore")))
                .andExpect(status().isBadRequest());
    }

    @Test
    void strictPatchRejectsDuplicatesMissingStatusForeignBallotsAndUnknownFieldsWithoutWriting() throws Exception {
        for (String json : List.of("{\"location\":\"A\",\"location\":\"B\"}", "{}", "{\"startedAt\":123}", "{\"location\":2}")) {
            mvc.perform(as(21L, null, patch(PATH + "/hop").contentType("application/json").content(json)))
                    .andExpect(status().isBadRequest());
        }
        for (String json : List.of("{\"items\":[{\"ballotId\":\"41\"}]}",
                "{\"items\":[{\"ballotId\":\"41\",\"attendanceStatus\":\"PRESENT\"},{\"ballotId\":\"41\",\"attendanceStatus\":null}]}")) {
            mvc.perform(as(21L, null, patch(PATH + "/diem-danh").contentType("application/json").content(json)))
                    .andExpect(status().isBadRequest());
        }
        mvc.perform(as(21L, null, patch(PATH + "/diem-danh").contentType("application/json")
                        .content("{\"items\":[{\"ballotId\":\"999\",\"attendanceStatus\":null}]}")))
                .andExpect(status().isNotFound());
        verify(store, never()).saveAttendance(anyLong(), anyList(), anyMap(), anyLong());
    }

    @Test
    void beforeClassStartAllThreeChildReadsAreClosed() throws Exception {
        when(classes.find(31)).thenReturn(Optional.of(classroom(NOW.plusSeconds(1))));
        for (String child : List.of("/hop", "/diem-danh", "/ho-so")) {
            mvc.perform(as(21L, null, get(PATH + child))).andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.errorCode").value("ACTION_FORBIDDEN_IN_STATE"));
        }
    }

    @Test
    void manageOnlyReplayDoesNotGrantIndependentFileReadActions() throws Exception {
        completed();
        when(authz.checkDynamic(LOP_TRUONG, DRL, "drl.class.read"))
                .thenReturn(AuthorizationDecision.deny(DenialReason.PERMISSION_DENIED));
        mvc.perform(as(21L, null, post(PATH + "/ho-so"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.documents", hasSize(2)))
                .andExpect(jsonPath("$.documents[0].file.allowedActions", hasSize(0)));
        verify(store, never()).prepare(anyLong(), anyLong(), any(), any(), any(), anyString(), anyString());
    }

    @Test
    void currentSignedFileAndOpenSlotAppearOnTheClassDossierWithoutSignActions() throws Exception {
        completed();
        when(store.current(documents, docs().getFirst())).thenReturn(new ManagedDocuments.Document(
                601, 501, 701L, "BIEN_BAN", "Biên bản", 901, "bb-signed.pdf", 10,
                "a".repeat(64), 1, "c".repeat(64), List.of(
                new ManagedDocuments.Slot(1, 1, "lop_truong", 11L, null, 1, 1d, 2d, 3d, 4d, "signed"),
                new ManagedDocuments.Slot(2, 2, "gvcn", 12L, 121L, 1, 5d, 6d, 7d, 8d, "PENDING_SAVE"))));
        mvc.perform(as(21L, null, get(PATH + "/ho-so"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.documents[0].file.fileId").value("901"))
                .andExpect(jsonPath("$.documents[0].signingSlots[0].state").value("SIGNED"))
                .andExpect(jsonPath("$.documents[0].signingSlots[1].state").value("PENDING_SAVE"))
                .andExpect(jsonPath("$.documents[0].signingSlots[1].allowedActions", hasSize(0)));
        verify(files, never()).describeScoped(801);
    }

    @Test
    void replayRechecksManageAfterMetadataReads() throws Exception {
        completed();
        when(documents.describe(eq("DRL"), anyCollection())).thenAnswer(invocation -> {
            when(authz.checkDynamic(LOP_TRUONG, DRL, "drl.class.manage"))
                    .thenReturn(AuthorizationDecision.deny(DenialReason.PERMISSION_REVOKED_OR_CHANGED));
            return docs();
        });
        mvc.perform(as(21L, null, post(PATH + "/ho-so"))).andExpect(status().isForbidden())
                .andExpect(jsonPath("$.authzAction").value("RELOAD_CAPABILITIES"));
    }

    @Test
    void completionMarkerWithoutThePairCannotBeReportedAsACompleteEmptyDossier() throws Exception {
        when(store.state(31)).thenReturn(state(NOW));
        when(store.links(31)).thenReturn(List.of());
        mvc.perform(as(21L, null, get(PATH + "/ho-so"))).andExpect(status().isConflict());
    }

    @Test
    void typedMetadataConflictKeepsTheDossierErrorOnReadAndReplay() throws Exception {
        completed();
        when(documents.describe(eq("DRL"), anyCollection()))
                .thenThrow(new ManagedDocuments.Problem(409, "DOCUMENT_STATE_CONFLICT"));
        mvc.perform(as(21L, null, get(PATH + "/ho-so"))).andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("DRL_DOSSIER_STATE_CONFLICT"));
        mvc.perform(as(21L, null, post(PATH + "/ho-so"))).andExpect(status().isConflict())
                .andExpect(jsonPath("$.errorCode").value("DRL_DOSSIER_STATE_CONFLICT"));
    }

    @Test
    void meetingTimesOutsideSqlServerDateRangeAreFieldErrorsBeforeWriting() throws Exception {
        for (String field : List.of("startedAt", "endedAt")) {
            for (String time : List.of("0000-12-31T23:59:59Z", "+10000-01-01T00:00:00Z",
                    "9999-12-31T23:59:59.999999999Z")) {
                mvc.perform(as(21L, null, patch(PATH + "/hop").contentType("application/json")
                                .content("{\"" + field + "\":\"" + time + "\"}")))
                        .andExpect(status().isBadRequest())
                        .andExpect(jsonPath("$.errorCode").value("VALIDATION_ERROR"))
                        .andExpect(jsonPath("$.errors[0].field").value(field));
            }
        }
        verify(store, never()).saveMeeting(anyLong(), any(), any(), anyLong());
    }

    @Test
    void sqlDateRangeEndpointsRemainValidWithoutImposingACurrentYearRule() throws Exception {
        mvc.perform(as(21L, null, patch(PATH + "/hop").contentType("application/json").content(
                        "{\"startedAt\":\"0001-01-01T00:00:00Z\",\"endedAt\":\"9999-12-31T23:59:59.9999999Z\"}")))
                .andExpect(status().isNoContent());
        verify(store).saveMeeting(eq(31L), any(), argThat(next ->
                next.startedAt().equals(Instant.parse("0001-01-01T00:00:00Z"))
                        && next.endedAt().equals(Instant.parse("9999-12-31T23:59:59.9999999Z"))), eq(11L));
    }

    private void completed() {
        when(store.state(31)).thenReturn(state(NOW));
        when(store.links(31)).thenReturn(List.of(new Link(1, 501, "drl-dossier-1"), new Link(2, 502, "drl-dossier-1")));
        when(documents.describe(eq("DRL"), anyCollection())).thenReturn(docs());
        when(store.current(eq(documents), any(ManagedDocuments.Document.class)))
                .thenAnswer(invocation -> invocation.getArgument(1));
        when(files.describeScoped(anyLong())).thenAnswer(invocation -> new ManagedFiles.Scoped(
                new ManagedFiles.Info(invocation.getArgument(0), 11L, "drl.pdf", 10, "a".repeat(64), true), "module:drl", true));
    }

    private static List<ManagedDocuments.Document> docs() {
        return List.of(new ManagedDocuments.Document(601, 501, 701L, "BIEN_BAN", "Biên bản", 801, "bb.pdf",
                10, "a".repeat(64), 1, "c".repeat(64), List.of()),
                new ManagedDocuments.Document(602, 502, 702L, "BANG_TONG_HOP", "Tổng hợp", 802, "th.pdf",
                        10, "b".repeat(64), 1, "c".repeat(64), List.of()));
    }
    private static State state(Instant created) {
        return new State(31, 122L, created, null, null, null);
    }
    private static Classroom classroom(Instant start) {
        return new Classroom(31, 61, 51, 81, 91, 101, 71, 21L, 121L, "DOT-TEST", "Đợt kiểm thử",
                RoundStatus.OPEN, NOW.minusSeconds(100), NOW.minusSeconds(20), start, NOW.minusSeconds(1), NOW.minusSeconds(5), false, null);
    }
    private static MockHttpServletRequestBuilder as(Long studentId, Long staffId, MockHttpServletRequestBuilder request) {
        return request.requestAttr(FoundationAuthzRequestContext.IDENTITY_ATTRIBUTE, new UserIdentity(11, studentId, staffId));
    }
}

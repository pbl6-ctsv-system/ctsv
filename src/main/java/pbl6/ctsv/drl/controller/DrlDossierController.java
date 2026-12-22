package pbl6.ctsv.drl.controller;

import jakarta.servlet.http.HttpServletRequest;
import java.net.URI;
import java.util.Set;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import pbl6.ctsv.drl.dto.classroom.DrlClassResponse.Collection;
import pbl6.ctsv.drl.dto.dossier.DrlDossierResponse.AttendanceItem;
import pbl6.ctsv.drl.dto.dossier.DrlDossierResponse.DossierDetail;
import pbl6.ctsv.drl.dto.dossier.DrlDossierResponse.MeetingDetail;
import pbl6.ctsv.drl.exception.DrlProblem;
import pbl6.ctsv.drl.service.dossier.DrlDossierService;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.AuthorizationDecision;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.DenialReason;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.UserIdentity;
import pbl6.ctsv.foundation.api.FoundationAuthzRequestContext;

import static pbl6.ctsv.drl.controller.DrlJsonPayloads.id;
import static pbl6.ctsv.drl.controller.DrlWebRequests.headers;
import static pbl6.ctsv.drl.controller.DrlWebRequests.requireQuery;

@RestController
@RequestMapping(value = "/api/ctsv/drl/lop/lop-dot", produces = MediaType.APPLICATION_JSON_VALUE)
@ConditionalOnProperty(name = {"ctsv.auth.enabled", "ctsv.foundation.enabled"}, havingValue = "true")
public final class DrlDossierController {
    private final DrlDossierService service;
    public DrlDossierController(DrlDossierService service) {
        this.service = service;
    }

    @GetMapping("/{classRoundId}/hop")
    ResponseEntity<MeetingDetail> meeting(HttpServletRequest request, @PathVariable String classRoundId) {
        requireQuery(request, Set.of());
        return headers(ResponseEntity.ok()).body(service.meeting(identity(request), id(classRoundId, "classRoundId")));
    }

    @PatchMapping("/{classRoundId}/hop")
    ResponseEntity<Void> saveMeeting(HttpServletRequest request, @PathVariable String classRoundId) {
        requireQuery(request, Set.of());
        service.saveMeeting(identity(request), id(classRoundId, "classRoundId"), () -> DrlDossierPayload.meeting(request));
        return headers(ResponseEntity.status(204)).build();
    }

    @GetMapping("/{classRoundId}/diem-danh")
    ResponseEntity<Collection<AttendanceItem>> attendance(HttpServletRequest request, @PathVariable String classRoundId) {
        requireQuery(request, Set.of("keyword", "status", "page", "size"));
        String status = request.getParameter("status");
        if (status != null && !Set.of("ALL", "UNMARKED", "PRESENT", "EXCUSED_ABSENCE", "UNEXCUSED_ABSENCE").contains(status)) {
            throw DrlProblem.invalidField("status", "Trạng thái điểm danh không hợp lệ.");
        }
        return headers(ResponseEntity.ok()).body(service.attendance(identity(request), id(classRoundId, "classRoundId"),
                DrlWebRequests.keyword(request.getParameter("keyword")), status == null ? "ALL" : status,
                DrlWebRequests.page(request), DrlWebRequests.size(request)));
    }

    @PatchMapping("/{classRoundId}/diem-danh")
    ResponseEntity<Void> saveAttendance(HttpServletRequest request, @PathVariable String classRoundId) {
        requireQuery(request, Set.of());
        service.saveAttendance(identity(request), id(classRoundId, "classRoundId"), () -> DrlDossierPayload.attendance(request));
        return headers(ResponseEntity.status(204)).build();
    }

    @GetMapping("/{classRoundId}/ho-so")
    ResponseEntity<DossierDetail> dossier(HttpServletRequest request, @PathVariable String classRoundId) {
        requireQuery(request, Set.of());
        return headers(ResponseEntity.ok()).body(service.dossier(identity(request), id(classRoundId, "classRoundId")));
    }

    @PostMapping("/{classRoundId}/ho-so")
    ResponseEntity<DossierDetail> generate(HttpServletRequest request, @PathVariable String classRoundId) {
        requireQuery(request, Set.of());
        var result = service.generate(identity(request), id(classRoundId, "classRoundId"), () -> DrlDossierPayload.generate(request));
        var response = result.created() ? ResponseEntity.created(URI.create(
                "/api/ctsv/drl/lop/lop-dot/" + classRoundId + "/ho-so")) : ResponseEntity.ok();
        return headers(response).body(result.dossier());
    }

    private static UserIdentity identity(HttpServletRequest request) {
        return FoundationAuthzRequestContext.currentIdentity(request).orElseThrow(() ->
                DrlProblem.forbidden(AuthorizationDecision.deny(DenialReason.PERMISSION_DENIED)));
    }
}

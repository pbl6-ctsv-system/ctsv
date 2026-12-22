package pbl6.ctsv.drl.controller;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Set;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import pbl6.ctsv.drl.dto.classroom.DrlClassResponse.BallotItem;
import pbl6.ctsv.drl.dto.classroom.DrlClassResponse.ClassItem;
import pbl6.ctsv.drl.dto.classroom.DrlClassResponse.Collection;
import pbl6.ctsv.drl.dto.classroom.DrlClassResponse.Detail;
import pbl6.ctsv.drl.exception.DrlProblem;
import pbl6.ctsv.drl.service.classroom.DrlClassService;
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
public final class DrlClassController {
    private final DrlClassService service;

    public DrlClassController(DrlClassService service) {
        this.service = service;
    }

    @GetMapping
    ResponseEntity<Collection<ClassItem>> list(HttpServletRequest request) {
        requireQuery(request, Set.of("roundLifecycle", "page", "size"));
        String lifecycle = request.getParameter("roundLifecycle");
        if (lifecycle != null && !Set.of("ACTIVE", "HISTORY").contains(lifecycle)) {
            throw DrlProblem.invalidField("roundLifecycle", "Vòng đời đợt không hợp lệ.");
        }
        return headers(ResponseEntity.ok()).body(service.list(identity(request), lifecycle == null ? "ACTIVE" : lifecycle,
                DrlWebRequests.page(request), DrlWebRequests.size(request)));
    }

    @GetMapping("/{classRoundId}")
    ResponseEntity<ClassItem> overview(HttpServletRequest request, @PathVariable String classRoundId) {
        requireQuery(request, Set.of());
        return headers(ResponseEntity.ok()).body(service.overview(identity(request), id(classRoundId, "classRoundId")));
    }

    @GetMapping("/{classRoundId}/phieu")
    ResponseEntity<Collection<BallotItem>> ballots(HttpServletRequest request, @PathVariable String classRoundId) {
        requireQuery(request, Set.of("keyword", "status", "page", "size"));
        String status = request.getParameter("status");
        if (status != null && !Set.of("ALL", "WAITING_SELF", "WAITING_CLASS", "CLASS_SAVED", "BLOCKING").contains(status)) {
            throw DrlProblem.invalidField("status", "Trạng thái phiếu không hợp lệ.");
        }
        return headers(ResponseEntity.ok()).body(service.ballots(identity(request), id(classRoundId, "classRoundId"),
                DrlWebRequests.keyword(request.getParameter("keyword")), status == null ? "ALL" : status,
                DrlWebRequests.page(request), DrlWebRequests.size(request)));
    }

    @GetMapping("/{classRoundId}/phieu/{ballotId}")
    ResponseEntity<Detail> detail(HttpServletRequest request, @PathVariable String classRoundId, @PathVariable String ballotId) {
        requireQuery(request, Set.of());
        return headers(ResponseEntity.ok()).body(service.detail(identity(request), id(classRoundId, "classRoundId"),
                id(ballotId, "ballotId")));
    }

    @PutMapping("/{classRoundId}/phieu/{ballotId}/diem")
    ResponseEntity<Void> save(HttpServletRequest request, @PathVariable String classRoundId, @PathVariable String ballotId) {
        requireQuery(request, Set.of());
        service.save(identity(request), id(classRoundId, "classRoundId"), id(ballotId, "ballotId"),
                () -> DrlScorePayload.classScores(request));
        return headers(ResponseEntity.status(204)).build();
    }

    @PostMapping("/{classRoundId}/chot-diem")
    ResponseEntity<Void> close(HttpServletRequest request, @PathVariable String classRoundId) {
        requireQuery(request, Set.of());
        service.close(identity(request), id(classRoundId, "classRoundId"), () -> DrlScorePayload.closeClass(request));
        return headers(ResponseEntity.status(204)).build();
    }

    private static UserIdentity identity(HttpServletRequest request) {
        return FoundationAuthzRequestContext.currentIdentity(request).orElseThrow(() ->
                DrlProblem.forbidden(AuthorizationDecision.deny(DenialReason.PERMISSION_DENIED)));
    }
}

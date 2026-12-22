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
import pbl6.ctsv.drl.dto.personal.DrlPersonalResponse.Collection;
import pbl6.ctsv.drl.dto.personal.DrlPersonalResponse.Detail;
import pbl6.ctsv.drl.exception.DrlProblem;
import pbl6.ctsv.drl.service.personal.DrlPersonalService;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.AuthorizationDecision;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.DenialReason;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.UserIdentity;
import pbl6.ctsv.foundation.api.FoundationAuthzRequestContext;

import static pbl6.ctsv.drl.controller.DrlJsonPayloads.id;
import static pbl6.ctsv.drl.controller.DrlWebRequests.headers;
import static pbl6.ctsv.drl.controller.DrlWebRequests.requireQuery;

@RestController
@RequestMapping(value = "/api/ctsv/drl/ca-nhan/phieu", produces = MediaType.APPLICATION_JSON_VALUE)
@ConditionalOnProperty(name = {"ctsv.auth.enabled", "ctsv.foundation.enabled"}, havingValue = "true")
public final class DrlPersonalController {
    private final DrlPersonalService service;

    public DrlPersonalController(DrlPersonalService service) { this.service = service; }

    @GetMapping
    ResponseEntity<Collection> list(HttpServletRequest request) {
        requireQuery(request, Set.of("roundLifecycle", "page", "size"));
        String lifecycle = request.getParameter("roundLifecycle");
        if (lifecycle != null && !Set.of("ACTIVE", "HISTORY").contains(lifecycle)) {
            throw DrlProblem.invalidField("roundLifecycle", "Vòng đời đợt không hợp lệ.");
        }
        return headers(ResponseEntity.ok()).body(service.list(identity(request), lifecycle == null ? "ACTIVE" : lifecycle,
                DrlWebRequests.page(request), DrlWebRequests.size(request)));
    }

    @GetMapping("/{ballotId}")
    ResponseEntity<Detail> detail(HttpServletRequest request, @PathVariable String ballotId) {
        requireQuery(request, Set.of());
        return headers(ResponseEntity.ok()).body(service.detail(identity(request), id(ballotId, "ballotId")));
    }

    @PutMapping("/{ballotId}/nhap")
    ResponseEntity<Void> draft(HttpServletRequest request, @PathVariable String ballotId) {
        return write(request, ballotId, false);
    }

    @PostMapping("/{ballotId}/xac-nhan")
    ResponseEntity<Void> confirm(HttpServletRequest request, @PathVariable String ballotId) {
        return write(request, ballotId, true);
    }

    private ResponseEntity<Void> write(HttpServletRequest request, String ballotId, boolean confirm) {
        requireQuery(request, Set.of());
        service.write(identity(request), id(ballotId, "ballotId"), confirm, () -> DrlScorePayload.personalScores(request));
        return headers(ResponseEntity.status(204)).build();
    }

    private static UserIdentity identity(HttpServletRequest request) {
        return FoundationAuthzRequestContext.currentIdentity(request)
                .orElseThrow(() -> DrlProblem.forbidden(AuthorizationDecision.deny(DenialReason.PERMISSION_DENIED)));
    }
}

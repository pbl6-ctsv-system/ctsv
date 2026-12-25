package pbl6.ctsv.drl.controller;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Set;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import pbl6.ctsv.drl.dto.signing.DrlSigningResponse.SignResult;
import pbl6.ctsv.drl.dto.signing.DrlSigningResponse.SigningDocument;
import pbl6.ctsv.drl.exception.DrlProblem;
import pbl6.ctsv.drl.service.signing.DrlSigningService;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.AuthorizationDecision;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.DenialReason;
import pbl6.ctsv.foundation.api.FoundationAuthzRequestContext;

import static pbl6.ctsv.drl.controller.DrlJsonPayloads.id;
import static pbl6.ctsv.drl.controller.DrlWebRequests.headers;
import static pbl6.ctsv.drl.controller.DrlWebRequests.requireQuery;

@RestController
@RequestMapping(value = "/api/ctsv/drl", produces = "application/json")
@ConditionalOnProperty(name = {"ctsv.auth.enabled", "ctsv.foundation.enabled", "ctsv.files.enabled"}, havingValue = "true")
public final class DrlSigningController {
    private final DrlSigningService service;
    public DrlSigningController(DrlSigningService service) { this.service = service; }

    @GetMapping("/van-ban/{documentId}")
    ResponseEntity<SigningDocument> get(HttpServletRequest request, @PathVariable String documentId) {
        requireQuery(request, Set.of());
        var view = service.get(identity(request), FoundationAuthzRequestContext.currentAccountId(request).orElse(null),
                id(documentId, "documentId"));
        return headers(ResponseEntity.ok()).eTag(view.etag()).body(view.document());
    }

    @PostMapping(value = "/van-ban/{documentId}/vi-tri/{slotId}/ky", consumes = "application/json")
    ResponseEntity<SignResult> sign(HttpServletRequest request, @PathVariable String documentId, @PathVariable String slotId) {
        requireEmptyCommand(request);
        return response(service.sign(identity(request), FoundationAuthzRequestContext.currentAccountId(request).orElse(null),
                id(documentId, "documentId"), id(slotId, "slotId"), DrlRequestHeaders.requireIdempotencyKey(request),
                DrlRequestHeaders.requireIfMatch(request)));
    }

    @PostMapping(value = "/van-ban/{documentId}/luot-ky/{attemptId}/thu-luu-lai", consumes = "application/json")
    ResponseEntity<SignResult> retrySave(HttpServletRequest request, @PathVariable String documentId, @PathVariable String attemptId) {
        requireEmptyCommand(request);
        return response(service.retrySave(identity(request), id(documentId, "documentId"), id(attemptId, "attemptId"),
                DrlRequestHeaders.requireIdempotencyKey(request), DrlRequestHeaders.requireIfMatch(request)));
    }

    private static void requireEmptyCommand(HttpServletRequest request) {
        requireQuery(request, Set.of());
        var body = DrlJsonPayloads.readObject(request, 1024, () -> DrlProblem.payloadTooLarge("request"));
        DrlJsonPayloads.requireAllowedFields(body, "", Set.of(), "Body phải là đối tượng rỗng.");
    }

    private static ResponseEntity<SignResult> response(DrlSigningService.Outcome outcome) {
        return headers(ResponseEntity.status(outcome.status())).header("Idempotency-Replayed", Boolean.toString(outcome.replayed()))
                .body(outcome.result());
    }

    private static pbl6.ctsv.foundation.api.FoundationAuthzPort.UserIdentity identity(HttpServletRequest request) {
        return FoundationAuthzRequestContext.currentIdentity(request).orElseThrow(() ->
                DrlProblem.forbidden(AuthorizationDecision.deny(DenialReason.PERMISSION_DENIED)));
    }
}

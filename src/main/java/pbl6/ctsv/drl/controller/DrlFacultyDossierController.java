package pbl6.ctsv.drl.controller;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Set;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import pbl6.ctsv.drl.dto.signing.DrlSigningResponse.FacultyDossierCollection;
import pbl6.ctsv.drl.exception.DrlProblem;
import pbl6.ctsv.drl.service.signing.DrlFacultyDossierService;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.AuthorizationDecision;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.DenialReason;
import pbl6.ctsv.foundation.api.FoundationAuthzRequestContext;

import static pbl6.ctsv.drl.controller.DrlWebRequests.headers;
import static pbl6.ctsv.drl.controller.DrlWebRequests.requireQuery;

@RestController
@RequestMapping(value = "/api/ctsv/drl", produces = "application/json")
@ConditionalOnProperty(name = {"ctsv.auth.enabled", "ctsv.foundation.enabled"}, havingValue = "true")
public final class DrlFacultyDossierController {
    private final DrlFacultyDossierService faculty;

    public DrlFacultyDossierController(DrlFacultyDossierService faculty) { this.faculty = faculty; }

    @GetMapping("/don-vi/lop-dot")
    ResponseEntity<FacultyDossierCollection> list(HttpServletRequest request) {
        requireQuery(request, Set.of("page", "size"));
        var actor = FoundationAuthzRequestContext.currentIdentity(request).orElseThrow(() ->
                DrlProblem.forbidden(AuthorizationDecision.deny(DenialReason.PERMISSION_DENIED)));
        return headers(ResponseEntity.ok()).body(faculty.list(actor, DrlWebRequests.page(request), DrlWebRequests.size(request)));
    }
}

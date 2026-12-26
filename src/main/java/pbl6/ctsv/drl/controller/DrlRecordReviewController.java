package pbl6.ctsv.drl.controller;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Set;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.ResponseEntity;
import org.springframework.http.MediaType;
import org.springframework.http.HttpHeaders;
import org.springframework.web.bind.annotation.*;
import pbl6.ctsv.drl.dto.review.DrlReviewResponse;
import pbl6.ctsv.drl.exception.DrlProblem;
import pbl6.ctsv.drl.service.review.DrlRecordReviewService;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;

import static pbl6.ctsv.drl.controller.DrlWebRequests.*;
import static pbl6.ctsv.drl.controller.DrlJsonPayloads.id;

@RestController
@RequestMapping(value = "/api/ctsv/drl/quan-ly/dot", produces = "application/json")
@ConditionalOnProperty(name = {"ctsv.auth.enabled", "ctsv.foundation.enabled"}, havingValue = "true")
public final class DrlRecordReviewController {
    private final DrlRecordReviewService service;
    private final FoundationAuthzPort authz;
    public DrlRecordReviewController(DrlRecordReviewService service, FoundationAuthzPort authz) {
        this.service = service;
        this.authz = authz;
    }
    private long review(HttpServletRequest request) {
        long actor = actor(request);
        DrlRecordReviewService.requireReview(authz, actor);
        return actor;
    }

    @GetMapping("/{roundId}/lop")
    ResponseEntity<DrlReviewResponse.Collection> list(HttpServletRequest request, @PathVariable String roundId) {
        long actor = actor(request);
        DrlRecordReviewService.requireListReader(authz, actor);
        requireQuery(request, Set.of("page", "size"));
        return headers(ResponseEntity.ok()).body(service.list(id(roundId, "roundId"), page(request), size(request), actor));
    }

    @GetMapping("/{roundId}/lop/{classRoundId}/ho-so")
    ResponseEntity<DrlReviewResponse.Detail> detail(HttpServletRequest request, @PathVariable String roundId, @PathVariable String classRoundId) {
        long actor = actor(request);
        DrlRecordReviewService.requireReader(authz, actor);
        requireQuery(request, Set.of());
        return headers(ResponseEntity.ok()).body(service.detail(id(roundId, "roundId"), id(classRoundId, "classRoundId"), actor));
    }

    @GetMapping(value = "/{roundId}/lop/{classRoundId}/pdf/{documentType}", produces = MediaType.APPLICATION_PDF_VALUE)
    ResponseEntity<byte[]> pdf(HttpServletRequest request, @PathVariable String roundId, @PathVariable String classRoundId,
                               @PathVariable String documentType) {
        long actor = actor(request);
        DrlRecordReviewService.requireReader(authz, actor);
        requireQuery(request, Set.of());
        int type = switch (documentType) {
            case "minutes" -> 1;
            case "summary" -> 2;
            default -> throw DrlProblem.invalidField("documentType", "Loại tài liệu không hợp lệ.");
        };
        var pdf = service.readPdf(id(roundId, "roundId"), id(classRoundId, "classRoundId"), type, actor);
        return headers(ResponseEntity.ok()).contentType(MediaType.APPLICATION_PDF)
                .header("X-Content-Type-Options", "nosniff")
                .header("Content-Security-Policy", "sandbox")
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"drl-" + documentType + ".pdf\"")
                .body(pdf.bytes());
    }

    @PostMapping("/{roundId}/lop/{classRoundId}/xac-nhan")
    ResponseEntity<DrlReviewResponse.Confirmation> confirm(HttpServletRequest request, @PathVariable String roundId, @PathVariable String classRoundId) {
        long actor = review(request);
        requireQuery(request, Set.of());
        return headers(ResponseEntity.ok()).body(service.confirm(id(roundId, "roundId"), id(classRoundId, "classRoundId"), actor));
    }
}

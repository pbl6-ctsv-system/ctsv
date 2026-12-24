package pbl6.ctsv.drl.controller;

import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.util.Set;
import pbl6.ctsv.drl.exception.DrlProblem;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import pbl6.ctsv.drl.dto.publication.DrlPublicationResponse.Progress;
import pbl6.ctsv.drl.dto.publication.DrlPublicationResponse.Receipt;
import pbl6.ctsv.drl.dto.review.DrlReviewResponse;
import pbl6.ctsv.drl.service.publication.DrlPublicationService;

import static pbl6.ctsv.drl.controller.DrlJsonPayloads.id;
import static pbl6.ctsv.drl.controller.DrlWebRequests.*;

@RestController
@RequestMapping(value = "/api/ctsv/drl/quan-ly/dot/{roundId}/cong-bo", produces = "application/json")
@ConditionalOnProperty(name = {"ctsv.auth.enabled", "ctsv.foundation.enabled"}, havingValue = "true")
public final class DrlPublicationController {
    private final DrlPublicationService service;

    public DrlPublicationController(DrlPublicationService service) {
        this.service = service;
    }

    @GetMapping
    ResponseEntity<Progress> progress(HttpServletRequest request, @PathVariable String roundId) {
        long actor = actor(request);
        service.requirePermission(actor, false);
        requireQuery(request, Set.of());
        return headers(ResponseEntity.ok()).body(service.progress(actor, id(roundId, "roundId")));
    }

    @GetMapping("/lop")
    ResponseEntity<DrlReviewResponse.Collection> classes(HttpServletRequest request, @PathVariable String roundId) {
        long actor = actor(request);
        service.requirePermission(actor, true);
        requireQuery(request, Set.of("page", "size"));
        return headers(ResponseEntity.ok()).body(service.classes(actor, id(roundId, "roundId"), page(request), size(request)));
    }

    @PostMapping
    ResponseEntity<Receipt> publish(HttpServletRequest request, @PathVariable String roundId) {
        long actor = actor(request);
        service.requirePermission(actor, true);
        requireQuery(request, Set.of());
        try {
            if (request.getContentLengthLong() > 0 || request.getInputStream().read() != -1) {
                throw DrlProblem.invalidRequest("Không gửi nội dung khi công bố.");
            }
        } catch (IOException failure) {
            throw DrlProblem.invalidRequest("Không thể đọc nội dung yêu cầu.");
        }
        return headers(ResponseEntity.ok()).body(service.publish(actor, id(roundId, "roundId")));
    }
}

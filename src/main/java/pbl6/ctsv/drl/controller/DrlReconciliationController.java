package pbl6.ctsv.drl.controller;

import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.util.Base64;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import pbl6.ctsv.drl.dto.signing.DrlReconciliationResponse.AttemptDetail;
import pbl6.ctsv.drl.dto.signing.DrlReconciliationResponse.DecisionResult;
import pbl6.ctsv.drl.dto.signing.DrlReconciliationResponse.Filter;
import pbl6.ctsv.drl.dto.signing.DrlReconciliationResponse.Queue;
import pbl6.ctsv.drl.exception.DrlProblem;
import pbl6.ctsv.drl.repository.signing.DrlReconciliationLedger.Action;
import pbl6.ctsv.drl.service.signing.DrlReconciliationService;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.AuthorizationDecision;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.DenialReason;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.UserIdentity;
import pbl6.ctsv.foundation.api.FoundationAuthzRequestContext;

import static pbl6.ctsv.drl.controller.DrlJsonPayloads.id;
import static pbl6.ctsv.drl.controller.DrlJsonPayloads.text;
import static pbl6.ctsv.drl.controller.DrlWebRequests.headers;
import static pbl6.ctsv.drl.controller.DrlWebRequests.requireQuery;
import static pbl6.ctsv.drl.exception.DrlProblem.invalidField;

@RestController
@RequestMapping(value = "/api/ctsv/drl/quan-ly/doi-soat", produces = "application/json")
@ConditionalOnProperty(name = {"ctsv.auth.enabled", "ctsv.foundation.enabled", "ctsv.files.enabled"}, havingValue = "true")
public final class DrlReconciliationController {
    private static final Pattern REFERENCE = Pattern.compile("[A-Za-z0-9_-]{1,100}");
    private static final Set<String> PHASES = Set.of("UPLOAD", "SIGN", "SAVE");
    private final DrlReconciliationService service;

    public DrlReconciliationController(DrlReconciliationService service) {
        this.service = service;
    }

    @GetMapping
    ResponseEntity<Queue> list(HttpServletRequest request) {
        var actor = identity(request);
        requireNoBody(request);
        requireQuery(request, Set.of("page", "size", "phase", "roundId", "facultyCode", "keyword"));
        var phase = request.getParameter("phase");
        if (phase != null && !PHASES.contains(phase)) {
            throw invalidField("phase", "Giai đoạn đối soát không hợp lệ.");
        }
        String round = request.getParameter("roundId");
        var filter = new Filter(phase, round == null ? null : id(round, "roundId"),
                filterText(request, "facultyCode", 128), filterText(request, "keyword", 200));
        return headers(ResponseEntity.ok()).body(service.list(actor,
                DrlWebRequests.page(request), DrlWebRequests.size(request), filter));
    }

    private static String filterText(HttpServletRequest request, String key, int limit) {
        var value = request.getParameter(key);
        if (value == null) return null;
        value = value.strip();
        if (value.isEmpty() || value.length() > limit) throw invalidField(key, "Bộ lọc không hợp lệ.");
        return value;
    }

    @GetMapping("/{attemptId}")
    ResponseEntity<AttemptDetail> get(HttpServletRequest request, @PathVariable String attemptId) {
        var actor = identity(request);
        requireNoBody(request);
        requireQuery(request, Set.of());
        var view = service.get(actor, id(attemptId, "attemptId"));
        return headers(ResponseEntity.ok()).eTag(view.etag()).body(view.detail());
    }

    @PostMapping("/{attemptId}/ghi-nhan-tai-len")
    ResponseEntity<DecisionResult> upload(HttpServletRequest request, @PathVariable String attemptId) {
        return decide(request, attemptId, Action.recordUploadedDocument);
    }

    @PostMapping("/{attemptId}/tiep-nhan-bien-nhan")
    ResponseEntity<DecisionResult> receipt(HttpServletRequest request, @PathVariable String attemptId) {
        return decide(request, attemptId, Action.acceptSigningReceipt);
    }

    @PostMapping("/{attemptId}/xac-nhan-chua-thuc-hien")
    ResponseEntity<DecisionResult> confirm(HttpServletRequest request, @PathVariable String attemptId) {
        return decide(request, attemptId, Action.confirmNotExecuted);
    }

    @PostMapping("/{attemptId}/thu-luu-lai")
    ResponseEntity<DecisionResult> save(HttpServletRequest request, @PathVariable String attemptId) {
        return decide(request, attemptId, Action.retrySave);
    }

    private ResponseEntity<DecisionResult> decide(HttpServletRequest request, String attemptId, Action action) {
        var actor = identity(request);
        requireQuery(request, Set.of());
        var body = DrlJsonPayloads.readObject(request, 8192, () -> DrlProblem.payloadTooLarge("request"));
        boolean retry = action == Action.retrySave;
        DrlJsonPayloads.requireAllowedFields(body, "", retry ? Set.of("reason", "fence")
                : Set.of("reason", "fence", "evidenceRef"), null);
        String reason = text(body.get("reason"));
        if (reason == null || reason.strip().length() < 5 || reason.strip().length() > 500) {
            throw invalidField("reason", "Lý do phải dài từ 5 đến 500 ký tự.");
        }
        String fence = text(body.get("fence"));
        if (!validFence(fence)) {
            throw invalidField("fence", "Phiên bản lượt xử lý không hợp lệ.");
        }
        String reference = text(body.get("evidenceRef"));
        if (!retry && (reference == null || !REFERENCE.matcher(reference).matches())) {
            throw invalidField("evidenceRef", "Mã tham chiếu căn cứ không hợp lệ.");
        }
        var outcome = service.decide(actor, id(attemptId, "attemptId"), action,
                DrlRequestHeaders.requireIdempotencyKey(request), DrlRequestHeaders.requireIfMatch(request),
                fence, reason.strip(), reference);
        return headers(ResponseEntity.status(outcome.status()))
                .header("Idempotency-Replayed", Boolean.toString(outcome.replayed())).body(outcome.result());
    }

    private static boolean validFence(String value) {
        if (value == null || value.length() != 11) return false;
        try {
            byte[] bytes = Base64.getUrlDecoder().decode(value);
            return bytes.length == 8 && Base64.getUrlEncoder().withoutPadding().encodeToString(bytes).equals(value);
        } catch (IllegalArgumentException malformed) {
            return false;
        }
    }

    private static void requireNoBody(HttpServletRequest request) {
        try {
            if (request.getContentLengthLong() > 0 || request.getInputStream().read() != -1) {
                throw DrlProblem.invalidRequest("Không gửi nội dung khi tra cứu lượt đối soát.");
            }
        } catch (IOException failure) {
            throw DrlProblem.invalidRequest("Không thể đọc nội dung yêu cầu.");
        }
    }

    private static UserIdentity identity(HttpServletRequest request) {
        return FoundationAuthzRequestContext.currentIdentity(request).orElseThrow(() ->
                DrlProblem.forbidden(AuthorizationDecision.deny(DenialReason.PERMISSION_DENIED)));
    }
}

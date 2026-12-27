package pbl6.ctsv.mghp.controller.intake;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.CacheControl;
import org.springframework.http.InvalidMediaTypeException;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.mghp.HandlerException.IntakeProblem;
import pbl6.ctsv.mghp.dto.intake.ApplicationDetail;
import pbl6.ctsv.mghp.dto.intake.SubmissionAccepted;
import pbl6.ctsv.mghp.dto.round.RoundSearch;
import pbl6.ctsv.mghp.service.intake.ApplicationService;
import pbl6.ctsv.mghp.service.intake.ApplicationUseCases;
import pbl6.ctsv.mghp.service.intake.SupplementService;

import static pbl6.ctsv.mghp.HandlerException.IntakeProblem.invalid;
import static pbl6.ctsv.mghp.validator.intake.IntakeRules.*;

@RestController("mghpApplicationController")
@RequestMapping("/api/ctsv/mghp/{mghpArea:quan-ly|ca-nhan}")
@ConditionalOnProperty(name = "ctsv.mghp.applications.enabled", havingValue = "true")
public class ApplicationController {

    private final AuthAccess auth;

    private final ApplicationService writes;

    private final ApplicationUseCases useCases;

    private final ObjectMapper json;

    public ApplicationController(AuthAccess auth, ApplicationService writes, ApplicationUseCases useCases,
            ObjectMapper json) {
        this.auth = auth;

        this.writes = writes;

        this.useCases = useCases;
        this.json = json.copy()
            .enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    }

    @GetMapping("/toi/ngu-canh-ke-khai")
    public ResponseEntity<?> form(HttpServletRequest request) {
        var principal = principal(request);
        query(request, "dot_xet_id");
        var round = id(request.getParameter("dot_xet_id"), "dot_xet_id");
        return ok(useCases.form(principal, round));
    }

    @GetMapping("/ho-so")
    public ResponseEntity<?> list(HttpServletRequest request) {
        var principal = principal(request);
        query(request, "roundId", "semesterId", "status", "page", "size", "stage", "academicYear");
        String year;
        try {
            year = RoundSearch.year(request.getParameter("academicYear"));
        }
        catch (IllegalArgumentException e) {
            throw invalid("academicYear");
        }
        String stage = request.getParameter("stage");
        if (stage != null && !Set.of("online", "hard-copy").contains(stage))
            throw invalid("stage");
        String raw = request.getParameter("roundId");
        Long round = raw == null ? null : id(raw, "roundId");
        String term = request.getParameter("semesterId");
        Long semester = term == null ? null : id(term, "semesterId");
        String state = status(request.getParameter("status"));
        int page = page(request.getParameter("page"), "page", 0, 0, Integer.MAX_VALUE);
        int size = page(request.getParameter("size"), "size", 20, 1, 100);
        return ok(useCases.list(principal, round, semester, state, page, size, stage, year));
    }

    @GetMapping("/ho-so/{idHoSo}")
    public ResponseEntity<?> detail(@PathVariable String idHoSo, HttpServletRequest request) {
        var principal = principal(request);
        query(request);
        var detail = useCases.detail(principal, idHoSo);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).eTag(detail.tag()).body(detail.body());
    }

    @GetMapping("/ho-so/{idHoSo}/phien-ban/{idPhienBan}")
    public ResponseEntity<?> declaration(@PathVariable String idHoSo, @PathVariable String idPhienBan,
            HttpServletRequest request) {
        var principal = principal(request);
        query(request);
        return ok(useCases.declaration(principal, idHoSo, idPhienBan));
    }

    @PostMapping("/ho-so")
    public ResponseEntity<?> initial(HttpServletRequest request) throws IOException {
        return submit(request, null);
    }

    @PostMapping("/ho-so/{idHoSo}/ban-nop")
    public ResponseEntity<?> resubmit(@PathVariable String idHoSo, HttpServletRequest request) throws IOException {
        return submit(request, id(idHoSo, "idHoSo"));
    }

    private ResponseEntity<?> submit(HttpServletRequest request, Long id) throws IOException {
        var received = writes.received();
        var principal = principal(request);
        var body = body(request);
        var result = useCases.submit(principal, id, body, request.getHeader("If-Match"), received);
        return submissionReply(result);
    }

    private ResponseEntity<?> submissionReply(SubmissionAccepted result) {
        var reply = ResponseEntity.status(result.replay() ? 200 : 201).cacheControl(CacheControl.noStore());
        if (!result.replay())
            reply.location(URI.create(
                    "/api/ctsv/mghp/ca-nhan/ho-so/" + result.applicationId() + "/phien-ban/" + result.submissionId()));
        return reply.body(result.body());
    }

    @PostMapping("/ho-so/{idHoSo}/yeu-cau-bo-sung")
    public ResponseEntity<?> requestSupplement(@PathVariable String idHoSo, HttpServletRequest request)
            throws IOException {
        var received = writes.received();
        var principal = principal(request);
        var input = body(request);
        var result = useCases.requestSupplement(principal, idHoSo, input, request.getHeader("If-Match"), received);
        return ResponseEntity.created(URI.create("/api/ctsv/mghp/quan-ly/yeu-cau-bo-sung/" + result.body().get("id")))
            .cacheControl(CacheControl.noStore())
            .eTag(result.tag())
            .body(result.body());
    }

    @GetMapping("/yeu-cau-bo-sung/{idYeuCauBoSung}")
    public ResponseEntity<?> supplement(@PathVariable String idYeuCauBoSung, HttpServletRequest request) {
        return readSupplement(idYeuCauBoSung, request, false);
    }

    @GetMapping("/yeu-cau-bo-sung/{idYeuCauBoSung}/phan-hoi")
    public ResponseEntity<?> responseContext(@PathVariable String idYeuCauBoSung, HttpServletRequest request) {
        return readSupplement(idYeuCauBoSung, request, true);
    }

    private ResponseEntity<?> readSupplement(String key, HttpServletRequest request, boolean context) {
        var principal = principal(request);
        query(request);
        var result = useCases.readSupplement(principal, key, context);
        return tagged(result);
    }

    @PutMapping("/yeu-cau-bo-sung/{idYeuCauBoSung}/han-nop")
    public ResponseEntity<?> extendSupplement(@PathVariable String idYeuCauBoSung, HttpServletRequest request)
            throws IOException {
        var received = writes.received();
        var principal = principal(request);
        var input = body(request);
        return ok(useCases.extendSupplement(principal, idYeuCauBoSung, input, request.getHeader("If-Match"), received));
    }

    @PostMapping("/yeu-cau-bo-sung/{idYeuCauBoSung}/phan-hoi")
    public ResponseEntity<?> respondSupplement(@PathVariable String idYeuCauBoSung, HttpServletRequest request)
            throws IOException {
        var received = writes.received();
        var principal = principal(request);
        var input = body(request);
        return submissionReply(
                useCases.respondSupplement(principal, idYeuCauBoSung, input, request.getHeader("If-Match"), received));
    }

    @PutMapping("/muc-bo-sung/{idMuc}/danh-gia")
    public ResponseEntity<?> reviewSupplementItem(@PathVariable String idMuc, HttpServletRequest request)
            throws IOException {
        var received = writes.received();
        var principal = principal(request);
        var input = body(request);
        return ok(useCases.reviewSupplementItem(principal, idMuc, input, request.getHeader("If-Match"), received));
    }

    @PostMapping("/yeu-cau-bo-sung/{idYeuCauBoSung}/huy")
    public ResponseEntity<?> cancelSupplement(@PathVariable String idYeuCauBoSung, HttpServletRequest request)
            throws IOException {
        return closeSupplement(idYeuCauBoSung, request, false);
    }

    @PostMapping("/yeu-cau-bo-sung/{idYeuCauBoSung}/hoan-tat")
    public ResponseEntity<?> completeSupplement(@PathVariable String idYeuCauBoSung, HttpServletRequest request)
            throws IOException {
        return closeSupplement(idYeuCauBoSung, request, true);
    }

    private ResponseEntity<?> closeSupplement(String key, HttpServletRequest request, boolean complete)
            throws IOException {
        var received = writes.received();
        var principal = principal(request);
        var reason = SupplementService.reason(shape(body(request), List.of("reason")));
        return tagged(
                useCases.closeSupplement(principal, key, reason, request.getHeader("If-Match"), complete, received));
    }

    @GetMapping("/ho-so/{idHoSo}/ngu-canh-xet-duyet")
    public ResponseEntity<?> reviewContext(@PathVariable String idHoSo, HttpServletRequest request) {
        var principal = principal(request);
        query(request);
        return ok(useCases.reviewContext(principal, idHoSo));
    }

    @PostMapping("/giay-to-da-nop/{idGiayTo}/xac-nhan-ban-cung")
    public ResponseEntity<?> hardCopy(@PathVariable String idGiayTo, HttpServletRequest request) throws IOException {
        return documentCheck(idGiayTo, request, true);
    }

    @PostMapping("/giay-to-da-nop/{idGiayTo}/kiem-tra")
    public ResponseEntity<?> evidenceCheck(@PathVariable String idGiayTo, HttpServletRequest request)
            throws IOException {
        return documentCheck(idGiayTo, request, false);
    }

    private ResponseEntity<?> documentCheck(String key, HttpServletRequest request, boolean hardCopy)
            throws IOException {
        var received = writes.received();
        var principal = principal(request);
        var input = body(request);
        var result = useCases.documentCheck(principal, key, input, request.getHeader("If-Match"), hardCopy, received);
        return ResponseEntity.status(201).cacheControl(CacheControl.noStore()).body(result);
    }

    private ResponseEntity<?> tagged(ApplicationDetail detail) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).eTag(detail.tag()).body(detail.body());
    }

    @PostMapping("/ho-so/{idHoSo}/rut")
    public ResponseEntity<?> withdraw(@PathVariable String idHoSo, HttpServletRequest request) throws IOException {
        var received = writes.received();
        var principal = principal(request);
        var input = shape(body(request), List.of("reason"));
        String reason = text(input.get("reason"), "reason", 4000, true);
        return ok(useCases.withdraw(principal, idHoSo, request.getHeader("If-Match"), reason, received));
    }

    @PostMapping("/ho-so/{idHoSo}/ket-luan")
    public ResponseEntity<?> conclude(@PathVariable String idHoSo, HttpServletRequest request) throws IOException {
        var received = writes.received();
        var principal = principal(request);
        var raw = body(request);
        var input = shape(raw, raw.has("reason") ? List.of("result", "reason") : List.of("result"));
        String result = text(input.get("result"), "result", 128, true);
        if (!Set.of("approved", "rejected").contains(result))
            throw invalid("result");
        if ("rejected".equals(result) && !input.has("reason"))
            throw invalid("reason");
        String reason = input.has("reason") ? text(input.get("reason"), "reason", 4000, "rejected".equals(result))
                : null;
        return ok(useCases.conclude(principal, idHoSo, request.getHeader("If-Match"), result, reason, received));
    }

    @PostMapping("/ho-so/{idHoSo}/mo-lai")
    public ResponseEntity<?> reopen(@PathVariable String idHoSo, HttpServletRequest request) throws IOException {
        var principal = principal(request);
        return ok(useCases.reopen(principal, idHoSo));
    }

    @GetMapping("/toi/thong-bao")
    public ResponseEntity<?> inbox(HttpServletRequest request) {
        var principal = principal(request);
        query(request, "unreadOnly", "page", "size");
        String raw = request.getParameter("unreadOnly");
        if (raw != null && !"true".equals(raw) && !"false".equals(raw))
            throw invalid("unreadOnly");
        int page = page(request.getParameter("page"), "page", 0, 0, Integer.MAX_VALUE);
        int size = page(request.getParameter("size"), "size", 20, 1, 100);
        return ok(useCases.inbox(principal, raw, page, size));
    }

    @PutMapping("/toi/thong-bao/{idThongBao}/da-doc")
    public ResponseEntity<?> markRead(@PathVariable String idThongBao, HttpServletRequest request) {
        var principal = principal(request);
        query(request);
        return ok(useCases.markRead(principal, idThongBao));
    }

    private AuthAccess.Principal principal(HttpServletRequest request) {
        var headers = Collections.list(request.getHeaders("Authorization"));
        if (headers.size() != 1 || !headers.getFirst().startsWith("Bearer "))
            throw new IntakeProblem(401, "UNAUTHENTICATED", "request");
        return auth.verifyAccessToken(headers.getFirst().substring(7));
    }

    private void query(HttpServletRequest request, String... allowed) {
        var keys = Set.of(allowed);
        for (var parameter : request.getParameterMap().entrySet()) {
            if (!keys.contains(parameter.getKey()) || parameter.getValue().length != 1)
                throw invalid("query");
        }
        if (request.getContentLengthLong() > 0 || request.getHeader("Transfer-Encoding") != null)
            throw invalid("body");
    }

    private JsonNode body(HttpServletRequest request) throws IOException {
        if (request.getQueryString() != null)
            throw invalid("query");
        try {
            if (request.getContentType() == null
                    || !MediaType.APPLICATION_JSON.includes(MediaType.parseMediaType(request.getContentType())))
                throw new IntakeProblem(415, "UNSUPPORTED_MEDIA_TYPE", "body");
        }
        catch (InvalidMediaTypeException failure) {
            throw new IntakeProblem(415, "UNSUPPORTED_MEDIA_TYPE", "body");
        }
        String encoding = request.getHeader("Content-Encoding");
        if (encoding != null && !"identity".equalsIgnoreCase(encoding))
            throw new IntakeProblem(415, "UNSUPPORTED_MEDIA_TYPE", "body");
        byte[] bytes = request.getInputStream().readNBytes(1_048_577);
        if (bytes.length > 1_048_576)
            throw new IntakeProblem(413, "PAYLOAD_TOO_LARGE", "body");
        try {
            return json.readTree(StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString());
        }
        catch (JsonProcessingException | CharacterCodingException failure) {
            throw invalid("body");
        }
    }

    private ResponseEntity<?> ok(Object value) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(value);
    }

}

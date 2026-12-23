package pbl6.ctsv.mghp.controller.evidence;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.HashMap;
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
import pbl6.ctsv.mghp.service.evidence.EvidenceLifecycleUseCases;
import pbl6.ctsv.mghp.service.evidence.EvidenceRequestService;

import static pbl6.ctsv.mghp.HandlerException.IntakeProblem.invalid;
import static pbl6.ctsv.mghp.validator.intake.IntakeRules.*;

@RestController
@RequestMapping("/api/ctsv/mghp/{mghpArea:quan-ly|ca-nhan}")
@ConditionalOnProperty(name = "ctsv.mghp.applications.enabled", havingValue = "true")
public class EvidenceLifecycleController {

    public final AuthAccess auth;

    private final EvidenceLifecycleUseCases useCases;

    public final ObjectMapper json;

    public EvidenceLifecycleController(AuthAccess auth, EvidenceLifecycleUseCases useCases, ObjectMapper json) {

        this.auth = auth;

        this.useCases = useCases;
        this.json = json.copy()
            .enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    }

    @GetMapping("/minh-chung/nghia-vu")
    public ResponseEntity<?> list(HttpServletRequest h) {
        var p = principal(h);
        query(h, "q", "semesterId", "policyCode", "typeId", "state", "due", "page", "size");
        var params = new HashMap<String, String>();
        h.getParameterMap().forEach((k, v) -> params.put(k, v[0]));
        return ok(useCases.list(p, params));
    }

    @GetMapping("/minh-chung/tuy-chon")
    public ResponseEntity<?> options(HttpServletRequest h) {
        var p = principal(h);
        query(h, "q", "applicationId");
        return ok(useCases.options(p, h.getParameter("q"), h.getParameter("applicationId")));
    }

    @GetMapping("/minh-chung/yeu-cau")
    public ResponseEntity<?> requestList(HttpServletRequest h) {
        var p = principal(h);
        query(h, "q", "semesterId", "state", "page", "size");
        var params = new HashMap<String, String>();
        h.getParameterMap().forEach((k, v) -> params.put(k, v[0]));
        return ok(useCases.requestList(p, params));
    }

    @GetMapping("/toi/minh-chung")
    public ResponseEntity<?> own(HttpServletRequest h) {
        var p = principal(h);
        query(h, "page", "size");
        return ok(useCases.own(p, h.getParameter("page"), h.getParameter("size")));
    }

    @PostMapping("/ho-so/{root}/ngu-canh-minh-chung")
    public ResponseEntity<?> create(@PathVariable String root, HttpServletRequest h) throws IOException {
        var p = principal(h);
        var n = body(h);
        return tagged(useCases.create(p, root, n, h.getHeader("If-Match")), 201);
    }

    @GetMapping("/ngu-canh-minh-chung/{context}")
    public ResponseEntity<?> context(@PathVariable String context, HttpServletRequest h) {
        var p = principal(h);
        query(h);
        return tagged(useCases.context(p, context), 200);
    }

    @PutMapping("/ngu-canh-minh-chung/{context}/dot-xet")
    public ResponseEntity<?> attach(@PathVariable String context, HttpServletRequest h) throws IOException {
        var p = principal(h);
        var n = body(h);
        return tagged(useCases.attach(p, context, n, h.getHeader("If-Match")), 200);
    }

    @PostMapping("/ngu-canh-minh-chung/{context}/nghia-vu")
    public ResponseEntity<?> addDuty(@PathVariable String context, HttpServletRequest h) throws IOException {
        var p = principal(h);
        var n = body(h);
        return tagged(useCases.addDuty(p, context, n, h.getHeader("If-Match")), 201);
    }

    @GetMapping("/minh-chung/nghia-vu/{duty}")
    public ResponseEntity<?> duty(@PathVariable String duty, HttpServletRequest h) {
        var p = principal(h);
        query(h);
        return tagged(useCases.duty(p, duty), 200);
    }

    @PostMapping("/ngu-canh-minh-chung/{context}/yeu-cau")
    public ResponseEntity<?> issue(@PathVariable String context, HttpServletRequest h) throws IOException {
        var p = principal(h);
        var n = body(h);
        return accepted(useCases.issue(p, context, n, h.getHeader("If-Match")));
    }

    @GetMapping("/minh-chung/yeu-cau/{request}")
    public ResponseEntity<?> request(@PathVariable String request, HttpServletRequest h) {
        var p = principal(h);
        query(h);
        return tagged(useCases.request(p, request), 200);
    }

    @PutMapping("/minh-chung/yeu-cau/{request}/noi-dung")
    public ResponseEntity<?> edit(@PathVariable String request, HttpServletRequest h) throws IOException {
        var p = principal(h);
        var n = body(h);
        return tagged(useCases.edit(p, request, n, h.getHeader("If-Match")), 200);
    }

    @PutMapping("/minh-chung/yeu-cau/{request}/han-nop")
    public ResponseEntity<?> extend(@PathVariable String request, HttpServletRequest h) throws IOException {
        var p = principal(h);
        var n = body(h);
        return tagged(useCases.extend(p, request, n, h.getHeader("If-Match")), 200);
    }

    @PostMapping("/minh-chung/yeu-cau/{request}/hoan-tat")
    public ResponseEntity<?> complete(@PathVariable String request, HttpServletRequest h) throws IOException {
        return close(request, h, false);
    }

    @PostMapping("/minh-chung/yeu-cau/{request}/huy")
    public ResponseEntity<?> cancel(@PathVariable String request, HttpServletRequest h) throws IOException {
        return close(request, h, true);
    }

    @PostMapping("/minh-chung/yeu-cau/{request}/phan-hoi")
    public ResponseEntity<?> respond(@PathVariable String request, HttpServletRequest h) throws IOException {
        var p = principal(h);
        var n = body(h);
        return accepted(useCases.respond(p, request, n, h.getHeader("If-Match")));
    }

    @PostMapping("/minh-chung/muc/{item}/kiem-tra")
    public ResponseEntity<?> check(@PathVariable String item, HttpServletRequest h) throws IOException {
        var p = principal(h);
        var n = body(h);
        return tagged(useCases.check(p, item, n, h.getHeader("If-Match")), 201);
    }

    @PostMapping("/minh-chung/muc/{item}/xac-nhan")
    public ResponseEntity<?> confirm(@PathVariable String item, HttpServletRequest h) throws IOException {
        var p = principal(h);
        var n = body(h);
        return tagged(useCases.confirm(p, item, n, h.getHeader("If-Match")), 201);
    }

    @PutMapping("/minh-chung/nghia-vu/{duty}/ghi-chu")
    public ResponseEntity<?> note(@PathVariable String duty, HttpServletRequest h) throws IOException {
        var p = principal(h);
        var n = body(h);
        return tagged(useCases.note(p, duty, n, h.getHeader("If-Match")), 200);
    }

    @PutMapping("/minh-chung/nghia-vu/{duty}/tai-su-dung")
    public ResponseEntity<?> reuse(@PathVariable String duty, HttpServletRequest h) throws IOException {
        var p = principal(h);
        var n = body(h);
        return tagged(useCases.reuse(p, duty, n, h.getHeader("If-Match")), 200);
    }

    @PostMapping("/minh-chung/ra-soat")
    public ResponseEntity<?> scan(HttpServletRequest h) throws IOException {
        var p = principal(h);
        var n = body(h);
        return ok(useCases.scan(p, n));
    }

    public ResponseEntity<?> close(String id, HttpServletRequest h, boolean cancel) throws IOException {
        var p = principal(h);
        var n = body(h);
        return tagged(useCases.close(p, id, n, h.getHeader("If-Match"), cancel), 200);
    }

    @PostMapping("/minh-chung/nghia-vu/{duty}/xac-nhan-giay-cu")
    public ResponseEntity<?> existing(@PathVariable String duty, HttpServletRequest h) throws IOException {
        var p = principal(h);
        var n = body(h);
        return tagged(useCases.existing(p, duty, n, h.getHeader("If-Match")), 201);
    }

    public AuthAccess.Principal principal(HttpServletRequest h) {
        var v = Collections.list(h.getHeaders("Authorization"));
        if (v.size() != 1 || !v.getFirst().startsWith("Bearer "))
            throw new IntakeProblem(401, "UNAUTHENTICATED", "request");
        return auth.verifyAccessToken(v.getFirst().substring(7));
    }

    public void query(HttpServletRequest h, String... keys) {
        var allow = Set.of(keys);
        for (var p : h.getParameterMap().entrySet())
            if (!allow.contains(p.getKey()) || p.getValue().length != 1)
                throw invalid("query");
        if (h.getContentLengthLong() > 0 || h.getHeader("Transfer-Encoding") != null)
            throw invalid("body");
    }

    public JsonNode body(HttpServletRequest h) throws IOException {
        if (h.getQueryString() != null)
            throw invalid("query");
        try {
            if (h.getContentType() == null
                    || !MediaType.APPLICATION_JSON.includes(MediaType.parseMediaType(h.getContentType())))
                throw new IntakeProblem(415, "UNSUPPORTED_MEDIA_TYPE", "body");
        }
        catch (InvalidMediaTypeException e) {
            throw new IntakeProblem(415, "UNSUPPORTED_MEDIA_TYPE", "body");
        }
        if (h.getHeader("Content-Encoding") != null && !"identity".equalsIgnoreCase(h.getHeader("Content-Encoding")))
            throw new IntakeProblem(415, "UNSUPPORTED_MEDIA_TYPE", "body");
        byte[] b = h.getInputStream().readNBytes(1_048_577);
        if (b.length > 1_048_576)
            throw new IntakeProblem(413, "PAYLOAD_TOO_LARGE", "body");
        try {
            return json.readTree(StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(b)).toString());
        }
        catch (JsonProcessingException | CharacterCodingException e) {
            throw invalid("body");
        }
    }

    public ResponseEntity<?> tagged(ApplicationDetail d, int status) {
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).eTag(d.tag()).body(d.body());
    }

    public ResponseEntity<?> accepted(EvidenceRequestService.Accepted a) {
        return tagged(a.detail(), a.replay() ? 200 : 201);
    }

    public ResponseEntity<?> ok(Object body) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(body);
    }

}

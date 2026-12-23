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
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.CacheControl;
import org.springframework.http.InvalidMediaTypeException;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.mghp.HandlerException.IntakeProblem;
import pbl6.ctsv.mghp.dto.intake.ApplicationDetail;
import pbl6.ctsv.mghp.service.intake.ReviewContinuationUseCases;
import pbl6.ctsv.mghp.validator.intake.IntakeRules;

import static pbl6.ctsv.mghp.HandlerException.IntakeProblem.invalid;
import static pbl6.ctsv.mghp.validator.intake.IntakeRules.*;

@RestController
@RequestMapping("/api/ctsv/mghp/{mghpArea:quan-ly|ca-nhan}")
@ConditionalOnProperty(name = "ctsv.mghp.applications.enabled", havingValue = "true")
public class ReviewContinuationController {

    public final AuthAccess auth;

    private final ReviewContinuationUseCases useCases;

    public final ObjectMapper json;

    public ReviewContinuationController(AuthAccess auth, ReviewContinuationUseCases useCases, ObjectMapper json) {
        this.auth = auth;

        this.useCases = useCases;
        this.json = json.copy()
            .enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    }

    public JsonNode body(HttpServletRequest r) throws IOException {
        try {
            if (r.getContentType() == null
                    || !MediaType.APPLICATION_JSON.includes(MediaType.parseMediaType(r.getContentType())))
                throw new IntakeProblem(415, "UNSUPPORTED_MEDIA_TYPE", "body");
        }
        catch (InvalidMediaTypeException e) {
            throw new IntakeProblem(415, "UNSUPPORTED_MEDIA_TYPE", "body");
        }
        if (r.getHeader("Content-Encoding") != null && !"identity".equalsIgnoreCase(r.getHeader("Content-Encoding")))
            throw new IntakeProblem(415, "UNSUPPORTED_MEDIA_TYPE", "body");
        byte[] bytes = r.getInputStream().readNBytes(1048577);
        if (bytes.length > 1048576)
            throw new IntakeProblem(413, "PAYLOAD_TOO_LARGE", "body");
        try {
            return json.readTree(StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString());
        }
        catch (JsonProcessingException | CharacterCodingException e) {
            throw invalid("body");
        }
    }

    public void query(HttpServletRequest r, String... allowed) {
        for (var e : r.getParameterMap().entrySet())
            if (!List.of(allowed).contains(e.getKey()) || e.getValue().length != 1)
                throw invalid("query");
        if ("GET".equals(r.getMethod()) && (r.getContentLengthLong() > 0 || r.getHeader("Transfer-Encoding") != null))
            throw invalid("body");
    }

    public int page(HttpServletRequest r) {
        return IntakeRules.page(r.getParameter("page"), "page", 0, 0, Integer.MAX_VALUE);
    }

    public int size(HttpServletRequest r) {
        return IntakeRules.page(r.getParameter("size"), "size", 20, 1, 100);
    }

    public ResponseEntity<?> reply(ApplicationDetail d, int status, boolean location) {
        var b = ResponseEntity.status(status).cacheControl(CacheControl.noStore()).eTag(d.tag());
        if (location)
            b.location(URI.create("/api/ctsv/mghp/quan-ly/phien-ban-quyet-dinh/" + d.body().get("id")));
        return b.body(d.body());
    }

    @GetMapping("/dot-xet/{round}/ho-so-cho-xet-tiep")
    public ResponseEntity<?> eligible(@PathVariable String round, HttpServletRequest h) {
        query(h, "q", "policyCode", "page", "size");
        return reply(useCases.eligible(principal(h), round, h.getParameter("q"), h.getParameter("policyCode"),
                h.getParameter("page"), h.getParameter("size")), 200, false);
    }

    public String textQuery(HttpServletRequest h, String key, int max) {
        var value = h.getParameter(key);
        if (value != null && value.length() > max)
            throw invalid(key);
        return value;
    }

    @PostMapping("/dot-xet/{round}/tiep-nhan-xet-tiep")
    public ResponseEntity<?> receive(@PathVariable String round, HttpServletRequest h) throws IOException {
        query(h);
        var body = body(h);
        var result = useCases.receive(principal(h), round, body, h.getHeader("If-Match"));
        return ResponseEntity.status(result.replay() ? 200 : 201)
            .cacheControl(CacheControl.noStore())
            .body(result.body());
    }

    @GetMapping("/ho-so/{root}/lich-su-xet-tiep")
    public ResponseEntity<?> history(@PathVariable String root, HttpServletRequest h) {
        query(h);
        var token = Collections.list(h.getHeaders("Authorization"));
        if (token.size() != 1 || !token.getFirst().startsWith("Bearer "))
            throw new IntakeProblem(401, "UNAUTHENTICATED", "request");
        var principal = auth.verifyAccessToken(token.getFirst().substring(7));
        return reply(useCases.history(principal, root), 200, false);
    }

    public AuthAccess.Principal principal(HttpServletRequest request) {
        var headers = Collections.list(request.getHeaders("Authorization"));
        if (headers.size() != 1 || !headers.getFirst().startsWith("Bearer "))
            throw new IntakeProblem(401, "UNAUTHENTICATED", "request");
        return auth.verifyAccessToken(headers.getFirst().substring(7));
    }

}

package pbl6.ctsv.mghp.controller.decision;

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
import pbl6.ctsv.mghp.service.decision.DecisionUseCases;
import pbl6.ctsv.mghp.validator.intake.IntakeRules;

import static pbl6.ctsv.mghp.HandlerException.IntakeProblem.invalid;
import static pbl6.ctsv.mghp.validator.intake.IntakeRules.*;

@RestController
@RequestMapping("/api/ctsv/mghp/{mghpArea:quan-ly|ca-nhan}")
@ConditionalOnProperty(name = "ctsv.mghp.applications.enabled", havingValue = "true")
public class DecisionController {

    public final AuthAccess auth;

    private final DecisionUseCases useCases;

    public final ObjectMapper json;

    public DecisionController(AuthAccess auth, DecisionUseCases useCases, ObjectMapper json) {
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

    @PostMapping("/quyet-dinh")
    public ResponseEntity<?> create(HttpServletRequest r) throws IOException {
        query(r);
        var body = body(r);
        var result = useCases.create(principal(r), body);
        return reply(result.detail(), result.created() ? 201 : 200, true);
    }

    @GetMapping("/quyet-dinh")
    public ResponseEntity<?> list(HttpServletRequest r) {
        query(r, "roundId", "page", "size");
        return reply(
                useCases.list(principal(r), r.getParameter("roundId"), r.getParameter("page"), r.getParameter("size")),
                200, false);
    }

    @GetMapping("/quyet-dinh/{id}")
    public ResponseEntity<?> root(@PathVariable String id, HttpServletRequest r) {
        query(r);
        return reply(useCases.root(principal(r), id), 200, false);
    }

    @GetMapping("/quyet-dinh/{id}/lich-su")
    public ResponseEntity<?> history(@PathVariable String id, HttpServletRequest r) {
        query(r, "page", "size");
        return reply(useCases.history(principal(r), id, r.getParameter("page"), r.getParameter("size")), 200, false);
    }

    @GetMapping("/phien-ban-quyet-dinh/{id}")
    public ResponseEntity<?> read(@PathVariable String id, HttpServletRequest r) {
        query(r);
        return reply(useCases.read(principal(r), id), 200, false);
    }

    @GetMapping("/phien-ban-quyet-dinh/{id}/{part:ung-vien|dong}")
    public ResponseEntity<?> children(@PathVariable String id, @PathVariable String part, HttpServletRequest r) {
        query(r, "page", "size");
        return reply(useCases.children(principal(r), id, part, r.getParameter("page"), r.getParameter("size")), 200,
                false);
    }

    @PostMapping("/phien-ban-quyet-dinh/{id}/ket-luan-hop")
    public ResponseEntity<?> meeting(@PathVariable String id, HttpServletRequest r) throws IOException {
        query(r);
        var body = body(r);
        var result = useCases.meeting(principal(r), id, body, r.getHeader("If-Match"));
        return reply(result.detail(), result.created() ? 201 : 200, true);
    }

    @PostMapping("/phien-ban-quyet-dinh/{id}/xac-nhan")
    public ResponseEntity<?> confirm(@PathVariable String id, HttpServletRequest r) throws IOException {
        query(r);
        var body = body(r);
        return reply(useCases.confirm(principal(r), id, body, r.getHeader("If-Match")), 200, false);
    }

    public AuthAccess.Principal principal(HttpServletRequest request) {
        var headers = Collections.list(request.getHeaders("Authorization"));
        if (headers.size() != 1 || !headers.getFirst().startsWith("Bearer "))
            throw new IntakeProblem(401, "UNAUTHENTICATED", "request");
        return auth.verifyAccessToken(headers.getFirst().substring(7));
    }

}

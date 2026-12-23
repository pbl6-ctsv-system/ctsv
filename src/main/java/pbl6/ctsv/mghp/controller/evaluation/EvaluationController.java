package pbl6.ctsv.mghp.controller.evaluation;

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
import java.util.Map;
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
import pbl6.ctsv.mghp.service.evaluation.EvaluationUseCases;

import static pbl6.ctsv.mghp.validator.intake.IntakeRules.*;

@RestController
@RequestMapping("/api/ctsv/mghp/{mghpArea:quan-ly|ca-nhan}/danh-gia")
@ConditionalOnProperty(name = "ctsv.mghp.applications.enabled", havingValue = "true")
public class EvaluationController {

    private final AuthAccess auth;

    private final EvaluationUseCases useCases;

    private final ObjectMapper json;

    public EvaluationController(AuthAccess auth, EvaluationUseCases useCases, ObjectMapper json) {
        this.auth = auth;

        this.useCases = useCases;
        this.json = json.copy()
            .enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    }

    private JsonNode body(HttpServletRequest r) throws IOException {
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
            throw IntakeProblem.invalid("body");
        }
    }

    @GetMapping("/{id}")
    public ResponseEntity<?> read(@PathVariable String id, HttpServletRequest r) {
        query(r);
        if (r.getContentLengthLong() > 0 || r.getHeader("Transfer-Encoding") != null)
            throw IntakeProblem.invalid("body");
        return reply(useCases.read(principal(r), id), 200, false);
    }

    @PostMapping
    public ResponseEntity<?> create(HttpServletRequest r) throws IOException {
        query(r);
        var b = body(r);
        return reply(useCases.create(principal(r), b), 201, true);
    }

    @PutMapping("/{id}")
    public ResponseEntity<?> update(@PathVariable String id, HttpServletRequest r) throws IOException {
        query(r);
        var b = body(r);
        return reply(useCases.update(principal(r), id, b, r.getHeader("If-Match")), 200, false, false);
    }

    @PostMapping("/{id}/xac-nhan")
    public ResponseEntity<?> confirm(@PathVariable String id, HttpServletRequest r) throws IOException {
        query(r);
        var b = shape(body(r), List.of("reason"));
        String reason = text(b.get("reason"), "reason", 4000, false);
        return reply(useCases.confirm(principal(r), id, reason, r.getHeader("If-Match")), 200, false);
    }

    @PostMapping("/{id}/phien-ban")
    public ResponseEntity<?> revision(@PathVariable String id, HttpServletRequest r) throws IOException {
        query(r);
        var b = shape(body(r), List.of("reason"));
        String reason = text(b.get("reason"), "reason", 4000, true);
        return reply(useCases.revision(principal(r), id, reason, r.getHeader("If-Match")), 201, true);
    }

    private void query(HttpServletRequest r) {
        if (!r.getParameterMap().isEmpty())
            throw IntakeProblem.invalid("query");
    }

    private ResponseEntity<?> reply(ApplicationDetail d, int status, boolean location) {
        return reply(d, status, location, true);
    }

    private ResponseEntity<?> reply(ApplicationDetail d, int status, boolean location, boolean tag) {
        var builder = ResponseEntity.status(status).cacheControl(CacheControl.noStore());
        if (tag)
            builder.eTag(d.tag());
        if (location)
            builder.location(URI.create("/api/ctsv/mghp/quan-ly/danh-gia/" + ((Map<?, ?>) d.body()).get("id")));
        return builder.body(d.body());
    }

    public AuthAccess.Principal principal(HttpServletRequest request) {
        var headers = Collections.list(request.getHeaders("Authorization"));
        if (headers.size() != 1 || !headers.getFirst().startsWith("Bearer "))
            throw new IntakeProblem(401, "UNAUTHENTICATED", "request");
        return auth.verifyAccessToken(headers.getFirst().substring(7));
    }

}

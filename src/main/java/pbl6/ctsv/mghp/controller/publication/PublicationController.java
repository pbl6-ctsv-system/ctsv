package pbl6.ctsv.mghp.controller.publication;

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
import pbl6.ctsv.mghp.service.publication.PublicationService;
import pbl6.ctsv.mghp.service.publication.PublicationUseCases;

import static pbl6.ctsv.mghp.controller.publication.PublicationHttp.query;
import static pbl6.ctsv.mghp.validator.intake.IntakeRules.*;

@RestController
@RequestMapping("/api/ctsv/mghp/{mghpArea:quan-ly|ca-nhan}")
@ConditionalOnProperty(name = "ctsv.mghp.applications.enabled", havingValue = "true")
public class PublicationController {

    public final AuthAccess auth;

    public final PublicationService service;

    private final PublicationUseCases useCases;

    public final ObjectMapper json;

    public PublicationController(AuthAccess auth, PublicationService service, PublicationUseCases useCases,
            ObjectMapper json) {
        this.auth = auth;

        this.service = service;

        this.useCases = useCases;
        this.json = json.copy()
            .enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    }

    public AuthAccess.Principal principal(HttpServletRequest req) {
        var h = Collections.list(req.getHeaders("Authorization"));
        if (h.size() != 1 || !h.getFirst().startsWith("Bearer "))
            throw new IntakeProblem(401, "UNAUTHENTICATED", "request");
        return auth.verifyAccessToken(h.getFirst().substring(7));
    }

    public JsonNode body(HttpServletRequest req) throws IOException {
        try {
            if (req.getContentType() == null
                    || !MediaType.APPLICATION_JSON.includes(MediaType.parseMediaType(req.getContentType())))
                throw new IntakeProblem(415, "UNSUPPORTED_MEDIA_TYPE", "body");
        }
        catch (InvalidMediaTypeException e) {
            throw new IntakeProblem(415, "UNSUPPORTED_MEDIA_TYPE", "body");
        }
        if (req.getHeader("Content-Encoding") != null
                && !req.getHeader("Content-Encoding").equalsIgnoreCase("identity"))
            throw new IntakeProblem(415, "UNSUPPORTED_MEDIA_TYPE", "body");
        byte[] bytes = req.getInputStream().readNBytes(1048577);
        if (bytes.length > 1048576)
            throw new IntakeProblem(413, "PAYLOAD_TOO_LARGE", "body");
        try {
            return json.readTree(StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString());
        }
        catch (JsonProcessingException | CharacterCodingException e) {
            throw IntakeProblem.invalid("body");
        }
    }

    @GetMapping("/cong-bo/quyet-dinh")
    public ResponseEntity<?> list(HttpServletRequest req) {
        query(req, "semesterId", "roundId", "status", "page", "size");
        var p = principal(req);
        var result = useCases.list(p, req.getParameter("semesterId"), req.getParameter("roundId"),
                req.getParameter("status"), req.getParameter("page"), req.getParameter("size"));
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(result);
    }

    @GetMapping("/phien-ban-quyet-dinh/{id}/cong-bo")
    public ResponseEntity<?> context(@PathVariable String id, HttpServletRequest req) {
        query(req);
        var p = principal(req);
        var result = useCases.context(p, id);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).eTag(result.tag()).body(result.body());
    }

    @PostMapping("/phien-ban-quyet-dinh/{id}/cong-bo")
    public ResponseEntity<?> publish(@PathVariable String id, HttpServletRequest req) throws IOException {
        query(req);
        var p = principal(req);
        var body = body(req);
        var result = service.publish(p, id(id, "id"), body, req.getHeader("If-Match"));
        return ResponseEntity.status(result.created() ? 201 : 200)
            .cacheControl(CacheControl.noStore())
            .location(URI.create("/api/ctsv/mghp/quan-ly/phien-ban-quyet-dinh/" + id + "/cong-bo"))
            .body(result.body());
    }

    @GetMapping("/ket-qua-cong-bo")
    public ResponseEntity<?> results(HttpServletRequest req) {
        query(req, "semesterId", "roundId", "operation", "policyCode", "page", "size");
        var p = principal(req);
        var result = useCases.results(p, req.getParameter("semesterId"), req.getParameter("roundId"),
                req.getParameter("operation"), req.getParameter("policyCode"), req.getParameter("page"),
                req.getParameter("size"));
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(result);
    }

}

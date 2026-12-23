package pbl6.ctsv.mghp.controller.evaluation;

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
import java.util.Set;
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
import pbl6.ctsv.mghp.service.evaluation.BenefitUseCases;

import static pbl6.ctsv.mghp.validator.intake.IntakeRules.*;

@RestController
@RequestMapping("/api/ctsv/mghp/{mghpArea:quan-ly|ca-nhan}")
@ConditionalOnProperty(name = "ctsv.mghp.applications.enabled", havingValue = "true")
public class BenefitController {

    private final AuthAccess auth;

    private final BenefitUseCases useCases;

    private final ObjectMapper json;

    public BenefitController(AuthAccess auth, BenefitUseCases useCases, ObjectMapper json) {
        this.auth = auth;

        this.useCases = useCases;
        this.json = json.copy()
            .enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    }

    private AuthAccess.Principal principal(HttpServletRequest r) {
        var headers = Collections.list(r.getHeaders("Authorization"));
        if (headers.size() != 1 || !headers.getFirst().startsWith("Bearer "))
            throw new IntakeProblem(401, "UNAUTHENTICATED", "request");
        return auth.verifyAccessToken(headers.getFirst().substring(7));
    }

    @GetMapping("/quyen-huong/{id}")
    public ResponseEntity<?> read(@PathVariable String id, HttpServletRequest r) {
        query(r);
        var p = principal(r);
        return reply(useCases.read(p, id), 200, true);
    }

    @GetMapping("/quyen-huong/can-ra-soat")
    public ResponseEntity<?> list(HttpServletRequest r) {
        query(r, "semesterId", "policyCode", "page", "size");
        var p = principal(r);
        var result = useCases.list(p, r.getParameter("semesterId"), r.getParameter("policyCode"),
                r.getParameter("page"), r.getParameter("size"));
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(result);
    }

    @GetMapping("/toi/quyen-huong")
    public ResponseEntity<?> mine(HttpServletRequest r) {
        query(r, "page", "size");
        var principal = principal(r);
        int p = page(r.getParameter("page"), "page", 0, 0, Integer.MAX_VALUE),
                size = page(r.getParameter("size"), "size", 20, 1, 100);
        var result = useCases.mine(principal, p, size);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(result);
    }

    @GetMapping("/quyen-huong/{id}/ngu-canh-xet-duyet")
    public ResponseEntity<?> reviewContext(@PathVariable String id, HttpServletRequest r) {
        query(r);
        var p = principal(r);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(useCases.reviewContext(p, id));
    }

    @PostMapping("/quyen-huong/{id}/ghi-nhan-ra-soat")
    public ResponseEntity<?> observe(@PathVariable String id, HttpServletRequest r) throws IOException {
        var p = principal(r);
        var b = body(r);
        return reply(useCases.observe(p, id, b, r.getHeader("If-Match")), 201, true);
    }

    @PostMapping("/quyen-huong/{id}/yeu-cau-cap-nhat")
    public ResponseEntity<?> update(@PathVariable String id, HttpServletRequest r) throws IOException {
        var p = principal(r);
        var b = body(r);
        return reply(useCases.update(p, id, b, r.getHeader("If-Match")), 201, false);
    }

    private void query(HttpServletRequest r, String... allowed) {
        for (var entry : r.getParameterMap().entrySet())
            if (!Set.of(allowed).contains(entry.getKey()) || entry.getValue().length != 1)
                throw IntakeProblem.invalid("query");
        if (r.getContentLengthLong() > 0 || r.getHeader("Transfer-Encoding") != null)
            throw IntakeProblem.invalid("body");
    }

    private JsonNode body(HttpServletRequest r) throws IOException {
        if (r.getQueryString() != null)
            throw IntakeProblem.invalid("query");
        try {
            if (r.getContentType() == null
                    || !MediaType.APPLICATION_JSON.includes(MediaType.parseMediaType(r.getContentType())))
                throw new IntakeProblem(415, "UNSUPPORTED_MEDIA_TYPE", "body");
        }
        catch (InvalidMediaTypeException e) {
            throw new IntakeProblem(415, "UNSUPPORTED_MEDIA_TYPE", "body");
        }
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

    private ResponseEntity<?> reply(ApplicationDetail d, int status, boolean tag) {
        var response = ResponseEntity.status(status).cacheControl(CacheControl.noStore());
        if (tag && d.tag() != null)
            response.eTag(d.tag());
        return response.body(d.body());
    }

}

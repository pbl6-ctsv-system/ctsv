package pbl6.ctsv.mghp.controller.signing;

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
import java.util.List;
import java.util.Map;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.CacheControl;
import org.springframework.http.InvalidMediaTypeException;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.mghp.HandlerException.IntakeProblem;
import pbl6.ctsv.mghp.dto.intake.ApplicationDetail;

import static pbl6.ctsv.mghp.validator.intake.IntakeRules.*;

@Component
@ConditionalOnProperty(name = "ctsv.mghp.signing.enabled", havingValue = "true")
public class SigningSupportHttp {

    public final AuthAccess auth;

    public final ObjectMapper json;

    public SigningSupportHttp(AuthAccess auth, ObjectMapper json) {
        this.auth = auth;
        this.json = json.copy()
            .enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    }

    public AuthAccess.Principal principal(HttpServletRequest r) {
        var h = Collections.list(r.getHeaders("Authorization"));
        if (h.size() != 1 || !h.getFirst().startsWith("Bearer "))
            throw new IntakeProblem(401, "UNAUTHENTICATED", "request");
        return auth.verifyAccessToken(h.getFirst().substring(7));
    }

    public void query(HttpServletRequest r, String... allowed) {
        for (var e : r.getParameterMap().entrySet())
            if (!List.of(allowed).contains(e.getKey()) || e.getValue().length != 1)
                throw IntakeProblem.invalid("query");
        if ("GET".equals(r.getMethod()) && (r.getContentLengthLong() > 0 || r.getHeader("Transfer-Encoding") != null))
            throw IntakeProblem.invalid("body");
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
        byte[] bytes = r.getInputStream().readNBytes(32769);
        if (bytes.length > 32768)
            throw new IntakeProblem(413, "PAYLOAD_TOO_LARGE", "body");
        try {
            return json.readTree(StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString());
        }
        catch (JsonProcessingException | CharacterCodingException e) {
            throw IntakeProblem.invalid("body");
        }
    }

    public ResponseEntity<?> reply(ApplicationDetail view) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).eTag(view.tag()).body(view.body());
    }

    public ResponseEntity<?> reply(Map<String, Object> view) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(view);
    }

}

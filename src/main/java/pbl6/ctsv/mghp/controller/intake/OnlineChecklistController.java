package pbl6.ctsv.mghp.controller.intake;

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
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.CacheControl;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RestController;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.mghp.HandlerException.IntakeProblem;
import pbl6.ctsv.mghp.service.intake.OnlineChecklistUseCases;

@RestController
@ConditionalOnProperty(name = "ctsv.mghp.applications.enabled", havingValue = "true")
public class OnlineChecklistController {

    private final AuthAccess auth;

    private final OnlineChecklistUseCases useCases;

    private final ObjectMapper json;

    public OnlineChecklistController(AuthAccess auth, OnlineChecklistUseCases useCases, ObjectMapper json) {
        this.auth = auth;

        this.useCases = useCases;
        this.json = json.copy()
            .enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    }

    @PutMapping("/api/ctsv/mghp/quan-ly/ho-so/{idHoSo}/dieu-kien-online")
    public ResponseEntity<?> save(@PathVariable String idHoSo, HttpServletRequest request) throws IOException {
        String header = request.getHeader("Authorization");
        if (header == null || !header.startsWith("Bearer ") || header.length() < 8)
            throw new IntakeProblem(401, "UNAUTHORIZED", "request");
        var principal = auth.verifyAccessToken(header.substring(7));
        if (!request.getParameterMap().isEmpty())
            throw IntakeProblem.invalid("query");
        try {
            var media = request.getContentType() == null ? null : MediaType.parseMediaType(request.getContentType());
            if (media == null || !MediaType.APPLICATION_JSON.includes(media)
                    || media.getCharset() != null && !StandardCharsets.UTF_8.equals(media.getCharset()))
                throw new IntakeProblem(415, "UNSUPPORTED_MEDIA_TYPE", "body");
        }
        catch (IllegalArgumentException e) {
            throw new IntakeProblem(415, "UNSUPPORTED_MEDIA_TYPE", "body");
        }
        String encoding = request.getHeader("Content-Encoding");
        if (encoding != null && !"identity".equalsIgnoreCase(encoding))
            throw new IntakeProblem(415, "UNSUPPORTED_MEDIA_TYPE", "body");
        var bytes = request.getInputStream().readNBytes(65537);
        if (bytes.length > 65536)
            throw new IntakeProblem(413, "PAYLOAD_TOO_LARGE", "body");
        JsonNode body;
        try {
            body = json.readTree(StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString());
        }
        catch (JsonProcessingException | CharacterCodingException e) {
            throw IntakeProblem.invalid("body");
        }
        if (body == null || !body.isObject())
            throw IntakeProblem.invalid("body");
        var result = useCases.save(principal, idHoSo, body, request.getHeader("If-Match"));
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).eTag(result.tag()).body(result.body());
    }

}

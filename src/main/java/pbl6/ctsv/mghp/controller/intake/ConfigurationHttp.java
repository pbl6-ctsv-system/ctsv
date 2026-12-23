package pbl6.ctsv.mghp.controller.intake;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.Set;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.CacheControl;
import org.springframework.http.InvalidMediaTypeException;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Component;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.mghp.HandlerException.ConfigFailure;
import pbl6.ctsv.mghp.dto.policy.ConfigurationView;
import pbl6.ctsv.mghp.dto.round.VersionPrecondition;
import pbl6.ctsv.mghp.validator.intake.ConfigRules;
import pbl6.ctsv.mghp.validator.round.RoundRules;

@Component
@ConditionalOnProperty(name = "ctsv.mghp.configuration.enabled", havingValue = "true")
public class ConfigurationHttp {

    private final AuthAccess auth;

    private final ObjectMapper json;

    public ConfigurationHttp(AuthAccess auth, ObjectMapper json) {
        this.auth = auth;
        this.json = json.copy()
            .enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
            .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    }

    public AuthAccess.Principal principal(HttpServletRequest r) {
        var h = Collections.list(r.getHeaders("Authorization"));
        if (h.size() != 1 || !h.getFirst().startsWith("Bearer "))
            throw new ConfigFailure(401, "UNAUTHENTICATED");
        return auth.verifyAccessToken(h.getFirst().substring(7));
    }

    public long id(String field, String value) {
        try {
            return ConfigRules.id(value);
        }
        catch (ConfigFailure e) {
            throw ConfigFailure.invalid(field);
        }
    }

    public String tag(HttpServletRequest r) {
        if (Collections.list(r.getHeaders("If-Match")).size() > 1)
            throw ConfigFailure.invalid("If-Match");
        return r.getHeader("If-Match");
    }

    public ResponseEntity<?> response(ConfigurationView v, int status, boolean tag, String location) {
        var b = ResponseEntity.status(status).cacheControl(CacheControl.noStore());
        if (tag && v.tag() != null)
            b.eTag(v.tag());
        if (location != null)
            b.location(URI.create(location));
        return b.body(v.body());
    }

    public void query(HttpServletRequest r, String... keys) throws IOException {
        if (r.getInputStream().read() != -1)
            throw ConfigFailure.invalid("body");
        for (var k : r.getParameterMap().keySet())
            if (!Set.of(keys).contains(k) || r.getParameterValues(k).length != 1)
                throw ConfigFailure.invalid(k);
    }

    public JsonNode body(HttpServletRequest r, String fields) throws IOException {
        if (r.getQueryString() != null)
            throw ConfigFailure.invalid("query");
        try {
            if (r.getContentType() == null
                    || !MediaType.APPLICATION_JSON.includes(MediaType.parseMediaType(r.getContentType())))
                throw new ConfigFailure(415, "UNSUPPORTED_MEDIA_TYPE");
        }
        catch (InvalidMediaTypeException e) {
            throw new ConfigFailure(415, "UNSUPPORTED_MEDIA_TYPE");
        }
        if (r.getHeader("Content-Encoding") != null && !"identity".equals(r.getHeader("Content-Encoding")))
            throw new ConfigFailure(415, "UNSUPPORTED_MEDIA_TYPE");
        byte[] bytes = r.getInputStream().readNBytes(1048577);
        if (bytes.length > 1048576)
            throw new ConfigFailure(413, "PAYLOAD_TOO_LARGE");
        JsonNode n;
        try {
            n = json.readTree(StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString());
        }
        catch (Exception e) {
            throw ConfigFailure.invalid("body");
        }
        ConfigRules.shape(n,
                fields + (fields.equals(RoundRules.FIELDS) && n != null && n.has("schedule") ? ",schedule" : ""));
        return n;
    }

    public VersionPrecondition condition(HttpServletRequest request) {
        return new VersionPrecondition(Collections.list(request.getHeaders("If-Match")));
    }

}

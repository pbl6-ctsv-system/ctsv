package pbl6.ctsv.hocbong.web;

import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.validation.HocBongRequestValidator;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Set;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import pbl6.ctsv.auth.AuthAccess;

public final class HocBongHttp {
    public static final String BASE="/api/ctsv/hoc-bong";
    public static final String LEGACY_BASE=BASE;
    public static final String MANAGEMENT_BASE=BASE+"/quan-ly";
    private static final int BODY_LIMIT = 1_048_576;
    private static final String BEARER = "Bearer ";

    private final ObjectMapper json;

    public HocBongHttp(ObjectMapper json) {
        this.json = json.copy()
                .enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
                .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    }

    public static AuthAccess.Principal principal(HttpServletRequest request, AuthAccess auth) {
        String authorization = singleton(request, HttpHeaders.AUTHORIZATION);
        if (authorization == null || authorization.length() <= BEARER.length()
                || !authorization.regionMatches(true, 0, BEARER, 0, BEARER.length())) {
            throw new HocBongFailure(401, "UNAUTHENTICATED");
        }
        return auth.verifyAccessToken(authorization.substring(BEARER.length()));
    }

    /** Auth I/O happens before a business transaction. Canonical identity is owned by the entry filter. */
    public static pbl6.ctsv.hocbong.access.HocBongAccess.Caller caller(HttpServletRequest request,AuthAccess auth){
        var principal=principal(request,auth);
        var trusted=pbl6.ctsv.foundation.api.FoundationAuthzRequestContext.currentIdentity(request);
        if(trusted.isPresent()||request.getRequestURI().startsWith(MANAGEMENT_BASE+"/")||request.getRequestURI().equals(MANAGEMENT_BASE)){
            var identity=trusted.orElseGet(()->pbl6.ctsv.foundation.api.FoundationAuthzRequestContext.requireIdentity(request));
            if(identity.staffId()==null)throw HocBongFailure.authorization(pbl6.ctsv.foundation.api.FoundationAuthzPort.AuthorizationDecision.deny(pbl6.ctsv.foundation.api.FoundationAuthzPort.DenialReason.PERMISSION_DENIED));
            return new pbl6.ctsv.hocbong.access.HocBongAccess.Caller(principal,identity);
        }
        auth.requireCtsvAccess(principal,principal.accountId());
        return new pbl6.ctsv.hocbong.access.HocBongAccess.Caller(principal,null);
    }

    public static Map<String, String[]> getQuery(HttpServletRequest request, String... allowed) {
        singleton(request, HttpHeaders.CONTENT_TYPE);
        ifMatch(request);
        try {
            if (request.getContentLengthLong() > 0 || request.getInputStream().read() != -1) {
                throw HocBongFailure.invalid("body");
            }
        } catch (IOException e) {
            throw HocBongFailure.invalid("body");
        }

        Set<String> keys = Set.of(allowed);
        Map<String, String[]> query;
        try {
            query = request.getParameterMap();
        } catch (IllegalStateException e) {
            throw HocBongFailure.invalid("query");
        }
        query.forEach((key, values) -> {
            if (!keys.contains(key) || values.length != 1) {
                throw HocBongFailure.invalid(key);
            }
        });
        return query;
    }

    public static String parameter(Map<String, String[]> query, String key) {
        String[] values = query.get(key);
        return values == null ? null : values[0];
    }

    public static String ifMatch(HttpServletRequest request) {
        return singleton(request, HttpHeaders.IF_MATCH);
    }
    public static java.util.UUID requestId(HttpServletRequest request) {
        return HocBongRequestValidator.requestId(singleton(request,"Idempotency-Key"));
    }

    public JsonNode body(HttpServletRequest request) {
        if (request.getQueryString() != null) {
            throw HocBongFailure.invalid("query");
        }
        String contentType = singleton(request, HttpHeaders.CONTENT_TYPE);
        if (!jsonUtf8(contentType) || !identityEncoding(request)) {
            throw new HocBongFailure(415, "UNSUPPORTED_MEDIA_TYPE");
        }
        if (request.getContentLengthLong() > BODY_LIMIT) {
            throw new HocBongFailure(413, "PAYLOAD_TOO_LARGE");
        }
        try {
            byte[] bytes = request.getInputStream().readNBytes(BODY_LIMIT + 1);
            if (bytes.length > BODY_LIMIT) {
                throw new HocBongFailure(413, "PAYLOAD_TOO_LARGE");
            }
            String text = StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString();
            JsonNode body = json.readTree(text);
            if (body == null || !body.isObject()) {
                throw HocBongFailure.invalid("body");
            }
            return body;
        } catch (IOException e) {
            throw HocBongFailure.invalid("body");
        }
    }

    private static boolean jsonUtf8(String contentType) {
        if (contentType == null) {
            return false;
        }
        try {
            MediaType mediaType = MediaType.parseMediaType(contentType);
            var charset = mediaType.getCharset();
            return MediaType.APPLICATION_JSON.equalsTypeAndSubtype(mediaType)
                    && (mediaType.getParameters().isEmpty()
                        || mediaType.getParameters().size() == 1 && StandardCharsets.UTF_8.equals(charset));
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    private static boolean identityEncoding(HttpServletRequest request) {
        var values = request.getHeaders(HttpHeaders.CONTENT_ENCODING);
        return !values.hasMoreElements()
                || "identity".equalsIgnoreCase(values.nextElement().strip()) && !values.hasMoreElements();
    }

    private static String singleton(HttpServletRequest request, String name) {
        var values = request.getHeaders(name);
        if (!values.hasMoreElements()) {
            return null;
        }
        String value = values.nextElement();
        if (values.hasMoreElements()) {
            throw HocBongFailure.invalid(name);
        }
        // These two fields cannot contain a combined list of values. If-Match syntax is
        // evaluated against the resolved round by the application service.
        if (!HttpHeaders.IF_MATCH.equals(name) && value.indexOf(',') >= 0) {
            throw HocBongFailure.invalid(name);
        }
        return value;
    }
}

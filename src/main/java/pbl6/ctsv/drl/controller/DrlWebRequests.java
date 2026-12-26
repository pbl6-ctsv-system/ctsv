package pbl6.ctsv.drl.controller;

import jakarta.servlet.http.HttpServletRequest;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import java.util.regex.Pattern;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import pbl6.ctsv.drl.authz.DrlAccess;
import pbl6.ctsv.drl.dto.DrlView;
import pbl6.ctsv.drl.exception.DrlProblem;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.AuthorizationDecision;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.DenialReason;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.foundation.api.FoundationAuthzRequestContext;

import static pbl6.ctsv.drl.exception.DrlProblem.invalidField;

public final class DrlWebRequests {
    private static final Pattern NON_NEGATIVE_INT = Pattern.compile("[0-9]{1,10}");

    private DrlWebRequests() {}

    public static ResponseEntity.BodyBuilder headers(ResponseEntity.BodyBuilder response) {
        return response.header(HttpHeaders.CACHE_CONTROL, "no-store, private").varyBy(HttpHeaders.AUTHORIZATION);
    }

    public static ResponseEntity<byte[]> view(DrlView snapshot) {
        var result = headers(ResponseEntity.ok()).contentType(MediaType.APPLICATION_JSON);
        if (snapshot.etag() != null) {
            result.eTag(snapshot.etag());
        }
        return result.body(snapshot.body());
    }

    public static String keyword(String value) {
        String trimmed = value == null ? null : value.strip();
        if (trimmed != null && trimmed.length() > 200) {
            throw invalidField("keyword", "Từ khóa không được vượt quá 200 ký tự.");
        }
        return trimmed;
    }

    public static long actor(HttpServletRequest request) {
        return FoundationAuthzRequestContext.currentIdentity(request)
                .orElseThrow(() -> DrlProblem.forbidden(AuthorizationDecision.deny(DenialReason.PERMISSION_DENIED)))
                .userId();
    }

    public static long requireSavedReader(HttpServletRequest request, FoundationAuthzPort authz) {
        long actorId = actor(request);
        DrlAccess.requireSavedReader(authz, actorId);
        return actorId;
    }

    public static long requireManager(HttpServletRequest request, FoundationAuthzPort authz) {
        long actorId = actor(request);
        DrlAccess.requireManage(authz, actorId);
        return actorId;
    }

    public static void requireJson(HttpServletRequest request) {
        try {
            var type = MediaType.parseMediaType(request.getContentType());
            if (!"application".equals(type.getType()) || !"json".equals(type.getSubtype())
                    || (type.getCharset() != null && !StandardCharsets.UTF_8.equals(type.getCharset()))) {
                throw DrlProblem.unsupportedMediaType();
            }
        } catch (IllegalArgumentException invalid) {
            throw DrlProblem.unsupportedMediaType();
        }
    }

    public static void requireQuery(HttpServletRequest request, Set<String> allowed) {
        request.getParameterMap().forEach((name, values) -> {
            if (!allowed.contains(name) || values.length != 1) {
                String field = allowed.contains(name) ? name : "query";
                throw invalidField(field, "Tham số truy vấn không hợp lệ hoặc bị lặp.");
            }
        });
    }

    public static int page(HttpServletRequest request) {
        return number(request, "page", 0, 0, Integer.MAX_VALUE);
    }

    public static int size(HttpServletRequest request) {
        return number(request, "size", 20, 1, 100);
    }

    private static int number(HttpServletRequest request, String name, int fallback, int min, int max) {
        String value = request.getParameter(name);
        if (value == null) {
            return fallback;
        }
        if (NON_NEGATIVE_INT.matcher(value).matches()) {
            long number = Long.parseLong(value);
            if (number >= min && number <= max) {
                return (int) number;
            }
        }
        throw invalidField(name, "Tham số phân trang không hợp lệ.");
    }
}

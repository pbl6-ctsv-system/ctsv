package pbl6.ctsv.drl.web;

import jakarta.servlet.http.HttpServletRequest;
import java.nio.charset.StandardCharsets;
import java.util.Set;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import pbl6.ctsv.drl.support.DrlProblem;
import pbl6.ctsv.drl.support.DrlView;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.AuthorizationDecision;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.DenialReason;
import pbl6.ctsv.foundation.api.FoundationAuthzRequestContext;

import static pbl6.ctsv.drl.support.DrlProblem.invalidField;

final class DrlWebRequests {
    private DrlWebRequests() {}

    static ResponseEntity.BodyBuilder headers(ResponseEntity.BodyBuilder response) {
        return response.header(HttpHeaders.CACHE_CONTROL, "no-store, private").varyBy(HttpHeaders.AUTHORIZATION);
    }

    static ResponseEntity<byte[]> view(DrlView snapshot) {
        var result = headers(ResponseEntity.ok()).contentType(MediaType.APPLICATION_JSON);
        if (snapshot.etag() != null) {
            result.eTag(snapshot.etag());
        }
        return result.body(snapshot.body());
    }

    static String keyword(String value) {
        String trimmed = value == null ? null : value.strip();
        if (trimmed != null && trimmed.length() > 200) {
            throw invalidField("keyword", "Từ khóa không được vượt quá 200 ký tự.");
        }
        return trimmed;
    }

    static long actor(HttpServletRequest request) {
        return FoundationAuthzRequestContext.currentIdentity(request)
                .orElseThrow(() -> DrlProblem.forbidden(AuthorizationDecision.deny(DenialReason.PERMISSION_DENIED)))
                .userId();
    }

    static void requireJson(HttpServletRequest request) {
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

    static void requireQuery(HttpServletRequest request, Set<String> allowed) {
        request.getParameterMap().forEach((name, values) -> {
            if (!allowed.contains(name) || values.length != 1) {
                throw invalidField("query", "Tham số truy vấn không hợp lệ hoặc bị lặp.");
            }
        });
    }

    static int page(HttpServletRequest request) {
        return number(request, "page", 0, 0, Integer.MAX_VALUE);
    }

    static int size(HttpServletRequest request) {
        return number(request, "size", 20, 1, 100);
    }

    static int number(HttpServletRequest request, String name, int fallback, int min, int max) {
        String value = request.getParameter(name);
        if (value == null) {
            return fallback;
        }
        if (value.matches("[0-9]{1,10}")) {
            long number = Long.parseLong(value);
            if (number >= min && number <= max) {
                return (int) number;
            }
        }
        throw invalidField(name, "Tham số phân trang không hợp lệ.");
    }
}

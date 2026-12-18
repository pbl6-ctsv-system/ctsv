package pbl6.ctsv.hocbong.web;

import jakarta.servlet.http.HttpServletRequest;
import java.util.Collections;
import java.util.Set;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import pbl6.ctsv.hocbong.exception.HocBongFailure;

/** Version negotiation at the HTTP boundary; callers still authorize before validating headers. */
public final class ConfiguredGroupMedia {
    public static final String CURRENT = "application/vnd.ctsv.hocbong.configured-groups-2+json";
    public static final String LEGACY = "application/vnd.ctsv.hocbong.configured-groups-1+json";
    private static final Set<String> SUPPORTED = Set.of(CURRENT, LEGACY);

    public static boolean requested(HttpServletRequest request) {
        return Collections.list(request.getHeaders(HttpHeaders.ACCEPT)).stream()
                .anyMatch(value -> value.contains(CURRENT) || value.contains(LEGACY));
    }

    public static void require(HttpServletRequest request) {
        var values = Collections.list(request.getHeaders(HttpHeaders.ACCEPT));
        if (values.size() != 1 || !SUPPORTED.contains(values.getFirst())) throw HocBongFailure.invalid("Accept");
    }

    /** Selection alone never throws before the caller's authentication/authorization guard. */
    public static MediaType responseType(HttpServletRequest request) {
        return MediaType.parseMediaType(LEGACY.equals(request.getHeader(HttpHeaders.ACCEPT)) ? LEGACY : CURRENT);
    }

    private ConfiguredGroupMedia() {}
}

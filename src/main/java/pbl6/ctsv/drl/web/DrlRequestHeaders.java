package pbl6.ctsv.drl.web;

import jakarta.servlet.http.HttpServletRequest;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.regex.Pattern;
import org.springframework.http.HttpHeaders;
import pbl6.ctsv.drl.support.DrlProblem;
import pbl6.ctsv.drl.support.DrlView;

/** HTTP preconditions for DRL commands. The application service owns snapshot and replay ordering. */
public final class DrlRequestHeaders {
    private static final String IDEMPOTENCY_KEY = "Idempotency-Key";
    private static final Pattern STRONG_ETAG = Pattern.compile("[\\t ]*(\"[\\x21\\x23-\\x7e\\x80-\\xff]*\")[\\t ]*");
    private static final Pattern UUID_V4 = Pattern.compile(
            "[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}");

    private DrlRequestHeaders() {}

    public static String requireIfMatch(HttpServletRequest request) {
        String value = singleValue(request, HttpHeaders.IF_MATCH, DrlProblem::invalidIfMatch);
        if (value == null) {
            throw DrlProblem.missingIfMatch();
        }
        var matcher = STRONG_ETAG.matcher(value);
        if (!matcher.matches()) {
            throw DrlProblem.invalidIfMatch();
        }
        return matcher.group(1);
    }

    /** Compare only after the command's scope, current permissions and any replay have been resolved. */
    public static void requireCurrentTag(String suppliedTag, String currentTag) {
        DrlView.requireCurrentTag(suppliedTag, currentTag);
    }

    public static UUID requireIdempotencyKey(HttpServletRequest request) {
        String value = singleValue(request, IDEMPOTENCY_KEY, DrlProblem::invalidIdempotencyKey);
        if (value == null || !UUID_V4.matcher(value).matches()) {
            throw DrlProblem.invalidIdempotencyKey();
        }
        return UUID.fromString(value);
    }

    private static String singleValue(HttpServletRequest request, String header, Supplier<DrlProblem> invalid) {
        var values = request.getHeaders(header);
        if (values == null || !values.hasMoreElements()) {
            return null;
        }
        String value = values.nextElement();
        if (values.hasMoreElements()) {
            throw invalid.get();
        }
        return value;
    }
}

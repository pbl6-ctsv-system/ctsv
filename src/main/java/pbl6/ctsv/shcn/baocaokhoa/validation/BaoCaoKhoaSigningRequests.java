package pbl6.ctsv.shcn.baocaokhoa.validation;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.servlet.http.HttpServletRequest;
import java.util.*;
import pbl6.ctsv.shcn.baocaokhoa.dto.BaoCaoKhoaSigningDtos.*;
import pbl6.ctsv.shcn.baocaokhoa.exception.BaoCaoKhoaFailure;
import pbl6.ctsv.shcn.dotsinhhoat.validation.DotRequests;
import static pbl6.ctsv.shcn.baocaokhoa.exception.BaoCaoKhoaFailure.invalid;

public final class BaoCaoKhoaSigningRequests {
    private final DotRequests requests;

    public BaoCaoKhoaSigningRequests(DotRequests requests) {
        this.requests = requests;
    }

    public void get(HttpServletRequest r) {
        requests.get(r);
    }

    private JsonNode body(HttpServletRequest r) {
        var headers = Collections.list(r.getHeaders("X-CSRF-Protection"));
        if (headers.size() != 1 || !"1".equals(headers.getFirst()))
            throw new BaoCaoKhoaFailure(403, "CSRF_REJECTED");
        return requests.body(r);
    }

    private static void shape(JsonNode n, Set<String> allowed, Set<String> required) {
        if (n == null || !n.isObject())
            throw invalid("body");
        for (var it = n.fieldNames(); it.hasNext();) {
            String k = it.next();
            if (!allowed.contains(k))
                throw invalid(k);
        }
        for (String k : required)
            if (!n.hasNonNull(k))
                throw invalid(k);
    }

    private static byte[] token(JsonNode n) {
        try {
            if (n == null || !n.isTextual())
                throw invalid("version");
            String s = n.textValue();
            byte[] b = Base64.getDecoder().decode(s);
            if (b.length != 8 || !Base64.getEncoder().encodeToString(b).equals(s))
                throw invalid("version");
            return b;
        } catch (IllegalArgumentException e) {
            throw invalid("version");
        }
    }

    public Version version(HttpServletRequest r) {
        var n = body(r);
        shape(n, Set.of("version"), Set.of("version"));
        return new Version(token(n.get("version")));
    }

    public Sign sign(HttpServletRequest r) {
        var n = body(r);
        shape(n, Set.of("version", "soTrang", "x", "y", "width", "height"),
                Set.of("version", "x", "y", "width", "height"));
        Integer page = null;
        if (n.has("soTrang")) {
            var v = n.get("soTrang");
            if (!v.isIntegralNumber() || !v.canConvertToInt() || v.intValue() < 1)
                throw invalid("soTrang");
            page = v.intValue();
        }
        double x = coordinate(n, "x"), y = coordinate(n, "y"), w = coordinate(n, "width"),
                h = coordinate(n, "height");
        if (w <= 0 || h <= 0)
            throw invalid("vungKy");
        return new Sign(token(n.get("version")), page, x, y, w, h);
    }

    private static double coordinate(JsonNode n, String key) {
        var v = n.get(key);
        if (!v.isNumber() || !Double.isFinite(v.doubleValue()) || v.doubleValue() < 0
                || v.doubleValue() > 100000)
            throw invalid(key);
        return v.doubleValue();
    }
}

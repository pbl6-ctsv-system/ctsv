package pbl6.ctsv.shcn.thongbaodot.validation;

import com.fasterxml.jackson.databind.JsonNode;
import java.util.*;
import pbl6.ctsv.shared.ca.CaPdfPreflight;
import pbl6.ctsv.shcn.thongbaodot.exception.ThongBaoDotFailure;

public final class PhoPhongSigningRequests {
    public record Sign(byte[] version, Integer page, double x, double y, double width, double height) {
        public Sign {
            version = version.clone();
        }

        @Override
        public byte[] version() {
            return version.clone();
        }

        public CaPdfPreflight.Box box(int pages) {
            if (page != null && (page < 1 || page > pages))
                throw invalid();
            return new CaPdfPreflight.Box(page == null ? pages : page, x, y, width, height);
        }
    }

    public record Reason(byte[] version, String lyDo) {
        public Reason {
            version = version.clone();
        }

        @Override
        public byte[] version() {
            return version.clone();
        }
    }

    private static ThongBaoDotFailure invalid() {
        return new ThongBaoDotFailure(400, "VALIDATION_ERROR");
    }

    private static void shape(JsonNode n, Set<String> allowed, Set<String> required) {
        if (n == null || !n.isObject())
            throw invalid();
        for (var it = n.fieldNames(); it.hasNext();)
            if (!allowed.contains(it.next()))
                throw invalid();
        for (String key : required)
            if (!n.hasNonNull(key))
                throw invalid();
    }

    private static byte[] version(JsonNode n) {
        try {
            if (n == null || !n.isTextual())
                throw invalid();
            String s = n.textValue();
            byte[] b = Base64.getDecoder().decode(s);
            if (b.length != 8 || !Base64.getEncoder().encodeToString(b).equals(s))
                throw invalid();
            return b;
        } catch (IllegalArgumentException e) {
            throw invalid();
        }
    }

    private static double coordinate(JsonNode n, String key) {
        var v = n.get(key);
        if (!v.isNumber() || !Double.isFinite(v.doubleValue()) || v.doubleValue() < 0
                || v.doubleValue() > 100000)
            throw invalid();
        return v.doubleValue();
    }

    public Sign sign(JsonNode n) {
        shape(n, Set.of("version", "soTrang", "x", "y", "width", "height"),
                Set.of("version", "x", "y", "width", "height"));
        Integer page = null;
        if (n.has("soTrang")) {
            var v = n.get("soTrang");
            if (!v.isIntegralNumber() || !v.canConvertToInt() || v.intValue() < 1)
                throw invalid();
            page = v.intValue();
        }
        double x = coordinate(n, "x"), y = coordinate(n, "y"), w = coordinate(n, "width"),
                h = coordinate(n, "height");
        if (w <= 0 || h <= 0)
            throw invalid();
        return new Sign(version(n.get("version")), page, x, y, w, h);
    }

    public Reason reason(JsonNode n) {
        shape(n, Set.of("version", "lyDo"), Set.of("version", "lyDo"));
        var v = n.get("lyDo");
        if (!v.isTextual())
            throw invalid();
        String text = v.textValue();
        if (text.length() > 4000
                || text.codePoints().allMatch(c -> Character.isWhitespace(c) || Character.isSpaceChar(c))
                || text.codePoints().anyMatch(c -> c >= 0xd800 && c <= 0xdfff || c == 0))
            throw invalid();
        return new Reason(version(n.get("version")), text);
    }
}

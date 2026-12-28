package pbl6.ctsv.shcn.phancongtonghop.validation;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.*;
import jakarta.servlet.http.HttpServletRequest;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.*;
import org.springframework.http.*;
import pbl6.ctsv.shared.ca.CaPdfPreflight;
import pbl6.ctsv.shcn.phancongtonghop.exception.PhanCongTongHopFailure;
import static pbl6.ctsv.shcn.phancongtonghop.exception.PhanCongTongHopFailure.invalid;

public final class PhanCongTongHopRequests {
    public record TaoNhap(String namHoc, String maHocKy, Long maDanhSachTruoc, String ghiChu) {
    }

    public record Lenh(byte[] expectedVersion, String maHocKy, String ghiChu, String lyDoTraLai) {
        public Lenh {
            expectedVersion = expectedVersion.clone();
        }

        @Override
        public byte[] expectedVersion() {
            return expectedVersion.clone();
        }
    }

    public record PageQuery(int page, int size, int offset, String q) {
    }

    public record KySo(byte[] expectedVersion, CaPdfPreflight.Box geometry) {
        public KySo {
            expectedVersion = expectedVersion.clone();
        }

        @Override
        public byte[] expectedVersion() {
            return expectedVersion.clone();
        }
    }

    public record DoiSoat(byte[] expectedVersion, String reason) {
        public DoiSoat {
            expectedVersion = expectedVersion.clone();
        }

        @Override
        public byte[] expectedVersion() {
            return expectedVersion.clone();
        }
    }

    private final ObjectMapper json;

    public PhanCongTongHopRequests(ObjectMapper json) {
        this.json = json.copy().enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
                .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    }

    public void query(HttpServletRequest r, String... allowed) {
        try {
            if (r.getInputStream().read() != -1)
                throw invalid("body");
        } catch (java.io.IOException e) {
            throw invalid("body");
        }
        var keys = Set.of(allowed);
        for (String k : r.getParameterMap().keySet())
            if (!keys.contains(k) || r.getParameterValues(k).length != 1)
                throw invalid(k);
    }

    public JsonNode body(HttpServletRequest r) {
        if (r.getQueryString() != null)
            throw invalid("query");
        try {
            var type = r.getContentType() == null ? null : MediaType.parseMediaType(r.getContentType());
            if (type == null || !MediaType.APPLICATION_JSON.includes(type)
                    || type.getCharset() != null && !StandardCharsets.UTF_8.equals(type.getCharset()))
                throw new PhanCongTongHopFailure(415, "UNSUPPORTED_MEDIA_TYPE");
        } catch (InvalidMediaTypeException e) {
            throw new PhanCongTongHopFailure(415, "UNSUPPORTED_MEDIA_TYPE");
        }
        if (r.getHeader("Content-Encoding") != null && !"identity".equals(r.getHeader("Content-Encoding")))
            throw new PhanCongTongHopFailure(415, "UNSUPPORTED_MEDIA_TYPE");
        try {
            byte[] bytes = r.getInputStream().readNBytes(1048577);
            if (bytes.length > 1048576)
                throw new PhanCongTongHopFailure(413, "PAYLOAD_TOO_LARGE");
            return json.readTree(StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString());
        } catch (java.io.IOException e) {
            throw invalid("body");
        }
    }

    public TaoNhap tao(JsonNode n) {
        shape(n, Set.of("namHoc", "maHocKy", "maDanhSachTruoc", "ghiChu"), Set.of("namHoc"));
        return new TaoNhap(label(text(n.get("namHoc"), "namHoc", 20, false), "namHoc", 20),
                optionalCode(n.get("maHocKy"), "maHocKy"),
                absent(n.get("maDanhSachTruoc")) ? null
                        : id(text(n.get("maDanhSachTruoc"), "maDanhSachTruoc", 19, false), "maDanhSachTruoc"),
                text(n.get("ghiChu"), "ghiChu", 4000, true));
    }

    public Lenh luu(JsonNode n) {
        shape(n, Set.of("expectedVersion", "maHocKy", "ghiChu"),
                Set.of("expectedVersion", "maHocKy", "ghiChu"));
        return new Lenh(version(n.get("expectedVersion")), optionalCode(n.get("maHocKy"), "maHocKy"),
                text(n.get("ghiChu"), "ghiChu", 4000, true), null);
    }

    public Lenh lenh(JsonNode n) {
        shape(n, Set.of("expectedVersion"), Set.of("expectedVersion"));
        return new Lenh(version(n.get("expectedVersion")), null, null, null);
    }

    public Lenh xacNhan(JsonNode n) {
        shape(n, Set.of("expectedVersion", "ghiChu"), Set.of("expectedVersion"));
        return new Lenh(version(n.get("expectedVersion")), null, text(n.get("ghiChu"), "ghiChu", 4000, true),
                null);
    }

    public Lenh traLai(JsonNode n) {
        shape(n, Set.of("expectedVersion", "lyDoTraLai"), Set.of("expectedVersion", "lyDoTraLai"));
        String reason = text(n.get("lyDoTraLai"), "lyDoTraLai", 4000, false);
        if (reason.codePoints().allMatch(c -> Character.isWhitespace(c) || Character.isSpaceChar(c)))
            throw invalid("lyDoTraLai");
        return new Lenh(version(n.get("expectedVersion")), null, null, reason);
    }

    public KySo kySo(JsonNode n) {
        shape(n, Set.of("expectedVersion", "geometry"), Set.of("expectedVersion", "geometry"));
        var g = n.get("geometry");
        var keys = Set.of("page", "x", "y", "width", "height");
        shape(g, keys, keys);
        var p = g.get("page");
        if (!p.isIntegralNumber() || !p.canConvertToInt() || p.intValue() < 1)
            throw invalid("geometry");
        double x = coordinate(g, "x"), y = coordinate(g, "y"), w = coordinate(g, "width"),
                h = coordinate(g, "height");
        if (x < 0 || y < 0 || w <= 0 || h <= 0)
            throw invalid("geometry");
        return new KySo(version(n.get("expectedVersion")), new CaPdfPreflight.Box(p.intValue(), x, y, w, h));
    }

    private static double coordinate(JsonNode g, String key) {
        var n = g.get(key);
        if (!n.isNumber() || !Double.isFinite(n.doubleValue()))
            throw invalid("geometry");
        return n.doubleValue();
    }

    public DoiSoat doiSoat(JsonNode n) {
        shape(n, Set.of("expectedVersion", "reason"), Set.of("expectedVersion", "reason"));
        String reason = text(n.get("reason"), "reason", 4000, false);
        if (reason.codePoints().allMatch(c -> Character.isWhitespace(c) || Character.isSpaceChar(c)))
            throw invalid("reason");
        return new DoiSoat(version(n.get("expectedVersion")), reason);
    }

    public static PageQuery page(String page, String size, String q) {
        int p = number(page, "page", 0, Integer.MAX_VALUE, 0), s = number(size, "size", 1, 100, 25);
        if ((long) p * s > 100000)
            throw invalid("page");
        if (q != null) {
            unicode(q, "q");
            if (q.length() > 100)
                throw invalid("q");
        }
        return new PageQuery(p, s, p * s, q == null ? "" : q);
    }

    /** One query parameter can select several approved states for the role-specific queue chips. */
    public static String state(String value) {
        if (value == null)
            return null;
        var allowed = Set.of("NHAP", "CHO_PHO_PHONG_XAC_NHAN", "BI_TRA_LAI", "CHO_BGH_KY", "CO_HIEU_LUC",
                "DA_THAY_THE");
        var parts = Arrays.asList(value.split(",", -1));
        if (parts.size() > 6 || !allowed.containsAll(parts) || new HashSet<>(parts).size() != parts.size())
            throw invalid("trangThai");
        return value;
    }

    public static long id(String value, String field) {
        try {
            if (value == null || !value.matches("[1-9][0-9]{0,18}"))
                throw invalid(field);
            return Long.parseLong(value);
        } catch (NumberFormatException e) {
            throw invalid(field);
        }
    }

    public static String label(String value, String field, int max) {
        if (value == null || value.isEmpty() || value.length() > max || space(value.charAt(0))
                || space(value.charAt(value.length() - 1)))
            throw invalid(field);
        unicode(value, field);
        return value;
    }

    private static String optionalCode(JsonNode n, String field) {
        return absent(n) ? null : label(text(n, field, 32, false), field, 32);
    }

    private static boolean absent(JsonNode n) {
        return n == null || n.isNull();
    }

    private static String text(JsonNode n, String field, int max, boolean nullable) {
        if (absent(n)) {
            if (nullable)
                return null;
            throw invalid(field);
        }
        if (!n.isTextual())
            throw invalid(field);
        String v = n.textValue();
        unicode(v, field);
        if (v.length() > max)
            throw invalid(field);
        return v;
    }

    private static byte[] version(JsonNode n) {
        String v = text(n, "expectedVersion", 12, false);
        try {
            byte[] b = Base64.getDecoder().decode(v);
            if (b.length != 8 || !Base64.getEncoder().encodeToString(b).equals(v))
                throw invalid("expectedVersion");
            return b;
        } catch (IllegalArgumentException e) {
            throw invalid("expectedVersion");
        }
    }

    private static int number(String v, String field, int min, int max, int fallback) {
        if (v == null)
            return fallback;
        try {
            if (!v.matches("[0-9]+"))
                throw invalid(field);
            long i = Long.parseLong(v);
            if (i < min || i > max)
                throw invalid(field);
            return (int) i;
        } catch (NumberFormatException e) {
            throw invalid(field);
        }
    }

    private static void shape(JsonNode n, Set<String> allowed, Set<String> required) {
        if (n == null || !n.isObject())
            throw invalid("body");
        n.fieldNames().forEachRemaining(k -> {
            if (!allowed.contains(k))
                throw invalid(k);
        });
        for (String k : required)
            if (!n.has(k))
                throw invalid(k);
    }

    private static boolean space(char c) {
        return Character.isWhitespace(c) || Character.isSpaceChar(c);
    }

    private static void unicode(String v, String field) {
        for (int i = 0; i < v.length(); i++) {
            char c = v.charAt(i);
            if (Character.isHighSurrogate(c)) {
                if (++i >= v.length() || !Character.isLowSurrogate(v.charAt(i)))
                    throw invalid(field);
            } else if (Character.isLowSurrogate(c))
                throw invalid(field);
        }
    }
}

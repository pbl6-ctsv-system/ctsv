package pbl6.ctsv.shcn.baocaokhoa.validation;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.servlet.http.HttpServletRequest;
import java.util.*;
import pbl6.ctsv.shcn.baocaokhoa.dto.BaoCaoKhoaDtos.*;
import pbl6.ctsv.shcn.baocaokhoa.exception.BaoCaoKhoaFailure;
import pbl6.ctsv.shcn.dotsinhhoat.validation.DotRequests;
import static pbl6.ctsv.shcn.baocaokhoa.exception.BaoCaoKhoaFailure.invalid;

public final class BaoCaoKhoaRequests {
    public static final Set<String> SECTIONS = Set.of("tinhHinhThucHien", "yKienSvVoiKhoa", "yKienSvVoiTruong",
            "kienNghiGvcn", "kienNghiKhoaVoiTruong", "ketLuanChung");
    private final DotRequests requests;

    public BaoCaoKhoaRequests(DotRequests requests) {
        this.requests = requests;
    }

    public long id(String s) {
        if (s == null || !s.matches("[1-9][0-9]{0,18}"))
            throw invalid("id");
        try {
            return Long.parseLong(s);
        } catch (NumberFormatException e) {
            throw invalid("id");
        }
    }

    private String faculty(JsonNode n) {
        if (n == null || !n.isTextual())
            throw invalid("maKhoa");
        return faculty(n.textValue());
    }

    private String faculty(String s) {
        if (s == null || s.isBlank() || s.length() > 32 || s.codePoints().anyMatch(
                c -> Character.isWhitespace(c) || Character.isSpaceChar(c) || Character.isISOControl(c)))
            throw invalid("maKhoa");
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (Character.isHighSurrogate(c)) {
                if (++i >= s.length() || !Character.isLowSurrogate(s.charAt(i)))
                    throw invalid("maKhoa");
            } else if (Character.isLowSurrogate(c))
                throw invalid("maKhoa");
        }
        return s;
    }

    public String facultyQuery(HttpServletRequest r) {
        requests.get(r, "maKhoa");
        return faculty(r.getParameter("maKhoa"));
    }

    public void get(HttpServletRequest r) {
        requests.get(r);
    }

    public String create(HttpServletRequest r) {
        var n = body(r);
        shape(n, Set.of("maKhoa"), "body");
        return faculty(n.get("maKhoa"));
    }

    private JsonNode body(HttpServletRequest r) {
        var headers = Collections.list(r.getHeaders("X-CSRF-Protection"));
        if (headers.size() != 1 || !"1".equals(headers.getFirst()))
            throw new BaoCaoKhoaFailure(403, "CSRF_REJECTED");
        return requests.body(r);
    }

    public Update update(HttpServletRequest r) {
        var n = body(r);
        shape(n, Set.of("version", "mucIiNoiDung"), "body");
        return new Update(version(n.get("version")), content(n.get("mucIiNoiDung")));
    }

    public Select select(HttpServletRequest r) {
        var n = body(r);
        shape(n, Set.of("version", "items"), "body");
        var items = n.get("items");
        if (!items.isArray())
            throw invalid("items");
        var result = new ArrayList<Selection>();
        var seen = new HashSet<Long>();
        for (var item : items) {
            shape(item, Set.of("kienNghiId", "duocChonGuiCtsv"), "items");
            if (!item.get("kienNghiId").isTextual())
                throw invalid("items.kienNghiId");
            long id = id(item.get("kienNghiId").textValue());
            if (!seen.add(id))
                throw invalid("items.kienNghiId");
            if (!item.get("duocChonGuiCtsv").isBoolean())
                throw invalid("items.duocChonGuiCtsv");
            result.add(new Selection(id, item.get("duocChonGuiCtsv").booleanValue()));
        }
        return new Select(version(n.get("version")), result);
    }

    public MucIi content(JsonNode n) {
        shape(n, SECTIONS, "mucIiNoiDung");
        return new MucIi(text(n, "tinhHinhThucHien"), text(n, "yKienSvVoiKhoa"), text(n, "yKienSvVoiTruong"),
                text(n, "kienNghiGvcn"), text(n, "kienNghiKhoaVoiTruong"), text(n, "ketLuanChung"));
    }

    private static String text(JsonNode n, String key) {
        var value = n.get(key);
        if (value.isNull())
            return null;
        if (!value.isTextual())
            throw invalid("mucIiNoiDung." + key);
        String s = value.textValue();
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (Character.isHighSurrogate(c)) {
                if (++i >= s.length() || !Character.isLowSurrogate(s.charAt(i)))
                    throw invalid("mucIiNoiDung." + key);
            } else if (Character.isLowSurrogate(c))
                throw invalid("mucIiNoiDung." + key);
        }
        return s;
    }

    private static byte[] version(JsonNode n) {
        if (n == null || !n.isTextual())
            throw invalid("version");
        try {
            byte[] bytes = Base64.getDecoder().decode(n.textValue());
            if (bytes.length != 8 || !Base64.getEncoder().encodeToString(bytes).equals(n.textValue()))
                throw invalid("version");
            return bytes;
        } catch (IllegalArgumentException e) {
            throw invalid("version");
        }
    }

    private static void shape(JsonNode n, Set<String> fields, String path) {
        if (n == null || !n.isObject())
            throw invalid(path);
        for (String field : fields)
            if (!n.has(field))
                throw invalid(path + "." + field);
        n.fieldNames().forEachRemaining(field -> {
            if (!fields.contains(field))
                throw invalid(path + "." + field);
        });
    }
}

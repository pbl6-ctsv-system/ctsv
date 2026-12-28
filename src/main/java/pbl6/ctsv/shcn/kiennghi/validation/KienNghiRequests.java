package pbl6.ctsv.shcn.kiennghi.validation;

import com.fasterxml.jackson.databind.JsonNode;
import jakarta.servlet.http.HttpServletRequest;
import java.util.*;
import pbl6.ctsv.shcn.dotsinhhoat.validation.DotRequests;
import pbl6.ctsv.shcn.kiennghi.dto.KienNghiDtos.*;
import pbl6.ctsv.shcn.kiennghi.exception.KienNghiFailure;

public final class KienNghiRequests {
    private static final long MAX_PAGE_OFFSET = 100_000L;
    private static final int MAX_SEARCH_LENGTH = 200;
    private final DotRequests requests;

    public KienNghiRequests(DotRequests requests) {
        this.requests = requests;
    }

    public long id(String value) {
        try {
            if (value == null || !value.matches("[1-9][0-9]{0,18}"))
                throw KienNghiFailure.invalid("id");
            return Long.parseLong(value);
        } catch (NumberFormatException e) {
            throw KienNghiFailure.invalid("id");
        }
    }

    public void get(HttpServletRequest r) {
        requests.get(r);
    }

    private JsonNode body(HttpServletRequest r) {
        var headers = Collections.list(r.getHeaders("X-CSRF-Protection"));
        if (headers.size() != 1 || !"1".equals(headers.getFirst()))
            throw new KienNghiFailure(403, "CSRF_REJECTED");
        return requests.body(r);
    }

    private static void shape(JsonNode n, Set<String> required, Set<String> optional) {
        if (n == null || !n.isObject())
            throw KienNghiFailure.invalid("body");
        for (var key : required)
            if (!n.has(key))
                throw KienNghiFailure.invalid(key);
        n.fieldNames().forEachRemaining(k -> {
            if (!required.contains(k) && !optional.contains(k))
                throw KienNghiFailure.invalid(k);
        });
    }

    private List<Long> ids(JsonNode n, String field) {
        if (n == null || !n.isArray())
            throw KienNghiFailure.invalid(field);
        var result = new ArrayList<Long>();
        for (var v : n) {
            if (!v.isTextual())
                throw KienNghiFailure.invalid(field);
            result.add(id(v.textValue()));
        }
        return List.copyOf(result);
    }

    private List<String> codes(JsonNode n) {
        if (n == null || !n.isArray())
            throw KienNghiFailure.unit();
        var result = new ArrayList<String>();
        for (var v : n) {
            if (!v.isTextual())
                throw KienNghiFailure.unit();
            result.add(v.textValue());
        }
        return List.copyOf(result);
    }

    private static String content(JsonNode n) {
        if (n == null || !n.isTextual() || n.textValue().isBlank())
            throw KienNghiFailure.invalid("noiDungTongHop");
        unicode(n.textValue(), "noiDungTongHop");
        return n.textValue();
    }

    public Assign assign(HttpServletRequest r) {
        var n = body(r);
        shape(n, Set.of("kienNghiIds", "dsMaDonVi"), Set.of());
        return new Assign(ids(n.get("kienNghiIds"), "kienNghiIds"), codes(n.get("dsMaDonVi")));
    }

    public Merge merge(HttpServletRequest r) {
        var n = body(r);
        shape(n, Set.of("kienNghiGocIds", "noiDungTongHop"), Set.of("dsMaDonVi"));
        return new Merge(ids(n.get("kienNghiGocIds"), "kienNghiGocIds"), content(n.get("noiDungTongHop")),
                n.has("dsMaDonVi") ? codes(n.get("dsMaDonVi")) : null);
    }

    public String edit(HttpServletRequest r) {
        var n = body(r);
        shape(n, Set.of("noiDungTongHop"), Set.of());
        return content(n.get("noiDungTongHop"));
    }

    public void split(HttpServletRequest r) {
        shape(body(r), Set.of(), Set.of());
    }

    public String export(HttpServletRequest r) {
        requests.get(r, "maDonVi");
        return code(r.getParameter("maDonVi"), "maDonVi");
    }

    public Query list(HttpServletRequest request) {
        requests.get(request, "trangThaiPhanLoai", "maKhoa", "maDonVi", "loaiBanGhi", "q", "page", "size");
        int page = number(request.getParameter("page"), "page", 0, Integer.MAX_VALUE, 0);
        int size = number(request.getParameter("size"), "size", 1, 100, 25);
        if ((long) page * size > MAX_PAGE_OFFSET) {
            throw KienNghiFailure.invalid("page");
        }

        String state = request.getParameter("trangThaiPhanLoai");
        String kind = request.getParameter("loaiBanGhi");
        String search = request.getParameter("q");
        validateFilters(state, kind, search);
        return new Query(page, size, state, code(request.getParameter("maKhoa"), "maKhoa"),
                code(request.getParameter("maDonVi"), "maDonVi"), kind, search);
    }

    private static void validateFilters(String state, String kind, String search) {
        if (state != null && !Set.of("CHUA_PHAN_LOAI", "DA_GAN_DON_VI", "DA_GOP").contains(state)) {
            throw KienNghiFailure.invalid("trangThaiPhanLoai");
        }
        if (kind != null && !Set.of("GOC", "TONG_HOP").contains(kind)) {
            throw KienNghiFailure.invalid("loaiBanGhi");
        }
        if (search == null) {
            return;
        }
        unicode(search, "q");
        if (search.isBlank() || search.length() > MAX_SEARCH_LENGTH) {
            throw KienNghiFailure.invalid("q");
        }
    }

    private static String code(String s, String field) {
        if (s == null)
            return null;
        unicode(s, field);
        if (s.isBlank() || s.length() > 32 || s.codePoints().anyMatch(
                c -> Character.isWhitespace(c) || Character.isSpaceChar(c) || Character.isISOControl(c)))
            throw KienNghiFailure.invalid(field);
        return s;
    }

    private static int number(String s, String field, int min, int max, int fallback) {
        if (s == null)
            return fallback;
        try {
            if (!s.matches("[0-9]+"))
                throw KienNghiFailure.invalid(field);
            long n = Long.parseLong(s);
            if (n < min || n > max)
                throw KienNghiFailure.invalid(field);
            return (int) n;
        } catch (NumberFormatException e) {
            throw KienNghiFailure.invalid(field);
        }
    }

    private static void unicode(String s, String field) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (Character.isHighSurrogate(c)) {
                if (++i >= s.length() || !Character.isLowSurrogate(s.charAt(i)))
                    throw KienNghiFailure.invalid(field);
            } else if (Character.isLowSurrogate(c))
                throw KienNghiFailure.invalid(field);
        }
    }
}

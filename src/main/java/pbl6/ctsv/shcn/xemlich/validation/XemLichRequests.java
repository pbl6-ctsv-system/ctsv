package pbl6.ctsv.shcn.xemlich.validation;

import jakarta.servlet.http.HttpServletRequest;
import java.util.*;
import pbl6.ctsv.shcn.xemlich.dto.XemLichDtos.*;
import pbl6.ctsv.shcn.xemlich.exception.XemLichFailure;

public final class XemLichRequests {
    public void get(HttpServletRequest request, String... keys) {
        var allowed = Set.of(keys);
        for (var e : request.getParameterMap().entrySet())
            if (!allowed.contains(e.getKey()) || e.getValue().length != 1)
                throw XemLichFailure.invalid(e.getKey());
        try {
            if (request.getInputStream().read() != -1)
                throw XemLichFailure.invalid("body");
        } catch (java.io.IOException e) {
            throw XemLichFailure.invalid("body");
        }
    }

    public Query query(HttpServletRequest request) {
        get(request, "maHocKy", "dotId", "cheDo", "page", "size");
        int page = number(request.getParameter("page"), 0, "page"),
                size = number(request.getParameter("size"), 25, "size");
        if (size < 1 || size > 100)
            throw XemLichFailure.invalid("size");
        if ((long) page * size > 100000)
            throw XemLichFailure.invalid("page");
        String semester = request.getParameter("maHocKy");
        if (semester != null)
            code(semester, "maHocKy");
        Long dot = null;
        String id = request.getParameter("dotId");
        if (id != null) {
            try {
                if (!id.matches("[1-9][0-9]{0,18}"))
                    throw XemLichFailure.invalid("dotId");
                dot = Long.parseLong(id);
            } catch (NumberFormatException e) {
                throw XemLichFailure.invalid("dotId");
            }
        }
        Mode mode;
        try {
            mode = Mode.valueOf(Objects.requireNonNullElse(request.getParameter("cheDo"), "TAT_CA"));
        } catch (IllegalArgumentException e) {
            throw XemLichFailure.invalid("cheDo");
        }
        return new Query(semester, dot, mode, page, size);
    }

    private static int number(String text, int fallback, String field) {
        if (text == null)
            return fallback;
        try {
            if (!text.matches("0|[1-9][0-9]*"))
                throw XemLichFailure.invalid(field);
            return Integer.parseInt(text);
        } catch (NumberFormatException e) {
            throw XemLichFailure.invalid(field);
        }
    }

    private static void code(String value, String field) {
        if (value.isEmpty() || value.length() > 32)
            throw XemLichFailure.invalid(field);
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            if (Character.isWhitespace(c) || Character.isSpaceChar(c) || Character.isISOControl(c))
                throw XemLichFailure.invalid(field);
            if (Character.isHighSurrogate(c)) {
                if (++i >= value.length() || !Character.isLowSurrogate(value.charAt(i)))
                    throw XemLichFailure.invalid(field);
            } else if (Character.isLowSurrogate(c))
                throw XemLichFailure.invalid(field);
        }
    }
}

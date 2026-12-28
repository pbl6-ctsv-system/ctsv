package pbl6.ctsv.shcn.bienbanlop.validation;

import com.fasterxml.jackson.databind.node.TextNode;
import jakarta.servlet.http.HttpServletRequest;
import java.util.*;
import pbl6.ctsv.shcn.bienbanlop.dto.BienBanLopDtos.*;
import pbl6.ctsv.shcn.bienbanlop.exception.BienBanLopFailure;
import pbl6.ctsv.shcn.dotsinhhoat.validation.DotRequests;
import pbl6.ctsv.shcn.xemlich.dto.XemLichDtos.Mode;
import static pbl6.ctsv.shcn.bienbanlop.exception.BienBanLopFailure.invalid;

public final class BienBanLopRequests {
    private final DotRequests requests;
    private final BienBanLopValidator validator;

    public BienBanLopRequests(DotRequests requests, BienBanLopValidator validator) {
        this.requests = requests;
        this.validator = validator;
    }

    public long id(String value) {
        return BienBanLopValidator.positiveId(TextNode.valueOf(value), "lichHopId");
    }

    public void get(HttpServletRequest r) {
        requests.get(r);
    }

    public Input body(HttpServletRequest r) {
        var headers = Collections.list(r.getHeaders("X-CSRF-Protection"));
        if (headers.size() != 1 || !"1".equals(headers.getFirst()))
            throw new BienBanLopFailure(403, "CSRF_REJECTED");
        return validator.parse(requests.body(r));
    }

    public Query query(HttpServletRequest r) {
        requests.get(r, "dotId", "maKhoa", "trangThai", "cheDo", "page", "size");
        int page = number(r.getParameter("page"), 0, "page"), size = number(r.getParameter("size"), 25, "size");
        if (size < 1 || size > 100)
            throw invalid("size");
        if ((long) page * size > 100000)
            throw invalid("page");
        String faculty = r.getParameter("maKhoa");
        if (faculty != null && (faculty.isEmpty() || faculty.length() > 32 || faculty.codePoints().anyMatch(
                c -> Character.isWhitespace(c) || Character.isSpaceChar(c) || Character.isISOControl(c))))
            throw invalid("maKhoa");
        String state = r.getParameter("trangThai");
        if (state != null && !Set.of("CHUA_LAP", "DANG_SOAN", "CHO_LOP_TRUONG_KY", "CHO_GVCN_KY", "HOAN_TAT")
                .contains(state))
            throw invalid("trangThai");
        Mode mode;
        try {
            mode = Mode.valueOf(Objects.requireNonNullElse(r.getParameter("cheDo"), "TAT_CA"));
        } catch (IllegalArgumentException e) {
            throw invalid("cheDo");
        }
        return new Query(
                r.getParameter("dotId") == null ? null
                        : BienBanLopValidator.positiveId(TextNode.valueOf(r.getParameter("dotId")), "dotId"),
                faculty, state, mode, page, size);
    }

    private static int number(String s, int fallback, String field) {
        if (s == null)
            return fallback;
        try {
            if (!s.matches("0|[1-9][0-9]*"))
                throw invalid(field);
            return Integer.parseInt(s);
        } catch (NumberFormatException e) {
            throw invalid(field);
        }
    }
}

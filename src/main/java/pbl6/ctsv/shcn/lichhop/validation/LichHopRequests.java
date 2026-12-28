package pbl6.ctsv.shcn.lichhop.validation;

import com.fasterxml.jackson.core.JsonParser;
import com.fasterxml.jackson.databind.*;
import jakarta.servlet.http.HttpServletRequest;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.*;
import org.springframework.http.MediaType;
import pbl6.ctsv.shcn.lichhop.dto.LichHopDtos.*;
import pbl6.ctsv.shcn.lichhop.exception.LichHopFailure;
import static pbl6.ctsv.shcn.lichhop.exception.LichHopFailure.invalid;

public final class LichHopRequests {
    public record Lookup(LocalDate date, int first, int last, Long meetingId, Long excludeId) {
    }

    private final ObjectMapper json;

    public LichHopRequests(ObjectMapper json) {
        this.json = json.copy().enable(JsonParser.Feature.STRICT_DUPLICATE_DETECTION)
                .enable(DeserializationFeature.FAIL_ON_TRAILING_TOKENS);
    }

    public JsonNode body(HttpServletRequest request, boolean optional) {
        if (request.getQueryString() != null)
            throw invalid("query");
        try {
            var bytes = request.getInputStream().readNBytes(1048577);
            if (bytes.length > 1048576)
                throw new LichHopFailure(413, "PAYLOAD_TOO_LARGE");
            if (bytes.length == 0 && optional)
                return json.createObjectNode();
            try {
                var media = request.getContentType() == null ? null
                        : MediaType.parseMediaType(request.getContentType());
                if (media == null || !MediaType.APPLICATION_JSON.includes(media)
                        || media.getCharset() != null && !StandardCharsets.UTF_8.equals(media.getCharset()))
                    throw new LichHopFailure(415, "UNSUPPORTED_MEDIA_TYPE");
            } catch (IllegalArgumentException e) {
                throw new LichHopFailure(415, "UNSUPPORTED_MEDIA_TYPE");
            }
            if (request.getHeader("Content-Encoding") != null
                    && !"identity".equals(request.getHeader("Content-Encoding")))
                throw new LichHopFailure(415, "UNSUPPORTED_MEDIA_TYPE");
            return json.readTree(StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(bytes)).toString());
        } catch (java.io.IOException e) {
            throw invalid("body");
        }
    }

    public void get(HttpServletRequest request, String... names) {
        var allowed = Set.of(names);
        for (var entry : request.getParameterMap().entrySet())
            if (!allowed.contains(entry.getKey()) || entry.getValue().length != 1)
                throw invalid(entry.getKey());
        try {
            if (request.getInputStream().read() != -1)
                throw invalid("body");
        } catch (java.io.IOException e) {
            throw invalid("body");
        }
    }

    private static void shape(JsonNode node, String... names) {
        if (node == null || !node.isObject())
            throw invalid("body");
        var allowed = Set.of(names);
        node.fieldNames().forEachRemaining(k -> {
            if (!allowed.contains(k))
                throw invalid(k);
        });
    }

    public Start start(JsonNode node) {
        shape(node, "cheDo");
        String mode = node.has("cheDo") ? text(node.get("cheDo"), "cheDo", 32) : "XEP_LAI_TOAN_BO";
        if (!Set.of("XEP_LAI_TOAN_BO", "CHI_LOP_CHUA_XEP").contains(mode))
            throw invalid("cheDo");
        return new Start(mode);
    }

    public Retry retry(JsonNode node) {
        shape(node, "tuNgayNoiRong", "denNgayNoiRong");
        var from = node.has("tuNgayNoiRong")
                ? date(text(node.get("tuNgayNoiRong"), "tuNgayNoiRong", 10), "tuNgayNoiRong")
                : null;
        var until = node.has("denNgayNoiRong")
                ? date(text(node.get("denNgayNoiRong"), "denNgayNoiRong", 10), "denNgayNoiRong")
                : null;
        if (from != null && until != null && until.isBefore(from))
            throw invalid("denNgayNoiRong");
        return new Retry(from, until);
    }

    public Manual manual(JsonNode node) {
        shape(node, "expectedVersion", "ngayHop", "tietDau", "tietCuoi", "maPhong");
        if (!node.has("maPhong"))
            throw invalid("maPhong");
        int first = number(node.get("tietDau"), "tietDau"), last = number(node.get("tietCuoi"), "tietCuoi");
        if (last < first || first < 1 || last > 14)
            throw invalid("tietCuoi");
        String room = node.get("maPhong").isNull() ? null : text(node.get("maPhong"), "maPhong", 32);
        return new Manual(version(node.get("expectedVersion")),
                date(text(node.get("ngayHop"), "ngayHop", 10), "ngayHop"), first, last, room);
    }

    public Query query(HttpServletRequest request) {
        get(request, "maKhoa", "hinhThuc", "trangThai", "ngoaiTietUuTien", "q", "page", "size", "sort");
        int page = integer(request.getParameter("page"), 0, "page"),
                size = integer(request.getParameter("size"), 50, "size");
        if (size < 1 || size > 100 || (long) page * size > 100000)
            throw invalid("page");
        String sort = Objects.requireNonNullElse(request.getParameter("sort"), "maLop,asc");
        String[] parts = sort.split(",", -1);
        if (parts.length != 2 || !Set.of("id", "maLop", "maKhoa", "maGiaoVien", "ngayHop", "trangThaiXepLich")
                .contains(parts[0]) || !Set.of("asc", "desc").contains(parts[1]))
            throw invalid("sort");
        String mode = request.getParameter("hinhThuc"), state = request.getParameter("trangThai"),
                flag = request.getParameter("ngoaiTietUuTien"), khoa = request.getParameter("maKhoa");
        if (mode != null && !Set.of("OFFLINE", "ONLINE").contains(mode))
            throw invalid("hinhThuc");
        if (state != null
                && !Set.of("CHUA_XEP_LICH", "DANG_XEP_LICH", "LOI_XEP_LICH", "DA_XEP_LICH").contains(state))
            throw invalid("trangThai");
        if (flag != null && !Set.of("true", "false").contains(flag))
            throw invalid("ngoaiTietUuTien");
        if (khoa != null)
            checkText(khoa, "maKhoa", 32);
        String search = Objects.requireNonNullElse(request.getParameter("q"), "");
        if (search.length() > 200 || search.chars().anyMatch(Character::isISOControl))
            throw invalid("q");
        return new Query(page, size, page * size, parts[0], "desc".equals(parts[1]), khoa, mode, state,
                flag == null ? null : Boolean.valueOf(flag), search.strip());
    }

    public Lookup lookup(HttpServletRequest request) {
        get(request, "ngayHop", "tietDau", "tietCuoi", "lichHopId", "excludeLichHopId");
        var day = date(request.getParameter("ngayHop"), "ngayHop");
        int first = integer(request.getParameter("tietDau"), -1, "tietDau"),
                last = integer(request.getParameter("tietCuoi"), -1, "tietCuoi");
        if (first < 1 || last < first || last > 14)
            throw invalid("tietCuoi");
        Long meeting = request.getParameter("lichHopId") == null ? null : id(request.getParameter("lichHopId"));
        Long exclude = request.getParameter("excludeLichHopId") == null ? null
                : id(request.getParameter("excludeLichHopId"));
        if (meeting != null && exclude != null && !meeting.equals(exclude))
            throw invalid("excludeLichHopId");
        return new Lookup(day, first, last, meeting, exclude);
    }

    private static String text(JsonNode value, String field, int max) {
        if (value == null || !value.isTextual())
            throw invalid(field);
        String text = value.textValue();
        checkText(text, field, max);
        return text;
    }

    private static void checkText(String value, String field, int max) {
        if (value.isBlank() || value.length() > max || !value.strip().equals(value)
                || value.chars().anyMatch(Character::isISOControl))
            throw invalid(field);
    }

    private static int number(JsonNode value, String field) {
        if (value == null || !value.isIntegralNumber() || !value.canConvertToInt())
            throw invalid(field);
        return value.intValue();
    }

    private static int integer(String value, int fallback, String field) {
        if (value == null)
            return fallback;
        try {
            if (!value.matches("0|[1-9][0-9]*"))
                throw invalid(field);
            return Integer.parseInt(value);
        } catch (NumberFormatException e) {
            throw invalid(field);
        }
    }

    public static long id(String value) {
        try {
            if (value == null || !value.matches("[1-9][0-9]{0,18}"))
                throw invalid("id");
            return Long.parseLong(value);
        } catch (NumberFormatException e) {
            throw invalid("id");
        }
    }

    private static LocalDate date(String value, String field) {
        try {
            if (value == null || !value.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}"))
                throw invalid(field);
            var result = LocalDate.parse(value);
            if (result.getYear() < 1)
                throw invalid(field);
            return result;
        } catch (java.time.DateTimeException e) {
            throw invalid(field);
        }
    }

    private static byte[] version(JsonNode value) {
        String encoded = text(value, "expectedVersion", 12);
        try {
            byte[] bytes = Base64.getDecoder().decode(encoded);
            if (bytes.length != 8 || !Base64.getEncoder().encodeToString(bytes).equals(encoded))
                throw invalid("expectedVersion");
            return bytes;
        } catch (IllegalArgumentException e) {
            throw invalid("expectedVersion");
        }
    }
}

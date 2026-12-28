package pbl6.ctsv.shcn.bienbanlop.validation;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.util.List;
import java.util.*;
import java.time.LocalDate;
import pbl6.ctsv.shcn.bienbanlop.dto.BienBanLopDtos.*;
import pbl6.ctsv.shcn.dotsinhhoat.dto.MauDtos.Muc;
import pbl6.ctsv.shcn.dotsinhhoat.dto.MauDtos.Truong;
import pbl6.ctsv.shcn.dotsinhhoat.validation.TemplateDictionary;
import static pbl6.ctsv.shcn.bienbanlop.exception.BienBanLopFailure.invalid;

public final class BienBanLopValidator {
    public Input parse(JsonNode body) {
        shape(body, Set.of("version", "tongSoSv", "soSvCoMat", "soSvVangMat", "noiDung", "kienNghiSinhVien",
                "kienNghiGvcn"), "body");
        byte[] version = null;
        if (!body.get("version").isNull()) {
            var v = body.get("version");
            if (!v.isTextual())
                throw invalid("version");
            try {
                version = Base64.getDecoder().decode(v.textValue());
                if (version.length != 8 || !Base64.getEncoder().encodeToString(version).equals(v.textValue()))
                    throw invalid("version");
            } catch (IllegalArgumentException e) {
                throw invalid("version");
            }
        }
        if (!body.get("noiDung").isObject())
            throw invalid("noiDung");
        var ids = new HashSet<Long>();
        return new Input(version, integer(body.get("tongSoSv"), "tongSoSv"),
                integer(body.get("soSvCoMat"), "soSvCoMat"), integer(body.get("soSvVangMat"), "soSvVangMat"),
                (ObjectNode) body.get("noiDung"),
                recommendations(body.get("kienNghiSinhVien"), "kienNghiSinhVien", ids),
                recommendations(body.get("kienNghiGvcn"), "kienNghiGvcn", ids));
    }

    private static Integer integer(JsonNode n, String field) {
        if (n.isNull())
            return null;
        if (!n.isIntegralNumber() || !n.canConvertToInt())
            throw invalid(field);
        return n.intValue();
    }

    private static List<KienNghiInput> recommendations(JsonNode n, String field, Set<Long> ids) {
        if (!n.isArray())
            throw invalid(field);
        var result = new ArrayList<KienNghiInput>();
        for (int i = 0; i < n.size(); i++) {
            var row = n.get(i);
            String f = field + "[" + i + "]";
            shape(row, Set.of("id", "noiDung"), f);
            Long id = null;
            if (!row.get("id").isNull()) {
                id = positiveId(row.get("id"), f + ".id");
                if (!ids.add(id))
                    throw invalid(f + ".id");
            }
            if (!row.get("noiDung").isTextual())
                throw invalid(f + ".noiDung");
            String text = row.get("noiDung").textValue().trim();
            if (blank(text) || text.length() > 4000 || !unicode(text))
                throw invalid(f + ".noiDung");
            result.add(new KienNghiInput(id, text));
        }
        return result;
    }

    public static long positiveId(JsonNode n, String field) {
        if (n == null || !n.isTextual() || !n.textValue().matches("[1-9][0-9]{0,18}"))
            throw invalid(field);
        try {
            return Long.parseLong(n.textValue());
        } catch (NumberFormatException e) {
            throw invalid(field);
        }
    }

    private static void shape(JsonNode n, Set<String> keys, String field) {
        if (n == null || !n.isObject())
            throw invalid(field);
        for (String key : keys)
            if (!n.has(key))
                throw invalid(field + "." + key);
        n.fieldNames().forEachRemaining(key -> {
            if (!keys.contains(key))
                throw invalid(field + "." + key);
        });
    }

    private static boolean blank(String s) {
        return s.codePoints().allMatch(c -> Character.isWhitespace(c) || Character.isSpaceChar(c));
    }

    private static boolean unicode(String s) {
        for (int i = 0; i < s.length(); i++) {
            char c = s.charAt(i);
            if (Character.isHighSurrogate(c)) {
                if (++i >= s.length() || !Character.isLowSurrogate(s.charAt(i)))
                    return false;
            } else if (Character.isLowSurrogate(c))
                return false;
        }
        return true;
    }

    public ObjectNode validate(Input input, List<Muc> sections, ObjectNode snapshot, boolean hoanThienDeKy) {
        Integer a = input.tongSoSv(), b = input.soSvCoMat(), c = input.soSvVangMat();
        if (a != null || b != null || c != null || hoanThienDeKy) {
            if (a == null || b == null || c == null || a < 0 || b < 0 || c < 0 || (long) b + c != a)
                throw invalid("diemDanh");
        }
        ObjectNode result = input.noiDung();
        var byKey = new HashMap<String, Muc>();
        for (var section : sections)
            if (TemplateDictionary.system(section.maMuc()) == null)
                byKey.put(section.maMuc(), section);
        result.fieldNames().forEachRemaining(key -> {
            if (!byKey.containsKey(key))
                throw invalid("noiDung." + key);
        });
        for (var section : byKey.values()) {
            String prefix = "noiDung." + section.maMuc();
            var node = result.get(section.maMuc());
            if (node != null && !node.isObject())
                throw invalid(prefix);
            ObjectNode values = node == null ? result.objectNode() : (ObjectNode) node;
            var fields = new HashMap<String, Truong>();
            for (var field : section.cauHinhTruong())
                fields.put(field.maTruong(), field);
            values.fieldNames().forEachRemaining(key -> {
                if (!fields.containsKey(key))
                    throw invalid(prefix + "." + key);
            });
            for (var field : section.cauHinhTruong()) {
                String path = prefix + "." + field.maTruong();
                var value = values.get(field.maTruong());
                if ("HE_THONG".equals(field.nguonDien())) {
                    var system = systemValue(field.maNguonHeThong(), snapshot);
                    if (value != null && !value.equals(system))
                        throw invalid(path);
                    values.set(field.maTruong(), system);
                    value = system;
                }
                if (value == null || value.isNull() || value.isTextual() && blank(value.textValue())) {
                    if (hoanThienDeKy && field.batBuoc())
                        throw invalid(path);
                    if (value == null || value.isNull())
                        continue;
                }
                boolean valid = switch (field.kieuDuLieu()) {
                case "CHUOI", "VAN_BAN" -> value.isTextual() && unicode(value.textValue());
                case "SO_NGUYEN" -> value.isIntegralNumber() && value.canConvertToInt();
                case "BOOLEAN" -> value.isBoolean();
                case "NGAY" -> validDate(value);
                default -> false;
                };
                if (!valid)
                    throw invalid(path);
            }
            if (node != null || !values.isEmpty())
                result.set(section.maMuc(), values);
        }
        return result;
    }

    private static boolean validDate(JsonNode n) {
        if (!n.isTextual() || !n.textValue().matches("[0-9]{4}-[0-9]{2}-[0-9]{2}"))
            return false;
        try {
            LocalDate.parse(n.textValue());
            return true;
        } catch (java.time.DateTimeException e) {
            return false;
        }
    }

    private static JsonNode systemValue(String source, ObjectNode snapshot) {
        String field = switch (source) {
        case "DOT_TEN" -> "tenDot";
        case "HOC_KY_TEN" -> "tenHocKy";
        case "NAM_HOC" -> "namHoc";
        case "LOP_MA" -> "maLop";
        case "LOP_TEN" -> "tenLop";
        case "KHOA_TEN" -> "tenKhoa";
        case "NGANH_TEN" -> "tenNganh";
        case "GVCN_HO_TEN" -> "tenGiaoVien";
        case "LOP_TRUONG_HO_TEN" -> "tenLopTruong";
        case "NGAY_HOP" -> "ngayHop";
        case "HINH_THUC" -> "hinhThuc";
        case "PHONG" -> "phongHienThi";
        case "TIET_HOP" -> null;
        default -> throw new IllegalStateException("Unknown stored SHCN system source");
        };
        if (field != null)
            return snapshot.path(field).isMissingNode() ? com.fasterxml.jackson.databind.node.NullNode.instance
                    : snapshot.get(field);
        return com.fasterxml.jackson.databind.node.TextNode
                .valueOf(snapshot.path("tietDau").asText() + " - " + snapshot.path("tietCuoi").asText());
    }
}

package pbl6.ctsv.shcn.baocaokhoa.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.LocalDate;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import pbl6.ctsv.shcn.baocaokhoa.dto.BaoCaoKhoaDtos.Context;
import pbl6.ctsv.shcn.baocaokhoa.exception.BaoCaoKhoaFailure;

/** Aggregates the immutable class minutes and published schedule; never writes source facts. */
public final class BaoCaoKhoaSnapshot {
    public record Source(long lichHopId, String maLop, String hinhThuc, LocalDate ngayHop, Integer tietDau,
            Integer tietCuoi, String maPhong, Long bienBanId, String trangThai, Integer tongSoSv,
            Integer soSvCoMat, Integer soSvVangMat, ObjectNode facts, String maHoSoTaiLieu) {
    }

    private final ObjectMapper json;

    public BaoCaoKhoaSnapshot(ObjectMapper json) {
        this.json = json;
    }

    public static String meetingNumber(String configured, int ordinal) {
        String value = Objects.toString(configured, "").strip();
        return value.isEmpty() ? Integer.toString(Math.max(1, ordinal)) : value;
    }

    /** Read/render fallback for old snapshots; the stored source and any signed PDF stay immutable. */
    public static ObjectNode resolved(ObjectNode summary, Context context) {
        return summary.deepCopy()
                .retain("lanSinhHoat", "canCuThongBao", "tongSoLop", "soLopOffline", "soLopOnline", "tongSoSv",
                        "tongSoSvCoMat", "tongSoSvVangMat", "tyLeThamDu", "danhSachLop")
                .put("lanSinhHoat",
                        meetingNumber(summary.path("lanSinhHoat").asText(""), context.lanSinhHoatMacDinh()));
    }

    public ObjectNode build(String lanSinhHoat, String canCuThongBao, List<Source> rows) {
        if (rows.isEmpty())
            throw BaoCaoKhoaFailure.unavailable();
        var result = json.createObjectNode().put("lanSinhHoat", meetingNumber(lanSinhHoat, 1))
                .put("canCuThongBao", canCuThongBao);
        var classes = result.putArray("danhSachLop");
        var schedules = new HashSet<Long>();
        var minutes = new HashSet<Long>();
        long total = 0, present = 0, absent = 0;
        int offline = 0, online = 0;
        for (var row : rows) {
            if (!"HOAN_TAT".equals(row.trangThai()) || row.bienBanId() == null || row.bienBanId() <= 0
                    || !schedules.add(row.lichHopId()) || !minutes.add(row.bienBanId())
                    || row.tongSoSv() == null || row.soSvCoMat() == null || row.soSvVangMat() == null
                    || row.tongSoSv() < 0 || row.soSvCoMat() < 0 || row.soSvVangMat() < 0
                    || (long) row.soSvCoMat() + row.soSvVangMat() != row.tongSoSv() || row.ngayHop() == null
                    || row.tietDau() == null || row.tietCuoi() == null || row.tietDau() < 1
                    || row.tietCuoi() > 16 || row.tietDau() > row.tietCuoi() || row.maLop() == null
                    || row.maLop().isBlank() || row.maHoSoTaiLieu() == null || row.maHoSoTaiLieu().isBlank())
                throw BaoCaoKhoaFailure.unavailable();
            String note;
            if ("ONLINE".equals(row.hinhThuc())) {
                online++;
                note = "Trực tuyến / Ms Teams";
            } else if ("OFFLINE".equals(row.hinhThuc()) && row.maPhong() != null && !row.maPhong().isBlank()) {
                offline++;
                note = row.maPhong();
            } else
                throw BaoCaoKhoaFailure.unavailable();
            total += row.tongSoSv();
            present += row.soSvCoMat();
            absent += row.soSvVangMat();
            int ordinal = classes.size() + 1;
            var item = classes.addObject().put("tt", ordinal).put("bienBanId", row.bienBanId().toString())
                    .put("maLop", row.maLop()).put("tenLop", text(row.facts(), "tenLop"))
                    .put("tenGiaoVien", text(row.facts(), "tenGiaoVien")).put("tongSoSv", row.tongSoSv())
                    .put("soSvCoMat", row.soSvCoMat()).put("soSvVangMat", row.soSvVangMat()).put("ghiChu", note)
                    .put("maHoSoTaiLieu", row.maHoSoTaiLieu());
            item.putObject("thoiGianSinhHoat").put("ngayHop", row.ngayHop().toString())
                    .put("tietDau", row.tietDau()).put("tietCuoi", row.tietCuoi());
        }
        return result.put("tongSoLop", rows.size()).put("soLopOffline", offline).put("soLopOnline", online)
                .put("tongSoSv", total).put("tongSoSvCoMat", present).put("tongSoSvVangMat", absent)
                .put("tyLeThamDu", percentage(present, total));
    }

    public static String percentage(long numerator, long denominator) {
        return denominator == 0 ? "0.00"
                : BigDecimal.valueOf(numerator).multiply(BigDecimal.valueOf(100))
                        .divide(BigDecimal.valueOf(denominator), 2, RoundingMode.HALF_UP).toPlainString();
    }

    private static String text(ObjectNode facts, String field) {
        if (facts == null || !facts.path(field).isTextual() || facts.path(field).asText().isBlank())
            throw BaoCaoKhoaFailure.unavailable();
        return facts.path(field).asText();
    }
}

package pbl6.ctsv.shcn.phancongtonghop.pdf;

import java.io.*;
import java.time.Instant;
import java.time.ZoneId;
import java.util.*;
import org.apache.pdfbox.pdmodel.*;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import pbl6.ctsv.shcn.phancongtonghop.dto.PhanCongTongHopDtos.DongTongHopLopDTO;
import static pbl6.ctsv.shcn.phancongtonghop.exception.PhanCongTongHopFailure.unavailable;

/** Administrative school-wide report. Rendering and storage never hold SQL locks. */
public class PhanCongTongHopPdfGenerator {
    public static final String TEMPLATE_VERSION = "tong-hop-administrative-v2";

    public record Spec(String namHoc, int phienBan, Instant ngayLap, List<DongTongHopLopDTO> rows,
            String maHocKy) {
        public Spec {
            rows = List.copyOf(rows);
        }

        public Spec(String year, int version, Instant date, List<DongTongHopLopDTO> rows) {
            this(year, version, date, rows, null);
        }
    }

    public byte[] render(Spec spec) {
        if (org.springframework.transaction.support.TransactionSynchronizationManager
                .isActualTransactionActive())
            throw new IllegalStateException("PDF rendering must run outside a SQL transaction");
        try (var doc = new PDDocument(); var out = new ByteArrayOutputStream()) {
            try (var p = new Layout(doc)) {
                p.administrativeHeader(spec);
                var groups = new TreeMap<String, List<DongTongHopLopDTO>>();
                spec.rows().stream()
                        .sorted(Comparator.comparing(DongTongHopLopDTO::maKhoa)
                                .thenComparing(DongTongHopLopDTO::maLop))
                        .forEach(
                                row -> groups.computeIfAbsent(row.maKhoa(), key -> new ArrayList<>()).add(row));
                int number = 0;
                for (var group : groups.entrySet()) {
                    p.ensure(90);
                    p.paragraph(
                            roman(++number) + ". "
                                    + Objects.toString(group.getValue().getFirst().tenKhoa(), group.getKey()),
                            p.fonts.bold(), 0);
                    p.header();
                    int index = 0;
                    for (var row : group.getValue())
                        p.row(List.of(Integer.toString(++index), Objects.toString(row.hoTenGvcn(), ""),
                                row.maLop()));
                    p.y -= 17;
                    p.paragraph("Tổng số lớp: " + index, p.fonts.italic(), 0);
                    p.y -= 8;
                }
                p.paragraph("Tổng số lớp toàn trường: " + spec.rows().size(), p.fonts.italic(), 0);
                p.ensure(150);
                p.y -= 15;
                p.center("KT. HIỆU TRƯỞNG", p.fonts.bold(), 11.5f, 425, 245, p.y);
                p.y -= 17;
                p.center("PHÓ HIỆU TRƯỞNG", p.fonts.bold(), 11.5f, 425, 245, p.y);
                p.y -= 17;
                p.center("(Ký và ghi rõ họ tên)", p.fonts.italic(), 11, 425, 245, p.y);
                p.y -= 90; // Blank for the CA DUT stamp; no hard-coded person's name.
            }
            doc.save(out);
            byte[] bytes = out.toByteArray();
            if (bytes.length > 10 * 1024 * 1024)
                throw unavailable();
            return bytes;
        } catch (IOException | IllegalArgumentException e) {
            throw unavailable();
        }
    }

    private static String roman(int value) {
        StringBuilder out = new StringBuilder();
        int[] nums = { 1000, 900, 500, 400, 100, 90, 50, 40, 10, 9, 5, 4, 1 };
        String[] labels = { "M", "CM", "D", "CD", "C", "XC", "L", "XL", "X", "IX", "V", "IV", "I" };
        for (int i = 0; i < nums.length; i++)
            while (value >= nums[i]) {
                out.append(labels[i]);
                value -= nums[i];
            }
        return out.toString();
    }

    private static final class Layout implements AutoCloseable {
        static final float LEFT = 45, WIDTH = PDRectangle.A4.getWidth() - 90, BOTTOM = 48, SIZE = 11.5f,
                LEADING = 15;
        final PDDocument doc;
        final PhanCongPdfGenerator.Fonts fonts;
        final float[] widths = { 38, WIDTH - 183, 145 };
        PDPageContentStream stream;
        float y;

        Layout(PDDocument doc) throws IOException {
            this.doc = doc;
            fonts = PhanCongPdfGenerator.loadFonts(doc);
            next();
        }

        void next() throws IOException {
            if (stream != null)
                stream.close();
            var page = new PDPage(PDRectangle.A4);
            doc.addPage(page);
            stream = new PDPageContentStream(doc, page);
            stream.setLineWidth(.6f);
            y = 794;
        }

        void ensure(float height) throws IOException {
            if (y - height < BOTTOM)
                next();
        }

        String clean(String value) {
            return value.replaceAll("[\\p{Cntrl}]", " ").replaceAll("\\s+", " ").strip();
        }

        List<String> wrap(String value, PDType0Font font, float size, float width) throws IOException {
            var result = new ArrayList<String>();
            String remaining = clean(value);
            while (!remaining.isEmpty()) {
                int end = 0, space = -1;
                while (end < remaining.length()) {
                    int next = end + Character.charCount(remaining.codePointAt(end));
                    if (font.getStringWidth(remaining.substring(0, next)) * size / 1000 > width)
                        break;
                    if (remaining.charAt(end) == ' ')
                        space = end;
                    end = next;
                }
                if (end == 0)
                    throw new IOException("Unrenderable PDF cell");
                if (end < remaining.length() && space > 0)
                    end = space;
                result.add(remaining.substring(0, end).stripTrailing());
                remaining = remaining.substring(end).stripLeading();
            }
            return result.isEmpty() ? List.of("") : result;
        }

        void text(String value, PDType0Font font, float size, float x, float baseline) throws IOException {
            stream.beginText();
            stream.setFont(font, size);
            stream.newLineAtOffset(x, baseline);
            stream.showText(value);
            stream.endText();
        }

        void center(String value, PDType0Font font, float size, float center, float maxWidth, float baseline)
                throws IOException {
            float measured = font.getStringWidth(value) / 1000;
            float fitted = Math.min(size, maxWidth / Math.max(measured, 1));
            text(value, font, fitted, center - measured * fitted / 2, baseline);
        }

        void rule(float center, float width, float baseline) throws IOException {
            stream.moveTo(center - width / 2, baseline);
            stream.lineTo(center + width / 2, baseline);
            stream.stroke();
        }

        void paragraph(String value, PDType0Font font, float indent) throws IOException {
            boolean first = true;
            for (String line : wrap(value, font, SIZE, WIDTH - indent)) {
                ensure(LEADING);
                text(line, font, SIZE, LEFT + (first ? indent : 0), y);
                y -= LEADING;
                first = false;
            }
            y -= 5;
        }

        void administrativeHeader(Spec spec) throws IOException {
            center("TRƯỜNG ĐẠI HỌC BÁCH KHOA", fonts.regular(), 10, 155, 215, y);
            center("CỘNG HÒA XÃ HỘI CHỦ NGHĨA VIỆT NAM", fonts.bold(), 10, 417, 267, y);
            y -= 16;
            center("PHÒNG CÔNG TÁC SINH VIÊN", fonts.bold(), 10, 155, 215, y);
            center("Độc lập - Tự do - Hạnh phúc", fonts.bold(), 11, 417, 267, y);
            rule(155, 85, y - 5);
            rule(417, 135, y - 5);
            y -= 22;
            var date = spec.ngayLap().atZone(ZoneId.of("Asia/Ho_Chi_Minh")).toLocalDate();
            center("Đà Nẵng, ngày " + date.getDayOfMonth() + " tháng " + date.getMonthValue() + " năm "
                    + date.getYear(), fonts.italic(), 11, 417, 267, y);
            y -= 35;
            center("DANH SÁCH PHÂN CÔNG GIÁO VIÊN CHỦ NHIỆM", fonts.bold(), 13, PDRectangle.A4.getWidth() / 2,
                    WIDTH, y);
            y -= 20;
            center("Năm học: " + spec.namHoc(), fonts.bold(), 12, PDRectangle.A4.getWidth() / 2, WIDTH, y);
            y -= 19;
            if (spec.maHocKy() != null) {
                center("Học kỳ: " + spec.maHocKy(), fonts.regular(), 11, PDRectangle.A4.getWidth() / 2, WIDTH,
                        y);
                y -= 18;
            }
            y -= 12;
            text("Kính gửi:", fonts.bold(), SIZE, LEFT + 22, y);
            text("Ban Giám hiệu.", fonts.boldItalic(), SIZE,
                    LEFT + 22 + fonts.bold().getStringWidth("Kính gửi:  ") * SIZE / 1000, y);
            y -= 26;
            paragraph(
                    "Căn cứ danh sách phân công giáo viên chủ nhiệm do các Khoa gửi về, Phòng Công tác Sinh viên tổng hợp danh sách phân công giáo viên chủ nhiệm toàn trường năm học "
                            + spec.namHoc() + " như sau:",
                    fonts.regular(), 22);
            y -= 10;
        }

        void header() throws IOException {
            ensure(27);
            drawCells(List.of(List.of("STT"), List.of("Họ tên GVCN"), List.of("Lớp")), 0, 1, 26, fonts.bold(),
                    true);
        }

        void row(List<String> cells) throws IOException {
            var wrapped = new ArrayList<List<String>>();
            int lines = 1;
            for (int i = 0; i < cells.size(); i++) {
                var parts = wrap(cells.get(i), fonts.regular(), SIZE, widths[i] - 12);
                wrapped.add(parts);
                lines = Math.max(lines, parts.size());
            }
            int offset = 0;
            while (offset < lines) {
                float height = (lines - offset) * LEADING + 10;
                if (y - Math.min(height, LEADING + 10) < BOTTOM) {
                    next();
                    header();
                }
                int fit = Math.min(lines - offset, Math.max(1, (int) ((y - BOTTOM - 10) / LEADING)));
                if (offset == 0 && fit < lines && height < 650) {
                    next();
                    header();
                    fit = Math.min(lines, (int) ((y - BOTTOM - 10) / LEADING));
                }
                drawCells(wrapped, offset, fit, fit * LEADING + 10, fonts.regular(), false);
                offset += fit;
                if (offset < lines) {
                    next();
                    header();
                }
            }
        }

        void drawCells(List<List<String>> cells, int offset, int count, float height, PDType0Font font,
                boolean heading) throws IOException {
            float x = LEFT;
            for (int i = 0; i < 3; i++) {
                stream.addRect(x, y - height, widths[i], height);
                stream.stroke();
                for (int n = 0; n < count && offset + n < cells.get(i).size(); n++) {
                    String value = cells.get(i).get(offset + n);
                    float baseline = y - 16 - n * LEADING;
                    if (heading || i != 1)
                        center(value, font, SIZE, x + widths[i] / 2, widths[i] - 12, baseline);
                    else
                        text(value, font, SIZE, x + 6, baseline);
                }
                x += widths[i];
            }
            y -= height;
        }

        @Override
        public void close() throws IOException {
            if (stream != null)
                stream.close();
        }
    }
}

package pbl6.ctsv.shcn.thongbaodot.pdf;

import java.io.*;
import java.time.*;
import java.util.*;
import org.apache.pdfbox.pdmodel.*;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import pbl6.ctsv.shcn.dotsinhhoat.dto.MauDtos.HanhChinh;
import pbl6.ctsv.shcn.thongbaodot.dto.ThongBaoDotDtos.*;

/** DUT portrait appendix: administrative header followed by one contiguous seven-column table. */
public class PhuLucLichPdfGenerator {
    private final Clock clock;

    public PhuLucLichPdfGenerator() {
        this(Clock.systemUTC());
    }

    public PhuLucLichPdfGenerator(Clock clock) {
        this.clock = Objects.requireNonNull(clock);
    }

    public byte[] render(Schedule schedule) {
        return render(schedule, HanhChinh.defaults());
    }

    public byte[] render(Schedule schedule, HanhChinh administrative) {
        ThongBaoPdfMerger.outsideTransaction();
        var config = Objects.requireNonNullElse(administrative, HanhChinh.defaults());
        try (var doc = new PDDocument(); var out = new ByteArrayOutputStream(); var layout = new Layout(doc)) {
            layout.administrativeHeader(schedule, config,
                    Year.now(clock.withZone(ZoneId.of("Asia/Ho_Chi_Minh"))).getValue());
            layout.header();
            String faculty = null;
            int number = 0, facultyNumber = 0;
            for (var row : schedule.rows()) {
                if (!row.maKhoa().equals(faculty)) {
                    faculty = row.maKhoa();
                    number = 0;
                    layout.group(roman(++facultyNumber) + ". " + Objects.toString(row.tenKhoa(), ""));
                }
                layout.row(row.pdfCells(++number));
            }
            layout.finish();
            doc.save(out);
            return out.toByteArray();
        } catch (IOException | IllegalArgumentException e) {
            throw new IllegalStateException("Cannot render SHCN schedule appendix", e);
        }
    }

    private static String roman(int value) {
        int[] numbers = { 1000, 900, 500, 400, 100, 90, 50, 40, 10, 9, 5, 4, 1 };
        String[] labels = { "M", "CM", "D", "CD", "C", "XC", "L", "XL", "X", "IX", "V", "IV", "I" };
        var result = new StringBuilder();
        for (int i = 0; i < numbers.length; i++)
            while (value >= numbers[i]) {
                result.append(labels[i]);
                value -= numbers[i];
            }
        return result.toString();
    }

    private static final class Layout implements AutoCloseable {
        static final float LEFT = 36, WIDTH = PDRectangle.A4.getWidth() - 2 * LEFT, BOTTOM = 36;
        static final float SIZE = 9.5f, LEADING = 12, PADDING = 4;
        final PDDocument doc;
        final PDType0Font regular, bold, italic;
        final float[] widths = { 26, 96, 152, 43, 65, 68, WIDTH - 450 };
        PDPageContentStream stream;
        float y;

        Layout(PDDocument doc) throws IOException {
            this.doc = doc;
            regular = font(doc, "regular");
            bold = font(doc, "bold");
            italic = font(doc, "italic");
            next(false);
        }

        static PDType0Font font(PDDocument doc, String style) throws IOException {
            String windows = switch (style) {
            case "bold" -> "timesbd.ttf";
            case "italic" -> "timesi.ttf";
            default -> "times.ttf";
            };
            String suffix = switch (style) {
            case "bold" -> "Bold";
            case "italic" -> "Italic";
            default -> "Regular";
            };
            String dejavu = switch (style) {
            case "bold" -> "-Bold";
            case "italic" -> "-Italic";
            default -> "";
            };
            for (String path : List.of("C:/Windows/Fonts/" + windows,
                    "/usr/share/fonts/truetype/liberation/LiberationSerif-" + suffix + ".ttf",
                    "/usr/share/fonts/truetype/dejavu/DejaVuSerif" + dejavu + ".ttf"))
                if (new File(path).isFile())
                    return PDType0Font.load(doc, new File(path));
            throw new IOException("Vietnamese serif font is unavailable");
        }

        void next(boolean repeatHeader) throws IOException {
            finish();
            var page = new PDPage(PDRectangle.A4);
            doc.addPage(page);
            stream = new PDPageContentStream(doc, page);
            stream.setLineWidth(.6f);
            y = PDRectangle.A4.getHeight() - 40;
            if (repeatHeader)
                header();
        }

        void text(String value, PDType0Font font, float size, float x, float baseline) throws IOException {
            stream.beginText();
            stream.setFont(font, size);
            stream.newLineAtOffset(x, baseline);
            stream.showText(value);
            stream.endText();
        }

        void centered(String value, PDType0Font font, float size, float center, float width, float baseline)
                throws IOException {
            float units = font.getStringWidth(value) / 1000;
            float fitted = Math.min(size, width / Math.max(units, 1));
            text(value, font, fitted, center - units * fitted / 2, baseline);
        }

        void rule(float center, float width, float baseline) throws IOException {
            stream.moveTo(center - width / 2, baseline);
            stream.lineTo(center + width / 2, baseline);
            stream.stroke();
        }

        void administrativeHeader(Schedule schedule, HanhChinh config, int year) throws IOException {
            float leftCenter = LEFT + 99, rightCenter = LEFT + WIDTH - 153;
            centered("ĐẠI HỌC ĐÀ NẴNG", regular, 10, leftCenter, 198, y);
            centered("CỘNG HÒA XÃ HỘI CHỦ NGHĨA VIỆT NAM", bold, 10, rightCenter, 306, y);
            y -= 16;
            centered("TRƯỜNG ĐẠI HỌC BÁCH KHOA", bold, 10, leftCenter, 198, y);
            centered("Độc lập - Tự do - Hạnh phúc", bold, 10.5f, rightCenter, 306, y);
            rule(leftCenter, 115, y - 5);
            rule(rightCenter, 142, y - 5);
            y -= 36;

            String occasion = config.lanSinhHoat().strip().replaceFirst("(?iu)^lần\\s*", "").strip();
            String semester = Objects.toString(schedule.tenHocKy(), schedule.maHocKy()).strip()
                    .replaceFirst("(?iu)^(?:học\\s*kỳ|hk)\\s*", "").replaceFirst("(?iu)\\s*năm\\s*học.*$", "")
                    .strip();
            String title = "LỊCH SINH HOẠT LỚP CHỦ NHIỆM" + (occasion.isEmpty() ? "" : " LẦN " + occasion)
                    + " HỌC KỲ " + semester + " NĂM HỌC " + Objects.toString(schedule.namHoc(), "");
            paragraph(title.toUpperCase(Locale.ROOT), bold, 12, 15);
            y -= 3;
            String reference = config.canCuThongBao().isBlank()
                    ? "....../TB-ĐHBK ngày ... tháng ... năm " + year
                    : config.canCuThongBao().strip().replaceFirst("(?iu)^số\\s+", "");
            paragraph("(Kèm theo thông báo số " + reference + " của Trường Đại học Bách khoa)", italic, 10.5f,
                    13);
            y -= 14;
        }

        void paragraph(String value, PDType0Font font, float size, float leading) throws IOException {
            for (String line : wrap(value, WIDTH, font, size)) {
                centered(line, font, size, PDRectangle.A4.getWidth() / 2, WIDTH, y);
                y -= leading;
            }
        }

        List<String> wrap(String value, float width, PDType0Font font, float size) throws IOException {
            String remaining = value.replaceAll("[\\p{Cntrl}]", " ").replaceAll("\\s+", " ").strip();
            var lines = new ArrayList<String>();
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
                    throw new IOException("Unrenderable schedule cell");
                if (end < remaining.length() && space > 0)
                    end = space;
                lines.add(remaining.substring(0, end).stripTrailing());
                remaining = remaining.substring(end).stripLeading();
            }
            return lines.isEmpty() ? List.of("") : lines;
        }

        void header() throws IOException {
            var lines = new ArrayList<List<String>>();
            int count = 1;
            for (int i = 0; i < 7; i++) {
                var cell = wrap(LichHopExcelExporter.HEADERS.get(i), widths[i] - 2 * PADDING, bold, SIZE);
                lines.add(cell);
                count = Math.max(count, cell.size());
            }
            draw(lines, 0, count, bold, true);
        }

        void group(String label) throws IOException {
            var lines = wrap(label, WIDTH - 2 * PADDING, bold, SIZE);
            float height = lines.size() * LEADING + 2 * PADDING;
            // Keep the faculty row together with at least the first data line.
            if (y - height - (LEADING + 2 * PADDING) < BOTTOM)
                next(true);
            stream.addRect(LEFT, y - height, WIDTH, height);
            stream.stroke();
            for (int i = 0; i < lines.size(); i++)
                text(lines.get(i), bold, SIZE, LEFT + PADDING, y - PADDING - SIZE - i * LEADING);
            y -= height;
        }

        void row(List<String> cells) throws IOException {
            var lines = new ArrayList<List<String>>();
            int count = 1;
            for (int i = 0; i < 7; i++) {
                var cell = wrap(cells.get(i), widths[i] - 2 * PADDING, regular, SIZE);
                lines.add(cell);
                count = Math.max(count, cell.size());
            }
            int offset = 0;
            while (offset < count) {
                if (y - (LEADING + 2 * PADDING) < BOTTOM)
                    next(true);
                int fits = Math.max(1, (int) ((y - BOTTOM - 2 * PADDING) / LEADING));
                int part = Math.min(count - offset, fits);
                draw(lines, offset, part, regular, false);
                offset += part;
            }
        }

        void draw(List<List<String>> lines, int offset, int count, PDType0Font font, boolean header)
                throws IOException {
            float height = count * LEADING + 2 * PADDING, x = LEFT;
            for (int i = 0; i < 7; i++) {
                stream.addRect(x, y - height, widths[i], height);
                stream.stroke();
                var cell = lines.get(i);
                for (int j = 0; j < count && offset + j < cell.size(); j++) {
                    String line = cell.get(offset + j);
                    float baseline = y - PADDING - SIZE - j * LEADING;
                    if (header || i != 1 && i != 2)
                        centered(line, font, SIZE, x + widths[i] / 2, widths[i] - 2 * PADDING, baseline);
                    else
                        text(line, font, SIZE, x + PADDING, baseline);
                }
                x += widths[i];
            }
            y -= height;
        }

        void finish() throws IOException {
            if (stream != null) {
                stream.close();
                stream = null;
            }
        }

        @Override
        public void close() throws IOException {
            finish();
        }
    }
}

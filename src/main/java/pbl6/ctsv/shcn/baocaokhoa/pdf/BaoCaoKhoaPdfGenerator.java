package pbl6.ctsv.shcn.baocaokhoa.pdf;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import org.apache.pdfbox.pdmodel.*;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.shcn.baocaokhoa.dto.BaoCaoKhoaDtos.*;
import pbl6.ctsv.shcn.baocaokhoa.exception.BaoCaoKhoaFailure;
import pbl6.ctsv.shcn.baocaokhoa.service.BaoCaoKhoaSnapshot;

/** One BM_CNL_02 document from the faculty snapshot. Never reads or appends class PDFs. */
public class BaoCaoKhoaPdfGenerator {
    public static final String TITLE = "BÁO CÁO TỔNG HỢP TÌNH HÌNH SINH HOẠT LỚP SINH VIÊN";

    public record Spec(Context context, ObjectNode summary, MucIi content, Instant createdAt) {
        public Spec {
            summary = BaoCaoKhoaSnapshot.resolved(summary, context);
        }

        @Override
        public ObjectNode summary() {
            return summary.deepCopy();
        }
    }

    public byte[] render(Spec spec) {
        if (TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("Render PDF outside SQL transaction");
        try (var doc = new PDDocument(); var out = new ByteArrayOutputStream()) {
            try (var layout = new Layout(doc)) {
                layout.header(spec);
                layout.body(spec);
                layout.signatures();
            }
            doc.getDocumentInformation().setTitle(TITLE);
            doc.save(out);
            if (out.size() > 10 * 1024 * 1024)
                throw new BaoCaoKhoaFailure(413, "PDF_TOO_LARGE");
            return out.toByteArray();
        } catch (IOException | IllegalArgumentException e) {
            throw BaoCaoKhoaFailure.unavailable();
        }
    }

    private static final class Layout implements AutoCloseable {
        static final float LEFT = 50, WIDTH = PDRectangle.A4.getWidth() - 95, LINE = 15, BOTTOM = 45;
        static final String[] HEADERS = { "TT", "Lớp", "Giảng viên chủ nhiệm", "Thời gian sinh hoạt",
                "Tổng số SV", "Số SV có mặt", "Số SV vắng", "Ghi chú" };
        static final float[] COLUMNS = { 22, 48, 100, 90, 45, 45, 45, WIDTH - 395 };
        final PDDocument doc;
        final PDType0Font regular, bold, italic;
        PDPageContentStream stream;
        float y;

        Layout(PDDocument doc) throws IOException {
            this.doc = doc;
            regular = font(doc, "Regular", "times.ttf", "");
            bold = font(doc, "Bold", "timesbd.ttf", "-Bold");
            italic = font(doc, "Italic", "timesi.ttf", "-Italic");
            next();
        }

        static PDType0Font font(PDDocument doc, String style, String win, String suffix) throws IOException {
            for (String path : List.of("C:/Windows/Fonts/" + win,
                    "/usr/share/fonts/truetype/liberation/LiberationSerif-" + style + ".ttf",
                    "/usr/share/fonts/truetype/dejavu/DejaVuSerif" + suffix + ".ttf"))
                if (new File(path).isFile())
                    return PDType0Font.load(doc, new File(path));
            throw new IOException("Vietnamese serif font unavailable");
        }

        void next() throws IOException {
            if (stream != null)
                stream.close();
            var page = new PDPage(PDRectangle.A4);
            doc.addPage(page);
            stream = new PDPageContentStream(doc, page);
            y = 800;
            text("BM_CNL_02", italic, 10, LEFT + WIDTH - width("BM_CNL_02", italic, 10), y);
            y -= 25;
        }

        void ensure(float height) throws IOException {
            if (y - height < BOTTOM)
                next();
        }

        float width(String s, PDType0Font font, float size) throws IOException {
            return font.getStringWidth(s) * size / 1000;
        }

        void text(String s, PDType0Font font, float size, float x, float baseline) throws IOException {
            stream.beginText();
            stream.setFont(font, size);
            stream.newLineAtOffset(x, baseline);
            stream.showText(s);
            stream.endText();
        }

        void center(String s, PDType0Font font, float size, float x, float span, float baseline)
                throws IOException {
            float actual = Math.min(size, span / Math.max(1, width(s, font, 1)));
            text(s, font, actual, x + (span - width(s, font, actual)) / 2, baseline);
        }

        List<String> wrap(String value, PDType0Font font, float size, float span) throws IOException {
            var rows = new ArrayList<String>();
            String current = "";
            for (String word : Objects.toString(value, "").replaceAll("[\\p{Cntrl}\\s]+", " ").strip()
                    .split(" ")) {
                if (word.isEmpty())
                    continue;
                if (width(word, font, size) > span) {
                    if (!current.isEmpty()) {
                        rows.add(current);
                        current = "";
                    }
                    for (int cp : word.codePoints().toArray()) {
                        String c = new String(Character.toChars(cp));
                        if (!current.isEmpty() && width(current + c, font, size) > span) {
                            rows.add(current);
                            current = "";
                        }
                        current += c;
                    }
                } else if (current.isEmpty())
                    current = word;
                else if (width(current + " " + word, font, size) <= span)
                    current += " " + word;
                else {
                    rows.add(current);
                    current = word;
                }
            }
            if (!current.isEmpty())
                rows.add(current);
            return rows;
        }

        void paragraph(String value, PDType0Font font) throws IOException {
            for (String line : Objects.toString(value, "").split("\\R", -1)) {
                var rows = wrap(line, font, 11, WIDTH);
                if (rows.isEmpty()) {
                    ensure(LINE);
                    y -= LINE;
                }
                for (String row : rows) {
                    ensure(LINE);
                    text(row, font, 11, LEFT, y);
                    y -= LINE;
                }
            }
        }

        void header(Spec spec) throws IOException {
            center("TRƯỜNG ĐẠI HỌC BÁCH KHOA", bold, 10, LEFT, 210, y);
            center("CỘNG HÒA XÃ HỘI CHỦ NGHĨA VIỆT NAM", bold, 10, LEFT + 220, WIDTH - 220, y);
            y -= 15;
            var faculty = wrap("KHOA " + spec.context().tenKhoa().strip()
                    .replaceFirst("(?iu)^(khoa|k\\.)\\s+", "").toUpperCase(Locale.forLanguageTag("vi-VN")),
                    bold, 10, 210);
            for (int i = 0; i < faculty.size(); i++)
                center(faculty.get(i), bold, 10, LEFT, 210, y - i * 13);
            center("Độc lập - Tự do - Hạnh phúc", bold, 11, LEFT + 220, WIDTH - 220, y);
            y -= Math.max(1, faculty.size()) * 13 + 14;
            var date = spec.createdAt().atZone(ZoneId.of("Asia/Ho_Chi_Minh")).toLocalDate();
            center("Đà Nẵng, ngày " + date.getDayOfMonth() + " tháng " + date.getMonthValue() + " năm "
                    + date.getYear(), italic, 11, LEFT + 220, WIDTH - 220, y);
            y -= 30;
            for (String row : wrap(TITLE, bold, 13, WIDTH)) {
                center(row, bold, 13, LEFT, WIDTH, y);
                y -= 18;
            }
            String round = spec.summary().path("lanSinhHoat").asText("").replaceFirst("(?iu)^Lần\\s*", "")
                    .strip();
            String term = spec.context().tenHocKy().replaceFirst("(?iu)^Học\\s*kỳ\\s*", "")
                    .replaceFirst("(?iu)\\s+năm\\s+học\\b.*$", "").strip();
            for (String row : wrap(
                    "Lần " + round + ", Học kỳ: " + term + ", Năm học " + spec.context().namHoc(), bold, 11,
                    WIDTH)) {
                center(row, bold, 11, LEFT, WIDTH, y);
                y -= LINE;
            }
            y -= 8;
            paragraph("Kính gửi: Phòng Công tác Sinh viên.", bold);
            y -= 8;
            paragraph("Căn cứ vào báo cáo của các lớp sinh viên về tình hình sinh hoạt lớp theo thông báo "
                    + spec.summary().path("canCuThongBao").asText("")
                    + ", báo cáo tổng hợp tình hình sinh hoạt lớp sinh viên của Khoa "
                    + spec.context().tenKhoa() + " quản lý như sau:", regular);
            y -= 8;
        }

        List<List<String>> cells(String[] values, PDType0Font font) throws IOException {
            var result = new ArrayList<List<String>>();
            for (int i = 0; i < values.length; i++)
                result.add(wrap(values[i], font, 9, COLUMNS[i] - 6));
            return result;
        }

        void row(List<List<String>> cells, PDType0Font font, int start, int lines) throws IOException {
            float height = lines * 12 + 8, x = LEFT;
            for (int i = 0; i < 8; i++) {
                stream.addRect(x, y - height, COLUMNS[i], height);
                stream.stroke();
                var content = cells.get(i);
                for (int j = 0; j < lines && start + j < content.size(); j++)
                    text(content.get(start + j), font, 9, x + 3, y - 13 - j * 12);
                x += COLUMNS[i];
            }
            y -= height;
        }

        void tableHeader() throws IOException {
            var cells = cells(HEADERS, bold);
            row(cells, bold, 0, cells.stream().mapToInt(List::size).max().orElse(1));
        }

        void table(ObjectNode summary) throws IOException {
            ensure(95);
            tableHeader();
            for (JsonNode item : summary.path("danhSachLop")) {
                var time = item.path("thoiGianSinhHoat");
                String date = LocalDate.parse(time.path("ngayHop").asText())
                        .format(DateTimeFormatter.ofPattern("dd/MM/yyyy"));
                var cells = cells(new String[] { item.path("tt").asText(), item.path("maLop").asText(),
                        item.path("tenGiaoVien").asText(),
                        date + " Tiết " + time.path("tietDau").asText() + "–" + time.path("tietCuoi").asText(),
                        item.path("tongSoSv").asText(), item.path("soSvCoMat").asText(),
                        item.path("soSvVangMat").asText(), item.path("ghiChu").asText() }, regular);
                int lines = cells.stream().mapToInt(List::size).max().orElse(1), start = 0;
                while (start < lines) {
                    int available = (int) ((y - BOTTOM - 8) / 12);
                    if (available < 1) {
                        next();
                        tableHeader();
                        continue;
                    }
                    int take = Math.min(available, lines - start);
                    if (start == 0 && take < lines && lines * 12 + 8 < 650) {
                        next();
                        tableHeader();
                        continue;
                    }
                    row(cells, regular, start, take);
                    start += take;
                    if (start < lines) {
                        next();
                        tableHeader();
                    }
                }
            }
            y -= LINE;
            paragraph("Tổng số lớp: " + summary.path("tongSoLop").asText(), italic);
            y -= 8;
        }

        void body(Spec spec) throws IOException {
            ensure(100);
            paragraph("I. Thông tin chung về lớp sinh viên", bold);
            table(spec.summary());
            ensure(65);
            paragraph("II. Tình hình kết quả sinh hoạt lớp", bold);
            String[] titles = { "Tình hình thực hiện nội dung sinh hoạt lớp theo thông báo",
                    "Tổng hợp các ý kiến của sinh viên đối với Khoa",
                    "Tổng hợp các ý kiến của sinh viên đối với Trường",
                    "Tổng hợp các đề xuất, kiến nghị của GVCN đối với Khoa/Trường",
                    "Tổng hợp các đề xuất, kiến nghị của Khoa đối với Trường", "Kết luận chung" };
            var c = spec.content();
            String[] values = { c.tinhHinhThucHien(), c.yKienSvVoiKhoa(), c.yKienSvVoiTruong(),
                    c.kienNghiGvcn(), c.kienNghiKhoaVoiTruong(), c.ketLuanChung() };
            for (int i = 0; i < 6; i++) {
                ensure(4 * LINE);
                paragraph((i + 1) + ". " + titles[i], italic);
                String value = Objects.toString(values[i], "").strip();
                paragraph(value.isEmpty() && i >= 1 && i <= 4 ? "Không có." : value, regular);
                y -= 4;
            }
        }

        void signatures() throws IOException {
            ensure(155);
            y = 155;
            for (int i = 0; i < 2; i++) {
                center(i == 0 ? "NGƯỜI TỔNG HỢP" : "TRƯỞNG KHOA", bold, 11, LEFT + i * WIDTH / 2, WIDTH / 2, y);
                center("(Ký và ghi rõ họ tên)", italic, 11, LEFT + i * WIDTH / 2, WIDTH / 2, y - 17);
            }
        }

        @Override
        public void close() throws IOException {
            if (stream != null)
                stream.close();
        }
    }
}

package pbl6.ctsv.shcn.bienbanlop.pdf;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.*;
import java.time.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import org.apache.pdfbox.pdmodel.*;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.shcn.bienbanlop.dto.BienBanLopDtos.*;
import pbl6.ctsv.shcn.bienbanlop.exception.BienBanLopFailure;
import pbl6.ctsv.shcn.dotsinhhoat.dto.MauDtos.HanhChinh;

/** Filled BM_CNL_01. Rendering never holds SQL locks. Coordinates use PDF points, bottom-left origin. */
public class BienBanLopPdfGenerator {
    public static final String VERSION = "bm-cnl-01-filled-v2";

    public record Spec(ObjectNode facts, Template template, int total, int present, int absent,
            ObjectNode content, List<KienNghiDTO> students, List<KienNghiDTO> teachers, Instant createdAt) {
        public Spec {
            facts = facts.deepCopy();
            content = content.deepCopy();
            students = List.copyOf(students);
            teachers = List.copyOf(teachers);
        }
    }

    public byte[] render(Spec spec) {
        if (TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("Render PDF outside SQL transaction");
        try (var doc = new PDDocument(); var out = new ByteArrayOutputStream()) {
            var admin = spec.template().cauHinhHanhChinh() == null ? HanhChinh.defaults()
                    : spec.template().cauHinhHanhChinh();
            try (var p = new Layout(doc, "BM_CNL_01")) {
                p.header(spec, admin);
                p.body(spec, admin);
                p.signatures();
            }
            doc.getDocumentInformation().setTitle(admin.tieuDe());
            doc.save(out);
            if (out.size() > 10 * 1024 * 1024)
                throw new BienBanLopFailure(413, "PDF_TOO_LARGE");
            return out.toByteArray();
        } catch (IOException | IllegalArgumentException e) {
            throw BienBanLopFailure.unavailable();
        }
    }

    private static final class Layout implements AutoCloseable {
        static final float LEFT = 60, WIDTH = PDRectangle.A4.getWidth() - 105, LINE = 15, BOTTOM = 45;
        final PDDocument doc;
        final PDType0Font regular, bold, italic;
        final String code;
        PDPageContentStream stream;
        float y;

        Layout(PDDocument doc, String code) throws IOException {
            this.doc = doc;
            this.code = code;
            regular = font(doc, "Regular", "times.ttf", "");
            bold = font(doc, "Bold", "timesbd.ttf", "-Bold");
            italic = font(doc, "Italic", "timesi.ttf", "-Italic");
            next();
        }

        static PDType0Font font(PDDocument d, String style, String win, String suffix) throws IOException {
            for (String path : List.of("C:/Windows/Fonts/" + win,
                    "/usr/share/fonts/truetype/liberation/LiberationSerif-" + style + ".ttf",
                    "/usr/share/fonts/truetype/dejavu/DejaVuSerif" + suffix + ".ttf"))
                if (new File(path).isFile())
                    return PDType0Font.load(d, new File(path));
            throw new IOException("Vietnamese serif font unavailable");
        }

        void next() throws IOException {
            if (stream != null)
                stream.close();
            var page = new PDPage(PDRectangle.A4);
            doc.addPage(page);
            stream = new PDPageContentStream(doc, page);
            y = 800;
            text(code, italic, 10, LEFT + WIDTH - width(code, italic, 10), y);
            y -= 25;
        }

        void ensure(float amount) throws IOException {
            if (y - amount < BOTTOM)
                next();
        }

        float width(String s, PDType0Font f, float size) throws IOException {
            return f.getStringWidth(s) * size / 1000;
        }

        void text(String s, PDType0Font f, float size, float x, float baseline) throws IOException {
            stream.beginText();
            stream.setFont(f, size);
            stream.newLineAtOffset(x, baseline);
            stream.showText(s);
            stream.endText();
        }

        void center(String s, PDType0Font f, float size, float x, float span, float baseline)
                throws IOException {
            float actual = Math.min(size, span / Math.max(1, width(s, f, 1)));
            text(s, f, actual, x + (span - width(s, f, actual)) / 2, baseline);
        }

        List<String> wrap(String value, PDType0Font f, float size, float span) throws IOException {
            var rows = new ArrayList<String>();
            String current = "";
            for (String word : Objects.toString(value, "").replaceAll("[\\p{Cntrl}\\s]+", " ").strip()
                    .split(" ")) {
                if (word.isEmpty())
                    continue;
                if (width(word, f, size) > span) {
                    if (!current.isEmpty()) {
                        rows.add(current);
                        current = "";
                    }
                    for (int cp : word.codePoints().toArray()) {
                        String c = new String(Character.toChars(cp));
                        if (!current.isEmpty() && width(current + c, f, size) > span) {
                            rows.add(current);
                            current = "";
                        }
                        current += c;
                    }
                } else if (current.isEmpty())
                    current = word;
                else if (width(current + " " + word, f, size) <= span)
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

        void paragraph(String value, PDType0Font f, float indent) throws IOException {
            for (String line : Objects.toString(value, "").split("\\R", -1)) {
                var rows = wrap(line, f, 11, WIDTH - indent);
                if (rows.isEmpty()) {
                    ensure(LINE);
                    y -= LINE;
                }
                for (String row : rows) {
                    ensure(LINE);
                    text(row, f, 11, LEFT + indent, y);
                    y -= LINE;
                }
            }
        }

        void header(Spec s, HanhChinh a) throws IOException {
            center("TRƯỜNG ĐẠI HỌC BÁCH KHOA", bold, 10, LEFT, 210, y);
            center("CỘNG HÒA XÃ HỘI CHỦ NGHĨA VIỆT NAM", bold, 10, LEFT + 220, WIDTH - 220, y);
            y -= 15;
            var faculty = wrap("KHOA " + s.facts().path("tenKhoa").asText("").strip()
                    .replaceFirst("(?iu)^(khoa|k\\.)\\s+", "").toUpperCase(Locale.forLanguageTag("vi-VN")),
                    bold, 10, 210);
            for (int i = 0; i < faculty.size(); i++)
                center(faculty.get(i), bold, 10, LEFT, 210, y - i * 13);
            center("Độc lập - Tự do - Hạnh phúc", bold, 11, LEFT + 220, WIDTH - 220, y);
            stream.moveTo(LEFT + 50, y - Math.max(0, faculty.size() - 1) * 13 - 5);
            stream.lineTo(LEFT + 160, y - Math.max(0, faculty.size() - 1) * 13 - 5);
            stream.stroke();
            stream.moveTo(LEFT + 265, y - 5);
            stream.lineTo(LEFT + WIDTH - 45, y - 5);
            stream.stroke();
            y -= Math.max(1, faculty.size()) * 13 + 14;
            var date = s.createdAt().atZone(ZoneId.of("Asia/Ho_Chi_Minh")).toLocalDate();
            center("Đà Nẵng, ngày " + date.getDayOfMonth() + " tháng " + date.getMonthValue() + " năm "
                    + date.getYear(), italic, 11, LEFT + 220, WIDTH - 220, y);
            y -= 30;
            for (String title : wrap(a.tieuDe(), bold, 13, WIDTH)) {
                ensure(18);
                center(title, bold, 13, LEFT, WIDTH, y);
                y -= 18;
            }
            String time = Objects.toString(a.lanSinhHoat(), "").strip();
            if (time.isBlank())
                time = s.facts().path("lanSinhHoatMacDinh").asText("").strip();
            time = time.replaceFirst("(?iu)^Lần\\s*", "").strip();
            String term = s.facts().path("tenHocKy").asText("").replaceFirst("(?iu)^Học\\s*kỳ\\s*", "")
                    .replaceFirst("(?iu)\\s+năm\\s+học\\b.*$", "").strip();
            for (String row : wrap("Lần " + (time.isEmpty() ? "..." : time) + ", Học kỳ: " + term
                    + "    Năm học " + s.facts().path("namHoc").asText(""), bold, 11, WIDTH)) {
                ensure(LINE);
                center(row, bold, 11, LEFT, WIDTH, y);
                y -= LINE;
            }
            y -= 8;
            ensure(LINE);
            text("Kính gửi:", bold, 11, LEFT + 42, y);
            for (String recipient : a.kinhGui().split("[;\\r\\n]+"))
                if (!recipient.isBlank())
                    paragraph("- " + recipient.strip().replaceFirst("^[-–]\\s*", ""), italic, 142);
            y -= 8;
            paragraph("Họ và tên Chủ nhiệm lớp: " + s.facts().path("tenGiaoVien").asText(""), regular, 0);
            paragraph("Lớp sinh viên: " + s.facts().path("tenLop").asText(s.facts().path("maLop").asText("")),
                    regular, 0);
        }

        void body(Spec s, HanhChinh a) throws IOException {
            paragraph("1. Tổng số sinh viên: " + s.total(), regular, 20);
            paragraph("2. Số sinh viên có mặt: " + s.present() + " / Số sinh viên vắng: " + s.absent(), regular,
                    20);
            String date = LocalDate.parse(s.facts().path("ngayHop").asText())
                    .format(DateTimeFormatter.ofPattern("dd/MM/yyyy"));
            paragraph("3. Thời gian sinh hoạt: Tiết " + s.facts().path("tietDau").asText() + " - "
                    + s.facts().path("tietCuoi").asText() + " ngày " + date, regular, 20);
            paragraph("4. Địa điểm sinh hoạt: "
                    + ("ONLINE".equals(s.facts().path("hinhThuc").asText()) ? "Trực tuyến / Ms Teams"
                            : s.facts().path("phongHienThi").asText("")),
                    regular, 20);
            int number = 5;
            for (var section : s.template().muc().stream()
                    .sorted(Comparator.comparingInt(pbl6.ctsv.shcn.dotsinhhoat.dto.MauDtos.Muc::thuTuHienThi))
                    .toList()) {
                if (Set.of("DIEM_DANH", "KIEN_NGHI_SV", "KIEN_NGHI_GV").contains(section.maMuc()))
                    continue;
                ensure(3 * LINE);
                paragraph(number++ + ". " + section.tieuDe(), bold, 20);
                if ("TRIEN_KHAI".equals(section.maMuc()))
                    paragraph("Căn cứ nội dung sinh hoạt lớp sinh viên theo thông báo "
                            + (a.canCuThongBao().isBlank() ? "số .../TB-ĐHBK ngày ..." : a.canCuThongBao())
                            + ", CNL đã triển khai các nội dung như sau:", regular, 30);
                for (var field : section.cauHinhTruong()) {
                    var v = s.content().path(section.maMuc()).path(field.maTruong());
                    String value = v.isMissingNode() || v.isNull() || v.asText().isBlank() ? "Không có."
                            : v.isBoolean() ? (v.booleanValue() ? "Có" : "Không") : v.asText();
                    paragraph((section.cauHinhTruong().size() > 1 || !"NOI_DUNG".equals(field.maTruong())
                            ? field.nhan() + ": "
                            : "") + value, regular, 30);
                }
            }
            recommendations(number + ".1. Kiến nghị, đề xuất của sinh viên", s.students());
            recommendations(number + ".2. Kiến nghị, đề xuất của Giảng viên", s.teachers());
        }

        void recommendations(String title, List<KienNghiDTO> values) throws IOException {
            ensure(3 * LINE);
            paragraph(title, bold, 20);
            if (values.isEmpty())
                paragraph("Không có.", regular, 30);
            else
                for (var k : values)
                    paragraph("- " + k.noiDung(), regular, 30);
        }

        void signatures() throws IOException {
            ensure(135);
            y = 155;
            for (int i = 0; i < 2; i++) {
                center(i == 0 ? "LỚP TRƯỞNG" : "CHỦ NHIỆM LỚP", bold, 11, LEFT + i * WIDTH / 2, WIDTH / 2, y);
                center("(Ký và ghi rõ họ tên)", italic, 11, LEFT + i * WIDTH / 2, WIDTH / 2, y - 17);
            }
            y -= 105; // 85pt clear space below the two signature captions.
        }

        @Override
        public void close() throws IOException {
            if (stream != null)
                stream.close();
        }
    }
}

package pbl6.ctsv.shcn.dotsinhhoat.pdf;

import java.io.*;
import java.util.*;
import org.apache.pdfbox.pdmodel.*;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.shcn.dotsinhhoat.dto.MauDtos.*;
import pbl6.ctsv.shcn.dotsinhhoat.exception.DotFailure;

/** Transient blank-form preview. No document, file, signing or business-state writes. */
public final class MauTemplatePdfGenerator {
    public byte[] render(MauDTO template, String semester, String year) {
        return render(template, semester, year,
                template.cauHinhHanhChinh() == null ? "BM_CNL_01" : template.cauHinhHanhChinh().maBieuMau());
    }

    public byte[] render(MauDTO template, String semester, String year, String formCode) {
        if (TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("Render PDF outside SQL transaction");
        if (!Set.of("BM_CNL_01", "BM_CNL_02").contains(formCode))
            throw DotFailure.invalid("bieuMau");
        try (var document = new PDDocument(); var output = new ByteArrayOutputStream()) {
            var admin = template.cauHinhHanhChinh() == null ? HanhChinh.defaults()
                    : template.cauHinhHanhChinh();
            if ("BM_CNL_02".equals(formCode))
                admin = new HanhChinh(formCode, "BÁO CÁO TỔNG HỢP TÌNH HÌNH SINH HOẠT LỚP SINH VIÊN",
                        admin.lanSinhHoat(), "Phòng Công tác Sinh viên.", admin.canCuThongBao());
            try (var page = new Layout(document, formCode)) {
                page.header(admin, semester, year);
                if ("BM_CNL_02".equals(formCode))
                    page.faculty(admin);
                else
                    page.classForm(admin, template.muc());
            }
            document.getDocumentInformation().setTitle(admin.tieuDe());
            document.save(output);
            return output.toByteArray();
        } catch (IOException | IllegalArgumentException failure) {
            throw new DotFailure(503, "DEPENDENCY_UNAVAILABLE");
        }
    }

    private static final class Layout implements AutoCloseable {
        // DOCX page margins: left 1418 twips, right 851 twips; A4 portrait.
        static final float LEFT = 1418f / 20, WIDTH = PDRectangle.A4.getWidth() - LEFT - 851f / 20, SIZE = 11,
                LINE = 14, BOTTOM = 48;
        final PDDocument document;
        final PDType0Font regular, bold, italic, boldItalic;
        final String code;
        PDPageContentStream stream;
        float y;

        Layout(PDDocument document, String code) throws IOException {
            this.document = document;
            this.code = code;
            regular = font(document, "regular");
            bold = font(document, "bold");
            italic = font(document, "italic");
            boldItalic = font(document, "boldItalic");
            next();
        }

        static PDType0Font font(PDDocument document, String style) throws IOException {
            String windows = switch (style) {
            case "bold" -> "timesbd.ttf";
            case "italic" -> "timesi.ttf";
            case "boldItalic" -> "timesbi.ttf";
            default -> "times.ttf";
            };
            String suffix = switch (style) {
            case "bold" -> "Bold";
            case "italic" -> "Italic";
            case "boldItalic" -> "BoldItalic";
            default -> "Regular";
            };
            String dejavu = switch (style) {
            case "bold" -> "-Bold";
            case "italic" -> "-Italic";
            case "boldItalic" -> "-BoldItalic";
            default -> "";
            };
            for (String path : List.of("C:/Windows/Fonts/" + windows,
                    "/usr/share/fonts/truetype/liberation/LiberationSerif-" + suffix + ".ttf",
                    "/usr/share/fonts/truetype/dejavu/DejaVuSerif" + dejavu + ".ttf"))
                if (new File(path).isFile())
                    return PDType0Font.load(document, new File(path));
            throw new IOException("Vietnamese serif font unavailable");
        }

        void next() throws IOException {
            if (stream != null)
                stream.close();
            document.addPage(new PDPage(PDRectangle.A4));
            stream = new PDPageContentStream(document, document.getPage(document.getNumberOfPages() - 1));
            stream.setLineWidth(.45f);
            y = PDRectangle.A4.getHeight() - 42;
            text(code, italic, 10, LEFT + WIDTH - width(code, italic, 10), y);
            y -= 23;
        }

        void ensure(float height) throws IOException {
            if (y - height < BOTTOM)
                next();
        }

        float width(String value, PDType0Font font, float size) throws IOException {
            return font.getStringWidth(value) * size / 1000;
        }

        void text(String value, PDType0Font font, float size, float x, float baseline) throws IOException {
            stream.beginText();
            stream.setFont(font, size);
            stream.newLineAtOffset(x, baseline);
            stream.showText(value);
            stream.endText();
        }

        void center(String value, PDType0Font font, float size, float x, float span, float baseline)
                throws IOException {
            text(value, font, size, x + (span - width(value, font, size)) / 2, baseline);
        }

        void line(float x, float baseline, float span) throws IOException {
            stream.moveTo(x, baseline);
            stream.lineTo(x + span, baseline);
            stream.stroke();
        }

        List<String> wrap(String value, PDType0Font font, float size, float span) throws IOException {
            var result = new ArrayList<String>();
            String current = "";
            for (String word : Objects.toString(value, "").replaceAll("[\\p{Cntrl}\\s]+", " ").strip()
                    .split(" ")) {
                if (word.isEmpty())
                    continue;
                if (width(word, font, size) > span) {
                    if (!current.isEmpty()) {
                        result.add(current);
                        current = "";
                    }
                    String part = "";
                    for (int cp : word.codePoints().toArray()) {
                        String letter = new String(Character.toChars(cp));
                        if (!part.isEmpty() && width(part + letter, font, size) > span) {
                            result.add(part);
                            part = "";
                        }
                        part += letter;
                    }
                    current = part;
                } else if (current.isEmpty())
                    current = word;
                else if (width(current + " " + word, font, size) <= span)
                    current += " " + word;
                else {
                    result.add(current);
                    current = word;
                }
            }
            if (!current.isEmpty())
                result.add(current);
            return result;
        }

        void paragraph(String value, PDType0Font font, float size, float indent, float span)
                throws IOException {
            for (String row : wrap(value, font, size, span)) {
                ensure(LINE);
                text(row, font, size, LEFT + indent, y);
                y -= LINE;
            }
        }

        void paragraph(String value) throws IOException {
            paragraph(value, regular, SIZE, 0, WIDTH);
        }

        void dotted(int count) throws IOException {
            String dots = ".".repeat((int) ((WIDTH - 24) / width(".", regular, SIZE)));
            for (int i = 0; i < count; i++) {
                ensure(LINE);
                text(dots, regular, SIZE, LEFT + 24, y);
                y -= LINE;
            }
        }

        void header(HanhChinh admin, String semester, String year) throws IOException {
            text("TRƯỜNG ĐẠI HỌC BÁCH KHOA", bold, 10.5f, LEFT, y);
            center("CỘNG HÒA XÃ HỘI CHỦ NGHĨA VIỆT NAM", bold, 10.5f, LEFT + 225, WIDTH - 225, y);
            y -= 15;
            text("KHOA........................................", bold, 10.5f, LEFT, y);
            center("Độc lập - Tự do - Hạnh phúc", bold, 11, LEFT + 225, WIDTH - 225, y);
            line(LEFT + 70, y - 5, 135);
            line(LEFT + 270, y - 5, 190);
            y -= 30;
            center("BM_CNL_02".equals(code) ? "Đà Nẵng, ngày ...... tháng ...... năm 20......"
                    : "Đà Nẵng, ngày ... tháng ... năm 202...", italic, 11, LEFT + 220, WIDTH - 220, y);
            y -= 31;
            for (String title : wrap(admin.tieuDe(), bold, 13, WIDTH)) {
                ensure(17);
                center(title, bold, 13, LEFT, WIDTH, y);
                y -= 17;
            }
            y -= 2;
            String times = admin.lanSinhHoat().isBlank() ? ".........."
                    : admin.lanSinhHoat().strip().replaceFirst("(?iu)^Lần\\s*", "");
            String term = Objects.toString(semester, "").replaceFirst("(?iu)^Học\\s*kỳ\\s*", "")
                    .replaceFirst("(?iu)\\s+năm\\s+học\\b.*$", "").strip();
            for (String row : wrap("Lần " + times + ", Học kỳ: " + term + "    Năm học " + year, bold, 11,
                    WIDTH)) {
                center(row, bold, 11, LEFT, WIDTH, y);
                y -= LINE;
            }
            y -= 8;
            text("Kính gửi:", bold, 11, LEFT + 42, y);
            for (String recipient : admin.kinhGui().split("[;\\r\\n]+")) {
                if (!recipient.isBlank())
                    paragraph(
                            ("BM_CNL_02".equals(code) ? "" : "- ")
                                    + recipient.strip().replaceFirst("^[-–]\\s*", ""),
                            boldItalic, 11, 142, WIDTH - 142);
            }
            y -= 7;
        }

        void classForm(HanhChinh admin, List<Muc> sections) throws IOException {
            paragraph(
                    "Họ và tên Chủ nhiệm lớp:...................................................................................................");
            paragraph(
                    "Lớp sinh viên: .....................................................................................................................");
            paragraph("Tình hình tổ chức sinh hoạt lớp:");
            y -= 2;
            paragraph(
                    "1. Tổng số sinh viên:..........................................................................................................",
                    regular, SIZE, 24, WIDTH - 24);
            paragraph(
                    "2. Số sinh viên có mặt:..........................Số sinh viên vắng:................................................",
                    regular, SIZE, 24, WIDTH - 24);
            paragraph(
                    "3. Thời gian sinh hoạt:........................................................................................................",
                    regular, SIZE, 24, WIDTH - 24);
            paragraph(
                    "4. Địa điểm sinh hoạt:.........................................................................................................",
                    regular, SIZE, 24, WIDTH - 24);
            int number = 5;
            for (var section : sections) {
                if (Set.of("DIEM_DANH", "KIEN_NGHI_SV", "KIEN_NGHI_GV").contains(section.maMuc()))
                    continue;
                String title = "KET_QUA_HOC_TAP".equals(section.maMuc())
                        && "Tình hình kết quả học tập".equals(section.tieuDe())
                                ? "Tình hình về kết quả học tập, rèn luyện và các hoạt động khác (nếu có)"
                                : section.tieuDe();
                String heading = (number++) + ". " + title;
                ensure(3 * LINE);
                paragraph(heading + ":", regular, SIZE, 24, WIDTH - 24);
                if ("TRIEN_KHAI".equals(section.maMuc())) {
                    String basis = basis(admin);
                    paragraph(
                            "Căn cứ nội dung sinh hoạt lớp sinh viên theo thông báo số " + basis
                                    + ", CNL đã triển khai các nội dung như sau:",
                            regular, SIZE, 45, WIDTH - 45);
                    dotted(10);
                } else {
                    if (section.cauHinhTruong().size() > 1
                            || !Set.of("NOI_DUNG", "TRIEN_KHAI", "KET_QUA_HOC_TAP")
                                    .contains(section.cauHinhTruong().getFirst().maTruong())) {
                        for (var field : section.cauHinhTruong()) {
                            paragraph(field.nhan() + ":", regular, SIZE, 34, WIDTH - 34);
                            dotted(1);
                        }
                    } else
                        dotted(3);
                }
            }
            paragraph(number + ".1. Kiến nghị, đề xuất của sinh viên:", regular, SIZE, 24, WIDTH - 24);
            dotted(2);
            paragraph(number + ".2. Kiến nghị, đề xuất của Giảng viên:", regular, SIZE, 24, WIDTH - 24);
            dotted(2);
            signatures("LỚP TRƯỞNG", "CHỦ NHIỆM LỚP");
        }

        String basis(HanhChinh admin) {
            return admin.canCuThongBao().isBlank() ? "............../TB-ĐHBK ngày ... tháng ... năm .........."
                    : admin.canCuThongBao().strip().replaceFirst("(?iu)^số\\s+", "");
        }

        void faculty(HanhChinh admin) throws IOException {
            String basis = basis(admin);
            paragraph("Căn cứ vào báo cáo của các lớp sinh viên về tình hình sinh hoạt lớp theo thông báo số "
                    + basis
                    + ", báo cáo tổng hợp tình hình sinh hoạt lớp sinh viên của Khoa................................ quản lý như sau:");
            y -= 5;
            paragraph("I. Thông tin chung về lớp sinh viên:", bold, 11, 0, WIDTH);
            table();
            paragraph("Tổng số lớp:............................", italic, 11, 0, WIDTH);
            y -= 7;
            paragraph("II. Tình hình kết quả sinh hoạt lớp", bold, 11, 0, WIDTH);
            String[] headings = { "Tình hình thực hiện nội dung sinh hoạt lớp theo thông báo:",
                    "Tổng hợp các ý kiến của sinh viên đối với Khoa:",
                    "Tổng hợp các ý kiến của sinh viên đối với Trường:",
                    "Tổng hợp các đề xuất, kiến nghị của GVCN đối với Khoa/Trường:",
                    "Tổng hợp các đề xuất, kiến nghị của Khoa đối với Trường:", "Kết luận chung:" };
            for (int i = 0; i < headings.length; i++) {
                if (i == 3)
                    next();
                int rows = i == 1 ? 4 : 5;
                ensure((rows + 1) * LINE);
                paragraph((i + 1) + ". " + headings[i], italic, 11, 0, WIDTH);
                dotted(rows);
                y -= 3;
            }
            signatures("NGƯỜI TỔNG HỢP", "TRƯỞNG KHOA");
        }

        void table() throws IOException {
            float[] widths = { 23, 66, 99, 84, 49, 55, 55, WIDTH - 431 };
            String[] headers = { "TT", "Lớp", "Giảng viên chủ nhiệm", "Thời gian sinh hoạt", "Tổng số SV",
                    "Số SV có mặt", "Số SV vắng", "Ghi chú" };
            tableRow(headers, widths, true, 40);
            for (int i = 1; i <= 10; i++)
                tableRow(new String[] { Integer.toString(i), "", "", "", "", "", "", "" }, widths, false, 17);
            y -= 18;
        }

        void tableRow(String[] cells, float[] widths, boolean header, float height) throws IOException {
            ensure(height + 8);
            float x = LEFT;
            for (int i = 0; i < cells.length; i++) {
                stream.addRect(x, y - height, widths[i], height);
                stream.stroke();
                float baseline = y - 12;
                for (String row : wrap(cells[i], header ? bold : regular, 9, widths[i] - 6)) {
                    text(row, header ? bold : regular, 9, x + 3, baseline);
                    baseline -= 10;
                }
                x += widths[i];
            }
            y -= height;
        }

        void signatures(String left, String right) throws IOException {
            ensure(105);
            float baseline = Math.min(y - 32, 100);
            String[] titles = { left, right };
            for (int i = 0; i < 2; i++) {
                center(titles[i], bold, 11, LEFT + i * WIDTH / 2, WIDTH / 2, baseline);
                center("(Ký và ghi rõ họ tên)", regular, 11, LEFT + i * WIDTH / 2, WIDTH / 2, baseline - 16);
            }
        }

        @Override
        public void close() throws IOException {
            if (stream != null)
                stream.close();
        }
    }
}

package pbl6.ctsv.drl.service.dossier.pdf;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Instant;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDPage;
import org.apache.pdfbox.pdmodel.PDPageContentStream;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/** Renders the two immutable originals from the caller's authorized, frozen print facts. */
public final class DrlDossierPdfRenderer {
    public static final String VERSION = "drl-dossier-5";
    private static final int MAX_BYTES = 10_000_000;
    private static final DateTimeFormatter MEETING_TIME = DateTimeFormatter
            .ofPattern("HH:mm 'ngày' dd/MM/yyyy", Locale.forLanguageTag("vi-VN"))
            .withZone(ZoneId.of("Asia/Ho_Chi_Minh"));
    private static final DateTimeFormatter DOCUMENT_DATE = DateTimeFormatter
            .ofPattern("'Đà Nẵng, ngày' dd 'tháng' MM 'năm' yyyy", Locale.forLanguageTag("vi-VN"))
            .withZone(ZoneId.of("Asia/Ho_Chi_Minh"));

    public record Input(String classCode, String className, String facultyName, String semesterName, String roundCode,
                        String roundName, Instant startedAt, Instant endedAt, String location,
                        String content, String recommendations, String leaderName, String advisorName,
                        List<Student> students, List<Distribution> distribution) {
        public Input {
            students = List.copyOf(students);
            distribution = List.copyOf(distribution);
        }
    }

    public record Student(String ballotId, String studentCode, String name, String trainingClassName,
                          String attendanceStatus, boolean selfConfirmed, String lockedTotal,
                          String lockedSource, String rating) {}

    public record Distribution(String rating, String scoreRange, long count, long denominator,
                               String percentage, String roundingNote) {}
    public record Fonts(byte[] regular, byte[] bold, String descriptor) {
        public Fonts {
            regular = regular.clone();
            bold = bold.clone();
        }
        @Override public byte[] regular() { return regular.clone(); }
        @Override public byte[] bold() { return bold.clone(); }
    }
    public record Slot(String role, int page, double x, double y, double width, double height) {}
    public record Document(String type, byte[] bytes, String sha256, int pageCount, List<Slot> slots) {
        public Document {
            bytes = bytes.clone();
            slots = List.copyOf(slots);
        }
        @Override public byte[] bytes() { return bytes.clone(); }
    }
    public record Pair(List<Document> documents) {
        public Pair { documents = List.copyOf(documents); }
    }
    public static final class Failure extends RuntimeException {
        private final int status;
        private final String errorCode;
        private Failure(int status, String code, Throwable cause) {
            super(code, cause);
            this.status = status;
            this.errorCode = code;
        }
        public int status() { return status; }
        public String errorCode() { return errorCode; }
    }

    public Fonts loadFonts() {
        outsideTransaction();
        for (var pair : List.of(
                List.of(Path.of("C:/Windows/Fonts/times.ttf"), Path.of("C:/Windows/Fonts/timesbd.ttf")),
                List.of(Path.of("/usr/share/fonts/truetype/liberation/LiberationSerif-Regular.ttf"),
                        Path.of("/usr/share/fonts/truetype/liberation/LiberationSerif-Bold.ttf")),
                List.of(Path.of("/usr/share/fonts/truetype/dejavu/DejaVuSerif.ttf"),
                        Path.of("/usr/share/fonts/truetype/dejavu/DejaVuSerif-Bold.ttf")))) {
            if (Files.isRegularFile(pair.getFirst()) && Files.isRegularFile(pair.getLast())) {
                try {
                    byte[] regular = Files.readAllBytes(pair.getFirst());
                    byte[] bold = Files.readAllBytes(pair.getLast());
                    return new Fonts(regular, bold, "serif:" + sha256(regular) + ":" + sha256(bold));
                } catch (IOException failure) {
                    throw new Failure(503, "DEPENDENCY_UNAVAILABLE", failure);
                }
            }
        }
        throw new Failure(503, "DEPENDENCY_UNAVAILABLE", null);
    }

    public Pair render(Input input, Fonts fonts) {
        outsideTransaction();
        Objects.requireNonNull(input);
        Objects.requireNonNull(fonts);
        var students = input.students().stream().sorted(Comparator.comparing(Student::studentCode)
                .thenComparingLong(student -> Long.parseLong(student.ballotId()))).toList();
        return new Pair(List.of(document("BIEN_BAN", input, fonts, students),
                document("BANG_TONG_HOP", input, fonts, students)));
    }

    private Document document(String type, Input input, Fonts fonts, List<Student> students) {
        try (var pdf = new PDDocument(); var bytes = new ByteArrayOutputStream()) {
            List<Slot> slots;
            try (var layout = new Layout(pdf, type, input, fonts)) {
                if ("BIEN_BAN".equals(type)) {
                    minutes(layout, input, students);
                    slots = layout.signatures(List.of("gvcn", "lop_truong"),
                            List.of("GIÁO VIÊN CHỦ NHIỆM", "LỚP TRƯỞNG"));
                } else {
                    summary(layout, students);
                    slots = layout.signatures(List.of("khoa", "gvcn", "lop_truong"),
                            List.of("TRƯỞNG KHOA", "GIÁO VIÊN CHỦ NHIỆM", "LỚP TRƯỞNG"));
                }
            }
            pdf.getDocumentInformation().setTitle(title(type));
            pdf.getDocumentInformation().setSubject(VERSION);
            pdf.save(bytes);
            if (bytes.size() > MAX_BYTES) {
                throw new Failure(422, "DRL_DOSSIER_PDF_LIMIT_EXCEEDED", null);
            }
            byte[] result = bytes.toByteArray();
            return new Document(type, result, sha256(result), pdf.getNumberOfPages(), slots);
        } catch (IOException failure) {
            throw new Failure(500, "INTERNAL_ERROR", failure);
        }
    }

    private static void minutes(Layout layout, Input input, List<Student> students) throws IOException {
        layout.paragraph("Thời gian họp: " + MEETING_TIME.format(input.startedAt()));
        layout.paragraph("Địa điểm họp: " + input.location());
        layout.paragraph("Nội dung: Tổ chức họp đánh giá kết quả rèn luyện của sinh viên.");
        layout.heading("I. Thành phần tham dự:");
        layout.paragraph("1. Chủ nhiệm lớp: " + input.advisorName());
        layout.paragraph("2. Đại diện ban cán sự lớp: " + input.leaderName() + " (Lớp trưởng)");
        long present = students.stream().filter(student -> "PRESENT".equals(student.attendanceStatus())).count();
        long excused = students.stream().filter(student -> "EXCUSED_ABSENCE".equals(student.attendanceStatus())).count();
        long unexcused = students.stream().filter(student -> "UNEXCUSED_ABSENCE".equals(student.attendanceStatus())).count();
        if (present + excused + unexcused != students.size()) {
            throw new IllegalArgumentException("Print facts require completed attendance");
        }
        layout.paragraph("3. Tình hình sinh viên tham gia họp lớp:");
        layout.paragraph("- Tổng số: " + students.size() + " - Số có mặt: " + present
                + " - Số vắng mặt: " + (excused + unexcused));
        layout.heading("II. Danh sách sinh viên vắng mặt:");
        var absent = new ArrayList<List<String>>();
        for (var student : students) {
            if (!"PRESENT".equals(student.attendanceStatus())) {
                absent.add(List.of(Integer.toString(absent.size() + 1), student.name(), student.studentCode(),
                        "EXCUSED_ABSENCE".equals(student.attendanceStatus()) ? "X" : "",
                        "UNEXCUSED_ABSENCE".equals(student.attendanceStatus()) ? "X" : ""));
            }
        }
        layout.attendanceTable(absent);
        layout.heading("III. Kết quả đánh giá:");
        layout.paragraph("1. Số sinh viên đánh giá kết quả rèn luyện: "
                + students.stream().filter(Student::selfConfirmed).count() + " / " + students.size());
        var nonAssessment = new ArrayList<List<String>>();
        for (var student : students) {
            if ("KHONG_TU_DANH_GIA".equals(student.lockedSource())) {
                nonAssessment.add(List.of(Integer.toString(nonAssessment.size() + 1),
                        student.name(), student.studentCode(), ""));
            }
        }
        layout.paragraph("2. Số sinh viên không đánh giá kết quả rèn luyện (điểm lớp chốt 0): "
                + nonAssessment.size() + ", gồm những sinh viên có tên sau:");
        layout.table(List.of("TT", "Họ và tên", "MSSV", "Ghi chú"),
                new float[]{.07f, .47f, .23f, .23f}, nonAssessment);
        layout.paragraph("3. Tổng hợp kết quả rèn luyện của lớp:");
        var distribution = new ArrayList<List<String>>();
        for (var bucket : input.distribution()) {
            distribution.add(List.of(Integer.toString(distribution.size() + 1), bucket.rating(), bucket.scoreRange(),
                    Long.toString(bucket.count()), bucket.percentage() == null ? "—"
                            : bucket.percentage().replace('.', ',') + "%"));
        }
        layout.table(List.of("TT", "Xếp loại", "Khung điểm", "Số lượng", "Tỉ lệ %"),
                new float[]{.06f, .20f, .42f, .15f, .17f}, distribution);
        layout.paragraph("Mẫu số N = " + students.size() + " (toàn bộ sinh viên được xét trong lớp-đợt).");
        for (String note : input.distribution().stream().map(Distribution::roundingNote)
                .filter(Objects::nonNull).distinct().toList()) {
            layout.paragraph(note, 10);
        }
        layout.heading("4. Nội dung trao đổi:");
        layout.paragraph(input.content());
        layout.heading("5. Đề xuất, kiến nghị:");
        layout.paragraph(input.recommendations() == null ? "Không có." : input.recommendations());
        layout.paragraph("Cuộc họp kết thúc vào lúc " + MEETING_TIME.format(input.endedAt()));
    }

    private static void summary(Layout layout, List<Student> students) throws IOException {
        var rows = new ArrayList<List<String>>();
        for (var student : students) {
            rows.add(List.of(Integer.toString(rows.size() + 1), student.studentCode(), student.name(),
                    student.trainingClassName(), student.lockedTotal().replace('.', ','), student.rating()));
        }
        layout.paragraph("Điểm rèn luyện (Điểm RL) và xếp loại theo kết quả lớp đã chốt.");
        layout.table(List.of("TT", "Số thẻ SV", "Họ và tên", "Lớp", "Điểm RL", "Xếp loại"),
                new float[]{.07f, .15f, .24f, .26f, .14f, .14f}, rows);
        layout.paragraph("Tổng số sinh viên: " + students.size());
    }

    private static String title(String type) {
        return "BIEN_BAN".equals(type) ? "BIÊN BẢN HỌP LỚP"
                : "BẢNG TỔNG HỢP KẾT QUẢ ĐÁNH GIÁ RÈN LUYỆN CỦA SINH VIÊN";
    }

    private static void outsideTransaction() {
        if (TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("PDF rendering and font I/O require no SQL transaction");
        }
    }

    private static String sha256(byte[] bytes) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private static final class Layout implements AutoCloseable {
        private static final float CENTIMETRE = 72 / 2.54f;
        private static final float LEFT_MARGIN = 2 * CENTIMETRE;
        private static final float RIGHT_MARGIN = CENTIMETRE;
        private static final float TOP_MARGIN = CENTIMETRE;
        private static final float BOTTOM_MARGIN = CENTIMETRE;
        private static final float SIZE = 11;
        private static final float LINE = leading(SIZE);
        private static final float BODY_BOTTOM = BOTTOM_MARGIN + leading(9) + 3;
        private final PDDocument document;
        private final String type;
        private final Input input;
        private final Metrics regular;
        private final Metrics bold;
        private final float width;
        private final float height;
        private final float span;
        private PDPageContentStream stream;
        private float y;
        private float bodyTop;

        private Layout(PDDocument document, String type, Input input, Fonts fonts) throws IOException {
            this.document = document;
            this.type = type;
            this.input = input;
            try {
                regular = new Metrics(PDType0Font.load(document, new ByteArrayInputStream(fonts.regular())));
                bold = new Metrics(PDType0Font.load(document, new ByteArrayInputStream(fonts.bold())));
            } catch (IOException | IllegalArgumentException invalidFont) {
                throw new Failure(503, "DEPENDENCY_UNAVAILABLE", invalidFont);
            }
            width = PDRectangle.A4.getWidth();
            height = PDRectangle.A4.getHeight();
            span = width - LEFT_MARGIN - RIGHT_MARGIN;
            nextPage();
        }

        private void nextPage() throws IOException {
            if (stream != null) {
                stream.close();
            }
            var page = new PDPage(new PDRectangle(width, height));
            page.setCropBox(new PDRectangle(width, height));
            page.setRotation(0);
            document.addPage(page);
            stream = new PDPageContentStream(document, page);
            y = height - TOP_MARGIN - 12;
            if (document.getNumberOfPages() == 1) {
                formalHeader();
            } else {
                centered(title(type), bold, 11);
            }
            centered(input.semesterName(), bold, 11);
            centered("Lớp: " + input.classCode() + " - " + input.className() + " - Khoa: " + input.facultyName(),
                    bold, 11);
            headerLine("Đợt: " + input.roundCode() + " - " + input.roundName());
            String pageNumber = "Trang " + document.getNumberOfPages();
            text(pageNumber, regular, 9, width - RIGHT_MARGIN - regular.width(pageNumber, 9), BOTTOM_MARGIN + 3);
            y -= 12;
            bodyTop = y;
        }

        private void formalHeader() throws IOException {
            float leftWidth = 200;
            float gap = 8;
            float rightX = LEFT_MARGIN + leftWidth + gap;
            float rightWidth = span - leftWidth - gap;
            centeredAt("ĐẠI HỌC ĐÀ NẴNG", regular, 12, LEFT_MARGIN, leftWidth, y);
            centeredAt("CỘNG HÒA XÃ HỘI CHỦ NGHĨA VIỆT NAM", bold, 11.5f, rightX, rightWidth, y);
            y -= leading(12);
            centeredAt("TRƯỜNG ĐẠI HỌC BÁCH KHOA", bold, 12, LEFT_MARGIN, leftWidth, y);
            centeredAt("Độc lập - Tự do - Hạnh phúc", bold, 12, rightX, rightWidth, y);
            stream.setLineWidth(.5f);
            stream.moveTo(LEFT_MARGIN + 28, y - 3);
            stream.lineTo(LEFT_MARGIN + leftWidth - 28, y - 3);
            stream.moveTo(rightX + 55, y - 3);
            stream.lineTo(rightX + rightWidth - 55, y - 3);
            stream.stroke();
            y -= 22;
            if ("BIEN_BAN".equals(type)) {
                centeredAt(DOCUMENT_DATE.format(input.startedAt()), regular, 10.5f, rightX, rightWidth, y);
                y -= 25;
                centered("BIÊN BẢN HỌP LỚP", bold, 12);
                centered("ĐÁNH GIÁ KẾT QUẢ RÈN LUYỆN CỦA SINH VIÊN", bold, 11.5f);
            } else {
                y -= 5;
                centered(title(type), bold, 12);
            }
        }

        private void centered(String value, Metrics font, float size) throws IOException {
            for (String row : wrap(value, font, size, span)) {
                centeredAt(row, font, size, LEFT_MARGIN, span, y);
                y -= leading(size);
            }
        }

        private void centeredAt(String value, Metrics font, float size, float x, float width, float baseline)
                throws IOException {
            // The Linux fallback font can be wider than the fixed letterhead columns.
            float measured = font.width(value, size);
            float fitted = measured > width ? size * width / measured : size;
            text(value, font, fitted, x + (width - font.width(value, fitted)) / 2, baseline);
        }

        private void headerLine(String value) throws IOException {
            for (var row : wrap(value, regular, 10, span)) {
                text(row, regular, 10, LEFT_MARGIN, y);
                y -= leading(10);
            }
        }

        private void ensure(float amount) throws IOException {
            if (y - amount < BODY_BOTTOM) {
                nextPage();
            }
            if (y - amount < BODY_BOTTOM) {
                throw new Failure(422, "DRL_DOSSIER_PDF_LIMIT_EXCEEDED", null);
            }
        }

        private void heading(String value) throws IOException {
            var lines = wrap(value, bold, SIZE, span);
            ensure((lines.size() + 1) * LINE);
            for (var line : lines) {
                text(line, bold, SIZE, LEFT_MARGIN, y);
                y -= LINE;
            }
            y -= 2;
        }

        private void paragraph(String value) throws IOException {
            paragraph(value, SIZE);
        }

        private void paragraph(String value, float size) throws IOException {
            for (var row : wrap(Objects.toString(value, ""), regular, size, span)) {
                ensure(leading(size));
                text(row, regular, size, LEFT_MARGIN, y);
                y -= leading(size);
            }
            y -= 2;
        }

        private void table(List<String> headings, float[] weights, List<List<String>> rows) throws IOException {
            table(headings, weights, rows, false);
        }

        private void attendanceTable(List<List<String>> rows) throws IOException {
            table(List.of("TT", "Họ và tên", "MSSV", "Có phép", "Không phép"),
                    new float[]{.07f, .40f, .20f, .15f, .18f}, rows, true);
        }

        private void table(List<String> headings, float[] weights, List<List<String>> rows, boolean attendance)
                throws IOException {
            float[] widths = new float[weights.length];
            float remaining = span;
            for (int i = 0; i < widths.length; i++) {
                widths[i] = i == widths.length - 1 ? remaining : span * weights[i];
                remaining -= widths[i];
            }
            var header = cells(headings, bold, widths);
            float headerHeight = attendance ? 2 * (LINE + 12) : rowHeight(header);
            ensure(headerHeight + (rows.isEmpty() ? 0 : rowHeight(cells(rows.getFirst(), regular, widths))));
            tableHeader(header, widths, attendance);
            for (var row : rows) {
                var cells = cells(row, regular, widths);
                float rowHeight = rowHeight(cells);
                if (rowHeight + headerHeight > bodyTop - BODY_BOTTOM) {
                    throw new Failure(422, "DRL_DOSSIER_PDF_LIMIT_EXCEEDED", null);
                }
                if (y - rowHeight < BODY_BOTTOM) {
                    nextPage();
                    tableHeader(header, widths, attendance);
                }
                drawRow(cells, regular, widths);
            }
            y -= 10;
        }

        private void tableHeader(List<List<String>> header, float[] widths, boolean attendance) throws IOException {
            if (!attendance) {
                drawRow(header, bold, widths);
                return;
            }
            float half = LINE + 12;
            float x = LEFT_MARGIN;
            for (int i = 0; i < 3; i++) {
                stream.addRect(x, y - 2 * half, widths[i], 2 * half);
                stream.stroke();
                float baseline = y - half + SIZE / 3;
                for (String line : header.get(i)) {
                    centeredAt(line, bold, SIZE, x, widths[i], baseline);
                    baseline -= LINE;
                }
                x += widths[i];
            }
            stream.addRect(x, y - half, widths[3] + widths[4], half);
            stream.stroke();
            centeredAt("Vắng mặt", bold, SIZE, x, widths[3] + widths[4], y - 16);
            for (int i = 3; i < 5; i++) {
                stream.addRect(x, y - 2 * half, widths[i], half);
                stream.stroke();
                float baseline = y - half - 16;
                for (String line : header.get(i)) {
                    centeredAt(line, bold, SIZE, x, widths[i], baseline);
                    baseline -= LINE;
                }
                x += widths[i];
            }
            y -= 2 * half;
        }

        private List<List<String>> cells(List<String> values, Metrics font, float[] widths) throws IOException {
            var result = new ArrayList<List<String>>();
            for (int i = 0; i < values.size(); i++) {
                result.add(wrap(values.get(i), font, SIZE, widths[i] - 12));
            }
            return result;
        }

        private static float rowHeight(List<List<String>> cells) {
            return Math.max(1, cells.stream().mapToInt(List::size).max().orElse(1)) * LINE + 12;
        }

        private void drawRow(List<List<String>> cells, Metrics font, float[] widths) throws IOException {
            float rowHeight = rowHeight(cells);
            float x = LEFT_MARGIN;
            for (int i = 0; i < cells.size(); i++) {
                stream.setLineWidth(.4f);
                stream.addRect(x, y - rowHeight, widths[i], rowHeight);
                stream.stroke();
                float baseline = y - 15;
                for (String line : cells.get(i)) {
                    text(line, font, SIZE, x + 6, baseline);
                    baseline -= LINE;
                }
                x += widths[i];
            }
            y -= rowHeight;
        }

        private List<Slot> signatures(List<String> roles, List<String> labels) throws IOException {
            boolean summary = roles.size() == 3;
            float boxWidth = summary ? 150 : 200;
            float boxHeight = summary ? 60 : 80;
            float reserve = boxHeight + 35;
            ensure(reserve);
            var slots = new ArrayList<Slot>();
            float size = summary ? 9.5f : SIZE;
            for (int i = 0; i < roles.size(); i++) {
                int column = summary ? roles.size() - 1 - i : i;
                float x = LEFT_MARGIN + column * (span - boxWidth) / (roles.size() - 1);
                String label = labels.get(i);
                text(label, bold, size, x + (boxWidth - bold.width(label, size)) / 2, y);
                slots.add(new Slot(roles.get(i), document.getNumberOfPages(), x, y - 12 - boxHeight,
                        boxWidth, boxHeight));
            }
            y -= reserve;
            return List.copyOf(slots);
        }

        private void text(String value, Metrics font, float size, float x, float baseline) throws IOException {
            stream.beginText();
            stream.setFont(font.font, size);
            stream.newLineAtOffset(x, baseline);
            stream.showText(value);
            stream.endText();
        }

        private static float leading(float size) {
            return size * 1.5f;
        }

        private static List<String> wrap(String value, Metrics font, float size, float width) throws IOException {
            var rows = new ArrayList<String>();
            for (String paragraph : value.replace("\r\n", "\n").replace('\r', '\n').split("\n", -1)) {
                var line = new StringBuilder();
                float used = 0;
                int lastSpace = -1;
                for (int codePoint : paragraph.codePoints().toArray()) {
                    String character = codePoint == '\t' ? "    " : new String(Character.toChars(codePoint));
                    float advance = font.width(character, size);
                    while (used + advance > width && !line.isEmpty()) {
                        if (lastSpace > 0) {
                            rows.add(line.substring(0, lastSpace));
                            String remainder = line.substring(lastSpace + 1);
                            line.setLength(0);
                            line.append(remainder);
                        } else {
                            rows.add(line.toString());
                            line.setLength(0);
                        }
                        used = font.width(line.toString(), size);
                        lastSpace = line.lastIndexOf(" ");
                    }
                    if (" ".equals(character)) {
                        lastSpace = line.length();
                    }
                    line.append(character);
                    used += advance;
                }
                rows.add(line.toString());
            }
            return rows;
        }

        @Override
        public void close() throws IOException {
            if (stream != null) {
                stream.close();
            }
        }
    }

    private static final class Metrics {
        private final PDType0Font font;
        private final Map<Integer, Float> widths = new HashMap<>();

        private Metrics(PDType0Font font) {
            this.font = font;
        }

        private float width(String value, float size) throws IOException {
            float total = 0;
            for (int codePoint : value.codePoints().toArray()) {
                Float known = widths.get(codePoint);
                if (known == null) {
                    try {
                        known = font.getStringWidth(new String(Character.toChars(codePoint)));
                    } catch (IllegalArgumentException missingGlyph) {
                        throw new Failure(503, "DEPENDENCY_UNAVAILABLE", missingGlyph);
                    }
                    widths.put(codePoint, known);
                }
                total += known * size / 1000;
            }
            return total;
        }
    }
}

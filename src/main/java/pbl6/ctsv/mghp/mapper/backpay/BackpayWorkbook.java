package pbl6.ctsv.mghp.mapper.backpay;

import com.fasterxml.jackson.databind.JsonNode;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.util.LinkedHashSet;
import java.util.List;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.IndexedColors;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;

public final class BackpayWorkbook {

    private BackpayWorkbook() {
    }

    public static byte[] write(JsonNode snapshot) {
        try (var book = new XSSFWorkbook(); var bytes = new ByteArrayOutputStream()) {
            var sheet = book.createSheet("Danh sách truy lĩnh");
            var info = book.createSheet("Thông tin");
            var header = book.createCellStyle();
            var font = book.createFont();
            font.setBold(true);
            font.setColor(IndexedColors.WHITE.getIndex());
            header.setFont(font);
            header.setFillForegroundColor(IndexedColors.DARK_TEAL.getIndex());
            header.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            var money = book.createCellStyle();
            money.setDataFormat(book.createDataFormat().getFormat("#,##0.##########"));
            var percent = book.createCellStyle();
            percent.setDataFormat(book.createDataFormat().getFormat("0.#########%"));
            var titles = List.of("STT", "MSSV", "Họ và tên", "Lớp", "Năm học", "Học kỳ", "Học phí đã nộp (VND)",
                    "MGHP tại kỳ (%)", "Diện MGHP nguồn", "Hồ sơ nguồn", "Người xác nhận", "Thời điểm xác nhận",
                    "Ghi chú truy lĩnh của sinh viên");
            var h = sheet.createRow(0);
            for (int c = 0; c < titles.size(); c++) {
                var cell = h.createCell(c);
                cell.setCellValue(titles.get(c));
                cell.setCellStyle(header);
                sheet.setColumnWidth(c, (c == 2 || c == 12 ? 32 : 22) * 256);
            }
            int index = 0;
            for (var record : snapshot.path("records")) {
                var source = record.path("source");
                var student = source.path("student");
                var codes = new LinkedHashSet<String>();
                var roots = new LinkedHashSet<String>();
                for (var policy : source.path("recognizedPolicies")) {
                    codes.add(policy.path("policyCode").asText());
                    roots.add(policy.path("submissionId").asText());
                }
                for (var period : record.path("periods")) {
                    var row = sheet.createRow(++index);
                    row.createCell(0).setCellValue(index);
                    text(row, 1, student.path("code").asText());
                    text(row, 2, student.path("name").asText());
                    text(row, 3, student.path("className").asText());
                    text(row, 4, period.path("academicYear").asText());
                    text(row, 5, period.path("semesterName").asText());
                    var amount = new BigDecimal(period.path("paidTuition").asText());
                    var paid = row.createCell(6);
                    if (amount.stripTrailingZeros().precision() > 15)
                        paid.setCellValue(amount.toPlainString());
                    else {
                        paid.setCellValue(amount.doubleValue());
                        paid.setCellStyle(money);
                    }
                    var rate = row.createCell(7);
                    rate.setCellValue(new BigDecimal(period.path("mghpRate").asText("0")).doubleValue());
                    rate.setCellStyle(percent);
                    text(row, 8, String.join("; ", codes));
                    text(row, 9, String.join("; ", roots));
                    text(row, 10, record.path("actorName").asText(record.path("actorId").asText()));
                    text(row, 11, record.path("confirmedAt").asText());
                    text(row, 12, record.path("note").asText(""));
                }
            }
            sheet.createFreezePane(0, 1);
            sheet.setAutoFilter(new CellRangeAddress(0, index, 0, titles.size() - 1));
            var round = snapshot.path("round");
            String roundName = round.path("academicYear").asText() + " – " + round.path("semesterName").asText() + " – "
                    + round.path("name").asText();
            String[][] metadata = { { "Nội dung", "Giá trị" }, { "Mã danh sách", snapshot.path("code").asText() },
                    { "Đợt MGHP nguồn", roundName }, { "Người xuất", snapshot.path("actorName").asText() },
                    { "Thời điểm xuất", snapshot.path("exportedAt").asText() },
                    { "Số sinh viên / học kỳ", snapshot.path("records").size() + " / " + index },
                    { "Ý nghĩa tiền", "Học phí đã nộp; Tài chính xác định số truy lĩnh. Không phải xác nhận chi trả." },
                    { "Nguồn", "Snapshot xác nhận của chuyên viên. Diện nguồn không tự áp dụng cho mọi kỳ." },
                    { "Độ chính xác Excel",
                            "Tiền vượt 15 chữ số có nghĩa được ghi dạng text để giữ đúng dữ liệu nguồn." } };
            for (int i = 0; i < metadata.length; i++) {
                var row = info.createRow(i);
                for (int c = 0; c < 2; c++) {
                    text(row, c, metadata[i][c]);
                    if (i == 0)
                        row.getCell(c).setCellStyle(header);
                }
            }
            info.setColumnWidth(0, 28 * 256);
            info.setColumnWidth(1, 95 * 256);
            info.createFreezePane(0, 1);
            book.write(bytes);
            return bytes.toByteArray();
        }
        catch (IOException e) {
            throw new IllegalStateException("Cannot build backpay workbook", e);
        }
    }

    public static void text(Row row, int column, String value) {
        row.createCell(column, CellType.STRING).setCellValue(value);
    }

}

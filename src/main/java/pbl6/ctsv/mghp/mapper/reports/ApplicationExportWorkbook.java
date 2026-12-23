package pbl6.ctsv.mghp.mapper.reports;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.util.Objects;
import org.apache.poi.ss.usermodel.CellType;
import org.apache.poi.ss.usermodel.FillPatternType;
import org.apache.poi.ss.usermodel.IndexedColors;
import org.apache.poi.ss.usermodel.Row;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import pbl6.ctsv.mghp.dto.reports.ApplicationExport;

public final class ApplicationExportWorkbook {

    private ApplicationExportWorkbook() {
    }

    public static byte[] write(ApplicationExport.Data data) {
        try (var book = new XSSFWorkbook(); var bytes = new ByteArrayOutputStream()) {
            var sheet = book.createSheet("Danh sách hồ sơ");
            var meta = book.createSheet("Thông tin");
            var header = book.createCellStyle();
            var font = book.createFont();
            font.setBold(true);
            font.setColor(IndexedColors.WHITE.getIndex());
            header.setFont(font);
            header.setFillForegroundColor(IndexedColors.DARK_TEAL.getIndex());
            header.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            var percent = book.createCellStyle();
            percent.setDataFormat(book.createDataFormat().getFormat("0.#########%"));
            String[] titles = { "STT", "Mã hồ sơ", "MSSV", "Họ và tên", "Lớp", "Năm học", "Học kỳ", "Đợt xét",
                    "Diện MGHP", "Mức theo diện", "Trạng thái hồ sơ", "Công bố" };
            var heading = sheet.createRow(0);
            for (int i = 0; i < titles.length; i++) {
                text(heading, i, titles[i]);
                heading.getCell(i).setCellStyle(header);
                sheet.setColumnWidth(i, (i == 3 || i == 7 ? 36 : 23) * 256);
            }
            int index = 0;
            for (var item : data.rows()) {
                var row = sheet.createRow(++index);
                row.createCell(0).setCellValue(index);
                String[] fields = { item.applicationCode(), item.studentCode(), item.fullName(), item.classCode(),
                        item.academicYear(), item.semesterName(), item.roundName(), item.policyCode() };
                for (int i = 0; i < fields.length; i++)
                    text(row, i + 1, fields[i]);
                if (item.rate() != null) {
                    var rate = row.createCell(9);
                    rate.setCellValue(new BigDecimal(item.rate()).doubleValue());
                    rate.setCellStyle(percent);
                }
                text(row, 10, item.stateLabel());
                text(row, 11, item.published() ? "Đã công bố hưởng" : "Chưa công bố");
            }
            sheet.createFreezePane(0, 1);
            sheet.setAutoFilter(new CellRangeAddress(0, index, 0, titles.length - 1));
            var info = data.json(0, 1);
            String[][] facts = { { "Thông tin", "Giá trị" }, { "Thời điểm đọc", data.asOf() },
                    { "Mã đối chiếu dữ liệu", data.dataHash() },
                    { "Đợt xét (ID)",
                            data.filters().roundIds().isEmpty() ? "Tất cả" : data.filters().roundIds().toString() },
                    { "Học kỳ (ID)",
                            data.filters().semesterIds().isEmpty() ? "Tất cả"
                                    : data.filters().semesterIds().toString() },
                    { "Diện MGHP",
                            data.filters().policyCodes().isEmpty() ? "Tất cả"
                                    : String.join(", ", data.filters().policyCodes()) },
                    { "Trạng thái",
                            data.filters().states().isEmpty() ? "Tất cả" : String.join(", ",
                                    data.filters().states().stream().map(ApplicationExport.STATES::get).toList()) },
                    { "Số hồ sơ", String.valueOf(data.rows().size()) },
                    { "Số sinh viên", info.get("studentCount").toString() },
                    { "Số đợt", info.get("roundCount").toString() }, { "Lưu ý",
                            "Mức theo diện không thay kết quả được hưởng. Xuất danh sách không thay đổi công bố." } };
            for (int i = 0; i < facts.length; i++) {
                var row = meta.createRow(i);
                text(row, 0, facts[i][0]);
                text(row, 1, facts[i][1]);
                if (i == 0) {
                    row.getCell(0).setCellStyle(header);
                    row.getCell(1).setCellStyle(header);
                }
            }
            meta.setColumnWidth(0, 28 * 256);
            meta.setColumnWidth(1, 90 * 256);
            book.write(bytes);
            return bytes.toByteArray();
        }
        catch (IOException e) {
            throw new IllegalStateException("Cannot create application workbook", e);
        }
    }

    private static void text(Row row, int column, String value) {
        row.createCell(column, CellType.STRING).setCellValue(Objects.toString(value, ""));
    }

}

package pbl6.ctsv.shcn.kiennghi.excel;

import java.io.*;
import java.util.*;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.shcn.kiennghi.dto.KienNghiDtos.*;
import pbl6.ctsv.shcn.kiennghi.exception.KienNghiFailure;

public final class KienNghiExcelExporter {
    public static final List<String> HEADERS = List.of("TT", "Khoa đề xuất", "CNL / Lớp", "Loại đề xuất",
            "Nội dung đề xuất, kiến nghị", "Đơn vị liên quan giải đáp", "Ghi chú gộp");

    public byte[] export(List<Item> items) {
        if (TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("Excel generation must be outside SQL transaction");
        try (var workbook = new XSSFWorkbook(); var out = new ByteArrayOutputStream()) {
            var header = workbook.createCellStyle();
            var font = workbook.createFont();
            font.setBold(true);
            header.setFont(font);
            header.setFillForegroundColor(IndexedColors.LIGHT_CORNFLOWER_BLUE.getIndex());
            header.setFillPattern(FillPatternType.SOLID_FOREGROUND);
            header.setWrapText(true);
            var normal = workbook.createCellStyle();
            normal.setWrapText(true);
            normal.setVerticalAlignment(VerticalAlignment.TOP);
            var main = sheet(workbook, "Tong hop kien nghi", HEADERS, new int[] { 6, 30, 32, 24, 70, 44, 26 },
                    header);
            var trace = sheet(workbook, "Chi tiet kien nghi goc",
                    List.of("ID tổng hợp", "Khoa nguồn", "Lớp nguồn", "Nội dung gốc nguyên văn"),
                    new int[] { 18, 32, 30, 90 }, header);
            int index = 1, detail = 1;
            for (var item : items) {
                if ("DA_GOP".equals(item.trangThaiPhanLoai()))
                    continue;
                boolean merged = "TONG_HOP".equals(item.loaiBanGhi());
                line(main, index, normal, List.of(Integer.toString(index), join(item.nguon(), Source::tenKhoa),
                        join(item.nguon(), s -> s.tenLop() == null ? s.maLop() : s.tenLop()),
                        join(item.nguon(),
                                s -> "GVCN".equals(s.loaiNguoiDeXuat()) ? "Giảng viên" : "Sinh viên"),
                        item.noiDung(),
                        item.dsDonViLienQuan().stream().map(UnitName::ten).collect(Collectors.joining(", ")),
                        merged ? "Gộp " + item.nguon().size() + " kiến nghị (ID " + item.id() + ")" : ""));
                index++;
                if (merged)
                    for (var source : item.nguon())
                        line(trace, detail++, normal, List.of(item.id(), source.tenKhoa(),
                                source.tenLop() == null ? source.maLop() : source.tenLop(), source.noiDung()));
            }
            main.setAutoFilter(new CellRangeAddress(0, index - 1, 0, 6));
            trace.setAutoFilter(new CellRangeAddress(0, detail - 1, 0, 3));
            workbook.write(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw KienNghiFailure.unavailable();
        }
    }

    private static String join(List<Source> sources, Function<Source, String> value) {
        return sources.stream().map(value).filter(Objects::nonNull).distinct()
                .collect(Collectors.joining(", "));
    }

    private static Sheet sheet(XSSFWorkbook workbook, String name, List<String> headers, int[] widths,
            CellStyle style) {
        var sheet = workbook.createSheet(name);
        sheet.createFreezePane(0, 1);
        var row = sheet.createRow(0);
        row.setHeightInPoints(36);
        for (int i = 0; i < headers.size(); i++) {
            var cell = row.createCell(i, CellType.STRING);
            cell.setCellValue(headers.get(i));
            cell.setCellStyle(style);
            sheet.setColumnWidth(i, widths[i] * 256);
        }
        sheet.setRepeatingRows(new CellRangeAddress(0, 0, -1, -1));
        sheet.getPrintSetup().setLandscape(true);
        sheet.setFitToPage(true);
        return sheet;
    }

    private static void line(Sheet sheet, int index, CellStyle style, List<String> values) {
        if (index >= 1048576)
            throw new KienNghiFailure(409, "SHCN_EXCEL_VUOT_GIOI_HAN");
        var row = sheet.createRow(index);
        for (int i = 0; i < values.size(); i++) {
            if (values.get(i).length() > 32767)
                throw new KienNghiFailure(409, "SHCN_EXCEL_VUOT_GIOI_HAN");
            var cell = row.createCell(i, CellType.STRING);
            cell.setCellValue(values.get(i));
            cell.setCellStyle(style);
        }
    }
}

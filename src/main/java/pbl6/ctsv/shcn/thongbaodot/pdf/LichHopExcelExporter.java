package pbl6.ctsv.shcn.thongbaodot.pdf;

import java.io.*;
import java.util.*;
import org.apache.poi.ss.usermodel.*;
import org.apache.poi.ss.util.CellRangeAddress;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import pbl6.ctsv.shcn.thongbaodot.dto.ThongBaoDotDtos.*;

public class LichHopExcelExporter {
    public static final List<String> HEADERS = List.of("TT", "Lớp", "Chủ nhiệm lớp", "Tiết", "Ngày", "Phòng",
            "Ghi chú");

    public byte[] export(Schedule schedule) {
        ThongBaoPdfMerger.outsideTransaction();
        try (var wb = new XSSFWorkbook(); var out = new ByteArrayOutputStream()) {
            var sheet = wb.createSheet("Lịch SHCN");
            sheet.createFreezePane(0, 1);
            var bold = wb.createCellStyle();
            var font = wb.createFont();
            font.setBold(true);
            bold.setFont(font);
            var normal = wb.createCellStyle();
            normal.setWrapText(true);
            var head = sheet.createRow(0);
            for (int i = 0; i < 7; i++) {
                var c = head.createCell(i);
                c.setCellValue(HEADERS.get(i));
                c.setCellStyle(bold);
                sheet.setColumnWidth(i, new int[] { 6, 24, 32, 12, 16, 30, 32 }[i] * 256);
            }
            int r = 1, index = 0;
            String faculty = null;
            for (var row : schedule.rows()) {
                if (!row.maKhoa().equals(faculty)) {
                    faculty = row.maKhoa();
                    index = 0;
                    var cell = sheet.createRow(r).createCell(0);
                    cell.setCellValue(row.maKhoa() + " — " + row.tenKhoa());
                    cell.setCellStyle(bold);
                    sheet.addMergedRegion(new CellRangeAddress(r, r, 0, 6));
                    r++;
                }
                var line = sheet.createRow(r++);
                var cells = row.excelCells(++index);
                for (int i = 0; i < 7; i++) {
                    var cell = line.createCell(i);
                    cell.setCellValue(cells.get(i));
                    cell.setCellStyle(normal);
                }
            }
            sheet.setRepeatingRows(new CellRangeAddress(0, 0, -1, -1));
            sheet.getPrintSetup().setLandscape(true);
            sheet.setFitToPage(true);
            wb.write(out);
            return out.toByteArray();
        } catch (IOException e) {
            throw new IllegalStateException("Cannot export SHCN schedule", e);
        }
    }
}

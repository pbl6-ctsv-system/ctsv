package pbl6.ctsv.hocbong.kkht.hocphi;

import java.io.*;
import java.math.BigDecimal;
import java.util.*;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import pbl6.ctsv.hocbong.kkht.hocphi.nhapfile.*;
import static org.assertj.core.api.Assertions.*;

class HocPhiExcelParserTest {
    final HocPhiExcelParser parser=new HocPhiExcelParser();
    byte[] file(Object[][] rows) throws Exception {
        try(var book=new XSSFWorkbook();var output=new ByteArrayOutputStream()){
            var sheet=book.createSheet("Sheet1");
            var header=sheet.createRow(0);String[] names={"MaSinhVien","MaHocKy","HocPhiDaNop"};
            for(int i=0;i<3;i++)header.createCell(i).setCellValue(names[i]);
            for(int i=0;i<rows.length;i++){
                var row=sheet.createRow(i+1);
                for(int j=0;j<rows[i].length;j++){
                    Object value=rows[i][j];if(value==null)continue;var cell=row.createCell(j);
                    if(value instanceof Number n)cell.setCellValue(n.doubleValue());else cell.setCellValue(value.toString());
                    if(j==2&&value instanceof Number){var style=book.createCellStyle();style.setDataFormat(book.createDataFormat().getFormat("#,##0;-#,##0;\"-\""));cell.setCellStyle(style);}
                }
            }
            book.write(output);return output.toByteArray();
        }
    }
    @Test void keepsNumericAndTextIdentifiersAndNormalizesOnlySemester() throws Exception {
        var result=parser.doc(file(new Object[][]{{102230123,252,12500000},{"001234567","2510","123.1234567890"}}));
        assertThat(result.dong()).hasSize(2);assertThat(result.coLoi()).isFalse();
        assertThat(result.dong().getFirst().maSinhVien()).isEqualTo("102230123");
        // POI setCellValue(double) serializes this fixture's raw XML value as 252.0.
        assertThat(result.dong().getFirst().maHocKyGoc()).isEqualTo("252.0");assertThat(result.dong().getFirst().maHocKy()).isEqualTo("2520");
        assertThat(result.dong().getLast().maSinhVien()).isEqualTo("001234567");assertThat(result.dong().getLast().maHocKy()).isEqualTo("2510");
        assertThat(result.dong().getLast().hocPhiDaNop()).isEqualByComparingTo("123.1234567890");
        assertThat(result.sha256()).matches("[0-9a-f]{64}");
    }
    @Test void accountingZeroAndLiteralDashAreZeroButBlankStaysMissing() throws Exception {
        var result=parser.doc(file(new Object[][]{{"SV1",252,0},{"SV2",252,"-"},{"SV3",252,null}}));
        assertThat(result.dong().get(0).hocPhiDaNop()).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(result.dong().get(1).hocPhiDaNop()).isEqualByComparingTo(BigDecimal.ZERO);
        assertThat(result.dong().get(2).hocPhiDaNop()).isNull();
        assertThat(result.dong().get(2).loi()).anySatisfy(e->assertThat(e.ma()).isEqualTo("THIEU_HOC_PHI"));
        assertThatThrownBy(result::sangLoNguon).isInstanceOf(IllegalStateException.class);
    }
    @Test void doesNotEvaluateFormulaOrRoundUnsafeIdentifiers() throws Exception {
        byte[] bytes=file(new Object[][]{{1234567890123456L,252,10},{"SV2",252,10}});
        try(var book=new XSSFWorkbook(new ByteArrayInputStream(bytes));var output=new ByteArrayOutputStream()){
            book.getSheetAt(0).getRow(2).getCell(2).setCellFormula("1+2");book.write(output);
            var result=parser.doc(output.toByteArray());assertThat(result.coLoi()).isTrue();
            assertThat(result.dong().getFirst().loi()).anySatisfy(e->assertThat(e.ma()).isEqualTo("MA_SO_KHONG_CHINH_XAC"));
            assertThat(result.dong().getLast().loi()).anySatisfy(e->assertThat(e.ma()).isEqualTo("KHONG_NHAN_CONG_THUC"));
        }
    }
    @Test void retainsEveryDuplicateForCanonicalComparisonAndUsesActualBytesHash() throws Exception {
        byte[] bytes=file(new Object[][]{{"SV1",252,10},{"SV1",252,20}});
        var result=parser.doc(bytes);assertThat(result.dong()).hasSize(2);
        assertThat(result.sangLoNguon().dong()).extracting(r->r.dong()).containsExactly(2,3);
        assertThat(parser.doc(bytes)).isEqualTo(result);
        assertThatThrownBy(()->result.dong().clear()).isInstanceOf(UnsupportedOperationException.class);
    }
    @Test void rejectsWrongHeaderDamagedAndOversizedFiles() throws Exception {
        assertThatThrownBy(()->parser.doc(new byte[]{1,2,3})).isInstanceOf(HocPhiExcelDtos.FileFailure.class);
        assertThatThrownBy(()->parser.doc(new byte[8*1024*1024+1])).isInstanceOf(HocPhiExcelDtos.FileFailure.class);
        byte[] bytes=file(new Object[][]{{"SV",252,10}});
        try(var book=new XSSFWorkbook(new ByteArrayInputStream(bytes));var output=new ByteArrayOutputStream()){
            book.getSheetAt(0).getRow(0).getCell(1).setCellValue("Wrong");book.write(output);
            assertThatThrownBy(()->parser.doc(output.toByteArray())).isInstanceOf(HocPhiExcelDtos.FileFailure.class);
        }
    }
    @Test void preservesPaidAmountWithoutArithmeticAndRejectsNegativeOrInexactMoney() throws Exception {
        var result=parser.doc(file(new Object[][]{{"SV1",252,"100.1234567890"},{"SV2",252,"-1"},{"SV3",252,"1.00000000001"},{"SV4",252,"1,000"}}));
        assertThat(result.dong().getFirst().hocPhiDaNop()).isEqualByComparingTo("100.1234567890");
        assertThat(result.dong().subList(1,4)).allSatisfy(r->{assertThat(r.hocPhiDaNop()).isNull();assertThat(r.loi()).isNotEmpty();});
    }
    @Test void rejectsUntrustedStyleAndSharedStringReferencesAsFileErrors() throws Exception {
        var bytes=file(new Object[][]{{"SV",252,10}});
        for(String replacement:List.of("<c r=\"A2\" s=\"999999\"", "<c r=\"A2\" s=\"-1\"")){
            var changed=zipEdit(bytes,"xl/worksheets/sheet1.xml",s->s.replace("<c r=\"A2\"",replacement));
            assertThatThrownBy(()->parser.doc(changed)).isInstanceOf(HocPhiExcelDtos.FileFailure.class);
        }
        var changed=zipEdit(bytes,"xl/worksheets/sheet1.xml",s->s.replaceFirst("<v>3</v>","<v>999999</v>"));
        assertThatThrownBy(()->parser.doc(changed)).isInstanceOf(HocPhiExcelDtos.FileFailure.class);
    }
    @Test void blocksExternalXmlRelationshipsMacrosAndExpandedZipBeforeReadingCells() throws Exception {
        var bytes=file(new Object[][]{{"SV",252,10}});
        for(String xml:List.of("<?xml version=\"1.0\"?><!DOCTYPE x [<!ENTITY e SYSTEM \"file:///untrusted\">]><x>&e;</x>",
                "<Relationships><Relationship TargetMode=\"External\" Target=\"https://example.invalid/a\"/></Relationships>")){
            var changed=zipEdit(bytes,"xl/worksheets/sheet1.xml",s->xml);
            assertThatThrownBy(()->parser.doc(changed)).isInstanceOf(HocPhiExcelDtos.FileFailure.class);
        }
        var macro=zipEdit(bytes,"[Content_Types].xml",s->s.replace("spreadsheetml.sheet.main+xml","ms-excel.sheet.macroEnabled.main+xml"));
        assertThatThrownBy(()->parser.doc(macro)).isInstanceOf(HocPhiExcelDtos.FileFailure.class);
        var expanded=zipEdit(bytes,"xl/worksheets/sheet1.xml",s->" ".repeat(16*1024*1024+1));
        assertThat(expanded.length).isLessThan(8*1024*1024);
        assertThatThrownBy(()->parser.doc(expanded)).isInstanceOf(HocPhiExcelDtos.FileFailure.class);
    }
    @Test void rejectsExtraSheetsDatesBooleansAndOverflowWithoutCoercion() throws Exception {
        var bytes=file(new Object[][]{{"SV1",252,10},{"SV2",252,10}});
        try(var book=new XSSFWorkbook(new ByteArrayInputStream(bytes));var output=new ByteArrayOutputStream()){
            var cell=book.getSheetAt(0).getRow(1).getCell(2);var style=book.createCellStyle();style.setDataFormat((short)14);cell.setCellStyle(style);
            book.getSheetAt(0).getRow(2).getCell(2).setCellValue(true);book.write(output);
            assertThat(parser.doc(output.toByteArray()).dong()).allSatisfy(r->assertThat(r.loi()).isNotEmpty());
            book.createSheet("Other");output.reset();book.write(output);
            assertThatThrownBy(()->parser.doc(output.toByteArray())).isInstanceOf(HocPhiExcelDtos.FileFailure.class);
        }
        var exponent=zipEdit(bytes,"xl/worksheets/sheet1.xml",s->s.replace("<v>252.0</v>","<v>1E+2147483647</v>"));
        assertThat(parser.doc(exponent).dong()).allSatisfy(r->assertThat(r.maHocKy()).isNull());
    }
    @Test void parsedPreviewUsesExplicitMssvAndSemesterMappingsAndKeepsAllStudents() throws Exception {
        var parsed=parser.doc(file(new Object[][]{{"00123",252,0},{"00123",252,10},{"OTHER",251,20}}));
        var context=new pbl6.ctsv.hocbong.kkht.hocphi.dto.HocPhiDtos.NguCanh(10,"\"round-tag\"",1,20,30,"membership",
            List.of(new pbl6.ctsv.hocbong.kkht.hocphi.dto.HocPhiDtos.SinhVien(100,"00123",200),new pbl6.ctsv.hocbong.kkht.hocphi.dto.HocPhiDtos.SinhVien(101,"NULL-GPA",200)));
        var result=new pbl6.ctsv.hocbong.kkht.hocphi.service.DoiChieuHocPhiService(new com.fasterxml.jackson.databind.ObjectMapper())
            .doiChieu(context,parsed.sangLoNguon(),Map.of("00123",100L,"OTHER",999L),Map.of("2520",30L,"2510",31L));
        assertThat(result.dong()).hasSize(3);
        assertThat(result.dong().getFirst().sinhVienId()).isEqualTo(100);
        assertThat(result.dong().subList(0,2)).allSatisfy(r->assertThat(r.loi()).contains(pbl6.ctsv.hocbong.kkht.hocphi.dto.HocPhiDtos.LoiDoiChieu.TRUNG_SINH_VIEN_HOC_KY));
        assertThat(result.sinhVienThieuHocPhi()).containsExactly(100L,101L);
        assertThat(result.dong().getLast().loi()).contains(pbl6.ctsv.hocbong.kkht.hocphi.dto.HocPhiDtos.LoiDoiChieu.SINH_VIEN_NGOAI_PHAM_VI,pbl6.ctsv.hocbong.kkht.hocphi.dto.HocPhiDtos.LoiDoiChieu.HOC_KY_KHAC_NGU_CANH);
    }
    @Test void malformedMoneyExponentIsReportedWithoutCrashingParser() throws Exception {
        var bytes=zipEdit(file(new Object[][]{{"SV",252,10}}),"xl/worksheets/sheet1.xml",s->s.replace("<v>10.0</v>","<v>1000E+2147483647</v>"));
        var result=parser.doc(bytes);
        assertThat(result.dong().getFirst().hocPhiDaNop()).isNull();assertThat(result.dong().getFirst().loi()).extracting(HocPhiExcelDtos.Loi::ma).contains("HOC_PHI_KHONG_HOP_LE");
    }
    @Test void forgedSharedStringCountsCannotBypassBoundsOrEscapeAsInternalExceptions() throws Exception {
        var bytes=file(new Object[][]{{"SV",252,10}});
        var forged=zipEdit(zipEdit(bytes,"xl/sharedStrings.xml",s->s.replace("uniqueCount=\"4\"","uniqueCount=\"999\"")),"xl/worksheets/sheet1.xml",s->s.replace("<v>3</v>","<v>42</v>"));
        assertThatThrownBy(()->parser.doc(forged)).isInstanceOf(HocPhiExcelDtos.FileFailure.class);
        var crowded=zipEdit(bytes,"xl/sharedStrings.xml",s->"<sst xmlns=\"http://schemas.openxmlformats.org/spreadsheetml/2006/main\" count=\"1\" uniqueCount=\"1\">"+"<si><t>x</t></si>".repeat(60004)+"</sst>");
        assertThatThrownBy(()->parser.doc(crowded)).isInstanceOfSatisfying(HocPhiExcelDtos.FileFailure.class,e->assertThat(e.code()).isEqualTo("XLSX_XML_LIMIT"));
    }
    byte[] zipEdit(byte[] bytes,String path,java.util.function.UnaryOperator<String> change) throws Exception {
        var output=new ByteArrayOutputStream();
        try(var zip=new java.util.zip.ZipInputStream(new ByteArrayInputStream(bytes));var target=new java.util.zip.ZipOutputStream(output)){
            java.util.zip.ZipEntry entry;
            while((entry=zip.getNextEntry())!=null){var data=zip.readAllBytes();target.putNextEntry(new java.util.zip.ZipEntry(entry.getName()));
                target.write(path.equals(entry.getName())?change.apply(new String(data,java.nio.charset.StandardCharsets.UTF_8)).getBytes(java.nio.charset.StandardCharsets.UTF_8):data);target.closeEntry();}
        }return output.toByteArray();
    }
}

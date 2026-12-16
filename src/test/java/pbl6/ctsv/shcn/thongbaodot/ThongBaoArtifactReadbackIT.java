package pbl6.ctsv.shcn.thongbaodot;

import java.io.*;
import java.nio.file.*;
import java.time.format.DateTimeFormatter;
import java.util.*;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SimpleDriverDataSource;
import static org.assertj.core.api.Assertions.*;

/** Read-only DB/export reconciliation after the guarded HTTP acceptance run. No login, upload or replay. */
@EnabledIf("enabled")
class ThongBaoArtifactReadbackIT {
 static boolean enabled(){return Boolean.getBoolean("shcn.cv08.readback.dev.enabled");}
 @Test void CV08_ARTIFACT_01_allSevenExcelCellsAndPdfLabelsMatchCurrentSqlSchedule()throws Exception{
  String port=System.getenv("P00_SQL_PORT");if(port==null||!port.matches("[1-9][0-9]{0,4}"))throw new IllegalStateException("Verified DEV port required");
  var props=new Properties();props.setProperty("integratedSecurity","true");props.setProperty("encrypt","true");props.setProperty("trustServerCertificate","true");var ds=new SimpleDriverDataSource(new com.microsoft.sqlserver.jdbc.SQLServerDriver(),"jdbc:sqlserver://localhost:"+port+";databaseName=ctsv_dev;loginTimeout=5;socketTimeout=30000",props);var jdbc=new JdbcTemplate(ds);
  assertThat(jdbc.queryForObject("SELECT CASE WHEN DB_NAME()='ctsv_dev' AND CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName'))='DEV2022' AND owner_sid=SUSER_SID() AND compatibility_level=160 AND collation_name='Vietnamese_100_CI_AS_SC' AND EXISTS(SELECT 1 FROM sys.extended_properties WHERE class=0 AND name=N'ctsv_dev_owner' AND CONVERT(nvarchar(128),value)=N'ctsv-local-dev-v1') THEN 1 ELSE 0 END FROM sys.databases WHERE database_id=DB_ID()",Integer.class)).isEqualTo(1);
  var expected=new LinkedHashMap<String,List<String>>();var facultyCounts=new HashMap<String,Integer>();var facultyLabels=new LinkedHashSet<String>();
  jdbc.query("""
   SELECT l.ma_khoa,f.ten,l.ma_lop,g.ho_ten,l.hinh_thuc,l.ngay_hop,l.tiet_dau,l.tiet_cuoi,l.ma_phong,d.tiet_uu_tien_dau,d.tiet_uu_tien_cuoi
   FROM shcn.shcn_lich_hop_lop l JOIN shcn.shcn_dot_sinh_hoat d ON d.id=l.ma_dot
   JOIN dbo.he_thong_ngoai s ON s.ma=N'DEV-SIS-SYNC' AND s.dang_hoat_dong=1
   JOIN dbo.don_vi f ON f.he_thong_nguon_id=s.id AND f.ma=l.ma_khoa
   JOIN dbo.can_bo g ON g.he_thong_nguon_id=s.id AND g.ma_cb=l.ma_giao_vien
   WHERE l.ma_dot=3 AND l.trang_thai_xep_lich='DA_XEP_LICH' ORDER BY l.ma_khoa,l.ma_lop
   """,r->{String faculty=r.getString(1);int number=facultyCounts.merge(faculty,1,Integer::sum);facultyLabels.add(faculty+" — "+r.getString(2));var cells=List.of(Integer.toString(number),r.getString(3),r.getString(4),r.getInt(7)+"-"+r.getInt(8),r.getDate(6).toLocalDate().format(DateTimeFormatter.ofPattern("dd/MM/yyyy")),"ONLINE".equals(r.getString(5))?"Ms Teams":r.getString(9),("ONLINE".equals(r.getString(5))?"Online":"")+(r.getInt(7)!=r.getInt(10)||r.getInt(8)!=r.getInt(11)?("ONLINE".equals(r.getString(5))?"; ":"")+"Ngoài tiết ưu tiên":""));assertThat(expected.put(r.getString(3),cells)).isNull();});
  assertThat(expected).hasSize(3);var directory=Path.of("target/shcn-cv08");var found=new LinkedHashSet<String>();var groups=new LinkedHashSet<String>();
  try(var wb=new XSSFWorkbook(Files.newInputStream(directory.resolve("schedule-dev.xlsx")))){var sheet=wb.getSheetAt(0);assertThat(sheet.getRow(0).getLastCellNum()).isEqualTo((short)7);for(var row:sheet){if(row.getRowNum()==0)continue;if(row.getCell(1)==null){groups.add(row.getCell(0).getStringCellValue());continue;}String cls=row.getCell(1).getStringCellValue();assertThat(found.add(cls)).isTrue();var cells=new ArrayList<String>();for(int i=0;i<7;i++)cells.add(row.getCell(i).getStringCellValue());assertThat(cells).as("Seven cells for "+cls).isEqualTo(expected.get(cls));}}
  assertThat(found).containsExactlyElementsOf(expected.keySet());assertThat(groups).containsExactlyElementsOf(facultyLabels);
  try(var pdf=Loader.loadPDF(Files.readAllBytes(directory.resolve("merged-dev.pdf")))){var text=new PDFTextStripper().getText(pdf).replaceAll("\\s+"," ");for(var cells:expected.values())assertThat(text).contains(cells.get(1),cells.get(2),cells.get(4),cells.get(5));var first=new PDFTextStripper();first.setStartPage(1);first.setEndPage(2);assertThat(first.getText(pdf)).contains("SYNTHETIC SHCN-CV-08").doesNotContain("LỊCH SINH HOẠT LỚP CHỦ NHIỆM");assertThat(pdf.getNumberOfPages()).isGreaterThan(2);}
  var snapshot=new org.springframework.transaction.support.TransactionTemplate(new org.springframework.jdbc.datasource.DataSourceTransactionManager(ds)).execute(s->new pbl6.ctsv.shcn.thongbaodot.reference.JdbcThongBaoDotReference(jdbc,"DEV-SIS-SYNC").schedule(3));
  var mapper=new com.fasterxml.jackson.databind.ObjectMapper().findAndRegisterModules().disable(com.fasterxml.jackson.databind.SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
  String hash=pbl6.ctsv.shared.ca.CaPdfPreflight.sha256(mapper.writeValueAsBytes(snapshot));
  assertThat(jdbc.queryForObject("SELECT TOP(1) p.sha256_tap_du_lieu FROM shcn.shcn_thong_bao_dot t JOIN dbo.van_ban v ON CONVERT(varchar(36),v.ma_van_ban)=t.ma_ho_so_tai_lieu JOIN dbo.phien_ban_van_ban p ON p.van_ban_id=v.id WHERE t.id=19 ORDER BY p.so_phien_ban DESC",String.class)).isEqualTo(hash);
  byte[] sourcePdf;try(var old=Loader.loadPDF(Files.readAllBytes(directory.resolve("merged-dev.pdf")));var first=new org.apache.pdfbox.pdmodel.PDDocument();var out=new ByteArrayOutputStream()){for(int p=0;p<2;p++)first.importPage(old.getPage(p));first.save(out);sourcePdf=out.toByteArray();}
  var corrected=new pbl6.ctsv.shcn.thongbaodot.pdf.ThongBaoPdfMerger().merge(sourcePdf,new pbl6.ctsv.shcn.thongbaodot.pdf.PhuLucLichPdfGenerator().render(snapshot));Files.write(directory.resolve("merged-current-layout.pdf"),corrected.bytes());
  try(var document=Loader.loadPDF(corrected.bytes())){javax.imageio.ImageIO.write(new org.apache.pdfbox.rendering.PDFRenderer(document).renderImageWithDPI(2,110),"png",directory.resolve("appendix-current-layout.png").toFile());}
  Files.writeString(directory.resolve("artifact-readback.json"),"{\"database\":\"DEV2022/ctsv_dev\",\"rows\":3,\"cellsMatched\":21,\"facultyGroupsMatched\":true,\"pdfLabelsAndOrderMatched\":true,\"writes\":0}");
 }
}

package pbl6.ctsv.shcn.thongbaodot;

import com.fasterxml.jackson.databind.*;
import java.io.*;
import java.net.http.HttpClient;
import java.nio.file.*;
import java.security.KeyStore;
import java.util.*;
import javax.net.ssl.*;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.*;
import org.apache.pdfbox.pdmodel.common.PDRectangle;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.*;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.shared.ca.CaPdfPreflight;
import pbl6.ctsv.shcn.dotsinhhoat.dto.MauDtos.HanhChinh;
import pbl6.ctsv.shcn.dotsinhhoat.validation.MauRequests;
import pbl6.ctsv.shcn.thongbaodot.dto.ThongBaoDotDtos.Schedule;
import pbl6.ctsv.shcn.thongbaodot.reference.JdbcThongBaoDotReference;
import pbl6.ctsv.shcn.thongbaodot.pdf.*;
import static org.assertj.core.api.Assertions.*;

/** Updated CV-08: REAL SQL/HTTPS/Auth/Cloudinary reads, no business writes, no replay of submitted notice 19. */
@EnabledIf("enabled")
class ThongBaoAppendixRevisionIT {
    static boolean enabled(){return Boolean.getBoolean("shcn.cv08.revision.dev.enabled");}
    record Snapshot(Schedule schedule,HanhChinh administrative){}

    @Test void CV08_REV_DEV_01_portraitArtifactsAndExcelHttpMatchSqlWithoutChangingSealedNotice()throws Exception {
        String port=System.getenv("P00_SQL_PORT");if(port==null||!port.matches("[1-9][0-9]{0,4}"))throw new IllegalStateException("Verified DEV2022 port required");
        var props=new Properties();props.setProperty("integratedSecurity","true");props.setProperty("encrypt","true");props.setProperty("trustServerCertificate","true");
        var ds=new SimpleDriverDataSource(new com.microsoft.sqlserver.jdbc.SQLServerDriver(),"jdbc:sqlserver://localhost:"+port+";databaseName=ctsv_dev;loginTimeout=5;socketTimeout=30000",props);
        var jdbc=new JdbcTemplate(ds);var json=new ObjectMapper().findAndRegisterModules().disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);
        assertThat(jdbc.queryForObject("SELECT CASE WHEN DB_NAME()='ctsv_dev' AND CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName'))='DEV2022' AND owner_sid=SUSER_SID() AND compatibility_level=160 AND collation_name='Vietnamese_100_CI_AS_SC' AND EXISTS(SELECT 1 FROM sys.extended_properties WHERE class=0 AND name=N'ctsv_dev_owner' AND CONVERT(nvarchar(128),value)=N'ctsv-local-dev-v1') THEN 1 ELSE 0 END FROM sys.databases WHERE database_id=DB_ID()",Integer.class)).isEqualTo(1);
        var flyway=org.flywaydb.core.Flyway.configure().dataSource(ds).cleanDisabled(true).load();flyway.validate();assertThat(flyway.info().pending()).isEmpty();assertThat(flyway.info().current().getVersion().getVersion()).isEqualTo("81");
        var before=sealed(jdbc);assertThat(before).containsEntry("notice_id",19L).containsEntry("file_id",18L).containsEntry("request_state","prepared");
        var snapshot=new TransactionTemplate(new DataSourceTransactionManager(ds)).execute(s->{
            Schedule schedule=new JdbcThongBaoDotReference(jdbc,"DEV-SIS-SYNC").schedule(3);
            String raw=jdbc.queryForObject("SELECT cau_hinh_hanh_chinh FROM shcn.shcn_mau_bien_ban WITH(HOLDLOCK) WHERE ma_dot=3",String.class);
            try{return new Snapshot(schedule,raw==null?HanhChinh.defaults():new MauRequests().administrative(json.readTree(raw)));}catch(IOException e){throw new UncheckedIOException(e);}
        });
        assertThat(snapshot.schedule().rows()).hasSize(3);
        assertThat(CaPdfPreflight.sha256(json.writeValueAsBytes(snapshot.schedule()))).isEqualTo(before.get("dataset_hash"));

        var http=new ThongBaoDotHttpIT();http.jdbc=jdbc;http.dot=3;http.base=System.getenv("SHCN_CV08_DEV_BASE");http.origin=System.getenv("SHCN_CV08_DEV_ORIGIN");
        assertThat(http.base).isEqualTo("https://127.0.0.1:8443");assertThat(http.origin).isEqualTo("https://127.0.0.1:5173");
        var trust=KeyStore.getInstance(KeyStore.getDefaultType());trust.load(null,null);
        try(var in=Files.newInputStream(Path.of(Objects.requireNonNull(System.getenv("SHCN_CV08_DEV_CERT"))))){trust.setCertificateEntry("dev",java.security.cert.CertificateFactory.getInstance("X.509").generateCertificate(in));}
        var factory=TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());factory.init(trust);var tls=SSLContext.getInstance("TLS");tls.init(null,factory.getTrustManagers(),null);http.client=HttpClient.newBuilder().sslContext(tls).build();
        String cv=http.login("dev.chuyenvien"),student=http.login("dev.shcn.sinhvien");
        String route="/api/shcn/dot-sinh-hoat/3/lich-hop/xuat-excel";
        http.error(http.send("GET",route,student,null,null,Map.of()),403,"FORBIDDEN");
        var listing=http.send("GET",http.path(),cv,null,null,Map.of());http.expect(listing,200);
        assertThat(http.tree(listing).path("hienHanh").path("duLieuLichDaThayDoi").asBoolean()).isFalse();
        var excel=http.send("GET",route,cv,null,null,Map.of());http.expect(excel,200);
        assertThat(excel.headers().firstValue("Content-Type").orElse("")).contains("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet");
        var expected=new LinkedHashMap<String,List<String>>();var counters=new HashMap<String,Integer>();
        for(var row:snapshot.schedule().rows()){
            String note="ONLINE".equals(row.hinhThuc())?"Online":"";if(row.ngoaiTietUuTien())note+=(note.isEmpty()?"":"; ")+"Ngoài tiết ưu tiên";
            expected.put(row.maLop(),List.of(Integer.toString(counters.merge(row.maKhoa(),1,Integer::sum)),row.maLop(),row.hoTenGvcn(),row.tietDau()+"-"+row.tietCuoi(),row.ngayHop().format(java.time.format.DateTimeFormatter.ofPattern("dd/MM/yyyy")),"ONLINE".equals(row.hinhThuc())?"Ms Teams":row.maPhong(),note));
        }
        try(var book=new XSSFWorkbook(new ByteArrayInputStream(excel.body()))){var found=new LinkedHashSet<String>();for(var row:book.getSheetAt(0)){if(row.getRowNum()==0||row.getCell(1)==null)continue;String cls=row.getCell(1).getStringCellValue();assertThat(found.add(cls)).isTrue();var values=new ArrayList<String>();for(int i=0;i<7;i++)values.add(row.getCell(i).getStringCellValue());assertThat(values).isEqualTo(expected.get(cls));}assertThat(found).containsExactlyElementsOf(expected.keySet());}

        var stored=http.send("GET","/api/ctsv/tep/18/noi-dung",cv,null,null,Map.of());http.expect(stored,200);
        assertThat(CaPdfPreflight.sha256(stored.body())).isEqualTo(jdbc.queryForObject("SELECT sha256 FROM dbo.tep_dinh_kem WHERE id=18",String.class));
        byte[] original;try(var old=Loader.loadPDF(stored.body());var first=new PDDocument();var out=new ByteArrayOutputStream()){first.importPage(old.getPage(0));first.importPage(old.getPage(1));first.save(out);original=out.toByteArray();}
        var appendix=new PhuLucLichPdfGenerator().render(snapshot.schedule(),snapshot.administrative());
        var merged=new ThongBaoPdfMerger().merge(original,appendix);assertThat(merged.noticePages()).isEqualTo(2);
        var directory=Path.of("target/shcn-cv08-update");Files.createDirectories(directory);Files.write(directory.resolve("merged-portrait.pdf"),merged.bytes());Files.write(directory.resolve("schedule-http.xlsx"),excel.body());
        try(var pdf=Loader.loadPDF(merged.bytes())){
            // The old synthetic upload uses Letter. Preserve uploaded geometry; only the generated appendix is A4.
            try(var source=Loader.loadPDF(stored.body())){for(int p=0;p<2;p++){assertThat(pdf.getPage(p).getMediaBox().getCOSArray().toFloatArray()).isEqualTo(source.getPage(p).getMediaBox().getCOSArray().toFloatArray());assertThat(pdf.getPage(p).getRotation()).isEqualTo(source.getPage(p).getRotation());}}
            for(int p=2;p<pdf.getNumberOfPages();p++){var page=pdf.getPage(p);assertThat(page.getMediaBox().getWidth()).isEqualTo(PDRectangle.A4.getWidth());assertThat(page.getMediaBox().getHeight()).isEqualTo(PDRectangle.A4.getHeight());}
            var text=new PDFTextStripper();text.setStartPage(3);String content=text.getText(pdf).replaceAll("\\s+"," ");
            assertThat(content).contains("ĐẠI HỌC ĐÀ NẴNG","CỘNG HÒA XÃ HỘI CHỦ NGHĨA VIỆT NAM","LỊCH SINH HOẠT LỚP CHỦ NHIỆM","Kèm theo thông báo số","I. ","II. ").doesNotContain("Ngoài tiết ưu tiên");
            for(var row:snapshot.schedule().rows())assertThat(content).contains(row.maLop(),row.hoTenGvcn()).doesNotContain(row.maKhoa());
            javax.imageio.ImageIO.write(new org.apache.pdfbox.rendering.PDFRenderer(pdf).renderImageWithDPI(2,110),"png",directory.resolve("appendix-portrait.png").toFile());
        }
        assertThat(sealed(jdbc)).isEqualTo(before);
        Files.writeString(directory.resolve("readback.json"),json.writerWithDefaultPrettyPrinter().writeValueAsString(Map.of("database","DEV2022/ctsv_dev","http","REAL","storageRead","REAL Cloudinary","scheduleRows",3,"excelCellsMatched",21,"sealedNoticePreserved",true,"businessWrites",0,"newPdfStored",false,"datasetHash",before.get("dataset_hash"))));
    }

    private static Map<String,Object> sealed(JdbcTemplate jdbc){return jdbc.queryForMap("""
        SELECT n.id notice_id,CONVERT(varchar(18),n.phien_ban_ghi,1) notice_version,n.trang_thai notice_state,CONVERT(varchar(18),d.phien_ban_ghi,1) round_version,
            p.id document_version,p.tep_goc_id file_id,CONVERT(nvarchar(40),p.thoi_diem_chot,127) sealed_at,p.sha256_tap_du_lieu dataset_hash,q.id request_id,q.trang_thai request_state
        FROM shcn.shcn_thong_bao_dot n JOIN shcn.shcn_dot_sinh_hoat d ON d.id=n.ma_dot
        JOIN dbo.van_ban v ON CONVERT(varchar(36),v.ma_van_ban)=n.ma_ho_so_tai_lieu
        JOIN dbo.phien_ban_van_ban p ON p.van_ban_id=v.id AND p.thoi_diem_chot IS NOT NULL
        JOIN dbo.yeu_cau_ky q ON q.phien_ban_van_ban_id=p.id AND q.phien_ban_adapter=N'ctsv-shcn-pp-tb-v1'
        WHERE n.id=19 AND n.ma_dot=3
        """);}
}

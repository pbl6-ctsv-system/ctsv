package pbl6.ctsv.shcn.thongbaodot;

import com.fasterxml.jackson.databind.*;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.io.*;
import java.net.URI;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.KeyStore;
import java.time.Duration;
import java.util.*;
import javax.net.ssl.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIf;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SimpleDriverDataSource;
import org.apache.pdfbox.Loader;
import org.apache.pdfbox.pdmodel.*;
import org.apache.pdfbox.pdmodel.font.PDType0Font;
import org.apache.pdfbox.text.PDFTextStripper;
import org.apache.poi.xssf.usermodel.XSSFWorkbook;
import static org.assertj.core.api.Assertions.*;

/** Owner-authorized, non-resetting DEV acceptance through the existing launcher.
 * REAL HTTPS/Auth/SQL/ManagedFiles/Cloudinary; CA is not called. Leaves the submitted sample for PP-03.
 * Never silently replays an uncertain upload/submission. Guard requires a fresh round or an explicitly inspected matching draft.
 */
@EnabledIf("enabled")
class ThongBaoDotHttpIT {
 static boolean enabled(){return Boolean.getBoolean("shcn.cv08.dev.enabled");}
 final ObjectMapper json=new ObjectMapper();HttpClient client;JdbcTemplate jdbc;String base,origin;long dot;
 final Map<String,String> sessions=new HashMap<>();
 @BeforeEach void setup()throws Exception{
  String port=System.getenv("P00_SQL_PORT");if(port==null||!port.matches("[1-9][0-9]{0,4}"))throw new IllegalStateException("Verified DEV2022 port required");
  var props=new Properties();props.setProperty("integratedSecurity","true");props.setProperty("encrypt","true");props.setProperty("trustServerCertificate","true");
  var ds=new SimpleDriverDataSource(new com.microsoft.sqlserver.jdbc.SQLServerDriver(),"jdbc:sqlserver://localhost:"+port+";databaseName=ctsv_dev;loginTimeout=5;socketTimeout=30000",props);jdbc=new JdbcTemplate(ds);
  var meta=jdbc.queryForMap("SELECT DB_NAME() dbname,CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName')) instance_name,CASE WHEN owner_sid=SUSER_SID() THEN 1 ELSE 0 END owned,compatibility_level,collation_name,(SELECT CONVERT(nvarchar(128),value) FROM sys.extended_properties WHERE class=0 AND name=N'ctsv_dev_owner') marker FROM sys.databases WHERE database_id=DB_ID()");
  assertThat(meta).containsEntry("dbname","ctsv_dev").containsEntry("instance_name","DEV2022").containsEntry("owned",1).containsEntry("collation_name","Vietnamese_100_CI_AS_SC").containsEntry("marker","ctsv-local-dev-v1");
  org.flywaydb.core.Flyway.configure().dataSource(ds).cleanDisabled(true).load().validate();assertThat(jdbc.queryForObject("SELECT MAX(CONVERT(int,version)) FROM dbo.flyway_schema_history WHERE success=1",Integer.class)).isEqualTo(81);
  for(String ledger:List.of("shcn_dev_phase2_account_dev_loptruong","shcn_dev_phase2_account_dev_shcn_sinhvien","shcn_dev_phase2_account_dev_thukykhoa","shcn_dev_scheduling_2610_v1"))assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM sys.extended_properties WHERE class=0 AND name=?",Integer.class,ledger)).isEqualTo(1);
  base=System.getenv("SHCN_CV08_DEV_BASE");origin=System.getenv("SHCN_CV08_DEV_ORIGIN");if(!"https://127.0.0.1:8443".equals(base)||!"https://127.0.0.1:5173".equals(origin))throw new IllegalStateException("Exact existing DEV HTTPS endpoints required");
  dot=Long.parseLong(Objects.requireNonNull(System.getenv("SHCN_CV08_DEV_ROUND")));assertThat(dot).isEqualTo(3);
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM shcn.shcn_dot_sinh_hoat WHERE id=? AND ma_hoc_ky='2610' AND trang_thai='NHAP'",Integer.class,dot)).isEqualTo(1);
  String resume=System.getenv("SHCN_CV08_DEV_RESUME_NOTICE");int count=jdbc.queryForObject("SELECT COUNT(*) FROM shcn.shcn_thong_bao_dot WHERE ma_dot=?",Integer.class,dot);
  if(resume==null)assertThat(count).as("Read state/ledger before replay; this flow must start with no notice").isZero();
  else{if(!resume.matches("[1-9][0-9]*"))throw new IllegalStateException("Exact inspected synthetic notice ID required");assertThat(count).isEqualTo(1);assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM shcn.shcn_thong_bao_dot n JOIN dbo.TaiKhoan a ON CONVERT(varchar(36),a.ID)=n.ma_nguoi_tao WHERE n.id=? AND n.ma_dot=? AND n.phien_ban=1 AND n.trang_thai='NHAP' AND a.TenDangNhap=N'dev.chuyenvien'",Integer.class,Long.parseLong(resume),dot)).isEqualTo(1);}
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM shcn.shcn_lich_hop_lop WHERE ma_dot=? AND(ma_lop NOT LIKE 'DEV-SHCN-%' OR trang_thai_xep_lich<>'DA_XEP_LICH')",Integer.class,dot)).isZero();
  var trust=KeyStore.getInstance(KeyStore.getDefaultType());trust.load(null,null);try(var input=Files.newInputStream(Path.of(Objects.requireNonNull(System.getenv("SHCN_CV08_DEV_CERT"))))){trust.setCertificateEntry("dev",java.security.cert.CertificateFactory.getInstance("X.509").generateCertificate(input));}
  var factory=TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());factory.init(trust);var tls=SSLContext.getInstance("TLS");tls.init(null,factory.getTrustManagers(),null);client=HttpClient.newBuilder().sslContext(tls).connectTimeout(Duration.ofSeconds(10)).build();
 }
 String login(String username)throws Exception{
  if(sessions.containsKey(username))return sessions.get(username);String variable=switch(username){case "dev.chuyenvien"->"SHCN_CV08_DEV_CV_PASSWORD";case "dev.phophong"->"SHCN_CV08_DEV_PP_PASSWORD";default->"SHCN_CV08_DEV_PASSWORD";};String password=Objects.requireNonNull(System.getenv(variable));
  var response=send("POST","/api/xac-thuc/dang-nhap",null,"application/json",json.writeValueAsBytes(Map.of("username",username,"password",password)),Map.of());assertThat(response.statusCode()).as("Login "+username+"; credentials omitted").isEqualTo(200);String token=tree(response).path("accessToken").asText();assertThat(token).isNotBlank();sessions.put(username,token);return token;
 }
 HttpResponse<byte[]> send(String method,String path,String token,String media,byte[] body,Map<String,String> headers)throws Exception{
  var r=HttpRequest.newBuilder(URI.create(base+path)).timeout(Duration.ofSeconds(90)).header("Origin",origin).header("X-CSRF-Protection","1");if(token!=null)r.header("Authorization","Bearer "+token);if(media!=null)r.header("Content-Type",media);headers.forEach(r::header);return client.send(r.method(method,body==null?HttpRequest.BodyPublishers.noBody():HttpRequest.BodyPublishers.ofByteArray(body)).build(),HttpResponse.BodyHandlers.ofByteArray());
 }
 JsonNode tree(HttpResponse<byte[]> response)throws Exception{return json.readTree(response.body());}
 void expect(HttpResponse<byte[]> response,int status){assertThat(response.statusCode()).as("HTTP status; body omitted to protect credentials").isEqualTo(status);}
 void error(HttpResponse<byte[]> response,int status,String code)throws Exception{expect(response,status);assertThat(tree(response).path("code").asText()).isEqualTo(code);assertThat(response.headers().firstValue("Content-Type").orElse("")).contains("application/problem+json");}
 HttpResponse<byte[]> multipart(String token,byte[] pdf)throws Exception{String boundary="cv08-"+UUID.randomUUID();var out=new ByteArrayOutputStream();out.write(("--"+boundary+"\r\nContent-Disposition: form-data; name=\"file\"; filename=\"synthetic-cv08.pdf\"\r\nContent-Type: application/pdf\r\n\r\n").getBytes(StandardCharsets.US_ASCII));out.write(pdf);out.write(("\r\n--"+boundary+"--\r\n").getBytes(StandardCharsets.US_ASCII));return send("POST",path(),token,"multipart/form-data; boundary="+boundary,out.toByteArray(),Map.of());}
 String path(){return "/api/shcn/dot-sinh-hoat/"+dot+"/thong-bao";}
 HttpResponse<byte[]> submit(String token,JsonNode notice,boolean preview,String version)throws Exception{return send("POST",path()+"/"+notice.path("id").asText()+"/trinh-pho-phong",token,"application/json",json.writeValueAsBytes(Map.of("version",version,"daXemTruocPdf",preview)),Map.of());}
 byte[] sample()throws Exception{
  try(var d=new PDDocument();var out=new ByteArrayOutputStream()){
   var font=PDType0Font.load(d,new File("C:/Windows/Fonts/times.ttf"));for(int p=1;p<=2;p++){var page=new PDPage();d.addPage(page);try(var s=new PDPageContentStream(d,page)){s.beginText();s.setFont(font,16);s.newLineAtOffset(60,740);s.showText("THÔNG BÁO SINH HOẠT CHỦ NHIỆM");s.newLineAtOffset(0,-35);s.setFont(font,12);s.showText("SYNTHETIC SHCN-CV-08 — trang "+p+"/2");s.newLineAtOffset(0,-25);s.showText("Phụ lục lịch được hệ thống ghép sau phần thông báo.");s.endText();}}
   d.save(out);return out.toByteArray();
  }
 }
 @Test void CV08_HTTP_01_realUploadPreviewExcelAuthorizationHistoryAndSubmit()throws Exception{
  String cv=login("dev.chuyenvien"),pp=login("dev.phophong");
  error(send("GET",path(),null,null,null,Map.of()),401,"UNAUTHENTICATED");
  for(String name:List.of("dev.giangvien","dev.truongkhoa","dev.loptruong","dev.shcn.sinhvien")){String token=login(name);error(send("GET",path(),token,null,null,Map.of()),403,"FORBIDDEN");}
  error(multipart(pp,"%PDF-fake".getBytes()),403,"FORBIDDEN");error(multipart(cv,"text renamed.pdf".getBytes()),400,"PDF_INVALID");
  byte[] pdf=sample();JsonNode n;String resume=System.getenv("SHCN_CV08_DEV_RESUME_NOTICE");
  if(resume==null){var first=multipart(cv,pdf);expect(first,201);n=tree(first);}else{var existing=send("GET",path(),cv,null,null,Map.of());expect(existing,200);n=tree(existing).path("hienHanh");assertThat(n.path("id").asText()).isEqualTo(resume);assertThat(n.path("phienBanVanBan").asInt()).isEqualTo(1);}
  String file=n.path("tepPdfId").asText();
  assertThat(n.path("soTrangThongBao").asInt()).isEqualTo(2);assertThat(n.path("tongSoTrang").asInt()).isGreaterThan(2);assertThat(n.path("duLieuLichDaThayDoi").asBoolean()).isFalse();
  var preview=send("GET","/api/ctsv/tep/"+file+"/noi-dung",cv,null,null,Map.of());expect(preview,200);try(var d=Loader.loadPDF(preview.body())){String text=new PDFTextStripper().getText(d).replaceAll("\\s+"," ");assertThat(text).contains("SYNTHETIC SHCN-CV-08","LỊCH SINH HOẠT LỚP CHỦ NHIỆM");var rooms=jdbc.queryForList("SELECT DISTINCT CASE WHEN hinh_thuc='ONLINE' THEN N'Ms Teams' ELSE ma_phong END FROM shcn.shcn_lich_hop_lop WHERE ma_dot=?",String.class,dot);for(String room:rooms)assertThat(text).contains(room);assertThat(d.getNumberOfPages()).isEqualTo(n.path("tongSoTrang").asInt());}
  error(send("GET","/api/ctsv/tep/"+file+"/noi-dung",pp,null,null,Map.of()),404,"NOT_FOUND");
  var ppList=send("GET",path(),pp,null,null,Map.of());expect(ppList,200);assertThat(tree(ppList).path("items").isEmpty()).isTrue();
  var excel=send("GET","/api/shcn/dot-sinh-hoat/"+dot+"/lich-hop/xuat-excel",cv,null,null,Map.of());expect(excel,200);try(var wb=new XSSFWorkbook(new ByteArrayInputStream(excel.body()))){var s=wb.getSheetAt(0);assertThat(s.getRow(0).getLastCellNum()).isEqualTo((short)7);var classes=jdbc.queryForList("SELECT ma_lop FROM shcn.shcn_lich_hop_lop WHERE ma_dot=? ORDER BY ma_lop",String.class,dot);var exported=new ArrayList<String>();for(var row:s)if(row.getRowNum()>0&&row.getCell(1)!=null)exported.add(row.getCell(1).getStringCellValue());assertThat(exported).containsExactlyInAnyOrderElementsOf(classes);}
  error(submit(pp,n,true,n.path("version").asText()),403,"FORBIDDEN");
  error(send("DELETE",path()+"/"+n.path("id").asText(),pp,null,null,Map.of("If-Match","\""+n.path("version").asText()+"\"")),403,"FORBIDDEN");
  error(submit(cv,n,false,n.path("version").asText()),409,"SHCN_CAN_XEM_TRUOC_PDF");
  error(submit(cv,n,true,"AAAAAAAAAAA="),409,"VERSION_CONFLICT");
  var second=multipart(cv,pdf);expect(second,201);var current=tree(second);assertThat(current.path("id").asText()).isEqualTo(n.path("id").asText());assertThat(current.path("phienBanVanBan").asInt()).isEqualTo(2);assertThat(current.path("version").asText()).isNotEqualTo(n.path("version").asText());error(submit(cv,n,true,n.path("version").asText()),409,"VERSION_CONFLICT");
  var accepted=submit(cv,current,true,current.path("version").asText());expect(accepted,200);var submitted=tree(accepted);assertThat(submitted.path("trangThai").asText()).isEqualTo("CHO_PHO_PHONG_DUYET_KY");expect(send("GET","/api/ctsv/tep/"+current.path("tepPdfId").asText()+"/noi-dung",pp,null,null,Map.of()),200);
  var signing=jdbc.queryForMap("SELECT q.trang_thai request_state,q.phien_ban_adapter,b.thu_tu_ky,b.so_trang,b.vai_tro_nguoi_ky,b.email_nguoi_ky,b.chung_thu_id,p.thoi_diem_chot FROM dbo.yeu_cau_ky q JOIN dbo.buoc_ky b ON b.yeu_cau_ky_id=q.id JOIN dbo.phien_ban_van_ban p ON p.id=q.phien_ban_van_ban_id JOIN dbo.van_ban v ON v.id=p.van_ban_id WHERE CONVERT(varchar(36),v.ma_van_ban)=?",submitted.path("maHoSoTaiLieu").asText());
  assertThat(signing).containsEntry("request_state","prepared").containsEntry("phien_ban_adapter","ctsv-shcn-pp-tb-v1").containsEntry("thu_tu_ky",1).containsEntry("so_trang",2).containsEntry("vai_tro_nguoi_ky","PHO_PHONG_CTSV").containsEntry("email_nguoi_ky",null).containsEntry("chung_thu_id",null);assertThat(signing.get("thoi_diem_chot")).isNotNull();
  assertThat(jdbc.queryForObject("SELECT trang_thai FROM shcn.shcn_dot_sinh_hoat WHERE id=?",String.class,dot)).isEqualTo("CHO_PHO_PHONG_DUYET_KY");
  var evidence=Path.of("target/shcn-cv08");Files.createDirectories(evidence);Files.write(evidence.resolve("merged-dev.pdf"),preview.body());Files.write(evidence.resolve("schedule-dev.xlsx"),excel.body());Files.writeString(evidence.resolve("http-real.json"),json.writerWithDefaultPrettyPrinter().writeValueAsString(Map.of("database","DEV2022/ctsv_dev","backend",base,"round",dot,"notice",submitted,"http","REAL","storage","REAL Cloudinary","signing","prepared only; CA NOT CALLED","credentialsSaved",false)));
  try(var document=Loader.loadPDF(preview.body())){javax.imageio.ImageIO.write(new org.apache.pdfbox.rendering.PDFRenderer(document).renderImageWithDPI(2,110),"png",evidence.resolve("appendix-dev.png").toFile());}
 }
}

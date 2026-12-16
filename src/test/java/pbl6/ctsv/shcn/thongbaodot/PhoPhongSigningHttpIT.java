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
 * REAL HTTPS/Auth/SQL/ManagedFiles/Cloudinary/CA DUT TEST. Leaves the signed notification at the deputy step.
 * Records intent before each write; never replay an uncertain command. Existing sample/ledgers must match.
 */
@EnabledIf("enabled") @TestInstance(TestInstance.Lifecycle.PER_CLASS) @TestMethodOrder(MethodOrderer.MethodName.class)
class PhoPhongSigningHttpIT {
 static boolean enabled(){return Boolean.getBoolean("shcn.pp03.dev.enabled");}
 final ObjectMapper json=new ObjectMapper();HttpClient client;JdbcTemplate jdbc;String base,origin;long dot;
 final Map<String,String> sessions=new HashMap<>();
 @BeforeAll void setup()throws Exception{
  String port=System.getenv("P00_SQL_PORT");if(port==null||!port.matches("[1-9][0-9]{0,4}"))throw new IllegalStateException("Verified DEV2022 port required");
  var props=new Properties();props.setProperty("integratedSecurity","true");props.setProperty("encrypt","true");props.setProperty("trustServerCertificate","true");
  var ds=new SimpleDriverDataSource(new com.microsoft.sqlserver.jdbc.SQLServerDriver(),"jdbc:sqlserver://localhost:"+port+";databaseName=ctsv_dev;loginTimeout=5;socketTimeout=30000",props);jdbc=new JdbcTemplate(ds);
  var meta=jdbc.queryForMap("SELECT DB_NAME() dbname,CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName')) instance_name,CASE WHEN owner_sid=SUSER_SID() THEN 1 ELSE 0 END owned,compatibility_level,collation_name,(SELECT CONVERT(nvarchar(128),value) FROM sys.extended_properties WHERE class=0 AND name=N'ctsv_dev_owner') marker FROM sys.databases WHERE database_id=DB_ID()");
  assertThat(meta).containsEntry("dbname","ctsv_dev").containsEntry("instance_name","DEV2022").containsEntry("owned",1).containsEntry("collation_name","Vietnamese_100_CI_AS_SC").containsEntry("marker","ctsv-local-dev-v1");
  org.flywaydb.core.Flyway.configure().dataSource(ds).cleanDisabled(true).load().validate();assertThat(jdbc.queryForObject("SELECT MAX(CONVERT(int,version)) FROM dbo.flyway_schema_history WHERE success=1",Integer.class)).isEqualTo(81);
  for(String ledger:List.of("shcn_dev_phase2_account_dev_loptruong","shcn_dev_phase2_account_dev_shcn_sinhvien","shcn_dev_phase2_account_dev_thukykhoa","shcn_dev_scheduling_2610_v1"))assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM sys.extended_properties WHERE class=0 AND name=?",Integer.class,ledger)).isEqualTo(1);
  base=System.getenv("SHCN_CV08_DEV_BASE");origin=System.getenv("SHCN_CV08_DEV_ORIGIN");if(!"https://127.0.0.1:8443".equals(base)||!"https://127.0.0.1:5173".equals(origin))throw new IllegalStateException("Exact existing DEV HTTPS endpoints required");
  dot=Long.parseLong(Objects.requireNonNull(System.getenv("SHCN_CV08_DEV_ROUND")));assertThat(dot).isEqualTo(3);
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM shcn.shcn_dot_sinh_hoat WHERE id=? AND ma_hoc_ky='2610'",Integer.class,dot)).isEqualTo(1);
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM shcn.shcn_lich_hop_lop WHERE ma_dot=? AND(ma_lop NOT LIKE 'DEV-SHCN-%' OR trang_thai_xep_lich<>'DA_XEP_LICH')",Integer.class,dot)).isZero();
  var trust=KeyStore.getInstance(KeyStore.getDefaultType());trust.load(null,null);try(var input=Files.newInputStream(Path.of(Objects.requireNonNull(System.getenv("SHCN_CV08_DEV_CERT"))))){trust.setCertificateEntry("dev",java.security.cert.CertificateFactory.getInstance("X.509").generateCertificate(input));}
  var factory=TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm());factory.init(trust);var tls=SSLContext.getInstance("TLS");tls.init(null,factory.getTrustManagers(),null);client=HttpClient.newBuilder().sslContext(tls).connectTimeout(Duration.ofSeconds(10)).build();
 }
 String login(String username)throws Exception{
  if(sessions.containsKey(username))return sessions.get(username);String variable=switch(username){case "dev.chuyenvien"->"SHCN_CV08_DEV_CV_PASSWORD";case "dev.phophong"->"SHCN_CV08_DEV_PP_PASSWORD";case "dev.bgh"->"SHCN_PP03_DEV_BGH_PASSWORD";default->"SHCN_CV08_DEV_PASSWORD";};String password=Objects.requireNonNull(System.getenv(variable));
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
   var font=PDType0Font.load(d,new File("C:/Windows/Fonts/times.ttf"));for(int p=1;p<=2;p++){var page=new PDPage();d.addPage(page);try(var s=new PDPageContentStream(d,page)){s.beginText();s.setFont(font,16);s.newLineAtOffset(60,740);s.showText("THÔNG BÁO SINH HOẠT CHỦ NHIỆM");s.newLineAtOffset(0,-35);s.setFont(font,12);s.showText("SYNTHETIC SHCN-PP-03 — trang "+p+"/2");s.newLineAtOffset(0,-25);s.showText("Phụ lục lịch được hệ thống ghép sau phần thông báo.");s.endText();}}
   d.save(out);return out.toByteArray();
  }
 }

 String signing(long id){return path()+"/"+id;}
 JsonNode dossier(String token,long id)throws Exception{var r=send("GET",signing(id)+"/ho-so-ky",token,null,null,Map.of());expect(r,200);return tree(r);}
 HttpResponse<byte[]> command(String token,long id,String action,Object payload)throws Exception{return send("POST",signing(id)+"/"+action,token,"application/json",json.writeValueAsBytes(payload),Map.of());}
 final Path evidence=Path.of("target/shcn-pp03");
 void intent(String stage,Object payload)throws Exception{Files.createDirectories(evidence);json.writerWithDefaultPrettyPrinter().writeValue(evidence.resolve("workflow-intent.json").toFile(),Map.of("stage",stage,"payload",payload,"at",java.time.Instant.now().toString()));}
 @Test void PP03_HTTP_01_realAuthenticationReadAndNegativeRoles()throws Exception{
  String cv=login("dev.chuyenvien"),pp=login("dev.phophong");error(send("GET",signing(19)+"/ho-so-ky",null,null,null,Map.of()),401,"UNAUTHENTICATED");
  var d=dossier(cv,19);assertThat(d.path("choPhepKy").asBoolean()).isFalse();assertThat(d.path("id").asText()).isEqualTo("19");expect(send("GET",signing(19)+"/ho-so-ky",pp,null,null,Map.of()),200);
  for(String name:List.of("dev.giangvien","dev.truongkhoa","dev.bgh","dev.loptruong","dev.shcn.sinhvien")){
   String token=login(name);error(send("GET",signing(19)+"/ho-so-ky",token,null,null,Map.of()),403,"FORBIDDEN");
   for(String action:List.of("tra-lai","duyet-ky","doi-soat-ky"))error(command(token,19,action,Map.of()),403,"FORBIDDEN");
  }
  for(String action:List.of("tra-lai","duyet-ky","doi-soat-ky"))error(command(cv,19,action,Map.of()),403,"FORBIDDEN");
 }
 @Test void PP03_HTTP_02_realReturnRegenerateAndCaSignOnce()throws Exception{
  if(Boolean.getBoolean("shcn.pp03.reconcile.dev.enabled")){reconcileAcceptedExistingSignature();return;}
  assertThat(Boolean.getBoolean("shcn.pp03.workflow.dev.enabled")).as("Explicit guarded DEV workflow opt-in required").isTrue();
  Files.createDirectories(evidence);assertThat(Files.exists(evidence.resolve("workflow-intent.json"))).as("Inspect the previous operation before resuming; never replay this workflow").isFalse();
  String cv=login("dev.chuyenvien"),pp=login("dev.phophong");var original=dossier(pp,19);
  assertThat(original.path("trangThai").asText()).isEqualTo("CHO_PHO_PHONG_DUYET_KY");assertThat(original.path("yeuCauKy").path("id").asText()).isEqualTo("11");assertThat(original.path("yeuCauKy").path("status").asText()).isEqualTo("prepared");
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.lan_goi_dich_vu_ky WHERE yeu_cau_ky_id=11",Integer.class)).isZero();
  long notifications=jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.thong_bao WHERE ma_phan_he=N'SHCN'",Long.class);
  String originalVersion=original.path("version").asText();
  error(command(pp,19,"duyet-ky",Map.of("version",originalVersion,"soTrang",3,"x",20,"y",30,"width",200,"height",60)),400,"VALIDATION_ERROR");
  error(command(pp,19,"tra-lai",Map.of("version",originalVersion,"lyDo","  ")),400,"VALIDATION_ERROR");
  error(command(pp,19,"tra-lai",Map.of("version","AAAAAAAAAAA=","lyDo","Stale synthetic token")),409,"VERSION_CONFLICT");
  var oldFile=send("GET","/api/ctsv/tep/18/noi-dung",cv,null,null,Map.of());expect(oldFile,200);String oldHash=pbl6.ctsv.shared.ca.CaPdfPreflight.sha256(oldFile.body());
  intent("RETURN_19",Map.of("notice",19,"version",originalVersion));
  var returned=command(pp,19,"tra-lai",Map.of("version",originalVersion,"lyDo","SYNTHETIC PP-03: cập nhật Phụ lục A4 dọc theo mẫu ĐHBK mới; giữ nguyên lịch đã xếp."));expect(returned,200);
  assertThat(tree(returned).path("trangThai").asText()).isEqualTo("BI_TRA_LAI");assertThat(jdbc.queryForObject("SELECT trang_thai FROM dbo.yeu_cau_ky WHERE id=11",String.class)).isEqualTo("cancelled");assertThat(jdbc.queryForObject("SELECT trang_thai FROM shcn.shcn_dot_sinh_hoat WHERE id=3",String.class)).isEqualTo("BI_TRA_LAI");
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.ghi_nhan_xem_van_ban WHERE phien_ban_van_ban_id=19 AND ket_qua_nhan_xet=N'returned'",Integer.class)).isEqualTo(1);
  byte[] upload;try(var old=Loader.loadPDF(oldFile.body());var next=new PDDocument();var out=new ByteArrayOutputStream()){next.importPage(old.getPage(0));next.importPage(old.getPage(1));next.save(out);upload=out.toByteArray();}
  intent("UPLOAD_NEW",Map.of("oldNotice",19,"inputHash",pbl6.ctsv.shared.ca.CaPdfPreflight.sha256(upload)));
  var uploaded=multipart(cv,upload);expect(uploaded,201);var notice=tree(uploaded);long id=Long.parseLong(notice.path("id").asText());assertThat(notice.path("phienBan").asInt()).isEqualTo(2);
  json.writerWithDefaultPrettyPrinter().writeValue(evidence.resolve("new-notice.json").toFile(),notice);
  var merged=send("GET","/api/ctsv/tep/"+notice.path("tepPdfId").asText()+"/noi-dung",cv,null,null,Map.of());expect(merged,200);Files.write(evidence.resolve("merged-current-dev.pdf"),merged.body());
  try(var pdf=Loader.loadPDF(merged.body())){assertThat(pdf.getNumberOfPages()).isEqualTo(3);assertThat(pdf.getPage(2).getMediaBox().getWidth()).isCloseTo(org.apache.pdfbox.pdmodel.common.PDRectangle.A4.getWidth(),within(0.1f));assertThat(pdf.getPage(2).getMediaBox().getHeight()).isCloseTo(org.apache.pdfbox.pdmodel.common.PDRectangle.A4.getHeight(),within(0.1f));}
  intent("SUBMIT_NEW",Map.of("notice",id,"version",notice.path("version").asText()));var submitted=submit(cv,notice,true,notice.path("version").asText());expect(submitted,200);
  var ready=dossier(pp,id);assertThat(ready.path("choPhepKy").asBoolean()).isTrue();String version=ready.path("version").asText();
  intent("SIGN_NEW",Map.of("notice",id,"version",version,"page",2));var queued=command(pp,id,"duyet-ky",Map.of("version",version,"x",20,"y",30,"width",200,"height",60));expect(queued,202);
  JsonNode complete=null;for(int i=0;i<120;i++){complete=dossier(pp,id);String state=complete.path("yeuCauKy").path("status").asText();if("completed".equals(state))break;if(Set.of("unknown","failed").contains(state)||"prepared".equals(state)&&!complete.path("yeuCauKy").path("errorCode").isNull())break;Thread.sleep(1000);}
  json.writerWithDefaultPrettyPrinter().writeValue(evidence.resolve("signed-dossier.json").toFile(),complete);
  assertThat(complete.path("trangThai").asText()).as("See safe signed-dossier.json; do not retry POST").isEqualTo("DA_DUYET_KY");
  assertThat(jdbc.queryForObject("SELECT trang_thai FROM shcn.shcn_dot_sinh_hoat WHERE id=3",String.class)).isEqualTo("DA_DUYET_KY");assertThat(jdbc.queryForObject("SELECT ngay_phat_hanh FROM shcn.shcn_dot_sinh_hoat WHERE id=3",java.time.OffsetDateTime.class)).isNull();
  long requestId=Long.parseLong(complete.path("yeuCauKy").path("id").asText());assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.tep_ket_qua_ky WHERE yeu_cau_ky_id=? AND trang_thai_toan_ven=N'verified' AND trang_thai_kiem_tra_chu_ky=N'cryptographic_verified'",Integer.class,requestId)).isEqualTo(1);
  String signedFile=complete.path("tepDaKy").path("id").asText();var signed=send("GET","/api/ctsv/tep/"+signedFile+"/noi-dung",cv,null,null,Map.of());expect(signed,200);expect(send("GET","/api/ctsv/tep/"+signedFile+"/noi-dung",pp,null,null,Map.of()),200);error(send("GET","/api/ctsv/tep/"+signedFile+"/noi-dung",login("dev.shcn.sinhvien"),null,null,Map.of()),404,"NOT_FOUND");
  assertThat(pbl6.ctsv.shared.ca.CaPdfSignatureVerifier.verify(signed.body()).cryptoVerified()).isTrue();assertThat(pbl6.ctsv.shared.ca.CaPdfPreflight.sha256(signed.body())).isEqualTo(complete.path("tepDaKy").path("sha256").asText());Files.write(evidence.resolve("signed-dev.pdf"),signed.body());
  try(var pdf=Loader.loadPDF(signed.body())){
   assertThat(pdf.getNumberOfPages()).isEqualTo(3);var fields=new ArrayList<org.apache.pdfbox.pdmodel.interactive.form.PDSignatureField>();for(var field:pdf.getDocumentCatalog().getAcroForm().getFieldTree())if(field instanceof org.apache.pdfbox.pdmodel.interactive.form.PDSignatureField signature)fields.add(signature);
   assertThat(fields).hasSize(1);var widget=fields.getFirst().getWidgets().getFirst();assertThat(pdf.getPage(1).getAnnotations()).anyMatch(a->a.getCOSObject().equals(widget.getCOSObject()));
   var rectangle=widget.getRectangle();assertThat(rectangle.getLowerLeftX()).isCloseTo(20,within(0.1f));assertThat(rectangle.getLowerLeftY()).isCloseTo(30,within(0.1f));assertThat(rectangle.getWidth()).isCloseTo(200,within(0.1f));assertThat(rectangle.getHeight()).isCloseTo(60,within(0.1f));
   javax.imageio.ImageIO.write(new org.apache.pdfbox.rendering.PDFRenderer(pdf).renderImageWithDPI(1,96),"png",evidence.resolve("signed-notice-page2.png").toFile());
  }
  String externalId=jdbc.queryForObject("SELECT CONVERT(varchar(36),van_ban_ben_ngoai_id) FROM dbo.yeu_cau_ky WHERE id=?",String.class,requestId);
  try(var ca=new pbl6.ctsv.shared.ca.CaDutClient(URI.create("https://chukyso.dut.udn.vn"),Objects.requireNonNull(System.getenv("CA_DUT_CLIENT_ID")),Objects.requireNonNull(System.getenv("CA_DUT_CLIENT_SECRET")),java.time.Clock.systemUTC())){
   var recovered=ca.recover(UUID.fromString(externalId));assertThat(recovered.fileHash()).isIn(pbl6.ctsv.shared.ca.CaPdfPreflight.sha256(merged.body()),recovered.signedHash());assertThat(recovered.signedHash()).isEqualTo(complete.path("tepDaKy").path("sha256").asText());assertThat(recovered.signatures()).hasSize(1);assertThat(recovered.signatures().getFirst().page()).isEqualTo(2);assertThat(recovered.signatures().getFirst().email()).isEqualTo("staff.c@dut.udn.vn");
  }
  assertThat(send("GET","/api/ctsv/tep/18/noi-dung",cv,null,null,Map.of()).body()).isEqualTo(oldFile.body());assertThat(jdbc.queryForObject("SELECT sha256 FROM dbo.tep_dinh_kem WHERE id=18",String.class)).isEqualTo(oldHash);
  assertThat(jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.thong_bao WHERE ma_phan_he=N'SHCN'",Long.class)).isEqualTo(notifications);
  error(command(pp,id,"duyet-ky",Map.of("version",complete.path("version").asText(),"x",20,"y",30,"width",200,"height",60)),409,"SHCN_DA_KY_SO");
  intent("COMPLETE",Map.of("notice",id,"request",requestId,"signedFile",signedFile));json.writerWithDefaultPrettyPrinter().writeValue(evidence.resolve("http-real.json").toFile(),Map.of("result","PASS","oldNotice",19,"oldRequest",11,"notice",id,"request",requestId,"signedFile",signedFile,"ca","REAL TEST","db","DEV2022/ctsv_dev","notificationsUnchanged",true,"originalFile18Preserved",true));
 }
 /** Owner accepted the existing officer.e TEST signature after inspecting the mismatch.
  * Resume its receipt/operation only; no route capable of uploading or signing is invoked here. */
 void reconcileAcceptedExistingSignature()throws Exception{
  String cv=login("dev.chuyenvien"),pp=login("dev.phophong");long id=38,requestId=30;
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM shcn.shcn_thong_bao_dot WHERE id=38 AND ma_dot=3 AND phien_ban=2",Integer.class)).isEqualTo(1);
  assertThat(jdbc.queryForObject("SELECT trang_thai FROM shcn.shcn_thong_bao_dot WHERE id=19",String.class)).isEqualTo("BI_TRA_LAI");assertThat(jdbc.queryForObject("SELECT trang_thai FROM dbo.yeu_cau_ky WHERE id=11",String.class)).isEqualTo("cancelled");
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.ghi_nhan_xem_van_ban WHERE phien_ban_van_ban_id=19 AND ket_qua_nhan_xet=N'returned'",Integer.class)).isEqualTo(1);
  long attempts=jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.lan_goi_dich_vu_ky WHERE yeu_cau_ky_id=30",Long.class);assertThat(attempts).isEqualTo(1);
  long receipts=jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.bien_nhan_ky WHERE yeu_cau_ky_id=30",Long.class);assertThat(receipts).isEqualTo(1);
  String externalId=jdbc.queryForObject("SELECT CONVERT(varchar(36),van_ban_ben_ngoai_id) FROM dbo.yeu_cau_ky WHERE id=30",String.class);
  long notifications=jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.thong_bao WHERE ma_phan_he=N'SHCN'",Long.class);
  var before=dossier(pp,id);assertThat(before.path("yeuCauKy").path("step").path("signerEmail").asText()).isEqualTo("officer.e@dut.udn.vn");
  if(!"DA_DUYET_KY".equals(before.path("trangThai").asText())){
   assertThat(before.path("choPhepDoiSoat").asBoolean()).isTrue();assertThat(Files.exists(evidence.resolve("reconcile-intent.json"))).as("Inspect any previous reconciliation result before another command").isFalse();
   json.writerWithDefaultPrettyPrinter().writeValue(evidence.resolve("reconcile-intent.json").toFile(),Map.of("notice",id,"request",requestId,"version",before.path("version").asText(),"acceptedSigner","officer.e@dut.udn.vn","noNewSign",true));
   expect(command(pp,id,"doi-soat-ky",Map.of("version",before.path("version").asText(),"lyDo","SYNTHETIC PP-03: owner giữ chữ ký TEST officer.e hiện có; tải/lưu PDF theo biên nhận, không ký lại.")),202);
  }
  JsonNode complete=null;for(int i=0;i<120;i++){complete=dossier(pp,id);String state=complete.path("yeuCauKy").path("status").asText();if("completed".equals(state))break;if(Set.of("unknown","failed","prepared").contains(state))break;Thread.sleep(1000);}
  json.writerWithDefaultPrettyPrinter().writeValue(evidence.resolve("signed-dossier-reconciled.json").toFile(),complete);
  assertThat(complete.path("trangThai").asText()).isEqualTo("DA_DUYET_KY");assertThat(complete.path("yeuCauKy").path("status").asText()).isEqualTo("completed");
  assertThat(jdbc.queryForObject("SELECT trang_thai FROM shcn.shcn_dot_sinh_hoat WHERE id=3",String.class)).isEqualTo("DA_DUYET_KY");assertThat(jdbc.queryForObject("SELECT ngay_phat_hanh FROM shcn.shcn_dot_sinh_hoat WHERE id=3",java.time.OffsetDateTime.class)).isNull();
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.ghi_nhan_xem_van_ban WHERE phien_ban_van_ban_id=38 AND ket_qua_nhan_xet=N'approved'",Integer.class)).isEqualTo(1);
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.tep_ket_qua_ky WHERE yeu_cau_ky_id=30 AND trang_thai_toan_ven=N'verified' AND trang_thai_kiem_tra_chu_ky=N'cryptographic_verified'",Integer.class)).isEqualTo(1);
  String signedFile=complete.path("tepDaKy").path("id").asText();var signed=send("GET","/api/ctsv/tep/"+signedFile+"/noi-dung",cv,null,null,Map.of());expect(signed,200);expect(send("GET","/api/ctsv/tep/"+signedFile+"/noi-dung",pp,null,null,Map.of()),200);
  error(send("GET","/api/ctsv/tep/"+signedFile+"/noi-dung",login("dev.shcn.sinhvien"),null,null,Map.of()),404,"NOT_FOUND");
  assertThat(pbl6.ctsv.shared.ca.CaPdfSignatureVerifier.verify(signed.body()).cryptoVerified()).isTrue();assertThat(pbl6.ctsv.shared.ca.CaPdfPreflight.sha256(signed.body())).isEqualTo(complete.path("tepDaKy").path("sha256").asText());assertThat(signed.body()).isEqualTo(Files.readAllBytes(evidence.resolve("ca-signed-readonly.pdf")));Files.write(evidence.resolve("signed-dev.pdf"),signed.body());
  try(var pdf=Loader.loadPDF(signed.body())){
   assertThat(pdf.getNumberOfPages()).isEqualTo(3);var fields=new ArrayList<org.apache.pdfbox.pdmodel.interactive.form.PDSignatureField>();for(var field:pdf.getDocumentCatalog().getAcroForm().getFieldTree())if(field instanceof org.apache.pdfbox.pdmodel.interactive.form.PDSignatureField signature)fields.add(signature);
   assertThat(fields).hasSize(1);var widget=fields.getFirst().getWidgets().getFirst();assertThat(pdf.getPage(1).getAnnotations()).anyMatch(a->a.getCOSObject().equals(widget.getCOSObject()));var rectangle=widget.getRectangle();assertThat(rectangle.getLowerLeftX()).isCloseTo(20,within(0.1f));assertThat(rectangle.getLowerLeftY()).isCloseTo(30,within(0.1f));assertThat(rectangle.getWidth()).isCloseTo(200,within(0.1f));assertThat(rectangle.getHeight()).isCloseTo(60,within(0.1f));javax.imageio.ImageIO.write(new org.apache.pdfbox.rendering.PDFRenderer(pdf).renderImageWithDPI(1,96),"png",evidence.resolve("signed-notice-page2.png").toFile());
  }
  try(var ca=new pbl6.ctsv.shared.ca.CaDutClient(URI.create("https://chukyso.dut.udn.vn"),Objects.requireNonNull(System.getenv("CA_DUT_CLIENT_ID")),Objects.requireNonNull(System.getenv("CA_DUT_CLIENT_SECRET")),java.time.Clock.systemUTC())){
   var recovered=ca.recover(UUID.fromString(externalId));assertThat(recovered.fileHash()).isIn(pbl6.ctsv.shared.ca.CaPdfPreflight.sha256(Files.readAllBytes(evidence.resolve("merged-current-dev.pdf"))),recovered.signedHash());assertThat(recovered.signedHash()).isEqualTo(complete.path("tepDaKy").path("sha256").asText());assertThat(recovered.signatures()).hasSize(1);assertThat(recovered.signatures().getFirst().email()).isEqualTo("officer.e@dut.udn.vn");assertThat(recovered.signatures().getFirst().page()).isEqualTo(2);
  }
  assertThat(jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.lan_goi_dich_vu_ky WHERE yeu_cau_ky_id=30",Long.class)).isEqualTo(attempts);assertThat(jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.bien_nhan_ky WHERE yeu_cau_ky_id=30",Long.class)).isEqualTo(receipts);assertThat(jdbc.queryForObject("SELECT CONVERT(varchar(36),van_ban_ben_ngoai_id) FROM dbo.yeu_cau_ky WHERE id=30",String.class)).isEqualTo(externalId);
  assertThat(jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.thong_bao WHERE ma_phan_he=N'SHCN'",Long.class)).isEqualTo(notifications);
  intent("COMPLETE",Map.of("notice",id,"request",requestId,"signedFile",signedFile,"acceptedSigner","officer.e@dut.udn.vn","newSignOnReconcile",false));json.writerWithDefaultPrettyPrinter().writeValue(evidence.resolve("http-real.json").toFile(),Map.of("result","PASS","oldNotice",19,"oldRequest",11,"notice",id,"request",requestId,"signedFile",signedFile,"ca","REAL TEST officer.e, owner accepted","db","DEV2022/ctsv_dev","reconciledWithoutNewSign",true,"caSignatureCount",1));
 }
}

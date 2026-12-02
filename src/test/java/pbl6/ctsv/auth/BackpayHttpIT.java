package pbl6.ctsv.auth;

import com.fasterxml.jackson.databind.*;
import java.net.URI;
import java.net.http.*;
import java.time.*;
import java.util.*;
import java.util.concurrent.*;
import javax.sql.DataSource;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.*;
import pbl6.ctsv.mghp.application.BackpayDatabase;
import static org.assertj.core.api.Assertions.*;

/** REAL HTTPS/JWT, JPA/Hibernate validate and guarded SQL clone. No mock source or file response. */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,classes=BackpayHttpIT.Config.class,
 properties={"ctsv.auth.enabled=true","ctsv.foundation.enabled=true","ctsv.mghp.configuration.enabled=true","ctsv.mghp.applications.enabled=true","server.address=127.0.0.1"})
@ActiveProfiles({"local","test"}) @TestInstance(TestInstance.Lifecycle.PER_CLASS)
@org.junit.jupiter.api.condition.EnabledIfSystemProperty(named="backpay.test.enabled",matches="true")
class BackpayHttpIT {
 static final ObjectMapper JSON=new ObjectMapper();static final String BASE="/api/ctsv/mghp/truy-linh";
 static final String PASSWORD="Backpay Test "+UUID.randomUUID();
 @Configuration(proxyBeanMethods=false) @org.springframework.boot.autoconfigure.EnableAutoConfiguration
 @org.springframework.boot.autoconfigure.domain.EntityScan({"pbl6.ctsv.foundation","pbl6.ctsv.mghp"})
 @ComponentScan(basePackages={"pbl6.ctsv.auth","pbl6.ctsv.foundation","pbl6.ctsv.mghp","pbl6.ctsv.shared"},excludeFilters={
  @ComponentScan.Filter(type=FilterType.CUSTOM,classes=org.springframework.boot.context.TypeExcludeFilter.class),
  @ComponentScan.Filter(type=FilterType.REGEX,pattern=".*(?:Test|IT)(?:\\$.*)?")})
 static class Config {@Bean DataSource backpayTestSource()throws Exception{return BackpayDatabase.migrate();}}
 @DynamicPropertySource static void config(DynamicPropertyRegistry r)throws Exception{AuthHttpIT.configuration(r);}
 @LocalServerPort int port;@Autowired JdbcTemplate jdbc;HttpClient transport;
 String cv;List<String> denied=new ArrayList<>();long actor,round,student,period,fee,foreignStudent;
 record Reply(int status,HttpHeaders headers,byte[] bytes){Reply expect(int code){assertThat(status).as(new String(bytes,java.nio.charset.StandardCharsets.UTF_8)).isEqualTo(code);return this;}JsonNode json()throws Exception{return JSON.readTree(bytes);}String tag(){return headers.firstValue("ETag").orElseThrow();}}
 Reply call(String method,String path,Object body,String token,String tag)throws Exception{
  var b=HttpRequest.newBuilder(URI.create("https://127.0.0.1:"+port+path)).timeout(Duration.ofSeconds(30));if(token!=null)b.header("Authorization","Bearer "+token);if(tag!=null)b.header("If-Match",tag);if(body!=null)b.header("Content-Type","application/json");if(path.startsWith("/api/xac-thuc/"))b.header("Origin",AuthHttpIT.ORIGIN).header("X-CSRF-Protection","1");b.method(method,body==null?HttpRequest.BodyPublishers.noBody():HttpRequest.BodyPublishers.ofString(JSON.writeValueAsString(body)));var r=transport.send(b.build(),HttpResponse.BodyHandlers.ofByteArray());return new Reply(r.statusCode(),r.headers(),r.body());
 }
 long id(String sql,Object...args){return jdbc.queryForObject(sql+";SELECT CAST(SCOPE_IDENTITY() AS bigint)",Long.class,args);}
 String identity(String kind)throws Exception{
  UUID account=UUID.randomUUID();String name="backpay."+account;var now=OffsetDateTime.now(ZoneOffset.UTC);
  jdbc.update("INSERT dbo.TaiKhoan(ID,TenDangNhap,TenDangNhapChuanHoa,MatKhauHash,ThoiDiemTao,ThoiDiemCapNhat) VALUES(?,?,?,?,?,?)",account.toString(),name,name,new AuthCredentials().hash(PASSWORD),now,now);
  jdbc.update("INSERT dbo.TaiKhoan_VaiTro SELECT ?,ID FROM dbo.VaiTro WHERE MaVaiTro=N'CTSV_USER'",account.toString());if(kind.equals("admin"))jdbc.update("INSERT dbo.TaiKhoan_VaiTro SELECT ?,ID FROM dbo.VaiTro WHERE MaVaiTro=N'AUTH_ADMIN'",account.toString());
  long user=id("INSERT dbo.nguoi_dung(dia_chi_email,ho_ten,dang_hoat_dong) VALUES(?,?,1)",name+"@example.invalid","Kiểm thử truy lĩnh "+kind);
  jdbc.update("INSERT dbo.dinh_danh_dang_nhap(nguoi_dung_id,ma_nha_cung_cap,ma_chu_the_dang_nhap,thoi_diem_xac_minh) VALUES(?,?,?,SYSUTCDATETIME())",user,"https://auth.ctsv.test",account.toString());
  if(kind.equals("cv")){actor=user;jdbc.update("INSERT dbo.phan_quyen_nguoi_dung(nguoi_dung_id,vai_tro_id,ma_phan_he) SELECT ?,id,N'MGHP' FROM dbo.vai_tro WHERE ma=N'mghp_chuyen_vien'",user);}
  if(kind.equals("pp")||kind.equals("pht"))jdbc.update("INSERT dbo.phan_quyen_nguoi_dung(nguoi_dung_id,vai_tro_id,ma_phan_he) SELECT ?,id,N'MGHP' FROM dbo.vai_tro WHERE ma=?",user,kind.equals("pp")?"mghp_pho_phong":"mghp_pho_hieu_truong");
  if(kind.equals("sv"))foreignStudent=id("INSERT dbo.sinh_vien(mssv,ho_ten,nguoi_dung_id) VALUES(?,?,?)",name,"Sinh viên kiểm thử truy lĩnh",user);
  return call("POST","/api/xac-thuc/dang-nhap",Map.of("username",name,"password",PASSWORD),null,null).expect(200).json().path("accessToken").asText();
 }
 @BeforeAll void start()throws Exception{
  transport=HttpClient.newBuilder().sslContext(AuthHttpIT.testTls).build();cv=identity("cv");for(var kind:List.of("sv","admin","pp","pht"))denied.add(identity(kind));
  var source=jdbc.queryForMap("SELECT TOP(1) q.dot_xet_id roundId,k.sinh_vien_id studentId FROM dbo.mghp_ket_qua_hoc_ky k JOIN dbo.mghp_dong_qd d ON d.id=k.dong_qd_id JOIN dbo.mghp_phien_ban_qd v ON v.id=d.phien_ban_qd_id JOIN dbo.mghp_quyet_dinh q ON q.id=v.quyet_dinh_id JOIN dbo.mghp_dot_xet r ON r.id=q.dot_xet_id WHERE r.trang_thai=N'completed' AND k.la_ban_hien_hanh=1 AND k.trang_thai=N'published' ORDER BY k.id");round=((Number)source.get("roundId")).longValue();student=((Number)source.get("studentId")).longValue();
 }
 @BeforeEach void facts(){
  String code="BP-"+UUID.randomUUID();period=id("INSERT dbo.hoc_ky(ma,ten,nam_hoc_nguon,ngay_bat_dau,ngay_ket_thuc,trang_thai_xac_minh_moc,can_cu_xac_minh_moc) VALUES(?,N'HK truy lĩnh kiểm thử',N'2024–2025','20240901','20250131',N'verified',N'BACKPAY TEST')",code);
  long system=jdbc.queryForObject("SELECT TOP(1) id FROM dbo.he_thong_ngoai ORDER BY id",Long.class);
  fee=id("INSERT dbo.hoc_phi_sinh_vien_ky(sinh_vien_id,hoc_ky_id,hoc_phi_da_nop,hoc_ky_ma_goc_nguon,ma_ho_so_goc_nguon,he_thong_nguon_id,ma_dinh_danh_ben_ngoai,thoi_diem_tao,thoi_diem_cap_nhat,sha256_ban_ghi_nguon,phien_ban_anh_xa,trang_thai_chuan_hoa,dang_hien_dien_nguon) VALUES(?,?,7800000,N'2410',?,?,?,SYSDATETIMEOFFSET(),SYSDATETIMEOFFSET(),?,N'backpay-test',N'normalized',1)",student,period,code,system,code,"a".repeat(64));
 }
 String path(){return BASE+"/dot-xet/"+round+"/sinh-vien/"+student;}
 Map<String,Object> command(){return Map.of("semesterIds",List.of(Long.toString(period)),"note","Ghi chú riêng "+period);}
 Reply read()throws Exception{return call("GET",path(),null,cv,null).expect(200);}
 Reply save()throws Exception{return call("PUT",path()+"/xac-nhan",command(),cv,read().tag()).expect(200);}
 JsonNode target(Reply response)throws Exception{for(var t:response.json().path("terms"))if(t.path("semesterId").asText().equals(Long.toString(period)))return t;throw new AssertionError("Missing tuition period");}
 @AfterAll void close(){if(transport!=null)transport.close();}
 // SQL source preconditions for scope/race tests only; these are not evidence of a real P10/P11 signing flow.
 long cloneRow(String table,long source,Map<String,Object> overrides){
  if(!Set.of("mghp_dot_xet","qua_trinh_theo_hoc","mghp_quyet_dinh","mghp_phien_ban_qd","mghp_dong_qd","mghp_ket_qua_hoc_ky","mghp_cong_bo").contains(table))throw new IllegalArgumentException("Fixture table");
  var columns=jdbc.queryForList("SELECT name FROM sys.columns WHERE object_id=OBJECT_ID(?) AND is_identity=0 AND is_computed=0 AND system_type_id<>189 ORDER BY column_id",String.class,"dbo."+table);var params=new ArrayList<Object>();var expressions=new ArrayList<String>();
  for(var column:columns){if(overrides.containsKey(column)){expressions.add("?");params.add(overrides.get(column));}else expressions.add("["+column+"]");}params.add(source);
  return id("INSERT dbo.["+table+"] ("+String.join(",",columns.stream().map(c->"["+c+"]").toList())+") SELECT "+String.join(",",expressions)+" FROM dbo.["+table+"] WHERE id=?",params.toArray());
 }
 long otherPublishedRound(long targetStudent){
  var origin=jdbc.queryForMap("SELECT TOP(1) k.id resultId,k.qua_trinh_hoc_id processId,d.id lineId,v.id versionId,q.id decisionId,p.id publicationId FROM dbo.mghp_ket_qua_hoc_ky k JOIN dbo.mghp_dong_qd d ON d.id=k.dong_qd_id JOIN dbo.mghp_phien_ban_qd v ON v.id=d.phien_ban_qd_id JOIN dbo.mghp_quyet_dinh q ON q.id=v.quyet_dinh_id JOIN dbo.mghp_cong_bo p ON p.phien_ban_qd_id=v.id WHERE q.dot_xet_id=? AND k.sinh_vien_id=? ORDER BY k.id",round,student);
  String marker="BP-SCOPE-"+UUID.randomUUID();long newRound=cloneRow("mghp_dot_xet",round,Map.of("ma_dot_xet",marker,"ten","Đợt nguồn kiểm thử truy lĩnh"));
  long process=cloneRow("qua_trinh_theo_hoc",((Number)origin.get("processId")).longValue(),Map.of("sinh_vien_id",targetStudent,"ma_qua_trinh_hoc",marker));
  long decision=cloneRow("mghp_quyet_dinh",((Number)origin.get("decisionId")).longValue(),Map.of("dot_xet_id",newRound,"ma_qd",marker));
  var versionFields=new HashMap<String,Object>();versionFields.put("quyet_dinh_id",decision);versionFields.put("thoi_diem_chot",null);versionFields.put("nguoi_chot_id",null);versionFields.put("trang_thai","draft");
  long version=cloneRow("mghp_phien_ban_qd",((Number)origin.get("versionId")).longValue(),versionFields);
  var identity=jdbc.queryForMap("SELECT mssv,ho_ten FROM dbo.sinh_vien WHERE id=?",targetStudent);
  long line=cloneRow("mghp_dong_qd",((Number)origin.get("lineId")).longValue(),Map.of("phien_ban_qd_id",version,"sinh_vien_id",targetStudent,"qua_trinh_hoc_id",process,"mssv_luc_chot",identity.get("mssv"),"ho_ten_luc_chot",identity.get("ho_ten")));
  cloneRow("mghp_ket_qua_hoc_ky",((Number)origin.get("resultId")).longValue(),Map.of("ma_ket_qua_huong",marker,"sinh_vien_id",targetStudent,"qua_trinh_hoc_id",process,"dong_qd_id",line));
  jdbc.update("UPDATE dbo.mghp_phien_ban_qd SET trang_thai=N'locked',thoi_diem_chot=SYSDATETIMEOFFSET(),nguoi_chot_id=? WHERE id=?",actor,version);
  cloneRow("mghp_cong_bo",((Number)origin.get("publicationId")).longValue(),Map.of("phien_ban_qd_id",version,"ma_cong_bo",marker));return newRound;
 }
 @Test void completedRoundsInSameSemesterDoNotShareStudentSources()throws Exception{long other=otherPublishedRound(foreignStudent);assertThat(jdbc.queryForObject("SELECT hoc_ky_id FROM dbo.mghp_dot_xet WHERE id=?",Long.class,other)).isEqualTo(jdbc.queryForObject("SELECT hoc_ky_id FROM dbo.mghp_dot_xet WHERE id=?",Long.class,round));call("GET",BASE+"/dot-xet/"+other+"/sinh-vien/"+foreignStudent,null,cv,null).expect(200);call("GET",BASE+"/dot-xet/"+round+"/sinh-vien/"+foreignStudent,null,cv,null).expect(404);call("GET",BASE+"/dot-xet/"+other+"/sinh-vien/"+student,null,cv,null).expect(404);}
 @Test void crossRoundConcurrentConfirmationClaimsOneStudentSemester()throws Exception{long other=otherPublishedRound(student);String second=BASE+"/dot-xet/"+other+"/sinh-vien/"+student;String firstTag=read().tag(),secondTag=call("GET",second,null,cv,null).expect(200).tag();try(var pool=Executors.newFixedThreadPool(2)){var gate=new CountDownLatch(1);var a=pool.submit(()->{gate.await();return call("PUT",path()+"/xac-nhan",command(),cv,firstTag);});var b=pool.submit(()->{gate.await();return call("PUT",second+"/xac-nhan",command(),cv,secondTag);});gate.countDown();assertThat(List.of(a.get(40,TimeUnit.SECONDS).status(),b.get(40,TimeUnit.SECONDS).status())).containsExactlyInAnyOrder(200,412);}assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.mghp_truy_linh_ky WHERE sinh_vien_id=? AND hoc_ky_id=?",Integer.class,student,period)).isEqualTo(1);}
 @Test void authAndSpecialistCapabilityAreRequired()throws Exception{call("GET",BASE+"/dot-xet",null,null,null).expect(401);for(var token:denied){call("GET",BASE+"/dot-xet",null,token,null).expect(403);call("GET",path(),null,token,null).expect(403);call("PUT",path()+"/xac-nhan",command(),token,"\"x\"").expect(403);}call("GET",BASE+"/dot-xet",null,cv,null).expect(200);}
 @Test void detailUsesRealTuitionAndZeroRate()throws Exception{var t=target(read());assertThat(t.path("eligible").asBoolean()).isTrue();assertThat(t.path("paidTuition").asText()).isEqualTo("7800000.0000000000");assertThat(new java.math.BigDecimal(t.path("mghpRate").asText())).isEqualByComparingTo("0");}
 @Test void zeroOrUnverifiedTuitionIsExcluded()throws Exception{jdbc.update("UPDATE dbo.hoc_phi_sinh_vien_ky SET hoc_phi_da_nop=0 WHERE id=?",fee);assertThat(target(read()).path("reason").asText()).isEqualTo("zero_tuition");jdbc.update("UPDATE dbo.hoc_phi_sinh_vien_ky SET hoc_phi_da_nop=1,trang_thai_chuan_hoa=N'needs_reference_verification' WHERE id=?",fee);assertThat(target(read()).path("reason").asText()).isEqualTo("source_unverified");}
 @Test void missingAndStaleEtagsCannotConfirm()throws Exception{call("PUT",path()+"/xac-nhan",command(),cv,null).expect(428);var before=read();jdbc.update("UPDATE dbo.hoc_phi_sinh_vien_ky SET hoc_phi_da_nop=7900000 WHERE id=?",fee);call("PUT",path()+"/xac-nhan",command(),cv,before.tag()).expect(412);}
 @Test void metadataOnlyChangeInvalidatesFirstConfirmationTag()throws Exception{var before=read();jdbc.update("UPDATE dbo.hoc_ky SET ngay_ket_thuc='20250201' WHERE id=?",period);var after=read();assertThat(after.tag()).isNotEqualTo(before.tag());call("PUT",path()+"/xac-nhan",command(),cv,before.tag()).expect(412);}
 @Test void historyAndCommittedOperationSurviveSourceVerificationChange()throws Exception{
  var saved=save().json().path("confirmation");var body=Map.of("operationId",UUID.randomUUID().toString(),"records",List.of(Map.of("studentId",""+student,"revision",saved.path("revision").asInt())));String exportPath=BASE+"/dot-xet/"+round+"/lan-xuat";var created=call("POST",exportPath,body,cv,null).expect(201);long sourceSemester=jdbc.queryForObject("SELECT hoc_ky_id FROM dbo.mghp_dot_xet WHERE id=?",Long.class,round);
  String original=jdbc.queryForObject("SELECT trang_thai_xac_minh_moc FROM dbo.hoc_ky WHERE id=?",String.class,sourceSemester);
  try{jdbc.update("UPDATE dbo.hoc_ky SET trang_thai_xac_minh_moc=N'unverified' WHERE id=?",sourceSemester);call("GET",path(),null,cv,null).expect(503);call("GET",BASE+"/dot-xet/"+round+"/xac-nhan",null,cv,null).expect(200);call("GET",exportPath,null,cv,null).expect(200);call("POST",exportPath,body,cv,null).expect(200);call("GET",created.json().path("downloadUrl").asText(),null,cv,null).expect(200);}finally{jdbc.update("UPDATE dbo.hoc_ky SET trang_thai_xac_minh_moc=? WHERE id=?",original,sourceSemester);}
 }
 @Test void confirmationIsIdempotentAndNoteIsPerStudent()throws Exception{var saved=save();var again=call("PUT",path()+"/xac-nhan",command(),cv,saved.tag()).expect(200);assertThat(again.json().path("confirmation").path("revision")).isEqualTo(saved.json().path("confirmation").path("revision"));assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.mghp_truy_linh_ky WHERE sinh_vien_id=? AND hoc_ky_id=?",Integer.class,student,period)).isEqualTo(1);assertThat(again.json().path("note").asText()).isEqualTo("Ghi chú riêng "+period);}
 @Test void simultaneousConfirmationsHaveOnlyOneWinner()throws Exception{String tag=read().tag();try(var pool=Executors.newFixedThreadPool(2)){var gate=new CountDownLatch(1);var tasks=new ArrayList<Future<Reply>>();for(int n=0;n<2;n++)tasks.add(pool.submit(()->{gate.await();return call("PUT",path()+"/xac-nhan",command(),cv,tag);}));gate.countDown();var statuses=new ArrayList<Integer>();for(var f:tasks)statuses.add(f.get(40,TimeUnit.SECONDS).status());assertThat(statuses).containsExactlyInAnyOrder(200,412);}}
 @Test void invalidPeriodAndDuplicateSelectionAreRejected()throws Exception{String tag=read().tag();call("PUT",path()+"/xac-nhan",Map.of("semesterIds",List.of(),"note",""),cv,tag).expect(400);call("PUT",path()+"/xac-nhan",Map.of("semesterIds",List.of(""+period,""+period),"note",""),cv,tag).expect(400);call("PUT",path()+"/xac-nhan",Map.of("semesterIds",List.of("9223372036854775807"),"note",""),cv,tag).expect(400);}
 @Test void draftsAndForeignStudentsAreNotAccepted()throws Exception{long semester=jdbc.queryForObject("SELECT hoc_ky_id FROM dbo.mghp_dot_xet WHERE id=?",Long.class,round);long draft=id("INSERT dbo.mghp_dot_xet(ma_dot_xet,ten,hoc_ky_id,trang_thai) VALUES(?,N'BACKPAY TEST draft',?,N'draft')","BP-"+UUID.randomUUID(),semester);call("GET",BASE+"/dot-xet/"+draft+"/de-xuat",null,cv,null).expect(409);call("GET",BASE+"/dot-xet/"+round+"/sinh-vien/9223372036854775807",null,cv,null).expect(404);}
 @Test void scopedSearchAndPaginationUsePublishedStudentsOnly()throws Exception{String code=read().json().path("student").path("code").asText();var found=call("GET",BASE+"/dot-xet/"+round+"/de-xuat?q="+java.net.URLEncoder.encode(code,java.nio.charset.StandardCharsets.UTF_8)+"&size=1&page=0",null,cv,null).expect(200).json();assertThat(found.path("items").size()).isEqualTo(1);assertThat(found.path("items").get(0).path("studentId").asText()).isEqualTo(""+student);var literal=call("GET",BASE+"/dot-xet/"+round+"/de-xuat?q=%25%5B_",null,cv,null).expect(200).json();assertThat(literal.path("totalElements").asLong()).isZero();}
 @Test void unknownAndDuplicateQueryFieldsAreRejected()throws Exception{call("GET",BASE+"/dot-xet?size=0",null,cv,null).expect(400);call("GET",BASE+"/dot-xet?size=1&size=2",null,cv,null).expect(400);var command=new HashMap<String,Object>(command());command.put("paidTuition","1");call("PUT",path()+"/xac-nhan",command,cv,read().tag()).expect(400);}
 @Test void revokedRoleTakesEffectOnNextRequest()throws Exception{String token=identity("cv");long user=actor;call("GET",BASE+"/dot-xet",null,token,null).expect(200);jdbc.update("DELETE dbo.phan_quyen_nguoi_dung WHERE nguoi_dung_id=?",user);call("GET",BASE+"/dot-xet",null,token,null).expect(403);}
 @Test void exportReplayAndReDownloadPreserveFrozenData()throws Exception{
  var saved=save().json().path("confirmation");var op=UUID.randomUUID().toString();var body=Map.of("operationId",op,"records",List.of(Map.of("studentId",""+student,"revision",saved.path("revision").asInt())));String path=BASE+"/dot-xet/"+round+"/lan-xuat";
  var created=call("POST",path,body,cv,null).expect(201);call("POST",path,body,cv,null).expect(200);String url=created.json().path("downloadUrl").asText();var old=call("GET",url,null,cv,null).expect(200);
  jdbc.update("UPDATE dbo.hoc_phi_sinh_vien_ky SET hoc_phi_da_nop=8900000 WHERE id=?",fee);var again=call("GET",url,null,cv,null).expect(200);
  try(var b1=org.apache.poi.ss.usermodel.WorkbookFactory.create(new java.io.ByteArrayInputStream(old.bytes()));var b2=org.apache.poi.ss.usermodel.WorkbookFactory.create(new java.io.ByteArrayInputStream(again.bytes()))){assertThat(b1.getSheetAt(0).getRow(1).getCell(6).getNumericCellValue()).isEqualTo(7800000);assertThat(b2.getSheetAt(0).getRow(1).getCell(6).getNumericCellValue()).isEqualTo(7800000);}
  call("POST",path,Map.of("operationId",op,"records",List.of(Map.of("studentId",""+student,"revision",saved.path("revision").asInt()+1))),cv,null).expect(409);
  call("POST",path,Map.of("operationId",UUID.randomUUID().toString(),"records",body.get("records")),cv,null).expect(409);
 }
 @Test void auditFailureRollsBackConfirmationAndPeriods()throws Exception{
  var before=jdbc.queryForList("SELECT id,lan_sua_doi,ghi_chu FROM dbo.mghp_truy_linh_xac_nhan WHERE dot_xet_id=? AND sinh_vien_id=?",round,student);
  jdbc.execute("CREATE TRIGGER dbo.tr_backpay_test_audit_fail ON dbo.nhat_ky_thao_tac AFTER INSERT AS IF EXISTS(SELECT 1 FROM inserted WHERE hanh_dong=N'MGHP_BACKPAY_CONFIRM') THROW 51965,N'BACKPAY TEST AUDIT FAULT',1");
  try{call("PUT",path()+"/xac-nhan",command(),cv,read().tag()).expect(500);}finally{jdbc.execute("DROP TRIGGER dbo.tr_backpay_test_audit_fail");}
  assertThat(jdbc.queryForList("SELECT id,lan_sua_doi,ghi_chu FROM dbo.mghp_truy_linh_xac_nhan WHERE dot_xet_id=? AND sinh_vien_id=?",round,student)).isEqualTo(before);
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.mghp_truy_linh_ky WHERE sinh_vien_id=? AND hoc_ky_id=?",Integer.class,student,period)).isZero();
 }
}

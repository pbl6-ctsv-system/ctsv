package pbl6.ctsv.hocbong.kkht.dotxet;

import com.fasterxml.jackson.databind.*;
import jakarta.persistence.EntityManager;
import java.io.*;
import java.net.*;
import java.net.http.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Supplier;
import javax.sql.DataSource;
import org.apache.pdfbox.pdmodel.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.autoconfigure.orm.jpa.HibernateJpaAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.*;
import pbl6.ctsv.hocbong.access.*;
import pbl6.ctsv.hocbong.files.*;
import pbl6.ctsv.hocbong.kkht.phamvi.repository.PhamViRepository;
import pbl6.ctsv.hocbong.kkht.xet.repository.LanXetRepository;
import pbl6.ctsv.hocbong.nhatky.NhatKyHocBongWriter;
import pbl6.ctsv.hocbong.tailieu.config.TaiLieuConfiguration;
import pbl6.ctsv.hocbong.tailieu.controller.TaiLieuController;
import pbl6.ctsv.hocbong.tailieu.dto.TaiLieuDtos;
import pbl6.ctsv.hocbong.tailieu.dto.TaiLieuDtos.*;
import pbl6.ctsv.hocbong.tailieu.repository.TaiLieuRepository;
import pbl6.ctsv.hocbong.tailieu.service.TaiLieuService;
import pbl6.ctsv.hocbong.web.*;
import pbl6.ctsv.shared.files.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Real Tomcat, JPA/SQL, upload ledger, PDF validation and two connections.
 * Auth/grants and remote storage are explicit STUB. Retains only marked synthetic documents/files. */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,classes=TaiLieuHttpSqlIT.App.class,properties={"ctsv.foundation.enabled=true","ctsv.files.enabled=true","ctsv.files.cloudinary.enabled=false","ctsv.files.reconciliation.enabled=false","spring.flyway.enabled=false","spring.sql.init.mode=never","server.address=127.0.0.1","ctsv.auth.origins[0]=https://ctsv.example.test"})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class TaiLieuHttpSqlIT {
 static final TaiLieuSqlIT data=new TaiLieuSqlIT();static HsiDuLieuSqlIT.Fixture fixture;static long run;static boolean ready;
 static final AuthAccess.Principal other=new AuthAccess.Principal("SYN-T081-no-permission",UUID.randomUUID(),0);
 static synchronized void initialize()throws Exception{if(ready)return;
  data.h.base.fund.hsi.groups.db=new HocBongSqlFixture(){@Override DataSource database()throws Exception{
   var ds=Nctdt07TestDatabase.source(Nctdt07TestDatabase.Target.UPGRADE);
   assertThat(java.nio.file.Files.exists(TaiLieuMigrationSqlIT.RECORD)).as("Run the V94 preservation proof before committed HTTP fixtures").isTrue();
   assertThat(new JdbcTemplate(ds).queryForObject("SELECT COUNT(*) FROM dbo.flyway_schema_history WHERE version=N'94' AND success=1",Integer.class)).isEqualTo(1);
   return Nctdt07TestDatabase.migrate(Nctdt07TestDatabase.Target.UPGRADE,null);
  }};
  data.setup();var db=data.h.db();
  fixture=db.json.readValue(db.jdbc.queryForObject("SELECT CONVERT(nvarchar(max),value) FROM sys.extended_properties WHERE class=0 AND name=N'hoc_bong_nctdt07_upgrade_fixture'",String.class),HsiDuLieuSqlIT.Fixture.class);
  data.owner=fixture.base().actor().userId();
  assertThat(db.jdbc.queryForObject("SELECT dia_chi_email FROM dbo.nguoi_dung WHERE id=?",String.class,data.owner)).startsWith("SYN-HB-T037-");
  run=db.jdbc.queryForObject("SELECT TOP(1) id FROM dbo.kkht_lan_xet WHERE dot_xet_id=? AND trang_thai=N'succeeded' AND published_generation IS NOT NULL ORDER BY id DESC",Long.class,fixture.round());
  when(data.auth.verifyAccessToken("cv")).thenReturn(data.principal);when(data.auth.verifyAccessToken("sv")).thenReturn(other);
  when(db.identities.identify(eq(data.principal),anyBoolean())).thenReturn(new FoundationAccess.Identity(data.owner,null,data.principal));
  when(db.identities.identify(eq(other),anyBoolean())).thenReturn(new FoundationAccess.Identity(data.owner+1000000,null,other));
  long role=db.jdbc.queryForObject("SELECT id FROM dbo.vai_tro WHERE ma=N'cv_ctsv'",Long.class);
  when(db.roles.findActiveGlobalRole(data.owner,"HOC_BONG","cv_ctsv")).thenReturn(Optional.of(new FoundationRoleAccess.ActiveRole(role)));ready=true;
 }
 @Configuration(proxyBeanMethods=false) @EnableAutoConfiguration(exclude=HibernateJpaAutoConfiguration.class)
 @ComponentScan(basePackageClasses=ManagedFiles.class)
 @Import({TaiLieuConfiguration.class,TaiLieuController.class,TepHocBongConfiguration.class,TepHocBongController.class,HocBongErrors.class,HocBongWebConfiguration.class})
 static class App {
  @Bean DataSource source()throws Exception{initialize();return data.h.db().ds;}
  @Bean EntityManager entityManager(DataSource ignored){return data.h.db().em;}
  @Bean PlatformTransactionManager transactionManager(DataSource ignored){return data.h.db().context.getBean(PlatformTransactionManager.class);}
  @Bean JdbcTemplate jdbc(DataSource ds){return new JdbcTemplate(ds);}
  @Bean ObjectMapper mapper(){return new ObjectMapper().findAndRegisterModules();}
  @Bean AuthAccess auth(DataSource ignored){return data.auth;}
  @Bean FoundationAccess identity(DataSource ignored){return data.h.db().identities;}
  @Bean FoundationRoleAccess roles(DataSource ignored){return data.h.db().roles;}
  @Bean FoundationAuthzPort permissions(DataSource ignored){return data.authz;}
  @Bean HocBongAccess access(PlatformTransactionManager tm,FoundationAccess identity,FoundationRoleAccess roles,FoundationAuthzPort authz){return new HocBongAccess(tm,identity,roles,authz);}
  @Bean LanXetRepository runs(DataSource ignored){return data.h.base.repo;}
  @Bean PhamViRepository scopes(DataSource ignored){return data.h.db().context.getBean(PhamViRepository.class);}
  @Bean NhatKyHocBongWriter audit(DataSource ignored){return data.h.base.fund.wiring.getBean(NhatKyHocBongWriter.class);}
  @Bean PrivateFileStorage storage(){return data.remote;}
  @Bean org.springframework.boot.web.servlet.FilterRegistrationBean<jakarta.servlet.Filter> syntheticEntry(DataSource ignored){
   // Explicit L0/L1 identity STUB; production obtains this from Foundation's shared entry filter.
   jakarta.servlet.Filter filter=(request,response,chain)->{var r=(jakarta.servlet.http.HttpServletRequest)request;String token=r.getHeader("Authorization");
    if(r.getRequestURI().contains("/hoc-bong/quan-ly/")){
     if("Bearer cv".equals(token))FoundationAuthzRequestContext.bindIdentity(r,new FoundationAuthzPort.UserIdentity(data.owner,null,901L));
     else if("Bearer sv".equals(token))FoundationAuthzRequestContext.bindIdentity(r,new FoundationAuthzPort.UserIdentity(data.owner+1000000,null,null));
    }chain.doFilter(request,response);
   };var registration=new org.springframework.boot.web.servlet.FilterRegistrationBean<>(filter);registration.setOrder(-100);return registration;
  }
 }
 @Autowired TaiLieuService service;@Autowired TaiLieuRepository repository;@Autowired TepHocBongService fileService;@Autowired ManagedFiles files;
 @LocalServerPort int port;
 final HttpClient client=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();final ObjectMapper json=new ObjectMapper();
 <T>T tx(Supplier<T> work){return data.h.db().tx.execute(s->work.get());}
 @BeforeEach void grants(){data.allowed.set(true);data.granted.clear();data.granted.addAll(Set.of(QuyenHocBong.READ,QuyenHocBong.DECISION,QuyenHocBong.UPLOAD));data.remote.afterDownload=()->{};}
 @AfterAll void close(){data.close();}
 String base(){return "/api/ctsv/hoc-bong/quan-ly/kkht/dot-xet/"+fixture.round()+"/lan-xet/"+run+"/tai-lieu";}
 String resultTag(){return tx(()->"\""+data.h.base.repo.doc(run).getResultHash()+"\"");}
 byte[] pdf(String title)throws Exception{try(var document=new PDDocument();var out=new ByteArrayOutputStream()){document.addPage(new PDPage());document.getDocumentInformation().setTitle("SYN-HB-T081 "+title);document.save(out);return out.toByteArray();}}
 HttpRequest.Builder request(String path,String token){return HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+path)).timeout(Duration.ofSeconds(25)).header("Authorization","Bearer "+token);}
 HttpResponse<byte[]> send(HttpRequest r)throws Exception{return client.send(r,HttpResponse.BodyHandlers.ofByteArray());}
 HttpResponse<byte[]> get(String path,String token)throws Exception{return send(request(path,token).header("Accept",TaiLieuDtos.MEDIA_TYPE).GET().build());}
 JsonNode body(HttpResponse<byte[]> r)throws Exception{return json.readTree(r.body());}
 JsonNode upload(byte[] bytes)throws Exception{var multipart=TepTestFixture.request(bytes,"SYN-HB-T081 fixture.pdf");var r=send(request("/api/ctsv/hoc-bong/quan-ly/tep","cv").header("Idempotency-Key",UUID.randomUUID().toString()).header("Content-Type",multipart.getContentType()).POST(HttpRequest.BodyPublishers.ofByteArray(multipart.getContentAsByteArray())).build());assertThat(r.statusCode()).as(new String(r.body())).isEqualTo(201);return body(r);}
 HttpRequest create(JsonNode file,UUID key){return request(base(),"cv").header("Accept",TaiLieuDtos.MEDIA_TYPE).header("Content-Type","application/json").header("Idempotency-Key",key.toString()).header("If-Match",resultTag()).POST(HttpRequest.BodyPublishers.ofString("{\"type\":\"BIEN_BAN_HOI_DONG\",\"scope\":{\"kind\":\"round\"},\"fileId\":\""+file.path("id").asText()+"\",\"sha256\":\""+file.path("sha256").asText()+"\"}")).build();}
 HttpRequest replace(String id,JsonNode file,String tag){return request(base()+"/"+id,"cv").header("Accept",TaiLieuDtos.MEDIA_TYPE).header("Content-Type","application/json").header("If-Match",tag).PUT(HttpRequest.BodyPublishers.ofString("{\"fileId\":\""+file.path("id").asText()+"\",\"sha256\":\""+file.path("sha256").asText()+"\"}")).build();}
 @Test void uploadBindAppendReadOldBytesAndFreezeWithDecisionPermissionAlone()throws Exception{
  byte[] oldBytes=pdf("original"),newBytes=pdf("replacement");var a=upload(oldBytes);UUID key=UUID.randomUUID();var created=send(create(a,key));assertThat(created.statusCode()).as(new String(created.body())).isEqualTo(201);String id=body(created).path("id").asText(),tag=created.headers().firstValue("ETag").orElseThrow();
  var b=upload(newBytes);var changed=send(replace(id,b,tag));assertThat(changed.statusCode()).as(new String(changed.body())).isEqualTo(200);assertThat(body(changed).path("version").path("number").asInt()).isEqualTo(2);
  assertThat(body(get(base()+"/"+id+"/phien/1","cv")).path("file").path("id").asText()).isEqualTo(a.path("id").asText());
  assertThat(get("/api/ctsv/hoc-bong/tep/"+a.path("id").asText()+"/noi-dung","cv").body()).containsExactly(oldBytes);
  var shared=get("/api/ctsv/tep/"+b.path("id").asText()+"/noi-dung","cv");assertThat(shared.statusCode()).as(new String(shared.body())).isEqualTo(200);assertThat(shared.body()).containsExactly(newBytes);
  String newTag=changed.headers().firstValue("ETag").orElseThrow();long version=Long.parseLong(body(changed).path("version").path("id").asText());
  tx(()->service.khoa(fixture.round(),run,Long.parseLong(id),version,b.path("sha256").asText(),newTag,fixture.base().actor()));var locked=get(base()+"/"+id,"cv");assertThat(body(locked).path("state").asText()).isEqualTo("locked");assertThat(send(replace(id,a,locked.headers().firstValue("ETag").orElseThrow())).statusCode()).isEqualTo(409);
 }
 @Test void concurrentHttpCreateReplaysOneCommitAndRejectsOtherActor()throws Exception{
  var file=upload(pdf("same receipt"));UUID key=UUID.randomUUID();var command=create(file,key);var first=client.sendAsync(command,HttpResponse.BodyHandlers.ofByteArray());var second=client.sendAsync(command,HttpResponse.BodyHandlers.ofByteArray());var a=first.get(35,TimeUnit.SECONDS);var b=second.get(35,TimeUnit.SECONDS);assertThat(List.of(a.statusCode(),b.statusCode())).containsExactlyInAnyOrder(201,200);assertThat(body(a).path("id")).isEqualTo(body(b).path("id"));
  assertThat(tx(()->data.h.db().jdbc.queryForObject("SELECT COUNT(*) FROM dbo.hb_tai_lieu_nghiep_vu WHERE nguoi_tao_id=? AND ma_lenh_tao=?",Integer.class,data.owner,key))).isEqualTo(1);
  assertThat(get(base()+"/lenh/"+key,"sv").statusCode()).isEqualTo(403);
  data.granted.remove(QuyenHocBong.READ);assertThat(get("/api/ctsv/hoc-bong/tep/"+file.path("id").asText(),"cv").statusCode()).isEqualTo(403);assertThat(get("/api/ctsv/tep/"+file.path("id").asText()+"/noi-dung","cv").statusCode()).isEqualTo(404);
 }
 @Test void concurrentReplaceHasOneWinnerAndKeepsAllCommittedVersions()throws Exception{
  var a=upload(pdf("CAS original"));var made=send(create(a,UUID.randomUUID()));assertThat(made.statusCode()).isEqualTo(201);String id=body(made).path("id").asText(),tag=made.headers().firstValue("ETag").orElseThrow();var b=upload(pdf("CAS second"));var c=upload(pdf("CAS third"));
  var x=client.sendAsync(replace(id,b,tag),HttpResponse.BodyHandlers.ofByteArray());var y=client.sendAsync(replace(id,c,tag),HttpResponse.BodyHandlers.ofByteArray());assertThat(List.of(x.get(35,TimeUnit.SECONDS).statusCode(),y.get(35,TimeUnit.SECONDS).statusCode())).containsExactlyInAnyOrder(200,412);assertThat(body(get(base()+"/"+id+"/phien","cv")).path("totalElements").asInt()).isEqualTo(2);
 }
 @Test void detailWaitsForWriterAndReturnsOneCommittedVersionAndEtag()throws Exception{
  var a=upload(pdf("read original"));var made=send(create(a,UUID.randomUUID()));assertThat(made.statusCode()).isEqualTo(201);String id=body(made).path("id").asText(),tag=made.headers().firstValue("ETag").orElseThrow();var b=upload(pdf("read replacement"));var written=new CountDownLatch(1);var release=new CountDownLatch(1);
  try(var pool=Executors.newSingleThreadExecutor()){
   var writer=pool.submit(()->tx(()->{var result=service.thay(fixture.round(),run,Long.parseLong(id),new Thay(Long.parseLong(b.path("id").asText()),b.path("sha256").asText()),tag,fixture.base().actor());written.countDown();try{if(!release.await(10,TimeUnit.SECONDS))throw new AssertionError("reader did not release writer");}catch(InterruptedException e){throw new AssertionError(e);}return result;}));
   try{assertThat(written.await(15,TimeUnit.SECONDS)).isTrue();var read=client.sendAsync(request(base()+"/"+id,"cv").header("Accept",TaiLieuDtos.MEDIA_TYPE).GET().build(),HttpResponse.BodyHandlers.ofByteArray());assertThatThrownBy(()->read.get(200,TimeUnit.MILLISECONDS)).isInstanceOf(TimeoutException.class);release.countDown();var expected=writer.get(15,TimeUnit.SECONDS);var result=read.get(15,TimeUnit.SECONDS);assertThat(result.statusCode()).isEqualTo(200);assertThat(result.headers().firstValue("ETag")).contains(expected.etag());assertThat(body(result).path("version").path("number").asInt()).isEqualTo(2);assertThat(body(result).path("version").path("file").path("id").asText()).isEqualTo(b.path("id").asText());}finally{release.countDown();}
  }
 }
 @Test void revokeAfterStorageDownloadPreventsPdfResponse()throws Exception{
  var a=upload(pdf("late revoke"));var made=send(create(a,UUID.randomUUID()));assertThat(made.statusCode()).isEqualTo(201);data.remote.afterDownload=()->data.allowed.set(false);var response=get("/api/ctsv/hoc-bong/tep/"+a.path("id").asText()+"/noi-dung","cv");assertThat(response.statusCode()).isEqualTo(403);assertThat(response.headers().firstValue("Content-Type").orElse("")).doesNotContain("application/pdf");
 }
 @Test void freezingWaitsForFileBeforeVersionAndDoesNotDeadlockWithRejectedBinder()throws Exception{
  var a=upload(pdf("freeze lock order"));var made=send(create(a,UUID.randomUUID()));assertThat(made.statusCode()).isEqualTo(201);long id=Long.parseLong(body(made).path("id").asText()),version=Long.parseLong(body(made).path("version").path("id").asText()),file=Long.parseLong(a.path("id").asText());String tag=made.headers().firstValue("ETag").orElseThrow();var held=new CountDownLatch(1);var freezeStarted=new CountDownLatch(1);
  try(var pool=Executors.newFixedThreadPool(2)){
   var binder=pool.submit(()->tx(()->{files.forBinding(TepHocBongService.SCOPE,file);held.countDown();try{assertThat(freezeStarted.await(10,TimeUnit.SECONDS)).isTrue();}catch(InterruptedException e){throw new AssertionError(e);}
    long until=System.nanoTime()+TimeUnit.SECONDS.toNanos(5);int blocked=0;while(blocked==0&&System.nanoTime()<until){blocked=data.h.db().jdbc.queryForObject("SELECT COUNT(*) FROM sys.dm_exec_requests WHERE blocking_session_id=@@SPID AND wait_type LIKE N'LCK_M_%'",Integer.class);Thread.onSpinWait();}assertThat(blocked).as("freeze is waiting for this transaction's file lock").isGreaterThan(0);
    assertThatThrownBy(()->fileService.requireBindableForDecision(fixture.base().actor(),file,a.path("sha256").asText())).hasMessage("FILE_ALREADY_BOUND");return true;
   }));
   var freeze=pool.submit(()->{assertThat(held.await(10,TimeUnit.SECONDS)).isTrue();freezeStarted.countDown();return tx(()->service.khoa(fixture.round(),run,id,version,a.path("sha256").asText(),tag,fixture.base().actor()));});
   assertThat(binder.get(20,TimeUnit.SECONDS)).isTrue();assertThat(freeze.get(20,TimeUnit.SECONDS).lockedAt()).isNotNull();
  }
 }
}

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
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,classes=HoiDongHttpSqlIT.App.class,properties={"ctsv.foundation.enabled=true","ctsv.files.enabled=true","ctsv.files.cloudinary.enabled=false","ctsv.files.reconciliation.enabled=false","spring.flyway.enabled=false","spring.sql.init.mode=never","server.address=127.0.0.1","ctsv.auth.origins[0]=https://ctsv.example.test"})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class HoiDongHttpSqlIT {
 static final TaiLieuSqlIT data=new TaiLieuSqlIT();static HsiDuLieuSqlIT.Fixture fixture;static long run;static boolean ready;
 static final AuthAccess.Principal other=new AuthAccess.Principal("SYN-T081-no-permission",UUID.randomUUID(),0);
 static synchronized void initialize()throws Exception{if(ready)return;
  data.h.base.fund.hsi.groups.db=new HocBongSqlFixture(){@Override DataSource database()throws Exception{
   var ds=Nctdt07TestDatabase.source(Nctdt07TestDatabase.Target.UPGRADE);
   assertThat(java.nio.file.Files.exists(java.nio.file.Path.of("target/t08-2-upgrade-preservation.json"))).as("Run the V95 preservation proof before committed HTTP fixtures").isTrue();
   assertThat(new JdbcTemplate(ds).queryForObject("SELECT COUNT(*) FROM dbo.flyway_schema_history WHERE version=N'96' AND success=1",Integer.class)).isEqualTo(1);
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
 @Import({pbl6.ctsv.hocbong.kkht.hoidong.config.HoiDongConfiguration.class,pbl6.ctsv.hocbong.kkht.hoidong.controller.HoiDongController.class,TaiLieuConfiguration.class,TaiLieuController.class,TepHocBongConfiguration.class,TepHocBongController.class,HocBongErrors.class,HocBongWebConfiguration.class})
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
  @Bean pbl6.ctsv.hocbong.kkht.dotxet.repository.DotXetRepository rounds(DataSource ignored){return data.h.db().context.getBean(pbl6.ctsv.hocbong.kkht.dotxet.repository.DotXetRepository.class);}
  @Bean pbl6.ctsv.hocbong.api.QuyTacApDungAccess rules(DataSource ignored){return data.h.db().context.getBean(pbl6.ctsv.hocbong.api.QuyTacApDungAccess.class);}
  @Bean pbl6.ctsv.hocbong.kkht.xet.service.KetQuaHoanTatService proofs(DataSource ignored){return (pbl6.ctsv.hocbong.kkht.xet.service.KetQuaHoanTatService)data.h.proofs();}
  @Bean pbl6.ctsv.hocbong.kkht.banxuat.service.BanXuatService exports(DataSource ignored){return BanXuatSqlIT.service(data.h);}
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
 @Autowired pbl6.ctsv.hocbong.kkht.hoidong.service.HoiDongService council;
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

 String councilBase(){return base().replace("/tai-lieu","/hoi-dong");}
 static final String MEDIA=pbl6.ctsv.hocbong.kkht.hoidong.dto.HoiDongDtos.MEDIA_TYPE;
 static final java.util.concurrent.atomic.AtomicLong AMOUNT=new java.util.concurrent.atomic.AtomicLong(System.currentTimeMillis());
 HttpResponse<byte[]> readCouncil(String path)throws Exception{return send(request(path,"cv").header("Accept",MEDIA).GET().build());}
 JsonNode context()throws Exception{var r=readCouncil(councilBase());assertThat(r.statusCode()).as(new String(r.body())).isEqualTo(200);assertThat(body(r).path("canSave").asBoolean()).isTrue();return body(r);}
 long result(){return tx(()->data.h.db().jdbc.queryForObject("SELECT TOP(1) id FROM dbo.kkht_ket_qua_xet WHERE lan_xet_id=? AND ket_qua_dieu_kien='DAT' ORDER BY id",Long.class,run));}
 com.fasterxml.jackson.databind.node.ObjectNode command(JsonNode c,boolean changed){var v=json.createObjectNode();v.put("resultHash",c.path("resultHash").asText());if(c.path("current").isNull())v.putNull("baseRevisionId");else v.put("baseRevisionId",c.path("current").path("id").asText());v.putObject("selection").put("mode","all");var a=v.putArray("changes");if(changed)a.addObject().put("resultId",""+result()).put("finalAmount",""+AMOUNT.incrementAndGet()).put("reason","SYN-HB-T082 HTTP Council fixture");v.put("confirmAdjustmentRemoval",true);return v;}
 HttpRequest saveRequest(JsonNode command,String tag,UUID key){return request(councilBase(),"cv").header("Accept",MEDIA).header("Content-Type","application/json").header("If-Match",tag).header("Idempotency-Key",key.toString()).POST(HttpRequest.BodyPublishers.ofString(command.toString())).build();}
 HttpResponse<byte[]> saveChanged()throws Exception{var c=context();var r=send(saveRequest(command(c,true),c.path("councilEtag").asText(),UUID.randomUUID()));assertThat(r.statusCode()).as(new String(r.body())).isEqualTo(201);return r;}
 @Test void httpPreviewSaveExactHistorySearchAndReadOnlyAuthorization()throws Exception{
  var c=context();var cmd=command(c,true);long before=tx(()->data.h.db().jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.hb_phien_ket_qua_hoi_dong",Long.class));
  var preview=send(request(councilBase()+"/xem-truoc","cv").header("Accept",MEDIA).header("Content-Type","application/json").POST(HttpRequest.BodyPublishers.ofString(cmd.toString())).build());assertThat(preview.statusCode()).as(new String(preview.body())).isEqualTo(200);assertThat(tx(()->data.h.db().jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.hb_phien_ket_qua_hoi_dong",Long.class))).isEqualTo(before);
  var saved=send(saveRequest(cmd,c.path("councilEtag").asText(),UUID.randomUUID()));assertThat(saved.statusCode()).as(new String(saved.body())).isEqualTo(201);String id=body(saved).path("id").asText();
  var rows=readCouncil(councilBase()+"/phien/"+id+"/ket-qua?size=1&decision=CAP");assertThat(rows.statusCode()).isEqualTo(200);assertThat(body(rows).path("items").size()).isEqualTo(1);assertThat(body(rows).path("items").get(0).path("autoResult").path("level").asText()).isIn("A","B","C");
  assertThat(body(readCouncil(councilBase()+"/phien")).path("totalElements").asLong()).isGreaterThan(0);assertThat(readCouncil(councilBase()+"/phien/"+id).headers().firstValue("ETag")).isEqualTo(saved.headers().firstValue("ETag"));
  data.granted.remove(QuyenHocBong.DECISION);assertThat(readCouncil(councilBase()+"/phien/"+id).statusCode()).isEqualTo(200);assertThat(send(saveRequest(cmd,"\"old\"",UUID.randomUUID())).statusCode()).isEqualTo(403);
  assertThat(send(request(councilBase()+"/phien/"+id,"sv").header("Accept",MEDIA).GET().build()).statusCode()).isEqualTo(403);
 }
 @Test void concurrentSameRequestReturnsOneCommitAndReplay()throws Exception{
  var c=context();UUID key=UUID.randomUUID();var req=saveRequest(command(c,true),c.path("councilEtag").asText(),key);var a=client.sendAsync(req,HttpResponse.BodyHandlers.ofByteArray());var b=client.sendAsync(req,HttpResponse.BodyHandlers.ofByteArray());var x=a.get(35,TimeUnit.SECONDS);var y=b.get(35,TimeUnit.SECONDS);assertThat(List.of(x.statusCode(),y.statusCode())).as(new String(x.body())+new String(y.body())).containsExactlyInAnyOrder(201,200);assertThat(body(x).path("id")).isEqualTo(body(y).path("id"));assertThat(body(readCouncil(councilBase()+"/lenh/"+key)).path("revisionId")).isEqualTo(body(x).path("id"));
 }
 @Test void twoEditorsOnSameBaseHaveOneWinnerAndNoLostUpdate()throws Exception{
  var c=context();var a=client.sendAsync(saveRequest(command(c,true),c.path("councilEtag").asText(),UUID.randomUUID()),HttpResponse.BodyHandlers.ofByteArray());var b=client.sendAsync(saveRequest(command(c,true),c.path("councilEtag").asText(),UUID.randomUUID()),HttpResponse.BodyHandlers.ofByteArray());var x=a.get(35,TimeUnit.SECONDS);var y=b.get(35,TimeUnit.SECONDS);assertThat(List.of(x.statusCode(),y.statusCode())).as(new String(x.body())+new String(y.body())).containsExactlyInAnyOrder(201,412);
 }
 @Test void noopReceiptSurvivesNewRevisionAndRejectsKeyReuse()throws Exception{
  saveChanged();var c=context();UUID key=UUID.randomUUID();var cmd=command(c,false);var r=send(saveRequest(cmd,c.path("councilEtag").asText(),key));assertThat(r.statusCode()).as(new String(r.body())).isEqualTo(200);assertThat(r.headers().firstValue("Unchanged")).contains("true");String id=body(r).path("id").asText();saveChanged();var replay=send(saveRequest(cmd,"\"stale\"",key));assertThat(replay.statusCode()).isEqualTo(200);assertThat(body(replay).path("id").asText()).isEqualTo(id);assertThat(replay.headers().firstValue("Idempotency-Replayed")).contains("true");assertThat(send(saveRequest(command(context(),true),"\"stale\"",key)).statusCode()).isEqualTo(409);
 }
 @Test void councilPdfUploadBindingAndReplacementKeepExactDataset()throws Exception{
  var saved=saveChanged();String id=body(saved).path("id").asText();var file=upload(pdf("Council exact dataset"));String payload=json.createObjectNode().put("type","BIEN_BAN_HOI_DONG").set("scope",json.createObjectNode().put("kind","round")).toString();var body=json.readTree(payload).deepCopy();((com.fasterxml.jackson.databind.node.ObjectNode)body).put("fileId",file.path("id").asText()).put("sha256",file.path("sha256").asText());
  var made=send(request(councilBase()+"/phien/"+id+"/tai-lieu","cv").header("Accept",TaiLieuDtos.MEDIA_TYPE).header("Content-Type","application/json").header("If-Match",saved.headers().firstValue("ETag").orElseThrow()).header("Idempotency-Key",UUID.randomUUID().toString()).POST(HttpRequest.BodyPublishers.ofString(body.toString())).build());assertThat(made.statusCode()).as(new String(made.body())).isEqualTo(201);long doc=Long.parseLong(body(made).path("id").asText());
  assertThat(tx(()->repository.doc(doc).getPhienKetQuaId())).isEqualTo(Long.valueOf(id));long version=Long.parseLong(body(made).path("version").path("id").asText());assertThat(tx(()->data.h.db().jdbc.queryForObject("SELECT sha256_tap_du_lieu FROM dbo.phien_ban_van_ban WHERE id=?",String.class,version))).isEqualTo(body(saved).path("datasetHash").asText());
  assertThat(get("/api/ctsv/hoc-bong/tep/"+file.path("id").asText()+"/noi-dung","cv").statusCode()).isEqualTo(200);
 }
 @Test void contextWaitsForCouncilCommitAndReturnsCoherentRevision()throws Exception{
  var c=context();var cmd=pbl6.ctsv.hocbong.kkht.hoidong.validation.HoiDongValidator.command(command(c,true));var written=new CountDownLatch(1);var release=new CountDownLatch(1);
  try(var pool=Executors.newSingleThreadExecutor()){
   var writer=pool.submit(()->tx(()->{var result=council.luu(fixture.round(),run,cmd,UUID.randomUUID(),c.path("councilEtag").asText(),fixture.base().actor());written.countDown();try{assertThat(release.await(10,TimeUnit.SECONDS)).isTrue();}catch(InterruptedException e){throw new AssertionError(e);}return result;}));
   try{assertThat(written.await(15,TimeUnit.SECONDS)).isTrue();var read=client.sendAsync(request(councilBase(),"cv").header("Accept",MEDIA).GET().build(),HttpResponse.BodyHandlers.ofByteArray());assertThatThrownBy(()->read.get(200,TimeUnit.MILLISECONDS)).isInstanceOf(TimeoutException.class);release.countDown();var expected=writer.get(15,TimeUnit.SECONDS);var response=read.get(15,TimeUnit.SECONDS);assertThat(response.statusCode()).isEqualTo(200);assertThat(body(response).path("current").path("id").asText()).isEqualTo(expected.view().body().id());assertThat(response.headers().firstValue("ETag")).contains(expected.view().etag());}finally{release.countDown();}
  }
 }
}

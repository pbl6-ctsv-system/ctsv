package pbl6.ctsv.hocbong.kkht.dotxet;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import java.io.ByteArrayInputStream;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.*;
import javax.sql.DataSource;
import org.apache.poi.ss.usermodel.WorkbookFactory;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.*;
import org.springframework.boot.autoconfigure.orm.jpa.HibernateJpaAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.*;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.*;
import pbl6.ctsv.hocbong.access.HocBongAccess;
import pbl6.ctsv.hocbong.api.QuyTacApDungAccess;
import pbl6.ctsv.hocbong.kkht.banxuat.config.BanXuatConfiguration;
import pbl6.ctsv.hocbong.kkht.banxuat.controller.BanXuatController;
import pbl6.ctsv.hocbong.kkht.banxuat.service.BanXuatExcel;
import pbl6.ctsv.hocbong.kkht.dotxet.dto.DotXetNhomDtos;
import pbl6.ctsv.hocbong.kkht.dotxet.repository.DotXetRepository;
import pbl6.ctsv.hocbong.kkht.xet.dto.KetQuaDtos;
import pbl6.ctsv.hocbong.kkht.xet.repository.*;
import pbl6.ctsv.hocbong.kkht.xet.service.*;
import pbl6.ctsv.hocbong.nhatky.NhatKyHocBongWriter;
import pbl6.ctsv.hocbong.web.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Actual HTTP/JPA/SQL/new configuration. Auth identity/grant doubles; no storage bean/provider. */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,classes=BanXuatHttpSqlIT.App.class,properties={"ctsv.foundation.enabled=true","ctsv.files.cloudinary.enabled=false","spring.flyway.enabled=false","spring.sql.init.mode=never","server.address=127.0.0.1","ctsv.auth.origins[0]=https://ctsv.example.test"})
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class BanXuatHttpSqlIT {
 static final PipelineCommitSqlIT data=new PipelineCommitSqlIT();static boolean ready;
 static final AtomicBoolean allowed=new AtomicBoolean(true),failAudit=new AtomicBoolean();static final AtomicReference<UUID> lostAck=new AtomicReference<>();
 static synchronized void initialize()throws Exception{if(!ready){data.setup();ready=true;}}
 @Configuration(proxyBeanMethods=false) @EnableAutoConfiguration(exclude=HibernateJpaAutoConfiguration.class)
 @Import({BanXuatConfiguration.class,BanXuatController.class,HocBongErrors.class,HocBongWebConfiguration.class})
 static class App {
  @Bean DataSource source()throws Exception{initialize();return data.h.db().ds;}
  @Bean EntityManager entityManager(DataSource ignored){return data.h.db().em;}
  @Bean ObjectMapper mapper(){return new ObjectMapper().findAndRegisterModules().disable(com.fasterxml.jackson.databind.SerializationFeature.WRITE_DATES_AS_TIMESTAMPS);}
  @Bean PlatformTransactionManager transactionManager(DataSource ignored){
   var delegate=data.h.db().context.getBean(PlatformTransactionManager.class);
   return new PlatformTransactionManager(){
    public TransactionStatus getTransaction(TransactionDefinition d){return delegate.getTransaction(d);}
    public void rollback(TransactionStatus s){delegate.rollback(s);}
    public void commit(TransactionStatus s){UUID key=lostAck.get();boolean committed=s.isNewTransaction()&&key!=null&&data.h.db().jdbc.queryForObject("SELECT COUNT(*) FROM dbo.hb_ban_xuat WHERE request_id=?",Integer.class,key)==1;delegate.commit(s);if(committed&&lostAck.compareAndSet(key,null))throw new TransactionSystemException("SYN export acknowledgement lost",new java.sql.SQLException("SYN after real COMMIT","08S01"));}
   };
  }
  @Bean AuthAccess auth(DataSource ignored){var auth=mock(AuthAccess.class);when(auth.verifyAccessToken("cv")).thenReturn(data.h.base.principal);when(auth.verifyAccessToken("sv")).thenReturn(new AuthAccess.Principal("SV",UUID.randomUUID(),0));return auth;}
  @Bean FoundationAccess identity(DataSource ignored){return (p,online,capability)->new FoundationAccess.Identity(p.accountId().equals(data.h.base.principal.accountId())?data.fixture.base().actor().userId():data.fixture.base().actor().userId()+1000,null,p);}
  @Bean FoundationRoleAccess roleAccess(DataSource ignored){return (user,module,role)->allowed.get()&&user==data.fixture.base().actor().userId()?Optional.of(new FoundationRoleAccess.ActiveRole(data.fixture.base().actor().roleId())):Optional.empty();}
  @Bean HocBongAccess access(PlatformTransactionManager manager,FoundationAccess identity,FoundationRoleAccess roles){return new HocBongAccess(manager,identity,roles,pbl6.ctsv.hocbong.access.HocBongAuthzFixture.fromMockedGrant(roles));}
  @Bean JdbcTemplate jdbc(DataSource ds){return new JdbcTemplate(ds);}
  @Bean LanXetRepository runs(DataSource ignored){return data.h.base.repo;}
  @Bean KetQuaRepository results(DataSource ignored){return data.h.results;}
  @Bean KetQuaService reader(DataSource ignored){return data.h.read();}
  @Bean KetQuaHoanTatService proofs(DataSource ignored){return (KetQuaHoanTatService)data.h.proofs();}
  @Bean DotXetRepository rounds(DataSource ignored){return data.h.db().context.getBean(DotXetRepository.class);}
  @Bean QuyTacApDungAccess rules(DataSource ignored){return data.h.db().context.getBean(QuyTacApDungAccess.class);}
  @Bean NhatKyHocBongWriter audit(DataSource ignored){var original=data.h.base.fund.wiring.getBean(NhatKyHocBongWriter.class);var writer=spy(original);doAnswer(i->{if(failAudit.getAndSet(false))throw new IllegalStateException("SYN export audit failure");return i.callRealMethod();}).when(writer).ghi(any());return writer;}
  @Bean @Primary BanXuatExcel observedExcel(){var renderer=spy(new BanXuatExcel());try{doAnswer(i->{assertThat(TransactionSynchronizationManager.isActualTransactionActive()).as("Renderer must run after SQL TX completes").isFalse();return i.callRealMethod();}).when(renderer).tao(any(),any());}catch(java.io.IOException e){throw new IllegalStateException(e);}return renderer;}
 }
 @LocalServerPort int port;long run;KetQuaDtos.DaLuu selection;
 final HttpClient client=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();final ObjectMapper json=new ObjectMapper();
 @BeforeEach void fixture(){allowed.set(true);failAudit.set(false);lostAck.set(null);run=data.enqueue();data.h.worker.tinh(data.h.worker.nhan(run).orElseThrow());selection=data.tx(()->{var r=data.h.base.repo.doc(run);return data.h.read().luu(data.fixture.round(),run,new KetQuaDtos.LuaChon(r.getResultHash(),"all",List.of()),UUID.randomUUID(),"\""+r.getResultHash()+"\"",data.fixture.base().actor()).body();});}
 @AfterEach void finish(){data.releaseOnlyOwnUnfinishedRuns();}
 @AfterAll void close()throws Exception{data.close();}
 String base(){return "/api/ctsv/hoc-bong/kkht/dot-xet/"+data.fixture.round()+"/lan-xet/"+run+"/ban-xuat";}
 HttpRequest post(UUID key,String selectionId){String body="{\"requestId\":\""+key+"\",\"selectionId\":\""+selectionId+"\",\"templateVersion\":\""+BanXuatExcel.VERSION+"\"}";return HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+base())).timeout(Duration.ofSeconds(30)).header("Authorization","Bearer cv").header("Accept",DotXetNhomDtos.MEDIA_TYPE).header("Content-Type","application/json").header("If-Match","\""+selection.resultHash()+"\"").POST(HttpRequest.BodyPublishers.ofString(body)).build();}
 HttpResponse<byte[]> get(String suffix,String token,String accept)throws Exception{return client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+base()+suffix)).timeout(Duration.ofSeconds(30)).header("Authorization","Bearer "+token).header("Accept",accept).GET().build(),HttpResponse.BodyHandlers.ofByteArray());}
 @Test void concurrentHttpConfirmCommitsOneReferenceAndDownloadsWithoutAnyStorage()throws Exception{
  UUID key=UUID.randomUUID();var request=post(key,selection.id());var a=client.sendAsync(request,HttpResponse.BodyHandlers.ofByteArray());var b=client.sendAsync(request,HttpResponse.BodyHandlers.ofByteArray());var first=a.get(40,TimeUnit.SECONDS);var second=b.get(40,TimeUnit.SECONDS);assertThat(List.of(first.statusCode(),second.statusCode())).containsExactlyInAnyOrder(200,201);
  var metadata=json.readTree(first.body());assertThat(metadata.path("createdAt").isTextual()).isTrue();assertThatCode(()->java.time.OffsetDateTime.parse(metadata.path("createdAt").asText())).doesNotThrowAnyException();assertThat(metadata.size()).isEqualTo(6);String id=metadata.path("id").asText();assertThat(json.readTree(second.body()).path("id").asText()).isEqualTo(id);assertThat(data.tx(()->data.h.db().jdbc.queryForObject("SELECT COUNT(*) FROM dbo.hb_ban_xuat WHERE nguoi_tao_id=? AND request_id=?",Integer.class,data.fixture.base().actor().userId(),key))).isEqualTo(1);
  var download=get("/"+id+"/noi-dung","cv",BanXuatExcel.CONTENT_TYPE);assertThat(download.statusCode()).isEqualTo(200);assertThat(download.headers().firstValue("Cache-Control")).contains("no-store");
  try(var book=WorkbookFactory.create(new ByteArrayInputStream(download.body()))){assertThat(book.getNumberOfSheets()).isEqualTo(2);assertThat(book.getSheet("Danh sách").getLastRowNum()).isEqualTo(selection.selectedCount());}
  assertThat(get("/"+id+"/noi-dung","cv",BanXuatExcel.CONTENT_TYPE).statusCode()).isEqualTo(200);assertThat(get("/"+id+"/noi-dung","sv",BanXuatExcel.CONTENT_TYPE).statusCode()).isEqualTo(403);
 }
 @Test void lostCommitAcknowledgementIsRecoveredThroughActorRequestWithoutDuplicate()throws Exception{
  UUID key=UUID.randomUUID();lostAck.set(key);var failure=client.send(post(key,selection.id()),HttpResponse.BodyHandlers.ofByteArray());assertThat(failure.statusCode()).isEqualTo(503);var lookup=get("/lenh/"+key,"cv",DotXetNhomDtos.MEDIA_TYPE);assertThat(lookup.statusCode()).isEqualTo(200);String id=json.readTree(lookup.body()).path("id").asText();var replay=client.send(post(key,selection.id()),HttpResponse.BodyHandlers.ofByteArray());assertThat(replay.statusCode()).isEqualTo(200);assertThat(json.readTree(replay.body()).path("id").asText()).isEqualTo(id);
  assertThat(data.tx(()->data.h.db().jdbc.queryForObject("SELECT COUNT(*) FROM dbo.hb_nhat_ky WHERE loai_doi_tuong=N'hb_ban_xuat' AND doi_tuong_id=?",Integer.class,Long.parseLong(id)))).isEqualTo(1);
 }
 @Test void auditFailureRollsBackReferenceAndSameIntentCanThenSucceed()throws Exception{
  UUID key=UUID.randomUUID();failAudit.set(true);assertThat(client.send(post(key,selection.id()),HttpResponse.BodyHandlers.ofByteArray()).statusCode()).isEqualTo(500);assertThat(get("/lenh/"+key,"cv",DotXetNhomDtos.MEDIA_TYPE).statusCode()).isEqualTo(404);assertThat(data.tx(()->data.h.db().jdbc.queryForObject("SELECT COUNT(*) FROM dbo.hb_ban_xuat WHERE request_id=?",Integer.class,key))).isZero();assertThat(client.send(post(key,selection.id()),HttpResponse.BodyHandlers.ofByteArray()).statusCode()).isEqualTo(201);
 }
}

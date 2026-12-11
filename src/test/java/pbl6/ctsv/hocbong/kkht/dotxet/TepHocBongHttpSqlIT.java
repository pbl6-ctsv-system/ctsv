package pbl6.ctsv.hocbong.kkht.dotxet;

import com.fasterxml.jackson.databind.*;
import java.io.*;
import java.net.*;
import java.net.http.*;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.*;
import javax.sql.DataSource;
import org.apache.pdfbox.pdmodel.*;
import org.apache.pdfbox.pdmodel.common.PDStream;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.autoconfigure.orm.jpa.HibernateJpaAutoConfiguration;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.*;
import org.springframework.jdbc.datasource.DataSourceTransactionManager;
import org.springframework.transaction.PlatformTransactionManager;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.*;
import pbl6.ctsv.hocbong.files.*;
import pbl6.ctsv.hocbong.web.*;
import pbl6.ctsv.shared.files.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Actual Tomcat multipart/filter/wiring and SQL; explicit synthetic Auth/grant and private storage doubles. */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,classes=TepHocBongHttpSqlIT.App.class,properties={"ctsv.foundation.enabled=true","ctsv.files.enabled=true","ctsv.files.cloudinary.enabled=false","ctsv.files.reconciliation.enabled=false","ctsv.auth.origins[0]=https://ctsv.example.test","spring.flyway.enabled=false","spring.sql.init.mode=never","server.address=127.0.0.1"})
class TepHocBongHttpSqlIT {
 static final TepTestFixture.Storage REMOTE=new TepTestFixture.Storage();static volatile TepTestFixture fixture;static volatile boolean allowed;
 @Configuration(proxyBeanMethods=false) @EnableAutoConfiguration(exclude=HibernateJpaAutoConfiguration.class)
 @ComponentScan(basePackageClasses=ManagedFiles.class)
 @Import({TepHocBongConfiguration.class,TepHocBongController.class,HocBongErrors.class,HocBongWebConfiguration.class})
 static class App {
  @Bean DataSource source()throws Exception{return PipelineTestDatabase.migrate();}
  @Bean PlatformTransactionManager transactionManager(DataSource ds){return new DataSourceTransactionManager(ds);}
  @Bean PrivateFileStorage storage(){return REMOTE;}
  @Bean AuthAccess auth(){var a=mock(AuthAccess.class);when(a.verifyAccessToken("synthetic")).thenAnswer(i->fixture.principal);return a;}
  @Bean FoundationAccess identity(){return (principal,online,capability)->new FoundationAccess.Identity(fixture.owner,null,principal);}
  @Bean FoundationRoleAccess roleAccess(){return (user,module,role)->allowed?Optional.of(new FoundationRoleAccess.ActiveRole(fixture.role)):Optional.empty();}
  @Bean FileReadPolicy unrelatedLegacyGrant(){return (file,identity)->true;}
 }
 @Autowired DataSource source;@Autowired pbl6.ctsv.hocbong.api.TepHocBongAccess port;@LocalServerPort int portNumber;
 final HttpClient client=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();final ObjectMapper json=new ObjectMapper();
 @BeforeEach void setup()throws Exception{fixture=new TepTestFixture(source);fixture.tx.executeWithoutResult(s->fixture.seed());allowed=true;REMOTE.corrupt.set(false);REMOTE.expired.set(false);REMOTE.afterDownload=()->{};}
 HttpResponse<byte[]> get(String path)throws Exception{return client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+portNumber+path)).timeout(Duration.ofSeconds(20)).header("Authorization","Bearer synthetic").GET().build(),HttpResponse.BodyHandlers.ofByteArray());}
 HttpResponse<byte[]> post(byte[] bytes,UUID key)throws Exception{var request=TepTestFixture.request(bytes,"SYN-HB-T071 HTTP.pdf");return client.send(HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+portNumber+"/api/ctsv/hoc-bong/tep")).timeout(Duration.ofSeconds(30)).header("Authorization","Bearer synthetic").header("Idempotency-Key",key.toString()).header("Content-Type",request.getContentType()).POST(HttpRequest.BodyPublishers.ofByteArray(request.getContentAsByteArray())).build(),HttpResponse.BodyHandlers.ofByteArray());}
 @Test void actualTomcatStreamsPdfLargerThanEagerMultipartDefaultAndReplaysSameFile()throws Exception{
  byte[] large;try(var doc=new PDDocument();var out=new ByteArrayOutputStream()){var page=new PDPage();doc.addPage(page);var comments=("% SYN-HB-T071 padding\n".repeat(100000)).getBytes(StandardCharsets.US_ASCII);page.setContents(new PDStream(doc,new ByteArrayInputStream(comments)));doc.save(out);large=out.toByteArray();}assertThat(large.length).isGreaterThan(1_048_576).isLessThan(10_000_000);
  UUID key=UUID.randomUUID();int before=REMOTE.uploads.get();var response=post(large,key);assertThat(response.statusCode()).as(new String(response.body(),StandardCharsets.UTF_8)).isEqualTo(201);var body=json.readTree(response.body());assertThat(body.properties().stream().map(Map.Entry::getKey).toList()).containsExactlyInAnyOrder("id","fileName","contentType","size","sha256","state");String id=body.path("id").asText();
  assertThat(get("/api/ctsv/hoc-bong/tep/"+id+"/noi-dung").body()).containsExactly(large);assertThat(post(large,key).statusCode()).isEqualTo(200);assertThat(REMOTE.uploads.get()).isEqualTo(before+1);assertThat(json.readTree(get("/api/ctsv/hoc-bong/tep/lenh-tai/"+key).body()).path("file").path("id").asText()).isEqualTo(id);assertThat(port).isInstanceOf(TepHocBongService.class);
 }
 @Test void realSharedEndpointCannotBypassRevokedModuleGrantEvenWithLegacyGrant()throws Exception{
  var uploaded=post(fixture.pdf,UUID.randomUUID());assertThat(uploaded.statusCode()).isEqualTo(201);String id=json.readTree(uploaded.body()).path("id").asText();assertThat(get("/api/ctsv/tep/"+id+"/noi-dung").statusCode()).isEqualTo(200);
  allowed=false;int before=REMOTE.uploads.get();assertThat(post(new byte[]{1,2,3},UUID.randomUUID()).statusCode()).isEqualTo(403);assertThat(REMOTE.uploads.get()).isEqualTo(before);assertThat(get("/api/ctsv/tep/"+id+"/noi-dung").statusCode()).isEqualTo(404);assertThat(get("/api/ctsv/hoc-bong/tep/"+id).statusCode()).isEqualTo(403);
 }
 @Test void invalidPdfAndProviderFailuresHaveProblemResponsesRatherThanPdfBytes()throws Exception{
  assertThat(post(new byte[]{1,2,3},UUID.randomUUID()).statusCode()).isEqualTo(400);
  var uploaded=post(fixture.pdf,UUID.randomUUID());assertThat(uploaded.statusCode()).isEqualTo(201);String id=json.readTree(uploaded.body()).path("id").asText();REMOTE.corrupt.set(true);var response=get("/api/ctsv/hoc-bong/tep/"+id+"/noi-dung");assertThat(response.statusCode()).isEqualTo(502);assertThat(json.readTree(response.body()).path("code").asText()).isEqualTo("FILE_INTEGRITY_FAILED");REMOTE.corrupt.set(false);REMOTE.expired.set(true);assertThat(get("/api/ctsv/hoc-bong/tep/"+id+"/noi-dung").statusCode()).isEqualTo(503);
 }
}

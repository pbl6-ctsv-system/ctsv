package pbl6.ctsv.hocbong.kkht.dotxet;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.URI;
import java.net.http.*;
import java.time.Duration;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.SimpleTransactionStatus;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.*;
import pbl6.ctsv.hocbong.kkht.dotxet.controller.DotXetController;
import pbl6.ctsv.hocbong.kkht.dotxet.dto.DotXetNhomDtos;
import pbl6.ctsv.hocbong.kkht.dotxet.service.*;
import pbl6.ctsv.hocbong.kkht.hocky.dto.HocKyHeThongDtos;
import pbl6.ctsv.hocbong.kkht.phamvi.dto.PhamViNhomDtos;
import pbl6.ctsv.hocbong.kkht.phamvi.service.PhamViNhomService;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/** Real loopback HTTP/Tomcat parser, Auth/Foundation/application/transaction doubles.
 * NCTDT replaces obsolete legacy wire cases; SQL scope snapshots are checked in NhomPhamViSqlIT. */
@SpringBootTest(classes=DotXetMultipartHttpTest.Fixture.class,webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,
 properties={"server.address=127.0.0.1","server.ssl.enabled=false","ctsv.foundation.enabled=true",
 "ctsv.auth.origins[0]=https://ctsv.example.test","spring.servlet.multipart.resolve-lazily=false"})
@ActiveProfiles("test")
class PhamViReadHttpTest {
 @LocalServerPort int port;
 @Autowired AuthAccess auth;@Autowired FoundationAccess identities;@Autowired FoundationRoleAccess roles;
 @Autowired PlatformTransactionManager manager;@Autowired DotXetNhomService writer;@Autowired PhamViNhomService scopes;
 final ObjectMapper json=new ObjectMapper();final String revision="A".repeat(43),media=DotXetNhomDtos.MEDIA_TYPE;
 final HttpClient client=HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build();
 @BeforeEach void fixture(){reset(auth,identities,roles,manager,writer,scopes);var p=new AuthAccess.Principal("synthetic",UUID.randomUUID(),0);
  when(auth.verifyAccessToken("synthetic")).thenReturn(p);when(manager.getTransaction(any())).thenAnswer(c->new SimpleTransactionStatus());
  when(identities.identify(p,false)).thenReturn(new FoundationAccess.Identity(301,null,p));when(roles.findActiveGlobalRole(301,"HOC_BONG","cv_ctsv")).thenReturn(Optional.of(new FoundationRoleAccess.ActiveRole(74)));
 }
 PhamViNhomDtos.Nhom group(){return new PhamViNhomDtos.Nhom("11","K25",2025,"12","F","Khoa","13","N","Ngành","9007199254740993","Nhóm SYN",1,1,false,false,List.of(new PhamViNhomDtos.ChuongTrinh("30","P","Chương trình","CN","21","2510")));}
 PhamViNhomDtos.PhamVi scope(){return new PhamViNhomDtos.PhamVi("601",1,"groups",revision,"B".repeat(43),List.of(group()));}
 DotXetNhomDtos.View written(int rev,String tag){return new DotXetNhomDtos.View(new DotXetNhomDtos.DotXet("1001","GROUPED",new HocKyHeThongDtos.HocKy("21","2510","SYN","2025-2026",1,"2025-09-01",null,true,null),1,"SYN HTTP","draft","301","77",false,"KHONG_LOC",rev,scope()),tag);}
 String body(){return "{\"semesterId\":\"21\",\"catalogRevision\":\""+revision+"\",\"scope\":{\"mode\":\"groups\",\"groups\":[{\"groupId\":\"9007199254740993\",\"membershipRevision\":1}]},\"ruleVersionId\":\"77\",\"applyGraduationEligibility\":false,\"programTypeFilter\":\"KHONG_LOC\"}";}
 @Test void configuredCatalogueUsesStringGroupIdsAndRejectsLegacyFilters()throws Exception{
  when(scopes.catalog(eq(21L),eq(11L),eq(12L),eq(13L),isNull(),any(),isNull())).thenReturn(new PhamViNhomDtos.Catalog(revision,List.of(new PhamViNhomDtos.LuaChon(group(),true,null)),0,20,1));
  var r=get("/kkht/pham-vi-nguon?semesterId=21&cohortId=11&facultyId=12&programmeId=13",true);assertThat(r.statusCode()).isEqualTo(200);assertThat(r.headers().firstValue("Cache-Control")).hasValue("no-store");var b=json.readTree(r.body());
  assertThat(b.at("/items/0/group/groupId").asText()).isEqualTo("9007199254740993");assertThat(b.at("/items/0/group/programmes/0/name").asText()).isEqualTo("Chương trình");assertThat(b.has("formatVersion")).isFalse();assertThat(b.at("/items/0/group").has("internalMajorId")).isFalse();assertThat(b.at("/items/0/group").has("studentCount")).isFalse();
  assertThat(get("/kkht/pham-vi-nguon?semesterId=21&nationalMajorId=13",true).statusCode()).isEqualTo(400);
  assertThat(get("/kkht/pham-vi-nguon?semesterId=21&groupIds=2,2",true).statusCode()).isEqualTo(400);
  when(scopes.catalog(eq(21L),isNull(),isNull(),isNull(),isNull(),any(),isNull(),eq(List.of(9007199254740993L))))
    .thenReturn(new PhamViNhomDtos.Catalog(revision,List.of(new PhamViNhomDtos.LuaChon(group(),true,null)),0,20,1));
  assertThat(get("/kkht/pham-vi-nguon?semesterId=21&groupIds=9007199254740993",true).statusCode()).isEqualTo(200);
  assertThat(get("/kkht/pham-vi-nguon?semesterId=21&internalMajorId=20",true).statusCode()).isEqualTo(400);
 }
 @Test void scopeReadCarriesParentTagAndSelectedVersusCurrentRevisionWithoutLegacyFormat()throws Exception{
  when(writer.doc(1001)).thenReturn(written(1,"\"parent-tag\""));var r=get("/kkht/dot-xet/1001/pham-vi",true);assertThat(r.statusCode()).isEqualTo(200);assertThat(r.headers().firstValue("ETag")).hasValue("\"parent-tag\"");var b=json.readTree(r.body());assertThat(b.path("id").asText()).isEqualTo("601");assertThat(b.at("/groups/0/groupId").asText()).isEqualTo("9007199254740993");assertThat(b.at("/groups/0/membershipRevision").asInt()).isOne();assertThat(b.at("/groups/0/currentMembershipRevision").asInt()).isOne();assertThat(b.has("formatVersion")).isFalse();assertThat(b.has("membershipRevision")).isTrue();
 }
 @Test void authAndCapabilityPrecedeScopeLookup()throws Exception{
  assertThat(get("/kkht/dot-xet/bad/pham-vi",false).statusCode()).isEqualTo(401);when(roles.findActiveGlobalRole(301,"HOC_BONG","cv_ctsv")).thenReturn(Optional.empty());assertThat(get("/kkht/dot-xet/bad/pham-vi",true).statusCode()).isEqualTo(403);verifyNoInteractions(writer,scopes);
 }
 @Test void createAndReplayKeepCompleteInputAndReceiptHeadersOverTcp()throws Exception{
  var key=UUID.fromString("a1234567-1234-4234-8234-123456789012");when(writer.tao(any(),eq(key),any())).thenReturn(new DotXetNhomDtos.Created(written(1,"\"saved\""),false),new DotXetNhomDtos.Created(written(2,"\"current\""),true));
  var first=write("POST","/kkht/dot-xet",body(),true,null);assertThat(first.statusCode()).isEqualTo(201);assertThat(first.headers().firstValue("Location")).hasValue(DotXetController.BASE+"/kkht/dot-xet/1001");assertThat(first.headers().firstValue("Idempotency-Replayed")).hasValue("false");assertThat(json.readTree(first.body()).path("inputRevision").asInt()).isOne();
  var replay=write("POST","/kkht/dot-xet",body(),true,null);assertThat(replay.statusCode()).isEqualTo(200);assertThat(replay.headers().firstValue("Idempotency-Replayed")).hasValue("true");assertThat(replay.headers().firstValue("ETag")).hasValue("\"current\"");assertThat(json.readTree(replay.body()).path("inputRevision").asInt()).isEqualTo(2);
 }
 @Test void putUsesStrongTagAndMissingConfigurationCannotReachWriter()throws Exception{
  when(writer.capNhat(eq(1001L),any(),eq("\"saved\""),any())).thenReturn(written(2,"\"changed\""));var update=body().replace("\"semesterId\":\"21\",","");var r=write("PUT","/kkht/dot-xet/1001",update,true,"\"saved\"");assertThat(r.statusCode()).isEqualTo(200);assertThat(r.headers().firstValue("ETag")).hasValue("\"changed\"");assertThat(json.readTree(r.body()).path("ruleVersionId").asText()).isEqualTo("77");
  var invalid=write("POST","/kkht/dot-xet",body().replace(",\"programTypeFilter\":\"KHONG_LOC\"",""),true,null);assertThat(invalid.statusCode()).isEqualTo(400);assertThat(json.readTree(invalid.body()).at("/errors/0/field").asText()).isEqualTo("programTypeFilter");verify(writer,never()).tao(any(),any(),any());
 }
 @Test void writeCapabilityPrecedesBodyParsingAndLookup()throws Exception{
  assertThat(write("POST","/kkht/dot-xet","broken",false,null).statusCode()).isEqualTo(401);when(roles.findActiveGlobalRole(301,"HOC_BONG","cv_ctsv")).thenReturn(Optional.empty());assertThat(write("POST","/kkht/dot-xet","broken",true,null).statusCode()).isEqualTo(403);verifyNoInteractions(writer,scopes);
 }
 HttpResponse<String> write(String method,String path,String body,boolean token,String tag)throws Exception{
  var r=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+DotXetController.BASE+path)).timeout(Duration.ofSeconds(10)).header("Accept",media).header("Content-Type","application/json").method(method,HttpRequest.BodyPublishers.ofString(body));if(token)r.header("Authorization","Bearer synthetic");if(method.equals("POST"))r.header("Idempotency-Key","a1234567-1234-4234-8234-123456789012");if(tag!=null)r.header("If-Match",tag);return client.send(r.build(),HttpResponse.BodyHandlers.ofString(java.nio.charset.StandardCharsets.UTF_8));
 }
 HttpResponse<String> get(String path,boolean token)throws Exception{var r=HttpRequest.newBuilder(URI.create("http://127.0.0.1:"+port+DotXetController.BASE+path)).timeout(Duration.ofSeconds(10)).header("Accept",media);if(token)r.header("Authorization","Bearer synthetic");return client.send(r.GET().build(),HttpResponse.BodyHandlers.ofString(java.nio.charset.StandardCharsets.UTF_8));}
}

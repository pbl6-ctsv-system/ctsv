package pbl6.ctsv.auth;
import java.time.*;import java.util.*;import javax.sql.DataSource;
import org.junit.jupiter.api.*;import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;import org.springframework.context.annotation.*;
import org.springframework.jdbc.core.JdbcTemplate;import org.springframework.test.context.*;
import static org.assertj.core.api.Assertions.*;

@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,classes=OnlineChecklistHttpIT.Config.class,
 properties={"ctsv.auth.enabled=true","ctsv.auth.login-rate-limit-enabled=false","ctsv.foundation.enabled=true","ctsv.mghp.configuration.enabled=true","ctsv.mghp.applications.enabled=true","server.address=127.0.0.1"})
@ActiveProfiles({"local","test"}) @TestInstance(TestInstance.Lifecycle.PER_CLASS)
@EnabledIfSystemProperty(named="v1checklist.test.enabled",matches="true")
class OnlineChecklistHttpIT {
 @Configuration(proxyBeanMethods=false) @org.springframework.boot.autoconfigure.EnableAutoConfiguration
 @org.springframework.boot.autoconfigure.domain.EntityScan({"pbl6.ctsv.foundation","pbl6.ctsv.mghp"})
 @ComponentScan(basePackages={"pbl6.ctsv.auth","pbl6.ctsv.foundation","pbl6.ctsv.mghp","pbl6.ctsv.shared"},excludeFilters={@ComponentScan.Filter(type=FilterType.CUSTOM,classes=org.springframework.boot.context.TypeExcludeFilter.class),@ComponentScan.Filter(type=FilterType.REGEX,pattern=".*(?:Test|IT)(?:\\$.*)?")})
 static class Config {
  @Bean DataSource source()throws Exception{return pbl6.ctsv.mghp.application.OnlineChecklistDatabase.migrate();}
  @Bean @Primary Clock checklistClock(){return Clock.fixed(StageHandoffHttpIT.NOW,ZoneOffset.UTC);}
 }
 @DynamicPropertySource static void properties(DynamicPropertyRegistry r)throws Exception{AuthHttpIT.configuration(r);}
 @LocalServerPort int port;@Autowired JdbcTemplate jdbc;@Autowired org.springframework.transaction.PlatformTransactionManager manager;
 StageHandoffHttpIT f;
 @BeforeAll void setup()throws Exception{f=new StageHandoffHttpIT();f.port=port;f.jdbc=jdbc;f.fixture();}
 @AfterAll void close(){if(f!=null)f.closeTransport();}
 String path(StageHandoffHttpIT.Source s){return "/api/ctsv/mghp/ho-so/"+s.root();}
 Map<String,Object> input(StageHandoffHttpIT.Source s,List<String> keys){return Map.of("submissionId",""+s.sub(),"policyVersionId",""+f.policy,"definitionVersion","mghp-online-20261128-v1","checkedKeys",keys);}
 StageHandoffHttpIT.Reply save(StageHandoffHttpIT.Source s,List<String> keys)throws Exception{return f.send("PUT",path(s)+"/dieu-kien-online",input(s,keys),f.cvToken,f.read(path(s)).tag());}
 @Test void newSourceHasIndependentM2ChecklistAndChecksNeverDependOnPdf()throws Exception{
  var s=f.source(f.start());var context=f.read(path(s)+"/ngu-canh-xet-duyet").json().path("onlineChecklist");
  assertThat(context.isObject()).isTrue();assertThat(context.path("policyCode").asText()).isEqualTo("M2");assertThat(context.path("items").size()).isEqualTo(2);assertThat(context.path("checkedKeys").size()).isZero();
  var one=save(s,List.of("M2.1")).expect(200);assertThat(one.json().path("complete").asBoolean()).isFalse();
  var tag=f.read(path(s)).tag();f.send("POST","/api/ctsv/mghp/giay-to-da-nop/"+s.doc()+"/kiem-tra",StageHandoffHttpIT.JSON.createObjectNode().put("kind","content").put("result","pass").putNull("note").putNull("replacesCheckId"),f.cvToken,tag).expect(201);
  assertThat(f.read(path(s)+"/ngu-canh-xet-duyet").json().path("onlineChecklist").path("checkedKeys").toString()).isEqualTo("[\"M2.1\"]");
 }
 void checkPdf(StageHandoffHttpIT.Source s)throws Exception{
  f.send("POST","/api/ctsv/mghp/giay-to-da-nop/"+s.doc()+"/kiem-tra",StageHandoffHttpIT.JSON.createObjectNode().put("kind","content").put("result","pass").putNull("note").putNull("replacesCheckId"),f.cvToken,f.read(path(s)).tag()).expect(201);
 }
 void approve(StageHandoffHttpIT.Source s)throws Exception{save(s,List.of("M2.1","M2.2")).expect(200);checkPdf(s);f.send("POST",path(s)+"/ket-luan",Map.of("result","approved"),f.cvToken,f.read(path(s)).tag()).expect(200);}
 void seal(StageHandoffHttpIT.Source s)throws Exception{long round=jdbc.queryForObject("SELECT dot_xet_id FROM dbo.mghp_ho_so WHERE id=?",Long.class,s.root());String p=StageHandoffHttpIT.BASE+"/"+round;f.seal(p,true,f.read(f.context(p,true)).tag()).expect(200);}
 void checkHardcopy(StageHandoffHttpIT.Source s)throws Exception{
  for(String kind:List.of("form","validity","subject"))f.send("POST","/api/ctsv/mghp/giay-to-da-nop/"+s.doc()+"/kiem-tra",StageHandoffHttpIT.JSON.createObjectNode().put("kind",kind).put("result","pass").putNull("note").putNull("replacesCheckId"),f.cvToken,f.read(path(s)).tag()).expect(201);
  f.send("POST","/api/ctsv/mghp/giay-to-da-nop/"+s.doc()+"/xac-nhan-ban-cung",StageHandoffHttpIT.JSON.createObjectNode().put("received",true).putNull("note"),f.cvToken,f.read(path(s)).tag()).expect(201);
 }
 @Test void permissionStrictShapeAndSourceAreEnforced()throws Exception{
  var s=f.source(f.start());String url=path(s)+"/dieu-kien-online",tag=f.read(path(s)).tag();var body=input(s,List.of("M2.1"));
  f.send("PUT",url,body,null,tag).expect(401);for(String actor:List.of(f.svToken,f.adminToken))f.send("PUT",url,body,actor,tag).expect(403);
  f.send("PUT",url,body,f.cvToken,null).expect(428);f.send("PUT",url+"?extra=1",body,f.cvToken,tag).expect(400);
  for(var keys:List.of(List.of("M1.1"),List.of("M2.1","M2.1")))f.send("PUT",url,input(s,keys),f.cvToken,tag).expect(400);
  var bad=StageHandoffHttpIT.JSON.valueToTree(body).deepCopy();((com.fasterxml.jackson.databind.node.ObjectNode)bad).put("actorUserId","999");f.send("PUT",url,bad,f.cvToken,tag).expect(400);
  var stale=new HashMap<>(body);stale.put("submissionId","9223372036854775807");f.send("PUT",url,stale,f.cvToken,tag).expect(409);
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.mghp_checklist_online WHERE ho_so_id=?",Integer.class,s.root())).isZero();
 }
 @Test void partialChecklistCannotApproveEvenWithAcceptedPdfsAndApprovedSnapshotIsImmutable()throws Exception{
  var s=f.source(f.start());checkPdf(s);save(s,List.of("M2.1")).expect(200);
  f.send("POST",path(s)+"/ket-luan",Map.of("result","approved"),f.cvToken,f.read(path(s)).tag()).expect(409);
  save(s,List.of("M2.1","M2.2")).expect(200);f.send("POST",path(s)+"/ket-luan",Map.of("result","approved"),f.cvToken,f.read(path(s)).tag()).expect(200);
  var context=f.read(path(s)+"/ngu-canh-xet-duyet").json().path("onlineChecklist");assertThat(context.path("status").asText()).isEqualTo("approved");assertThat(context.path("actorUserId").asText()).isEqualTo(""+f.actor);assertThat(context.path("recordedAt").asText()).isEqualTo(StageHandoffHttpIT.NOW.toString());
  save(s,List.of()).expect(409);long id=context.path("snapshotId").asLong();
  assertThatThrownBy(()->jdbc.update("UPDATE dbo.mghp_checklist_online SET muc_da_xac_nhan=N'[]' WHERE id=?",id)).isInstanceOf(RuntimeException.class);
  assertThatThrownBy(()->jdbc.update("DELETE dbo.mghp_checklist_online WHERE id=?",id)).isInstanceOf(RuntimeException.class);
  f.send("POST",path(s)+"/ket-luan",Map.of("result","approved"),f.cvToken,f.read(path(s)).tag()).expect(200);
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.mghp_checklist_online WHERE ho_so_id=? AND trang_thai=N'approved'",Integer.class,s.root())).isEqualTo(1);
 }
 @Test void repeatedSaveDoesNotAppendAndConcurrentCasCannotLoseAnUpdate()throws Exception{
  var s=f.source(f.start());save(s,List.of("M2.1")).expect(200);var before=f.read(path(s));save(s,List.of("M2.1")).expect(200);assertThat(f.read(path(s)).tag()).isEqualTo(before.tag());
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.mghp_checklist_online WHERE ho_so_id=?",Integer.class,s.root())).isEqualTo(1);
  var fresh=f.source(f.start());String tag=f.read(path(fresh)).tag(),url=path(fresh)+"/dieu-kien-online";
  try(var pool=java.util.concurrent.Executors.newVirtualThreadPerTaskExecutor()){
   var start=new java.util.concurrent.CountDownLatch(1);var a=pool.submit(()->{start.await();return f.send("PUT",url,input(fresh,List.of("M2.1")),f.cvToken,tag);});var b=pool.submit(()->{start.await();return f.send("PUT",url,input(fresh,List.of("M2.2")),f.cvToken,tag);});start.countDown();assertThat(List.of(a.get().status(),b.get().status())).containsExactlyInAnyOrder(200,412);
  }assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.mghp_checklist_online WHERE ho_so_id=?",Integer.class,fresh.root())).isEqualTo(1);
 }
 @Test void auditFailureRollsBackSnapshotAndRootTag()throws Exception{
  var s=f.source(f.start());String tag=f.read(path(s)).tag();String name="tr_checklist_test_"+UUID.randomUUID().toString().replace("-","");
  try{jdbc.execute("CREATE TRIGGER dbo."+name+" ON dbo.nhat_ky_thao_tac AFTER INSERT AS BEGIN IF EXISTS(SELECT 1 FROM inserted WHERE hanh_dong=N'save_online_checklist') THROW 51935,N'SYNTHETIC audit failure',1; END");
   f.send("PUT",path(s)+"/dieu-kien-online",input(s,List.of("M2.1")),f.cvToken,tag).expect(500);
   assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.mghp_checklist_online WHERE ho_so_id=?",Integer.class,s.root())).isZero();assertThat(f.read(path(s)).tag()).isEqualTo(tag);
  }finally{jdbc.execute("DROP TRIGGER IF EXISTS dbo."+name);}
 }
 @Test void v2UsesApprovedSnapshotButStillRequiresRealPaperChecksAndProvenPeriods()throws Exception{
  var s=f.source(f.start());approve(s);seal(s);var e=s.evaluation().deepCopy();e.putArray("criteria");e.put("result","dat").putNull("reason").put("timeEvidence","SYNTHETIC actual evidence interval");
  var evidence=(com.fasterxml.jackson.databind.node.ObjectNode)e.path("evidence").get(0);evidence.put("result","dat").putNull("reason").put("from","2026-09-01").put("to","2027-01-31");e.putArray("eligiblePeriods").addObject().put("from","2026-09-01").put("to","2027-01-31").put("evidence","SYNTHETIC actual evidence interval");
  var saved=f.send("POST","/api/ctsv/mghp/danh-gia",e,f.cvToken,null).expect(201);String url="/api/ctsv/mghp/danh-gia/"+saved.json().path("id").asText();
  f.send("POST",url+"/xac-nhan",Collections.singletonMap("reason",null),f.cvToken,f.read(url).tag()).expect(409);checkHardcopy(s);
  var tooLong=e.deepCopy();((com.fasterxml.jackson.databind.node.ObjectNode)tooLong.path("evidence").get(0)).put("to","2026-10-31");f.send("PUT",url,tooLong,f.cvToken,f.read(url).tag()).expect(200);
  f.send("POST",url+"/xac-nhan",Collections.singletonMap("reason",null),f.cvToken,f.read(url).tag()).expect(409);
  f.send("PUT",url,e,f.cvToken,f.read(url).tag()).expect(200);var result=f.send("POST",url+"/xac-nhan",Collections.singletonMap("reason",null),f.cvToken,f.read(url).tag()).expect(200).json();
  assertThat(result.path("criteria").size()).isZero();assertThat(result.path("onlineChecklistId").isTextual()).isTrue();assertThat(result.path("onlineChecklist").path("status").asText()).isEqualTo("approved");assertThat(result.path("status").asText()).isEqualTo("confirmed");
 }
 @Test void rejectionNeedsReasonButDoesNotInventFailedCriteriaOrEvidence()throws Exception{
  var s=f.source(f.start());approve(s);seal(s);var e=s.evaluation().deepCopy();e.putArray("criteria");e.putArray("evidence");e.putArray("eligiblePeriods");e.put("result","khong_dat").put("reason","Bản cứng không khớp bản nộp — SYNTHETIC");
  var saved=f.send("POST","/api/ctsv/mghp/danh-gia",e,f.cvToken,null).expect(201);String url="/api/ctsv/mghp/danh-gia/"+saved.json().path("id").asText();
  f.send("POST",url+"/xac-nhan",Map.of("reason",e.path("reason").asText()),f.cvToken,f.read(url).tag()).expect(200);
  assertThat(f.read(path(s)).json().path("hardCopyStatus").asText()).isEqualTo("rejected");
 }
 @Test void aNewSubmissionStartsUnconfirmedWithoutChangingTheOlderChecklist()throws Exception{
  var s=f.source(f.start());save(s,List.of("M2.1","M2.2")).expect(200);String oldTag=f.read(path(s)).tag();
  var columns=jdbc.queryForList("SELECT name FROM sys.columns WHERE object_id=OBJECT_ID(N'dbo.mghp_phien_ban_ho_so') AND is_identity=0 AND is_computed=0 AND system_type_id<>189 ORDER BY column_id",String.class);
  String names=columns.stream().map(n->"["+n+"]").collect(java.util.stream.Collectors.joining(","));
  String values=columns.stream().map(n->switch(n){case "lan_sua_doi"->"lan_sua_doi+1";case "ma_thao_tac_nop"->"NEWID()";case "thoi_diem_nop"->"DATEADD(second,1,thoi_diem_nop)";default->"["+n+"]";}).collect(java.util.stream.Collectors.joining(","));
  // SQL fixture simulates an accepted new source; the actual student supplement flow is checked in DEV browser.
  long next=f.id("INSERT dbo.mghp_phien_ban_ho_so("+names+") SELECT "+values+" FROM dbo.mghp_phien_ban_ho_so WHERE id=?",s.sub());
  var current=f.read(path(s)+"/ngu-canh-xet-duyet").json().path("onlineChecklist");assertThat(current.path("submissionId").asLong()).isEqualTo(next);assertThat(current.path("checkedKeys").size()).isZero();assertThat(current.path("snapshotId").isNull()).isTrue();
  f.send("PUT",path(s)+"/dieu-kien-online",input(s,List.of("M2.1")),f.cvToken,oldTag).expect(412);
  f.send("PUT",path(s)+"/dieu-kien-online",input(s,List.of("M2.1")),f.cvToken,f.read(path(s)).tag()).expect(409);
  assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.mghp_checklist_online WHERE phien_ban_ho_so_id=?",Integer.class,s.sub())).isEqualTo(1);
 }
 @Test void sealedSourceAndStrictRawJsonCannotBeBypassed()throws Exception{
  var s=f.source(f.start());String url="https://127.0.0.1:"+port+path(s)+"/dieu-kien-online",tag=f.read(path(s)).tag();
  for(String raw:List.of("{\"submissionId\":\"1\",\"submissionId\":\"2\"}","{} {}"," ".repeat(65537))){
   var request=java.net.http.HttpRequest.newBuilder(java.net.URI.create(url)).header("Authorization","Bearer "+f.cvToken).header("If-Match",tag).header("Content-Type","application/json").PUT(java.net.http.HttpRequest.BodyPublishers.ofString(raw)).build();
   assertThat(f.transport.send(request,java.net.http.HttpResponse.BodyHandlers.discarding()).statusCode()).isEqualTo(raw.length()>65536?413:400);
  }
  approve(s);seal(s);save(s,List.of("M2.1")).expect(409);
 }
 @Test void anEarlierApprovedSubmissionCannotBeChosenInsteadOfTheCurrentSource()throws Exception{
  var s=f.source(f.start());approve(s);
  var columns=jdbc.queryForList("SELECT name FROM sys.columns WHERE object_id=OBJECT_ID(N'dbo.mghp_phien_ban_ho_so') AND is_identity=0 AND is_computed=0 AND system_type_id<>189 ORDER BY column_id",String.class);
  String names=columns.stream().map(n->"["+n+"]").collect(java.util.stream.Collectors.joining(","));String values=columns.stream().map(n->switch(n){case "lan_sua_doi"->"lan_sua_doi+1";case "ma_thao_tac_nop"->"NEWID()";case "thoi_diem_nop"->"DATEADD(second,1,thoi_diem_nop)";default->"["+n+"]";}).collect(java.util.stream.Collectors.joining(","));
  f.id("INSERT dbo.mghp_phien_ban_ho_so("+names+") SELECT "+values+" FROM dbo.mghp_phien_ban_ho_so WHERE id=?",s.sub());
  var reply=f.send("POST","/api/ctsv/mghp/danh-gia",s.evaluation(),f.cvToken,null).expect(409);
  assertThat(reply.json().path("code").asText()).isEqualTo("EVALUATION_SOURCE_CONFLICT");
 }
 @Test void checklistHistoryIsStaffOnlyReadOnlyAndArchiveKeepsItsBoundSources()throws Exception{
  var s=f.source(f.start());approve(s);long round=jdbc.queryForObject("SELECT dot_xet_id FROM dbo.mghp_ho_so WHERE id=?",Long.class,s.root());
  long audits=jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.nhat_ky_thao_tac",Long.class);
  var staff=f.read(path(s)+"/ngu-canh-xet-duyet").json().path("onlineChecklistHistory");assertThat(staff.size()).isEqualTo(2);assertThat(staff.get(1).path("status").asText()).isEqualTo("approved");
  assertThat(f.send("GET",path(s),null,f.svToken,null).expect(200).json().has("onlineChecklistHistory")).isFalse();
  jdbc.update("UPDATE dbo.mghp_dot_xet SET trang_thai=N'completed' WHERE id=?",round);
  var archive=f.read("/api/ctsv/mghp/dot-xet/"+round+"/luu-tru/ho-so/"+s.root()).json().path("onlineChecklistHistory");assertThat(archive).isEqualTo(staff);
  assertThat(jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.nhat_ky_thao_tac",Long.class)).isEqualTo(audits);
 }
 @Test void applicationCannotWriteContradictoryDuplicateCriteria()throws Exception{
  var s=f.source(f.start());approve(s);seal(s);var body=s.evaluation().deepCopy();
  f.send("POST","/api/ctsv/mghp/danh-gia",body,f.cvToken,null).expect(400);
  body.putArray("criteria");((com.fasterxml.jackson.databind.node.ObjectNode)body.path("evidence").get(0)).put("criterionId",""+f.criterion);
  f.send("POST","/api/ctsv/mghp/danh-gia",body,f.cvToken,null).expect(400);
 }
 @Test void confirmedChecklistSourceSurvivesClosureAndCouncilLock()throws Exception{
  var s=f.source(f.start());approve(s);seal(s);checkHardcopy(s);
  var e=s.evaluation().deepCopy();e.putArray("criteria");e.put("result","dat").putNull("reason").put("timeEvidence","SYNTHETIC proven interval");
  ((com.fasterxml.jackson.databind.node.ObjectNode)e.path("evidence").get(0)).put("result","dat").putNull("reason").put("from","2026-09-01").put("to","2026-10-31");
  e.putArray("eligiblePeriods").addObject().put("from","2026-09-01").put("to","2026-10-31").put("evidence","SYNTHETIC proven interval");
  var saved=f.send("POST","/api/ctsv/mghp/danh-gia",e,f.cvToken,null).expect(201);String assessment="/api/ctsv/mghp/danh-gia/"+saved.json().path("id").asText();
  f.send("POST",assessment+"/xac-nhan",Collections.singletonMap("reason",null),f.cvToken,saved.tag()).expect(200);
  long round=jdbc.queryForObject("SELECT dot_xet_id FROM dbo.mghp_ho_so WHERE id=?",Long.class,s.root());String p=StageHandoffHttpIT.BASE+"/"+round;
  f.seal(p,false,f.read(f.context(p,false)).tag()).expect(200);
  var decision=StageHandoffHttpIT.JSON.createObjectNode().put("roundId",""+round).put("code","CK28-QD-"+UUID.randomUUID()).put("type","initial").putNull("number").putNull("date").putNull("issuingUnitId");
  var draft=f.send("POST","/api/ctsv/mghp/quyet-dinh",decision,f.cvToken,null).expect(201);
  String version="/api/ctsv/mghp/phien-ban-quyet-dinh/"+draft.json().path("id").asText();
  var meeting=StageHandoffHttpIT.JSON.createObjectNode().put("minutesCode","CK28-BB-"+UUID.randomUUID()).putNull("reference").put("meetingAt",StageHandoffHttpIT.NOW.toString()).put("place","SYNTHETIC").put("reason","SYNTHETIC source regression");
  var recorded=f.send("POST",version+"/ket-luan-hop",meeting,f.cvToken,draft.tag()).expect(201);String current="/api/ctsv/mghp/phien-ban-quyet-dinh/"+recorded.json().path("id").asText();
  f.send("POST",current+"/xac-nhan",Map.of("reason","SYNTHETIC lock"),f.cvToken,recorded.tag()).expect(200);
  assertThat(f.read(path(s)).json().path("councilResult").asText()).isEqualTo("selected");
  assertThat(f.send("GET",path(s),null,f.svToken,null).expect(200).json().path("councilResult").isNull()).isTrue();
 }
 @Test void checklistPutRequiresJsonUtf8AndNoUnsupportedEncoding()throws Exception{
  var s=f.source(f.start());String url="https://127.0.0.1:"+port+path(s)+"/dieu-kien-online",tag=f.read(path(s)).tag();
  for(var headers:List.of(Map.of("Content-Type","text/plain"),Map.of("Content-Type","application/json;charset=UTF-16"),Map.of("Content-Type","application/json","Content-Encoding","gzip"))){
   var request=java.net.http.HttpRequest.newBuilder(java.net.URI.create(url)).header("Authorization","Bearer "+f.cvToken).header("If-Match",tag);headers.forEach(request::header);
   assertThat(f.transport.send(request.PUT(java.net.http.HttpRequest.BodyPublishers.ofString(StageHandoffHttpIT.JSON.writeValueAsString(input(s,List.of("M2.1"))))).build(),java.net.http.HttpResponse.BodyHandlers.discarding()).statusCode()).isEqualTo(415);
  }
 }
}

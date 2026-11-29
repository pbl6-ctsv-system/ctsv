package pbl6.ctsv.auth;
import java.util.*;import java.time.*;import javax.sql.DataSource;
import com.fasterxml.jackson.databind.*;import com.fasterxml.jackson.databind.node.ObjectNode;
import org.junit.jupiter.api.*;import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;import org.springframework.boot.test.context.SpringBootTest;import org.springframework.boot.test.web.server.LocalServerPort;import org.springframework.context.annotation.*;import org.springframework.jdbc.core.JdbcTemplate;import org.springframework.test.context.*;
import static org.assertj.core.api.Assertions.*;

/** REAL HTTPS/JWT, JPA, SQL Server. No CA or cloud operations involved in catalog management. */
@SpringBootTest(webEnvironment=SpringBootTest.WebEnvironment.RANDOM_PORT,classes=PolicyCatalogHttpIT.Config.class,properties={"ctsv.auth.enabled=true","ctsv.auth.login-rate-limit-enabled=false","ctsv.foundation.enabled=true","ctsv.mghp.configuration.enabled=true","server.address=127.0.0.1"})
@ActiveProfiles({"local","test"}) @TestInstance(TestInstance.Lifecycle.PER_CLASS)
@EnabledIfSystemProperty(named="policy.crud.test.enabled",matches="true")
class PolicyCatalogHttpIT {
 @Configuration(proxyBeanMethods=false) @org.springframework.boot.autoconfigure.EnableAutoConfiguration
 @org.springframework.boot.autoconfigure.domain.EntityScan({"pbl6.ctsv.foundation","pbl6.ctsv.mghp"})
 @ComponentScan(basePackages={"pbl6.ctsv.auth","pbl6.ctsv.foundation","pbl6.ctsv.mghp.configuration"},excludeFilters={@ComponentScan.Filter(type=FilterType.CUSTOM,classes=org.springframework.boot.context.TypeExcludeFilter.class),@ComponentScan.Filter(type=FilterType.REGEX,pattern=".*(?:Test|IT)(?:\\$.*)?")})
 static class Config {
  @Bean DataSource source()throws Exception{return pbl6.ctsv.mghp.configuration.PolicyCatalogDatabase.migrate();}
  @Bean JdbcTemplate jdbc(DataSource ds){return new P05HttpIT.FaultJdbc(ds);}
 }
 @DynamicPropertySource static void properties(DynamicPropertyRegistry r)throws Exception{AuthHttpIT.configuration(r);}
 @LocalServerPort int port;@Autowired JdbcTemplate jdbc;
 P05HttpIT f;String cv,sv;long actor;static final ObjectMapper JSON=new ObjectMapper();static final String BASE="/api/ctsv/mghp/chinh-sach";
 @BeforeAll void setup()throws Exception{f=new P05HttpIT();f.port=port;f.jdbc=jdbc;f.fixtureClock=Clock.systemUTC();var a=f.identity(true);actor=Long.parseLong(a[0]);cv=a[1];sv=f.identity(false)[1];}
 P05HttpIT.Reply call(String method,String path,Object body,String token,String tag)throws Exception{return f.send(method,path,body,token,tag);}
 String root()throws Exception{var r=call("POST",BASE,Map.of("code","SYN-"+UUID.randomUUID(),"name","SYNTHETIC catalog"),cv,null);r.status(201);return BASE+"/"+r.json().path("id").asText();}
 ObjectNode content(){
  var n=JSON.createObjectNode();for(String k:"name,rate,scopeCode,effectiveFrom,effectiveUntil,legalBasis,ruleVersion,benefitDuration,tiePriority,documentNumber,article,sourceUrl,evidenceUpdateMode,evidenceUpdateGuidance,minimumAge,maximumAge,ageReferenceRule,firstDegreeRequired".split(","))n.putNull(k);
  n.put("name","SYNTHETIC valid policy").put("rate","0.5").put("scopeCode","hoc_phi_chuong_trinh_chinh").put("effectiveFrom","2026-01-01").put("legalBasis","SYNTHETIC owner-verified test basis").put("ruleVersion","SYNTHETIC-v1").put("evidenceUpdateMode","mot_lan_cap_nhat_khi_thay_doi").put("tiePriority",1);
  n.putArray("criteria").addObject().put("code","C1").put("name","SYNTHETIC condition").putNull("assessmentGuidance").put("required",true).put("conditional",false).putNull("applicabilityGuidance").put("order",1);
  var g=n.putArray("documentGroups").addObject().put("code","G1").put("name","SYNTHETIC paper").put("minimumRequired",1).put("order",1);
  g.putArray("documents").addObject().put("code","D1").put("name","SYNTHETIC application").put("type","don_de_nghi").put("hardCopyRequired",true).putNull("maxAgeDays").put("order",1).put("certifiedCopyRequired",false).put("stampRequired",false).putNull("confirmationContent").putNull("confirmingAuthority").putNull("reviewGuidance").put("evidenceSubject","sinh_vien");return n;
 }
 @Test void rootCreationIsDirectAndManagerOnly()throws Exception{
  var p=root();var b=call("GET",p,null,cv,null);b.status(200);assertThat(b.json().path("canEdit").asBoolean()).isTrue();assertThat(b.json().path("versionCount").asInt()).isZero();
  call("GET",BASE,null,sv,null).status(403);call("POST",BASE,Map.of("code","NOPE","name","NOPE"),sv,null).status(403);call("GET",p,null,null,null).status(401);
 }
 P05HttpIT.Reply version(String root)throws Exception{var r=call("POST",root+"/phien-ban",content(),cv,call("GET",root,null,cv,null).tag());r.status(201);return r;}
 String vp(String root,JsonNode n){return root+"/phien-ban/"+n.path("version").asInt();}
 long round(long physical,String state)throws Exception{
  String code="POL-TEST-"+UUID.randomUUID();long semester=f.insert("INSERT dbo.hoc_ky(ma,ten,so_thu_tu,ngay_bat_dau,ngay_ket_thuc,trang_thai_xac_minh_moc,can_cu_xac_minh_moc) VALUES(?,N'SYNTHETIC policy semester',?,N'20260101',N'20261231',N'verified',N'SYNTHETIC calendar')",code,jdbc.queryForObject("SELECT COALESCE(MAX(so_thu_tu),0)+1 FROM dbo.hoc_ky",Integer.class));
  long id=f.insert("INSERT dbo.mghp_dot_xet(ma_dot_xet,hoc_ky_id,ten,trang_thai) VALUES(?,?,N'SYNTHETIC policy reference',N'draft')",code,semester);jdbc.update("INSERT dbo.mghp_chinh_sach_dot_xet(dot_xet_id,phien_ban_chinh_sach_id) VALUES(?,?)",id,physical);jdbc.update("UPDATE dbo.mghp_dot_xet SET trang_thai=? WHERE id=?",state,id);return id;
 }
 @Test void directSaveEditPreservesBusinessNumberAndHistoricalPhysicalContent()throws Exception{
  String root=root();var first=version(root);var original=first.json();String path=vp(root,original),physical=original.path("policyVersionId").asText();round(Long.parseLong(physical),"completed");
  var before=call("GET","/api/ctsv/mghp/phien-ban-chinh-sach/"+physical,null,cv,null);before.status(200);var c=content().put("name","SYNTHETIC edited").put("rate","0.7");var current=call("GET",path,null,cv,null);var save=call("PUT",path,c,cv,current.tag());save.status(200);
  assertThat(save.json().path("version").asInt()).isEqualTo(1);assertThat(save.json().path("revision").asInt()).isEqualTo(2);assertThat(save.json().path("policyVersionId").asText()).isNotEqualTo(physical);
  assertThat(call("GET","/api/ctsv/mghp/phien-ban-chinh-sach/"+physical,null,cv,null).body()).isEqualTo(before.body());assertThat(call("GET",root,null,cv,null).json().path("versionCount").asInt()).isEqualTo(1);
  var summaries=call("GET",root+"/phien-ban",null,cv,null).json();assertThat(summaries.size()).isEqualTo(1);assertThat(summaries.get(0).path("selectable").asBoolean()).isTrue();
  call("POST","/api/ctsv/mghp/phien-ban-chinh-sach/"+physical+"/xac-nhan",Map.of("evidence","unused old workflow"),cv,before.tag()).status(410);
 }
 @Test void unfinishedUnionAndPerVersionGuardsIncludeDraftOpenClosedAndMixedReferences()throws Exception{
  for(String state:List.of("draft","open","closed")){String root=root();var v=version(root);String path=vp(root,v.json());round(v.json().path("policyVersionId").asLong(),"completed");long r=round(v.json().path("policyVersionId").asLong(),state);
   var blocked=call("GET",path,null,cv,null);assertThat(blocked.json().path("canEdit").asBoolean()).isFalse();assertThat(blocked.json().path("unfinishedRounds").size()).isEqualTo(1);call("PUT",path,content(),cv,blocked.tag()).status(409);
   var parent=call("GET",root,null,cv,null);assertThat(parent.json().path("canEdit").asBoolean()).isFalse();call("PUT",root,Map.of("code","X-"+UUID.randomUUID(),"name","no change"),cv,parent.tag()).status(409);
   var other=version(root);String otherPath=vp(root,other.json());assertThat(other.json().path("canEdit").asBoolean()).isTrue();call("PUT",otherPath,content().put("name","SYNTHETIC other-version edit"),cv,other.tag()).status(200);
   jdbc.update("UPDATE dbo.mghp_dot_xet SET trang_thai=N'completed' WHERE id=?",r);var unlocked=call("GET",path,null,cv,null);assertThat(unlocked.json().path("canEdit").asBoolean()).isTrue();call("PUT",path,content(),cv,unlocked.tag()).status(200);
  }
 }
 @Test void deleteUnusedAndRetireReferencedWithoutReusingNumbers()throws Exception{
  String root=root();var v=version(root);call("DELETE",vp(root,v.json()),null,cv,v.tag()).status(204);assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.mghp_phien_ban_chinh_sach WHERE id=?",Integer.class,v.json().path("policyVersionId").asLong())).isZero();
  var next=version(root);assertThat(next.json().path("version").asInt()).isEqualTo(2);String path=vp(root,next.json());long physical=next.json().path("policyVersionId").asLong();round(physical,"completed");var used=call("GET",path,null,cv,null);assertThat(used.json().path("canDelete").asBoolean()).isFalse();call("DELETE",path,null,cv,used.tag()).status(409);call("POST",path+"/ngung-su-dung",null,cv,used.tag()).status(200);
  assertThat(call("GET",path,null,cv,null).json().path("selectable").asBoolean()).isFalse();assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.mghp_chinh_sach_dot_xet WHERE phien_ban_chinh_sach_id=?",Integer.class,physical)).isEqualTo(1);
  var parent=call("GET",root,null,cv,null);call("DELETE",root,null,cv,parent.tag()).status(409);call("POST",root+"/ngung-su-dung",null,cv,parent.tag()).status(200);
  String empty=root();var last=call("GET",empty,null,cv,null);call("DELETE",empty,null,cv,last.tag()).status(204);call("GET",empty,null,cv,null).status(404);
 }
 @Test void duplicateValidationAndStrongPreconditions()throws Exception{
  String root=root();var old=call("GET",root,null,cv,null);var b=old.json();var payload=Map.of("code",b.path("code").asText(),"name","SYNTHETIC new name");
  call("POST",BASE,payload,cv,null).status(409);call("PUT",root,payload,cv,null).status(428);call("PUT",root,payload,cv,"\"stale\"").status(412);call("PUT",root,payload,cv,old.tag()).status(200);call("PUT",root,payload,cv,old.tag()).status(412);
  call("POST",root+"/phien-ban",content().put("rate","50"),cv,call("GET",root,null,cv,null).tag()).status(400);var incomplete=content();incomplete.putArray("criteria");call("POST",root+"/phien-ban",incomplete,cv,call("GET",root,null,cv,null).tag()).status(409);assertThat(call("GET",root,null,cv,null).json().path("versionCount").asInt()).isZero();
  call("GET",BASE+"/9223372036854775807",null,cv,null).status(404);call("GET",root+"?unexpected=1",null,cv,null).status(400);
 }
 @Test void auditFailureRollsBackNewRevisionAndCounters()throws Exception{
  String root=root();var v=version(root);String path=vp(root,v.json());var before=call("GET",path,null,cv,null);long count=jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.mghp_phien_ban_chinh_sach",Long.class);
  P05HttpIT.FAULT.set("INSERT dbo.nhat_ky_thao_tac");try{call("PUT",path,content().put("name","MUST ROLLBACK"),cv,before.tag()).status(500);}finally{P05HttpIT.FAULT.set(null);}
  var after=call("GET",path,null,cv,null);assertThat(after.body()).isEqualTo(before.body());assertThat(after.tag()).isEqualTo(before.tag());assertThat(jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.mghp_phien_ban_chinh_sach",Long.class)).isEqualTo(count);
 }
 @Test void simultaneousSavesHaveOneWinnerAndNoDuplicateBusinessVersion()throws Exception{
  String root=root();var v=version(root);String path=vp(root,v.json());var start=new java.util.concurrent.CountDownLatch(1);try(var pool=java.util.concurrent.Executors.newFixedThreadPool(2)){
   var a=pool.submit(()->{start.await();return call("PUT",path,content().put("name","RACE-A"),cv,v.tag()).status();});var b=pool.submit(()->{start.await();return call("PUT",path,content().put("name","RACE-B"),cv,v.tag()).status();});start.countDown();assertThat(List.of(a.get(),b.get())).containsExactlyInAnyOrder(200,412);
  }assertThat(call("GET",root+"/phien-ban",null,cv,null).json().size()).isEqualTo(1);
 }
 @Test void saveRacingRoundAttachmentCannotChangeAnAppliedRevision()throws Exception{
  String root=root();var v=version(root);long physical=v.json().path("policyVersionId").asLong();String path=vp(root,v.json());
  long ref=round(physical,"completed");long semester=jdbc.queryForObject("SELECT hoc_ky_id FROM dbo.mghp_dot_xet WHERE id=?",Long.class,ref);
  var n=JSON.createObjectNode();for(String k:"code,semesterId,name,description,opensAt,submissionDeadline,reviewDeadline,allowRetroactive,retroactiveMode,midSemesterMode".split(","))n.putNull(k);
  n.put("code","POL-RACE-"+UUID.randomUUID()).put("name","SYNTHETIC attachment race").put("semesterId",Long.toString(semester));n.putArray("policyVersions").addObject().put("policyVersionId",Long.toString(physical)).putNull("applicationTemplateFileId").put("order",1);
  var before=call("GET","/api/ctsv/mghp/phien-ban-chinh-sach/"+physical,null,cv,null).body();var current=call("GET",path,null,cv,null);var start=new java.util.concurrent.CountDownLatch(1);
  try(var pool=java.util.concurrent.Executors.newFixedThreadPool(2)){
   var save=pool.submit(()->{start.await();return call("PUT",path,content().put("name","SYNTHETIC racing edit"),cv,current.tag()).status();});var attach=pool.submit(()->{start.await();return call("POST","/api/ctsv/mghp/dot-xet",n,cv,null).status();});start.countDown();int s=save.get(),a=attach.get();assertThat(s==200&&a==409||s==412&&a==201).as("save=%s,attach=%s",s,a).isTrue();
  }assertThat(call("GET","/api/ctsv/mghp/phien-ban-chinh-sach/"+physical,null,cv,null).body()).isEqualTo(before);
 }
 @Test void renamingM3NeverRemovesItsStableAgeAndFirstDegreeRules()throws Exception{
  long id=jdbc.queryForObject("SELECT policy_id FROM dbo.mghp_policy_catalog_root WHERE rule_code=N'M3'",Long.class);String root=BASE+"/"+id;var n=content().put("minimumAge",16).put("maximumAge",22).put("ageReferenceRule","chuyen_vien_xac_nhan_khoang_ngay").put("firstDegreeRequired",true).put("evidenceUpdateGuidance","SYNTHETIC M3 basis");
  var first=call("POST",root+"/phien-ban",n,cv,call("GET",root,null,cv,null).tag());first.status(201);long physical=first.json().path("policyVersionId").asLong();round(physical,"completed");var before=call("GET",root,null,cv,null);
  call("PUT",root,Map.of("code","SYN-M3-"+UUID.randomUUID(),"name","SYNTHETIC renamed M3"),cv,before.tag()).status(200);
  assertThat(jdbc.queryForObject("SELECT rule_code FROM dbo.mghp_policy_catalog_root WHERE policy_id=?",String.class,id)).isEqualTo("M3");assertThat(jdbc.queryForObject("SELECT code_snapshot FROM dbo.mghp_policy_content_revision WHERE physical_id=?",String.class,physical)).isEqualTo(before.json().path("code").asText());
  var path=vp(root,first.json());var current=call("GET",path,null,cv,null);n.putNull("firstDegreeRequired");call("PUT",path,n,cv,current.tag()).status(409);
 }
 @Test void publishedContentAndChildrenRemainImmutableAtSqlBoundary()throws Exception{
  String root=root();var v=version(root);long physical=v.json().path("policyVersionId").asLong();
  assertThatThrownBy(()->jdbc.update("UPDATE dbo.mghp_phien_ban_chinh_sach SET ty_le_giam=0.9 WHERE id=?",physical)).isInstanceOf(org.springframework.dao.DataAccessException.class);
  assertThatThrownBy(()->jdbc.update("UPDATE dbo.mghp_tieu_chi_chinh_sach SET ten=N'TAMPER' WHERE phien_ban_chinh_sach_id=?",physical)).isInstanceOf(org.springframework.dao.DataAccessException.class);
 }
 @Test void creatingVersionWithTheSameParentValidatorCannotDuplicateAfterLostResponse()throws Exception{
  String root=root();var current=call("GET",root,null,cv,null);call("POST",root+"/phien-ban",content(),cv,null).status(428);
  call("POST",root+"/phien-ban",content(),cv,current.tag()).status(201);call("POST",root+"/phien-ban",content(),cv,current.tag()).status(412);
  assertThat(call("GET",root+"/phien-ban",null,cv,null).json().size()).isEqualTo(1);
 }
}

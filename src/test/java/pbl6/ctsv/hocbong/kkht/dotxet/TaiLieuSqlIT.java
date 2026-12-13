package pbl6.ctsv.hocbong.kkht.dotxet;

import java.time.Clock;
import java.util.*;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.transaction.PlatformTransactionManager;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.*;
import pbl6.ctsv.hocbong.access.*;
import pbl6.ctsv.hocbong.api.*;
import pbl6.ctsv.hocbong.files.*;
import pbl6.ctsv.hocbong.kkht.phamvi.repository.PhamViRepository;
import pbl6.ctsv.hocbong.kkht.xet.repository.LanXetRepository;
import pbl6.ctsv.hocbong.nhatky.NhatKyHocBongWriter;
import pbl6.ctsv.hocbong.tailieu.config.TaiLieuConfiguration;
import pbl6.ctsv.hocbong.tailieu.dto.TaiLieuDtos.*;
import pbl6.ctsv.hocbong.tailieu.repository.TaiLieuRepository;
import pbl6.ctsv.hocbong.tailieu.service.TaiLieuService;
import pbl6.ctsv.shared.files.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Actual completed worker, JPA/Shared metadata/file boundary/SQL guards. All synthetic rows rollback.
 * Auth/permission and provider STUB; metadata fixtures are not a real Cloudinary upload claim. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class TaiLieuSqlIT {
 final HoanTatLanXetSqlIT h=new HoanTatLanXetSqlIT();AnnotationConfigApplicationContext child;
 final FoundationAuthzPort authz=mock(FoundationAuthzPort.class);final Set<String> granted=new HashSet<>();
 final AtomicBoolean allowed=new AtomicBoolean(true);final TepTestFixture.Storage remote=new TepTestFixture.Storage();
 final StaticListableBeanFactory references=new StaticListableBeanFactory();final AuthAccess auth=mock(AuthAccess.class);
 final AuthAccess.Principal principal=new AuthAccess.Principal("SYN-HB-T081",UUID.randomUUID(),0);
 ManagedFiles files;TepHocBongService fileService;TaiLieuService service;TaiLieuRepository repo;long owner;
 record Context(HsiDuLieuSqlIT.Fixture fixture,long run){long round(){return fixture.round();}HocBongAccess.Actor actor(){return fixture.base().actor();}}
 record File(long id,String hash){}
 @BeforeAll void setup()throws Exception{
  h.setup();var db=h.db();var manager=db.context.getBean(PlatformTransactionManager.class);
  when(authz.checkManagement(anyLong(),any(),anyString())).thenAnswer(i->allowed.get()&&((Long)i.getArgument(0))==owner&&granted.contains(i.getArgument(2))?FoundationAuthzPort.AuthorizationDecision.allow():FoundationAuthzPort.AuthorizationDecision.deny(FoundationAuthzPort.DenialReason.PERMISSION_DENIED));
  when(authz.resolveManagementPermissions(anyLong(),any())).thenAnswer(i->new FoundationAuthzPort.EffectivePermissionView(allowed.get()?Set.copyOf(granted):Set.of()));when(authz.isPermissionActive(anyString())).thenReturn(true);
  when(auth.verifyAccessToken("SYN-DOC")).thenReturn(principal);
  files=new ManagedFiles(db.jdbc,TepTestFixture.provider(PrivateFileStorage.class,remote),manager);
  fileService=new TepHocBongService(auth,db.identities,db.roles,TepTestFixture.provider(ManagedFiles.class,files),references.getBeanProvider(TepHocBongReference.class),manager,authz);
  child=new AnnotationConfigApplicationContext();child.setParent(h.base.fund.wiring);child.getEnvironment().getPropertySources().addFirst(new org.springframework.core.env.MapPropertySource("t081",Map.of("ctsv.foundation.enabled","true","ctsv.files.enabled","true")));
  child.registerBean(FoundationAuthzPort.class,()->authz);child.registerBean(ManagedFiles.class,()->files);child.registerBean(TepHocBongAccess.class,()->fileService);child.registerBean(LanXetRepository.class,()->h.base.repo);child.register(TaiLieuConfiguration.class);child.refresh();
  service=child.getBean(TaiLieuService.class);repo=child.getBean(TaiLieuRepository.class);references.addBean("realBusinessDocument",service);
  assertThat(child.getBeanProvider(ManagedFiles.class).getIfAvailable()).isSameAs(files);
  assertThat(((org.springframework.beans.factory.ObjectProvider<?>)org.springframework.test.util.ReflectionTestUtils.getField(service,"files")).getIfAvailable()).isSameAs(files);
 }
 @AfterAll void close(){if(child!=null)child.close();h.close();}
 void fixture(Consumer<Context> work){fixture(f->{},work);}
 void fixture(Consumer<HsiDuLieuSqlIT.Fixture> prepare,Consumer<Context> work){h.base.fixture(f->{
  prepare.accept(f);
  h.eligible(f);long run=h.enqueue(f);h.worker.tinh(h.worker.nhan(run).orElseThrow());owner=f.base().actor().userId();
  allowed.set(true);granted.clear();granted.addAll(Set.of(QuyenHocBong.READ,QuyenHocBong.DECISION,QuyenHocBong.UPLOAD));
  when(h.db().identities.identify(principal,false)).thenReturn(new FoundationAccess.Identity(owner,null,principal));
  work.accept(new Context(f,run));
 });}
 File file(String marker){return file(marker,owner,"module:hoc_bong","available");}
 File file(String marker,long user,String scope,String state){
  String hash=java.util.HexFormat.of().formatHex(digest(marker.getBytes(java.nio.charset.StandardCharsets.UTF_8)));String key="SYN-HB-T081-"+UUID.randomUUID();
  long id=h.db().insert("""
   DECLARE @ids TABLE(id bigint);INSERT dbo.tep_dinh_kem(ten_cloud,ma_tai_nguyen,ma_cong_khai,ten_tep,kich_thuoc_tep,sha256,trang_thai_luu_tru,nguoi_so_huu_id,loai_tai_nguyen,kieu_phan_phoi,pham_vi_hien_thi,kieu_noi_dung)
   OUTPUT INSERTED.id INTO @ids VALUES(?,?,?,N'SYN-HB-T081 metadata fixture.pdf',10,?,?,?,N'raw',N'authenticated',?,N'application/pdf');SELECT id FROM @ids
   """,remote.cloud(),key,key,hash,state,user,scope);return new File(id,hash);
 }
 static byte[] digest(byte[] bytes){try{return java.security.MessageDigest.getInstance("SHA-256").digest(bytes);}catch(Exception e){throw new AssertionError(e);}}
 Tao command(File f){return new Tao("BIEN_BAN_HOI_DONG",new PhamVi("round",null,null,null),f.id(),f.hash());}
 String resultTag(Context c){return "\""+h.base.repo.doc(c.run()).getResultHash()+"\"";}
 Created create(Context c,File f){return service.tao(c.round(),c.run(),command(f),UUID.randomUUID(),resultTag(c),c.actor());}
 long count(String table){return h.db().jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo."+table,Long.class);}
 @Test void schemaAndCanonicalCatalogHaveOnlyTheOwningTaskPermission(){
  assertThat(h.db().jdbc.queryForObject("SELECT COUNT(*) FROM dbo.flyway_schema_history WHERE version=N'94' AND success=1",Integer.class)).isEqualTo(1);
  assertThat(h.db().jdbc.queryForList("SELECT r.ma FROM dbo.vai_tro_tran_quyen c JOIN dbo.vai_tro r ON r.id=c.vai_tro_id JOIN dbo.quyen q ON q.id=c.quyen_id WHERE q.ma=N'hocbong.kkht.decision.manage' AND c.ma_phan_he_ap_dung=N'HOC_BONG'",String.class)).containsExactly("cv_ctsv");
 }
 @Test void createUsesSharedVersionsExactRunReferencesAndSeparatePdfHashThenReplays(){fixture(c->{
  var f=file("first");long snapshots=count("kkht_ket_qua_xet");UUID key=UUID.randomUUID();var first=service.tao(c.round(),c.run(),command(f),key,resultTag(c),c.actor());long audits=count("hb_nhat_ky");
  assertThat(first.replayed()).isFalse();assertThat(first.view().body().version().file().sha256()).isEqualTo(f.hash());assertThat(first.view().body().state()).isEqualTo("draft");
  assertThat(h.db().jdbc.queryForObject("SELECT sha256_tap_du_lieu FROM dbo.phien_ban_van_ban WHERE id=?",String.class,Long.parseLong(first.view().body().version().id()))).isNull();
  assertThat(service.tao(c.round(),c.run(),command(f),key,"\"stale-not-rechecked-for-replay\"",c.actor()).view()).isEqualTo(first.view());assertThat(count("hb_nhat_ky")).isEqualTo(audits);assertThat(count("kkht_ket_qua_xet")).isEqualTo(snapshots);
  assertThat(service.lenh(c.round(),c.run(),key,c.actor()).documentId()).isEqualTo(first.view().body().id());
  assertThatThrownBy(()->service.lenh(c.round(),c.run(),key,new HocBongAccess.Actor(c.actor().userId()+1,null,null))).hasMessage("NOT_FOUND");
  assertThatThrownBy(()->service.tao(c.round(),c.run(),new Tao("DANH_SACH_KET_QUA",command(f).scope(),f.id(),f.hash()),key,resultTag(c),c.actor())).hasMessage("IDEMPOTENCY_KEY_REUSED");
 });}
 @Test void replacingDraftAppendsAndNoopMissingStaleTagsKeepExactHistory(){fixture(c->{
  File first=file("old"),second=file("new");var created=create(c,first).view();long id=Long.parseLong(created.body().id());
  var next=service.thay(c.round(),c.run(),id,new Thay(second.id(),second.hash()),created.etag(),c.actor());assertThat(next.body().version().number()).isEqualTo(2);assertThat(next.etag()).isNotEqualTo(created.etag());
  assertThat(service.phien(c.round(),c.run(),id,1).file().id()).isEqualTo(""+first.id());assertThat(service.phien(c.round(),c.run(),id,1).file().sha256()).isEqualTo(first.hash());
  long audits=count("hb_nhat_ky");assertThat(service.thay(c.round(),c.run(),id,new Thay(second.id(),second.hash()),next.etag(),c.actor())).isEqualTo(next);assertThat(count("hb_nhat_ky")).isEqualTo(audits);
  assertThatThrownBy(()->service.thay(c.round(),c.run(),id,new Thay(second.id(),second.hash()),created.etag(),c.actor())).hasMessage("VERSION_CONFLICT");
  assertThatThrownBy(()->service.thay(c.round(),c.run(),id,new Thay(second.id(),second.hash()),null,c.actor())).hasMessage("PRECONDITION_REQUIRED");
  assertThat(service.lichSu(c.round(),c.run(),id,new int[]{0,1}).items()).singleElement().satisfies(v->assertThat(v.number()).isEqualTo(2));assertThat(service.lichSu(c.round(),c.run(),id,new int[]{1,1}).items()).singleElement().satisfies(v->assertThat(v.number()).isEqualTo(1));
 });}
 @Test void freezeRequiresLatestExactPdfAndLocksWithoutCouncilSideEffects(){fixture(c->{
  File f=file("freeze"),newFile=file("replacement");var made=create(c,f).view();long id=Long.parseLong(made.body().id()),v=Long.parseLong(made.body().version().id());long runs=count("kkht_lan_xet");
  assertThatThrownBy(()->service.khoa(c.round(),c.run(),id,v,"b".repeat(64),made.etag(),c.actor())).hasMessage("FILE_INTEGRITY_FAILED");
  var locked=service.khoa(c.round(),c.run(),id,v,f.hash(),made.etag(),c.actor());assertThat(locked.lockedAt()).isNotNull();var current=service.doc(c.round(),c.run(),id);assertThat(current.body().state()).isEqualTo("locked");long audits=count("hb_nhat_ky");
  assertThat(service.khoa(c.round(),c.run(),id,v,f.hash(),current.etag(),c.actor())).isEqualTo(locked);assertThat(count("hb_nhat_ky")).isEqualTo(audits);assertThat(count("kkht_lan_xet")).isEqualTo(runs);
  assertThatThrownBy(()->service.thay(c.round(),c.run(),id,new Thay(newFile.id(),newFile.hash()),current.etag(),c.actor())).hasMessage("DOCUMENT_LOCKED");
 });}
 @Test void scopeUsesExactRunReferencesAfterCurrentProgrammeLabelChanges(){fixture(c->{
  var g=c.fixture().group();var f=file("group");var cmd=new Tao("DANH_SACH_KET_QUA",new PhamVi("programme",""+g.groupId(),null,""+g.a()),f.id(),f.hash());
  var made=service.tao(c.round(),c.run(),cmd,UUID.randomUUID(),resultTag(c),c.actor()).view();
  // A source label change never changes this document's immutable programme/group reference.
  h.db().jdbc.update("UPDATE dbo.chuong_trinh_dao_tao SET ten=N'SYN changed current title' WHERE id=?",g.a());
  assertThat(service.doc(c.round(),c.run(),Long.parseLong(made.body().id())).body().scope()).isEqualTo(cmd.scope());
  var bad=new Tao(cmd.type(),new PhamVi("programme",""+g.groupId(),null,"9223372036854775807"),f.id(),f.hash());assertThatThrownBy(()->service.tao(c.round(),c.run(),bad,UUID.randomUUID(),resultTag(c),c.actor())).hasMessage("VALIDATION_ERROR");
 });}
 @Test void realFileResolverGrantsReadAfterBindingAndNeverFallsBackToUploader(){fixture(c->{
  var f=file("resolved");create(c,f);assertThat(files.describeScoped(f.id()).bound()).isTrue();assertThat(service.canRead(f.id(),c.actor())).contains(true);
  granted.remove(QuyenHocBong.READ);assertThat(service.canRead(f.id(),c.actor())).contains(false);assertThat(fileService.canRead(f.id(),new FoundationAccess.Identity(owner,null,principal))).isFalse();
 });}
 @Test void wrongOwnerScopeHashAndBoundFilesCannotCreatePartialDocuments(){fixture(c->{
  var f=file("ownership");long docs=count("hb_tai_lieu_nghiep_vu");
  assertThatThrownBy(()->service.tao(c.round(),c.run(),new Tao(command(f).type(),command(f).scope(),f.id(),"b".repeat(64)),UUID.randomUUID(),resultTag(c),c.actor())).hasMessage("FILE_INTEGRITY_FAILED");assertThat(count("hb_tai_lieu_nghiep_vu")).isEqualTo(docs);
  create(c,f);assertThatThrownBy(()->create(c,f)).hasMessage("FILE_ALREADY_BOUND");
 });}
 @ParameterizedTest @ValueSource(strings={"owner","scope","pending"})
 void fileMetadataViolationsAreRejectedBeforeAnyDocumentWrite(String fault){fixture(c->{
  File f;long docs=count("hb_tai_lieu_nghiep_vu"),versions=count("phien_ban_van_ban");String expected;
  switch(fault){
   case "owner"->{long other=h.db().insert("INSERT dbo.nguoi_dung(dia_chi_email) OUTPUT INSERTED.id VALUES(?)","SYN-HB-T081-other-"+UUID.randomUUID()+"@example.invalid");f=file("invalid-owner",other,"module:hoc_bong","available");expected="NOT_FOUND";}
   case "scope"->{f=file("invalid-scope",owner,"module:other","available");expected="NOT_FOUND";}
   case "pending"->{f=file("invalid-pending",owner,"module:hoc_bong","pending");expected="FILE_NOT_READY";}
   default->throw new AssertionError(fault);
  }
  assertThatThrownBy(()->create(c,f)).hasMessage(expected);assertThat(count("hb_tai_lieu_nghiep_vu")).isEqualTo(docs);assertThat(count("phien_ban_van_ban")).isEqualTo(versions);
 });}
 @Test void unfinishedRunAndWrongParentCannotReceiveADocument(){fixture(c->{
  var f=file("not-ready");long next=h.enqueue(c.fixture());long count=count("hb_tai_lieu_nghiep_vu");
  assertThatThrownBy(()->service.tao(c.round(),next,command(f),UUID.randomUUID(),resultTag(c),c.actor())).hasMessage("RESULT_NOT_AVAILABLE");
  assertThatThrownBy(()->service.tao(c.round()+1,c.run(),command(f),UUID.randomUUID(),resultTag(c),c.actor())).hasMessage("NOT_FOUND");assertThat(count("hb_tai_lieu_nghiep_vu")).isEqualTo(count);
 });}
 @ParameterizedTest @ValueSource(strings={"file-hash","file-scope","version-title","older-freeze","foreign-reparent","scope-identity"})
 void sqlProtectsBoundPdfVersionIdentityAndLatestFreeze(String fault){fixture(c->{
  File a=file("protected-one"),b=file("protected-two");var made=create(c,a).view();long id=Long.parseLong(made.body().id()),old=Long.parseLong(made.body().version().id());
  var changed=service.thay(c.round(),c.run(),id,new Thay(b.id(),b.hash()),made.etag(),c.actor());repo.khoa(c.run());
  String sql;Object[] args;
  switch(fault){
   case "file-hash"->{sql="UPDATE dbo.tep_dinh_kem SET sha256=REPLICATE('b',64) WHERE id=?";args=new Object[]{a.id()};}
   case "file-scope"->{sql="UPDATE dbo.tep_dinh_kem SET pham_vi_hien_thi=N'module:other' WHERE id=?";args=new Object[]{a.id()};}
   case "version-title"->{sql="UPDATE dbo.phien_ban_van_ban SET tieu_de_tai_thoi_diem_chot=N'changed' WHERE id=?";args=new Object[]{old};}
   case "older-freeze"->{sql="UPDATE dbo.phien_ban_van_ban SET trang_thai_noi_dung=N'locked',nguoi_chot_id=?,thoi_diem_chot=SYSUTCDATETIME() WHERE id=?";args=new Object[]{owner,old};}
   case "scope-identity"->{sql="UPDATE dbo.hb_tai_lieu_nghiep_vu SET loai_tai_lieu=N'DANH_SACH_KET_QUA' WHERE id=?";args=new Object[]{id};}
   case "foreign-reparent"->{long vb=h.db().insert("INSERT dbo.van_ban(ma_van_ban,ma_phan_he) OUTPUT INSERTED.id VALUES(NEWID(),N'SYN-OTHER')");long foreign=h.db().insert("DECLARE @ids TABLE(id bigint);INSERT dbo.phien_ban_van_ban(van_ban_id,so_phien_ban) OUTPUT INSERTED.id INTO @ids VALUES(?,1);SELECT id FROM @ids",vb);long target=repo.doc(id).getVanBanId();sql="UPDATE dbo.phien_ban_van_ban SET van_ban_id=?,so_phien_ban=3 WHERE id=?";args=new Object[]{target,foreign};}
   default->throw new AssertionError(fault);
  }
  assertThatThrownBy(()->h.db().jdbc.update(sql,args)).satisfies(error->{var cause=org.springframework.core.NestedExceptionUtils.getMostSpecificCause(error);assertThat(cause).isInstanceOf(java.sql.SQLException.class);
   // Shared V1 already protects available-file bytes/hash; SQL Server does not order AFTER triggers.
   if(fault.equals("file-hash"))assertThat(((java.sql.SQLException)cause).getErrorCode()).isIn(51057,51995);
   else assertThat(((java.sql.SQLException)cause).getErrorCode()).isEqualTo(fault.equals("file-scope")||fault.equals("version-title")?51995:51994);
  });
 });}
 @Test void auditFaultRollsBackDocumentSharedVersionAndBindingTogether(){
  var tables=List.of("hb_tai_lieu_nghiep_vu","van_ban","phien_ban_van_ban","hb_nhat_ky","tep_dinh_kem");var before=new TreeMap<String,Long>();tables.forEach(t->before.put(t,count(t)));
  var fault=mock(NhatKyHocBongWriter.class);doThrow(new IllegalStateException("SYN T081 audit failure")).when(fault).ghi(any());
  var broken=new TaiLieuService(repo,h.base.repo,h.db().context.getBean(PhamViRepository.class),TepTestFixture.provider(TepHocBongAccess.class,fileService),TepTestFixture.provider(ManagedFiles.class,files),authz,h.db().json,fault,Clock.systemUTC(),child.getBeanProvider(PhienHoiDongAccess.class));
  assertThatThrownBy(()->fixture(c->{var f=file("audit");broken.tao(c.round(),c.run(),command(f),UUID.randomUUID(),resultTag(c),c.actor());})).hasMessage("SYN T081 audit failure");tables.forEach(t->assertThat(count(t)).as(t).isEqualTo(before.get(t)));
 }
}

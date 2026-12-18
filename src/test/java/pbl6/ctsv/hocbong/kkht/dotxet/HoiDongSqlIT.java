package pbl6.ctsv.hocbong.kkht.dotxet;
import java.math.BigDecimal;
import java.time.Clock;
import java.util.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import pbl6.ctsv.hocbong.access.*;
import pbl6.ctsv.hocbong.api.*;
import pbl6.ctsv.hocbong.files.TepTestFixture;
import pbl6.ctsv.hocbong.kkht.banxuat.dto.BanXuatDtos;
import pbl6.ctsv.hocbong.kkht.banxuat.service.*;
import pbl6.ctsv.hocbong.kkht.hoidong.config.HoiDongConfiguration;
import pbl6.ctsv.hocbong.kkht.hoidong.dto.HoiDongDtos.*;
import pbl6.ctsv.hocbong.kkht.hoidong.repository.HoiDongRepository;
import pbl6.ctsv.hocbong.kkht.hoidong.service.HoiDongService;
import pbl6.ctsv.hocbong.kkht.phamvi.repository.PhamViRepository;
import pbl6.ctsv.hocbong.kkht.xet.dto.KetQuaDtos;
import pbl6.ctsv.hocbong.kkht.xet.service.*;
import pbl6.ctsv.hocbong.nhatky.NhatKyHocBongWriter;
import pbl6.ctsv.hocbong.tailieu.dto.TaiLieuDtos;
import pbl6.ctsv.hocbong.tailieu.service.TaiLieuService;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Real completed pipeline/JPA/SQL/exact export/doc boundary. All new SYN rows rollback.
 * Auth/grants/storage remain STUB; no claim of Cloudinary integration. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class HoiDongSqlIT {
 final TaiLieuSqlIT data=new TaiLieuSqlIT();AnnotationConfigApplicationContext child;HoiDongService service;HoiDongRepository repo;BanXuatService exports;TaiLieuService docs;
 HoanTatLanXetSqlIT h(){return data.h;}
 @BeforeAll void setup()throws Exception{data.setup();exports=BanXuatSqlIT.service(h());child=new AnnotationConfigApplicationContext();child.setParent(data.child);child.getEnvironment().getPropertySources().addFirst(new org.springframework.core.env.MapPropertySource("council",Map.of("ctsv.foundation.enabled","true")));child.registerBean(BanXuatService.class,()->exports);child.register(HoiDongConfiguration.class);child.refresh();service=child.getBean(HoiDongService.class);repo=child.getBean(HoiDongRepository.class);
  docs=new TaiLieuService(data.repo,h().base.repo,h().db().context.getBean(PhamViRepository.class),TepTestFixture.provider(TepHocBongAccess.class,data.fileService),TepTestFixture.provider(pbl6.ctsv.shared.files.ManagedFiles.class,data.files),data.authz,h().db().json,h().base.fund.wiring.getBean(NhatKyHocBongWriter.class),Clock.systemUTC(),TepTestFixture.provider(PhienHoiDongAccess.class,service));
 }
 @AfterAll void close(){if(child!=null)child.close();data.close();}
 Lenh command(TaiLieuSqlIT.Context c,Long parent,String mode,List<Long> ids,Long export,List<ThayDoi> changes,boolean confirm){return new Lenh(h().base.repo.doc(c.run()).getResultHash(),parent,new LuaChon(mode,ids,export),changes,confirm);}
 Lenh all(TaiLieuSqlIT.Context c,Long parent){return command(c,parent,"all",List.of(),null,List.of(),false);}
 DaLuu save(TaiLieuSqlIT.Context c,Lenh cmd){return service.luu(c.round(),c.run(),cmd,UUID.randomUUID(),service.nguCanh(c.round(),c.run()).councilEtag(),c.actor());}
 long id(DaLuu saved){return Long.parseLong(saved.view().body().id());}
 List<Long> ids(TaiLieuSqlIT.Context c){return h().read().danhSach(c.round(),c.run(),new int[]{0,200},"DAT",null,null,null).items().stream().map(v->Long.valueOf(v.id())).toList();}
 @Test void HPKX_nullAutomaticCanBeNotGrantedOrExplicitlyAdjustedWithReason(){data.fixture(f->{
  h().db().jdbc.update("UPDATE dbo.hoc_phi_sinh_vien_ky SET hoc_phi=-1,phien_ban_anh_xa=N'tuition-full-sum-21-to-20-1' WHERE sinh_vien_id=? AND hoc_ky_id=?",f.a(),f.base().source());
 },c->{
  var no=save(c,command(c,null,"none",List.of(),null,List.of(),false));
  var stored=service.danhSach(c.round(),c.run(),id(no),new int[]{0,20},null,null,null);assertThat(stored.items()).singleElement().satisfies(r->{assertThat(r.autoResult().automaticAmount()).isNull();assertThat(r.finalAmount()).isEqualTo("0");});
  assertThatThrownBy(()->service.xemTruoc(c.round(),c.run(),all(c,id(no)),c.actor())).hasMessage("COUNCIL_AMOUNT_REQUIRED");
  long result=ids(c).getFirst();var fixed=save(c,command(c,id(no),"all",List.of(),null,List.of(new ThayDoi(result,new BigDecimal("123"),"Theo biên bản",true)),false));
  assertThat(fixed.view().body().totalAmount()).isEqualTo("123");
  assertThat(service.danhSach(c.round(),c.run(),id(fixed),new int[]{0,20},null,null,null).items()).singleElement().satisfies(r->{assertThat(r.autoResult().automaticAmount()).isNull();assertThat(r.finalAmount()).isEqualTo("123");assertThat(r.reason()).isEqualTo("Theo biên bản");});
 });}
 @Test void academicWarningSurvivesCouncilProjectionWithoutChangingFinalDecision(){data.fixture(f->{
  // The shared fixture normalizes existing grades after this hook; zero rows stays genuinely missing.
  h().db().jdbc.update("DELETE dbo.diem_ky_hoc WHERE sinh_vien_id=? AND hoc_ky_id=?",f.a(),f.base().source());
 },c->{
  var saved=save(c,command(c,null,"none",List.of(),null,List.of(),false));
  var page=service.danhSach(c.round(),c.run(),id(saved),new int[]{0,20},null,null,null);
  assertThat(page.items()).singleElement().satisfies(row->{assertThat(row.autoResult().needsReview()).isTrue();assertThat(row.autoResult().reviewReasons()).contains("MISSING_COURSE_GRADES");assertThat(row.autoResult().status()).isEqualTo("DAT");assertThat(row.decision()).isEqualTo("KHONG_CAP");assertThat(row.finalAmount()).isEqualTo("0");});
 });}
 void hundred(HsiDuLieuSqlIT.Fixture f){long course=h().db().jdbc.queryForObject("SELECT TOP(1) hoc_phan_id FROM dbo.diem_ky_hoc WHERE sinh_vien_id=? AND hoc_ky_id=?",Long.class,f.a(),f.base().source());
  for(int n=0;n<99;n++){long student=h().db().insert("INSERT dbo.sinh_vien(mssv,ho_ten,chuong_trinh_hien_tai_id) OUTPUT INSERTED.id VALUES(?,N'SYN T082 Nguyễn Văn Test',?)","SYN-T082-"+UUID.randomUUID(),f.group().a());h().db().jdbc.update("INSERT dbo.du_lieu_hoc_vu_dong_bo(sinh_vien_id,hoc_ky_id,chuong_trinh_dao_tao_id,diem_tb_hoc_bong,diem_ren_luyen_nguon,du_dieu_kien_tot_nghiep) VALUES(?,?,?,9.1,N'90',1)",student,f.base().source(),f.group().a());h().db().jdbc.update("INSERT dbo.diem_ky_hoc(he_thong_nguon_id,ma_dinh_danh_ben_ngoai,hoc_ky_id,sinh_vien_id,hoc_phan_id,diem_nguon,co_hoc_lai_nguon) VALUES(?,?,?,?,?,6,N'0')",f.external(),"SYN-T082-"+UUID.randomUUID(),f.base().source(),student,course);h().base.fund.hsi.fee(f.external(),student,f.base().source(),"10");}
  h().base.fund.save(f,h().base.fund.preview(f));
 }
 @Test void fullHundredExactExportTwentyAndThreeCouncilRevisionsKeepOriginalOutput(){data.fixture(this::hundred,c->{
  var allIds=ids(c);assertThat(allIds).hasSize(100);String auto=h().base.repo.doc(c.run()).getKetQuaCongBoJson();
  var selection=h().read().luu(c.round(),c.run(),new KetQuaDtos.LuaChon(all(c,null).resultHash(),"explicit",allIds.subList(0,20)),UUID.randomUUID(),data.resultTag(c),c.actor()).body();
  var exported=exports.xacNhan(c.round(),c.run(),new BanXuatDtos.XacNhan(UUID.randomUUID(),Long.parseLong(selection.id()),BanXuatExcel.VERSION),data.resultTag(c),c.actor()).body();
  var c1=save(c,command(c,null,"export",List.of(),Long.valueOf(exported.id()),List.of(),false));assertThat(c1.view().body().grantedCount()).isEqualTo(20);
  var chosen=new ArrayList<>(allIds.subList(0,25));chosen.removeAll(allIds.subList(1,3));
  var c2=save(c,command(c,id(c1),"explicit",chosen,null,List.of(new ThayDoi(allIds.getFirst(),new BigDecimal("999"),"C2 theo biên bản",true)),false));assertThat(c2.view().body().grantedCount()).isEqualTo(23);
  var c3=save(c,command(c,id(c2),"previous",List.of(),null,List.of(new ThayDoi(allIds.getFirst(),new BigDecimal("5"),"C3 đối chiếu",true)),false));assertThat(c3.view().body().number()).isEqualTo(3);assertThat(c3.view().body().parentRevisionId()).isEqualTo(c2.view().body().id());
  var page=service.danhSach(c.round(),c.run(),id(c3),new int[]{0,20},"KHONG_CAP",null,null);assertThat(page.totalElements()).isEqualTo(77);assertThat(page.items()).hasSize(20).allSatisfy(v->assertThat(v.finalAmount()).isEqualTo("0"));
  assertThat(service.doc(c.round(),c.run(),id(c1)).body().grantedCount()).isEqualTo(20);assertThat(service.lichSu(c.round(),c.run(),new int[]{0,20}).items()).hasSize(3);assertThat(exports.chuanBi(c.round(),c.run(),Long.parseLong(exported.id())).selectedIds()).hasSize(20);assertThat(h().base.repo.doc(c.run()).getKetQuaCongBoJson()).isEqualTo(auto);
  var filtered=service.danhSach(c.round(),c.run(),id(c3),new int[]{0,20},null,null,"nguyen van test");assertThat(filtered.totalElements()).isEqualTo(99);assertThat(c3.view().body().groups().getFirst().remaining()).startsWith("-");
 });}
 @Test void previewDoesNotWriteAndQuickSelectionPreservesManualMoneyAndReportsRemoval(){data.fixture(c->{
  var first=save(c,all(c,null));long result=ids(c).getFirst();var changed=save(c,command(c,id(first),"previous",List.of(),null,List.of(new ThayDoi(result,new BigDecimal("999"),"Biên bản",true)),false));long count=data.count("hb_phien_ket_qua_hoi_dong"),audit=data.count("hb_nhat_ky");
  var none=command(c,id(changed),"none",List.of(),null,List.of(),false);assertThat(service.xemTruoc(c.round(),c.run(),none,c.actor()).affectedAdjustmentResultIds()).containsExactly(""+result);assertThat(data.count("hb_phien_ket_qua_hoi_dong")).isEqualTo(count);assertThat(data.count("hb_nhat_ky")).isEqualTo(audit);
  assertThatThrownBy(()->save(c,none)).hasMessage("ADJUSTMENT_CONFIRMATION_REQUIRED");var cleared=save(c,command(c,id(changed),"none",List.of(),null,List.of(),true));assertThat(cleared.view().body().grantedCount()).isZero();assertThat(service.doc(c.round(),c.run(),id(changed)).body().totalAmount()).isEqualTo("999");
 });}
 @Test void noOpHasDurableActorReceiptButNoExtraRevisionAndModeChangeIsRecorded(){data.fixture(c->{
  var first=save(c,all(c,null));long audit=data.count("hb_nhat_ky");UUID key=UUID.randomUUID();var cmd=all(c,id(first));var unchanged=service.luu(c.round(),c.run(),cmd,key,first.view().etag(),c.actor());assertThat(unchanged.unchanged()).isTrue();assertThat(repo.dem(c.run())).isEqualTo(1);assertThat(data.count("hb_nhat_ky")).isEqualTo(audit+1);assertThat(service.lenh(c.round(),c.run(),key,c.actor()).revisionId()).isEqualTo(first.view().body().id());assertThat(service.luu(c.round(),c.run(),cmd,key,"\"old\"",c.actor()).replayed()).isTrue();
  var explicit=save(c,command(c,id(first),"explicit",ids(c),null,List.of(),false));assertThat(explicit.unchanged()).isFalse();assertThat(explicit.view().body().number()).isEqualTo(2);
 });}
 @Test void missingOrStaleTagAndWrongParentDoNotWrite(){data.fixture(c->{var first=save(c,all(c,null));var command=all(c,id(first));long count=repo.dem(c.run());assertThatThrownBy(()->service.luu(c.round(),c.run(),command,UUID.randomUUID(),null,c.actor())).hasMessage("PRECONDITION_REQUIRED");assertThatThrownBy(()->service.luu(c.round(),c.run(),command,UUID.randomUUID(),"\"old\"",c.actor())).hasMessage("VERSION_CONFLICT");assertThatThrownBy(()->save(c,all(c,null))).hasMessage("VERSION_CONFLICT");assertThat(repo.dem(c.run())).isEqualTo(count);});}
 @Test void replayAndHistorySurviveNewerFailedRunWhileFreshWritesAreBlocked(){data.fixture(c->{UUID key=UUID.randomUUID();var command=all(c,null);var created=service.luu(c.round(),c.run(),command,key,service.nguCanh(c.round(),c.run()).councilEtag(),c.actor());long next=h().enqueue(c.fixture());h().worker.thatBai(h().worker.nhan(next).orElseThrow(),new pbl6.ctsv.hocbong.exception.HocBongFailure(503,"ENGINE_VERSION_UNAVAILABLE"));assertThat(service.luu(c.round(),c.run(),command,key,"\"old\"",c.actor()).view()).isEqualTo(created.view());assertThat(service.doc(c.round(),c.run(),id(created))).isEqualTo(created.view());assertThatThrownBy(()->save(c,all(c,id(created)))).hasMessage("PREPARED_DATA_CHANGED");assertThatThrownBy(()->service.lenh(c.round(),c.run(),key,new HocBongAccess.Actor(c.actor().userId()+1,null,null))).hasMessage("NOT_FOUND");});}
 @Test void cannotAwardNullAverageStudentOrUseOtherRunExport(){data.fixture(c->{var allRows=h().read().danhSach(c.round(),c.run(),new int[]{0,20},null,null,null,null).items();long excluded=Long.parseLong(allRows.stream().filter(v->v.status().equals("KHONG_XET")).findFirst().orElseThrow().id());assertThatThrownBy(()->save(c,command(c,null,"explicit",List.of(excluded),null,List.of(),false))).hasMessage("VALIDATION_ERROR");assertThatThrownBy(()->save(c,command(c,null,"export",List.of(),Long.MAX_VALUE,List.of(),false))).hasMessage("NOT_FOUND");});}
 @Test void revocationCannotSaveAndDoesNotConsumeACommand(){data.fixture(c->{data.granted.remove(QuyenHocBong.DECISION);assertThatThrownBy(()->save(c,all(c,null))).hasMessage("PERMISSION_DENIED");assertThat(repo.dem(c.run())).isZero();});}
 @Test void councilPdfUsesExactDatasetAndLegacyPdfKeepsNullHash(){data.fixture(c->{var first=save(c,all(c,null));var file=data.file("Council PDF");var made=docs.taoChoHoiDong(c.round(),c.run(),id(first),data.command(file),UUID.randomUUID(),first.view().etag(),c.actor()).view();long version=Long.parseLong(made.body().version().id());assertThat(h().db().jdbc.queryForObject("SELECT sha256_tap_du_lieu FROM dbo.phien_ban_van_ban WHERE id=?",String.class,version)).isEqualTo(first.view().body().datasetHash());assertThat(data.repo.doc(Long.parseLong(made.body().id())).getPhienKetQuaId()).isEqualTo(id(first));assertThat(service.taiLieu(c.round(),c.run(),id(first))).containsExactly(made.body().id());
  var legacy=data.file("legacy PDF");var old=docs.tao(c.round(),c.run(),data.command(legacy),UUID.randomUUID(),data.resultTag(c),c.actor());assertThat(h().db().jdbc.queryForObject("SELECT sha256_tap_du_lieu FROM dbo.phien_ban_van_ban WHERE id=?",String.class,Long.valueOf(old.view().body().version().id()))).isNull();
  var replacement=data.file("Council replacement");var changed=docs.thay(c.round(),c.run(),Long.parseLong(made.body().id()),new TaiLieuDtos.Thay(replacement.id(),replacement.hash()),made.etag(),c.actor());assertThat(h().db().jdbc.queryForObject("SELECT sha256_tap_du_lieu FROM dbo.phien_ban_van_ban WHERE id=?",String.class,Long.valueOf(changed.body().version().id()))).isEqualTo(first.view().body().datasetHash());
 });}
 @ParameterizedTest @ValueSource(strings={"row-update","row-delete","header-update","header-delete","extra-row","document-reparent"})
 void sqlIndependentlyRejectsHistoricalMutationOrReparent(String fault){data.fixture(c->{var first=save(c,all(c,null));String sql;Object[] args;
  switch(fault){case "row-update"->{sql="UPDATE dbo.hb_ket_qua_cuoi SET muc_hb_cuoi=1 WHERE phien_id=?";args=new Object[]{id(first)};}case "row-delete"->{sql="DELETE dbo.hb_ket_qua_cuoi WHERE phien_id=?";args=new Object[]{id(first)};}case "header-update"->{sql="UPDATE dbo.hb_phien_ket_qua_hoi_dong SET che_do_chon='none' WHERE id=?";args=new Object[]{id(first)};}case "header-delete"->{sql="DELETE dbo.hb_phien_ket_qua_hoi_dong WHERE id=?";args=new Object[]{id(first)};}case "extra-row"->{sql="INSERT dbo.hb_ket_qua_cuoi(phien_id,ket_qua_kkht_id,sinh_vien_id,hoc_ky_id,quyet_dinh,muc_hb_cuoi) SELECT TOP(1) ?,k.id,k.sinh_vien_id,k.hoc_ky_id,'KHONG_CAP',0 FROM dbo.kkht_ket_qua_xet k WHERE k.lan_xet_id=? AND k.ket_qua_dieu_kien='KHONG_XET'";args=new Object[]{id(first),c.run()};}case "document-reparent"->{var file=data.file("reparent");var doc=docs.taoChoHoiDong(c.round(),c.run(),id(first),data.command(file),UUID.randomUUID(),first.view().etag(),c.actor());var second=save(c,command(c,id(first),"none",List.of(),null,List.of(),true));sql="UPDATE dbo.hb_tai_lieu_nghiep_vu SET phien_ket_qua_id=? WHERE id=?";args=new Object[]{id(second),Long.valueOf(doc.view().body().id())};}default->throw new AssertionError();}
  assertThatThrownBy(()->h().db().jdbc.update(sql,args)).satisfies(e->{var cause=org.springframework.core.NestedExceptionUtils.getMostSpecificCause(e);assertThat(cause).isInstanceOf(java.sql.SQLException.class);int code=((java.sql.SQLException)cause).getErrorCode();assertThat(code).isIn(51996,547);});
 });}
 @Test void base64UrlNoopReceiptAllowsUnderscoreAndHyphenButRejectsOtherCharacters(){
  data.fixture(c->{var first=save(c,all(c,null));for(String hash:List.of("_".repeat(43),"-".repeat(43))){UUID key=UUID.randomUUID();h().base.fund.wiring.getBean(NhatKyHocBongWriter.class).ghi(new NhatKyHocBongWriter.SuKien(c.actor().userId(),c.actor().roleId(),"hb_phien_ket_qua_hoi_dong",id(first),"foundation-semester:"+c.fixture().base().source(),"council.noop",null,Map.of("requestHash",hash),h().base.repo.bayGio(),key));assertThat(service.lenh(c.round(),c.run(),key,c.actor()).revisionId()).isEqualTo(first.view().body().id());}});
  data.fixture(c->{var first=save(c,all(c,null));assertThatThrownBy(()->h().base.fund.wiring.getBean(NhatKyHocBongWriter.class).ghi(new NhatKyHocBongWriter.SuKien(c.actor().userId(),c.actor().roleId(),"hb_phien_ket_qua_hoi_dong",id(first),"foundation-semester:"+c.fixture().base().source(),"council.noop",null,Map.of("requestHash","a".repeat(42)+"!"),h().base.repo.bayGio(),UUID.randomUUID()))).hasStackTraceContaining("COUNCIL_NOOP_RECEIPT_INVALID");});
 }
 @Test void auditFaultRollsBackAllCouncilRowsAndReceipt(){long before=data.count("hb_phien_ket_qua_hoi_dong"),rows=data.count("hb_ket_qua_cuoi"),auditCount=data.count("hb_nhat_ky");var audit=mock(NhatKyHocBongWriter.class);doThrow(new IllegalStateException("SYN T082 audit failure")).when(audit).ghi(any());var broken=new HoiDongService(repo,h().base.repo,h().db().context.getBean(pbl6.ctsv.hocbong.kkht.dotxet.repository.DotXetRepository.class),h().db().context.getBean(QuyTacApDungAccess.class),(KetQuaHoanTatService)h().proofs(),exports,data.authz,h().db().json,audit);assertThatThrownBy(()->data.fixture(c->broken.luu(c.round(),c.run(),all(c,null),UUID.randomUUID(),service.nguCanh(c.round(),c.run()).councilEtag(),c.actor()))).hasMessage("SYN T082 audit failure");assertThat(data.count("hb_phien_ket_qua_hoi_dong")).isEqualTo(before);assertThat(data.count("hb_ket_qua_cuoi")).isEqualTo(rows);assertThat(data.count("hb_nhat_ky")).isEqualTo(auditCount);}
}

package pbl6.ctsv.hocbong.kkht.xet.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.util.*;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.*;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.api.QuyTacApDungAccess;
import pbl6.ctsv.hocbong.kkht.cauhinh.quy.service.QuyService;
import pbl6.ctsv.hocbong.kkht.dotxet.dto.DotXetNhomDtos;
import pbl6.ctsv.hocbong.kkht.dotxet.repository.DotXetRepository;
import pbl6.ctsv.hocbong.kkht.dotxet.service.DotXetNhomService;
import pbl6.ctsv.hocbong.kkht.xet.entity.*;
import pbl6.ctsv.hocbong.kkht.xet.repository.LanXetRepository;
import pbl6.ctsv.hocbong.nhatky.NhatKyHocBongWriter;

/** Short local transactions around DB I/O. Auth accepted-work check always precedes Foundation/local locks. */
public final class ThucThiLanXet {
 public record QuyenSoHuu(long id,long round,long generation,UUID owner,ChinhSachThuLai policy) {}
 private final TransactionTemplate tx;private final LanXetRepository repo;private final DotXetRepository roots;private final DotXetNhomService rounds;
 private final LanXetService service;private final QuyTacApDungAccess rules;private final QuyService funds;private final AuthAccess auth;
 private final FoundationAccess identities;private final FoundationAuthzPort authz;private final HocVuHocBongTheoKySource source;
 private final ObjectMapper json;private final NhatKyHocBongWriter audit;private final DieuKienEngine engine;private final List<HoanTatQuyTrinh> pipelines;
 public ThucThiLanXet(PlatformTransactionManager manager,LanXetRepository repo,DotXetRepository roots,DotXetNhomService rounds,LanXetService service,
  QuyTacApDungAccess rules,QuyService funds,AuthAccess auth,FoundationAccess identities,FoundationAuthzPort authz,HocVuHocBongTheoKySource source,
  ObjectMapper json,NhatKyHocBongWriter audit,List<HoanTatQuyTrinh> pipelines){
  tx=new TransactionTemplate(manager);this.repo=repo;this.roots=roots;this.rounds=rounds;this.service=service;this.rules=rules;this.funds=funds;
  this.auth=auth;this.identities=identities;this.authz=authz;this.source=source;this.json=json;this.audit=audit;this.engine=new DieuKienEngine(json);this.pipelines=List.copyOf(pipelines);
 }
 public List<Long> choNhan(){return tx.execute(s->repo.choNhan());}
 public List<Long> hetHan(){return tx.execute(s->repo.hetHan());}
 public LanXetRepository.ThongKe thongKe(){return tx.execute(s->repo.thongKe());}
 public Optional<QuyenSoHuu> nhan(long id){
  var accepted=tx.execute(s->repo.doc(id));var p=principal(accepted);
  try{
   auth.requireAcceptedWorkAccess(p,p.accountId());
   if(pipelines.stream().noneMatch(e->e.hoTro(accepted.getPipelineVersion()))){dung(id,null,"ENGINE_VERSION_UNAVAILABLE",false,false);return Optional.empty();}
   return tx.execute(s->{kiemTraQuyen(accepted,p);service.khoaGhi();var view=rounds.doc(accepted.getDotXetId());
    if(!(view.body() instanceof DotXetNhomDtos.DotXet round)||!"draft".equals(round.status())||round.inputRevision()!=accepted.getInputRevision()||!round.scope().id().equals(""+accepted.getPhamViId()))throw new HocBongFailure(409,"PREPARED_DATA_CHANGED");
    rounds.kiemTraNhomTheoNguon(round);var policy=policy(accepted);return repo.nhan(id,accepted.getPhienBan(),UUID.randomUUID(),policy)
    .map(r->new QuyenSoHuu(r.getId(),r.getDotXetId(),r.getGeneration(),r.getWorkerOwner(),policy));});
  }catch(RuntimeException e){if(quyen(e)){dung(id,null,"ACCEPTED_WORK_FORBIDDEN",false,false);return Optional.empty();}if(e instanceof HocBongFailure f&&"PREPARED_DATA_CHANGED".equals(f.code())){dung(id,null,"PREPARED_DATA_CHANGED",false,false);return Optional.empty();}throw e;}
 }
 public boolean nhip(QuyenSoHuu c){return Boolean.TRUE.equals(tx.execute(s->repo.nhip(c.id(),c.generation(),c.owner(),c.policy().leaseSeconds())));}
 public void tinh(QuyenSoHuu claim){
  // No transaction or Entity/proxy is retained during CPU work. Facts are loaded one page at a time.
  var context=tx.execute(s->chuanBi(claim));var reader=new DuLieuLanXetReader(source,json,HoanTatLanXetService.tachHocPhi(context.pipeline()),HoanTatLanXetService.thucNopCoDau(context.pipeline()),HoanTatLanXetService.hocPhiTuyChon(context.pipeline()),HoanTatLanXetService.canhBaoHocVu(context.pipeline()));int processed=0;
  for(var expected:context.pages()){
   if(Thread.currentThread().isInterrupted())throw new HocBongFailure(409,"RUN_FENCE_LOST");
   var data=tx.execute(s->{var current=chuanBi(claim);
    var page=reader.doc(current.term(),current.programmes(),expected.afterStudentId());
    if(!page.duLieu().phienDuLieu().equals(expected.sourceRevision())||!page.sinhVienIds().equals(expected.studentIds())||!Objects.equals(page.nextAfterStudentId(),expected.nextAfterStudentId()))throw new HocBongFailure(409,"PREPARED_DATA_CHANGED");
    reader.kiemTra(page.duLieu(),current.graduation(),current.courses(),current.filter());
    return page.duLieu();
   });
   processed=ghiTrang(claim,context,data,processed);
  }
  if(processed!=context.total())throw new HocBongFailure(409,"RESULT_INTEGRITY_FAILED");
  // Only the accepted complete pipeline may validate/rank/publish; derived rows alone are not success.
  pipelines.stream().filter(p->p.hoTro(context.pipeline())).findFirst().orElseThrow(()->new HocBongFailure(503,"ENGINE_VERSION_UNAVAILABLE")).hoanTat(claim.id(),claim.generation(),claim.owner());
 }
 private NguCanhDaNhan chuanBi(QuyenSoHuu claim){
  var accepted=repo.doc(claim.id());kiemTraQuyen(accepted,principal(accepted));
  service.khoaGhi();var view=rounds.doc(claim.round());
  if(!(view.body() instanceof DotXetNhomDtos.DotXet r)||!"draft".equals(r.status()))throw new HocBongFailure(409,"PREPARED_DATA_CHANGED");
  rounds.kiemTraNhomTheoNguon(r);
  rules.kiemTraLuaChon(Long.parseLong(r.ruleVersionId()),r.applyGraduationEligibility(),r.programTypeFilter());
  var run=repo.khoa(claim.id());repo.yeuCauSoHuu(claim.id(),claim.generation(),claim.owner());
  if(r.inputRevision()!=run.getInputRevision()||!r.scope().id().equals(run.getPhamViId().toString())||!r.ruleVersionId().equals(run.getQuyTacId().toString()))throw new HocBongFailure(409,"PREPARED_DATA_CHANGED");
  var b=tree(run.getCanCuDuLieu());if(r.applyGraduationEligibility()!=b.path("applyGraduationEligibility").asBoolean()||!r.programTypeFilter().equals(b.path("programTypeFilter").asText()))throw new HocBongFailure(409,"PREPARED_DATA_CHANGED");
  var f=funds.danhSach(claim.round());if(!run.getFundRevision().equals(service.hash(Arrays.asList("hocbong:run-funds:groups-1",f.semesterId(),pbl6.ctsv.hocbong.kkht.cauhinh.quy.mapper.QuyMapper.duLieuBam(f)))))throw new HocBongFailure(409,"PREPARED_DATA_CHANGED");
  var ids=new ArrayList<Long>();b.path("programmeIds").forEach(p->ids.add(Long.valueOf(p.asText())));
  final List<DuLieuLanXetReader.TrangDaDung> pages;
  try{pages=json.convertValue(b.path("pages"),new com.fasterxml.jackson.core.type.TypeReference<List<DuLieuLanXetReader.TrangDaDung>>(){});}catch(IllegalArgumentException e){throw new HocBongFailure(503,"ENGINE_VERSION_UNAVAILABLE");}
  if(pages.isEmpty()||pages.stream().mapToInt(p->p.studentIds().size()).sum()!=run.getTotal()||!new DuLieuLanXetReader(source,json,HoanTatLanXetService.tachHocPhi(run.getPipelineVersion()),HoanTatLanXetService.thucNopCoDau(run.getPipelineVersion()),HoanTatLanXetService.hocPhiTuyChon(run.getPipelineVersion()),HoanTatLanXetService.canhBaoHocVu(run.getPipelineVersion())).revision(run.getHocKyId(),ids,pages).equals(run.getSourceRevision()))throw new HocBongFailure(409,"RESULT_INTEGRITY_FAILED");
  var policyTypes=tree(run.getCauHinhJson()).path("conditions");boolean courses=false;for(var c:policyTypes)if(c.path("type").asText().equals("COURSE_FINAL_GRADE_MIN"))courses=true;
  return new NguCanhDaNhan(run.getHocKyId(),run.getCauHinhJson(),run.getSourceRevision(),run.getPipelineVersion(),b,ids,pages,r.applyGraduationEligibility(),r.programTypeFilter(),courses,run.getTotal());
 }
 private int ghiTrang(QuyenSoHuu claim,NguCanhDaNhan context,HocVuHocBongTheoKySource.DuLieu data,int previous){
  if(HoanTatLanXetService.canhBaoHocVu(context.pipeline()))return ghiTrangCanhBao(claim,context,data,previous);
  var classifier=new PhanLoaiEngine(json);
  var academics=new HashMap<Long,HocVuHocBongTheoKySource.HocVu>();data.hocVu().forEach(h->academics.put(h.hocVu().sinhVienId(),h));
  var fees=new HashMap<Long,HocVuHocBongTheoKySource.HocPhi>();data.hocPhi().forEach(h->fees.put(h.sinhVienId(),h));
  var programmes=new HashMap<Long,HocVuHocBongSource.ChuongTrinh>();data.chuongTrinh().forEach(p->programmes.put(p.id(),p));
  var grades=data.diemHocPhan().stream().collect(java.util.stream.Collectors.groupingBy(HocVuHocBongSource.DiemHocPhan::sinhVienId));
  var batch=new ArrayList<KetQuaGhi>();
  for(var student:data.sinhVien().stream().sorted(Comparator.comparingLong(HocVuHocBongTheoKySource.SinhVien::id)).toList()){
    var h=academics.get(student.id());var a=h.hocVu();var f=fees.get(student.id());var p=programmes.get(a.chuongTrinhId());
    var hp=grades.getOrDefault(student.id(),List.of()).stream().sorted(Comparator.comparingLong(HocVuHocBongSource.DiemHocPhan::id)).toList();
    // NULL average deliberately does not parse/require unused conduct or course values.
    var input=new DieuKienEngine.DauVao(student.id(),a.chuongTrinhId(),a.diemTrungBinhHocBong(),a.diemTrungBinhHocBong()==null?null:new BigDecimal(a.diemRenLuyenNguon()),
      h.duDieuKienTotNghiep(),p.loaiChuongTrinh(),HoanTatLanXetService.hocPhiTuyChon(context.pipeline())?HocPhiXet.thucNop(f):f.hocPhiDaNop(),a.diemTrungBinhHocBong()==null?List.of():hp.stream().map(c->new DieuKienEngine.HocPhan(c.id(),c.diemNguon(),c.hocLaiNguon())).toList(),HoanTatLanXetService.tachHocPhi(context.pipeline())&&f!=null?f.hocPhi():null,HoanTatLanXetService.tachHocPhi(context.pipeline()),HoanTatLanXetService.thucNopCoDau(context.pipeline()),HoanTatLanXetService.hocPhiTuyChon(context.pipeline()));
    var evaluated=engine.danhGia(context.policy(),context.graduation(),context.filter(),input);
    var classified=classifier.danhGia(context.policy(),evaluated);var amount=TienHocBong.tinh(classified);
    var group=java.util.stream.StreamSupport.stream(context.basis().path("groups").spliterator(),false).filter(g->{for(var id:g.path("programmeIds"))if(id.asText().equals(""+a.chuongTrinhId()))return true;return false;}).findFirst().orElseThrow(()->new HocBongFailure(409,"RESULT_INTEGRITY_FAILED"));
    // Only values and source references used by this assessment, never the full Foundation record.
    var basis=new LinkedHashMap<String,Object>();basis.put("sourceRevision",context.revision());basis.put("academicId",""+a.id());basis.put("tuitionId",f==null?null:""+f.id());
    if(HoanTatLanXetService.hocPhiTuyChon(context.pipeline()))basis.put("tuition",HocPhiXet.canCu(f));
    basis.put("graduationEligible",h.duDieuKienTotNghiep());basis.put("programType",p.loaiChuongTrinh());basis.put("courses",input.hocPhan());
    basis.put("studentNumber",student.mssv());basis.put("studentName",student.hoTen());
    batch.add(new KetQuaGhi(new KetQuaXet(claim.id(),claim.generation(),context.term(),group.path("cohortId").asLong(),group.path("groupId").asLong(),group.path("fundVersionId").asLong(),amount,encode(basis),encode(classified.doiChieu()),amount.canCu()==null?null:encode(amount.canCu())),evaluated.dieuKien()));
   }
   int processed=Math.addExact(previous,batch.size());tx.executeWithoutResult(s->{var accepted=repo.doc(claim.id());kiemTraQuyen(accepted,principal(accepted));repo.yeuCauSoHuu(claim.id(),claim.generation(),claim.owner());for(var r:batch)repo.them(r.result(),r.checks());repo.tienDo(claim.id(),claim.generation(),claim.owner(),processed);});return processed;
 }
 private int ghiTrangCanhBao(QuyenSoHuu claim,NguCanhDaNhan context,HocVuHocBongTheoKySource.DuLieu data,int previous){
  var prepared=new HocVuXet(data);var batch=new ArrayList<KetQuaGhi>();
  for(long id:prepared.studentIds()){
   var v=prepared.doc(id);var evaluated=HocVuXet.danhGia(json,context.policy(),context.graduation(),context.filter(),v.input(),v.evidence());
   var classified=new PhanLoaiEngine(json).danhGia(context.policy(),evaluated);var amount=TienHocBong.tinh(classified);
   var group=java.util.stream.StreamSupport.stream(context.basis().path("groups").spliterator(),false).filter(g->{for(var p:g.path("programmeIds"))if(p.asLong()==v.input().chuongTrinhId())return true;return false;}).findFirst().orElseThrow(()->new HocBongFailure(409,"RESULT_INTEGRITY_FAILED"));
   var row=new KetQuaXet(claim.id(),claim.generation(),context.term(),group.path("cohortId").asLong(),group.path("groupId").asLong(),group.path("fundVersionId").asLong(),amount,encode(HocVuXet.canCu(v,context.revision())),encode(classified.doiChieu()),amount.canCu()==null?null:encode(amount.canCu()),true);
   batch.add(new KetQuaGhi(row,evaluated.dieuKien()));
  }
  int processed=Math.addExact(previous,batch.size());tx.executeWithoutResult(s->{var accepted=repo.doc(claim.id());kiemTraQuyen(accepted,principal(accepted));repo.yeuCauSoHuu(claim.id(),claim.generation(),claim.owner());for(var r:batch)repo.them(r.result(),r.checks());repo.tienDo(claim.id(),claim.generation(),claim.owner(),processed);});return processed;
 }
 private record NguCanhDaNhan(long term,String policy,String revision,String pipeline,com.fasterxml.jackson.databind.JsonNode basis,List<Long> programmes,List<DuLieuLanXetReader.TrangDaDung> pages,boolean graduation,String filter,boolean courses,int total) {}
 private record KetQuaGhi(KetQuaXet result,List<DieuKienEngine.KiemTra> checks) {}
 public void phucHoi(long id){dung(id,null,"WORKER_LEASE_EXPIRED",true,true);}
 public void thatBai(QuyenSoHuu claim,RuntimeException e){
  String code=e instanceof HocBongFailure f?f.code():e instanceof FoundationAccess.Failure g?g.code():e instanceof pbl6.ctsv.auth.AuthFailure a?a.code():"INTERNAL_ERROR";
  if("RUN_FENCE_LOST".equals(code))return;
  dung(claim.id(),claim,code,tamThoi(e),false);
 }
 public void dung(long id,QuyenSoHuu owner,String code,boolean transientFailure,boolean expiredOnly){
  long round=tx.execute(s->repo.doc(id).getDotXetId());
  tx.executeWithoutResult(s->{service.khoaGhi();roots.khoaDotXet(round);var r=repo.khoa(id);if(!r.getDangHoatDong())return;
   if(owner!=null&&(r.getGeneration()!=owner.generation()||!owner.owner().equals(r.getWorkerOwner())))return;
   String actual=code;
   if(expiredOnly){var now=repo.bayGio();if(!"running".equals(r.getTrangThai())||r.getLeaseUntil().isAfter(now)&&r.getAttemptDeadline().isAfter(now))return;
    if(!r.getAttemptDeadline().isAfter(now))actual="ATTEMPT_DEADLINE_EXCEEDED";}
   var p=transientFailure?policy(r):null;boolean retry=transientFailure&&r.getAttempt()>0&&r.getAttempt()<p.maxAttempts();
   String state=retry?"retry_wait":"PREPARED_DATA_CHANGED".equals(actual)?"stale":"failed";
   var history=(com.fasterxml.jackson.databind.node.ArrayNode)tree(r.getAttemptHistoryJson());
   if(r.getAttempt()>0){if(history.size()>=r.getMaxAttempts())throw new IllegalStateException("Run attempt history exceeds policy");history.addObject().put("attempt",r.getAttempt()).put("generation",r.getGeneration()).put("phase",r.getPhase()).put("processed",r.getProcessed()).put("code",actual).put("at",repo.bayGio().toString());}
   var before=LanXetService.ack(r);if(repo.dung(r,state,actual,retry,retry?p.choGiay(r.getAttempt()):0,history.toString())){
    repo.chamDot(round);audit.ghi(new NhatKyHocBongWriter.SuKien(r.getNguoiChayId(),r.getVaiTroChayId(),"kkht_lan_xet",id,"foundation-semester:"+r.getHocKyId(),retry?"run.retry-scheduled":"run."+state,before,LanXetService.ack(repo.doc(id)),repo.bayGio(),r.getRequestId()));
   }
  });
 }
 private void kiemTraQuyen(LanXet r,AuthAccess.Principal p){var i=identities.identify(p,false);var decision=authz.checkManagement(i.userId(),FoundationAuthzPort.SubsystemCode.HOC_BONG,pbl6.ctsv.hocbong.access.QuyenHocBong.MANAGE);if(i.userId()!=r.getNguoiChayId()||!decision.allowed())throw new HocBongFailure(403,"ACCEPTED_WORK_FORBIDDEN");}
 private ChinhSachThuLai policy(LanXet r){try{var p=json.readValue(r.getRetryPolicyJson(),ChinhSachThuLai.class);if(p.maxAttempts()!=r.getMaxAttempts())throw new IllegalArgumentException();return p;}catch(Exception e){throw new HocBongFailure(503,"ENGINE_VERSION_UNAVAILABLE");}}
 private static AuthAccess.Principal principal(LanXet r){return new AuthAccess.Principal(r.getAcceptedIssuer(),r.getAcceptedAccountId(),r.getAcceptedTokenVersion());}
 private static boolean quyen(RuntimeException e){return e instanceof HocBongFailure f&&f.status()==403||e instanceof FoundationAccess.Failure g&&g.status()==403||e instanceof pbl6.ctsv.auth.AuthFailure a&&(a.status()==401||a.status()==403);}
 private static boolean tamThoi(Throwable e){for(Throwable c=e;c!=null;c=c.getCause())if(c instanceof HocBongFailure f&&f.status()==503&&f.code().equals("DEPENDENCY_UNAVAILABLE")
   ||c instanceof pbl6.ctsv.auth.AuthFailure a&&a.status()==503&&a.code().equals("DEPENDENCY_UNAVAILABLE")
   ||c instanceof FoundationAccess.Failure g&&g.status()==503&&g.code().equals("DEPENDENCY_UNAVAILABLE")
   ||c instanceof java.sql.SQLException s&&(s.getErrorCode()==1205||s.getErrorCode()==1222||s.getSQLState()!=null&&s.getSQLState().startsWith("08"))
   ||c instanceof org.springframework.dao.TransientDataAccessException||c instanceof org.springframework.dao.DataAccessResourceFailureException)return true;return false;}
 private com.fasterxml.jackson.databind.JsonNode tree(String value){try{return json.readTree(value);}catch(Exception e){throw new HocBongFailure(503,"ENGINE_VERSION_UNAVAILABLE");}}
 private String encode(Object value){try{return json.writeValueAsString(value);}catch(Exception e){throw new IllegalStateException("Cannot encode assessment values",e);}}
}

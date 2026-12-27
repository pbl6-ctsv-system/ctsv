package pbl6.ctsv.hocbong.kkht.xet.service;

import com.fasterxml.jackson.databind.*;
import java.util.*;
import java.security.MessageDigest;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.*;
import pbl6.ctsv.hocbong.api.QuyTacApDungAccess;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.cauhinh.quy.service.QuyService;
import pbl6.ctsv.hocbong.kkht.dotxet.dto.DotXetNhomDtos;
import pbl6.ctsv.hocbong.kkht.dotxet.repository.DotXetRepository;
import pbl6.ctsv.hocbong.kkht.dotxet.service.DotXetNhomService;
import pbl6.ctsv.hocbong.kkht.xet.entity.LanXet;
import pbl6.ctsv.hocbong.kkht.xet.repository.*;
import pbl6.ctsv.hocbong.nhatky.NhatKyHocBongWriter;

/** Complete output validation and atomic publication. Auth is checked outside the local DB transaction. */
public final class HoanTatLanXetService implements HoanTatQuyTrinh {
 public static final String LEGACY_VERSION="KKHT-GROUPS-FULL-1";
 public static final String SPLIT_VERSION="KKHT-GROUPS-FULL-2";
 public static final String SIGNED_VERSION="KKHT-GROUPS-FULL-3";
 public static final String OPTIONAL_TUITION_VERSION="KKHT-GROUPS-FULL-4";
 public static final String VERSION="KKHT-GROUPS-FULL-5";
 public static boolean canhBaoHocVu(String version){return VERSION.equals(version);}
 public static boolean thucNopCoDau(String version){return hocPhiTuyChon(version)||SIGNED_VERSION.equals(version);}
 public static boolean hocPhiTuyChon(String version){return VERSION.equals(version)||OPTIONAL_TUITION_VERSION.equals(version);}
 public static boolean tachHocPhi(String version){return thucNopCoDau(version)||SPLIT_VERSION.equals(version);}
 public static boolean hoTroPhien(String version){return tachHocPhi(version)||LEGACY_VERSION.equals(version);}
 @Override public boolean hoTro(String version){return hoTroPhien(version);}
 private final TransactionTemplate tx;private final LanXetRepository runs;private final KetQuaRepository results;
 private final DotXetRepository roots;private final DotXetNhomService rounds;private final QuyTacApDungAccess rules;private final QuyService funds;
 private final AuthAccess auth;private final FoundationAccess identities;private final FoundationAuthzPort authz;private final HocVuHocBongTheoKySource source;
 private final ObjectMapper json;private final NhatKyHocBongWriter audit;
 public HoanTatLanXetService(PlatformTransactionManager manager,LanXetRepository runs,KetQuaRepository results,DotXetRepository roots,DotXetNhomService rounds,QuyTacApDungAccess rules,QuyService funds,
  AuthAccess auth,FoundationAccess identities,FoundationAuthzPort authz,HocVuHocBongTheoKySource source,ObjectMapper json,NhatKyHocBongWriter audit){
  tx=new TransactionTemplate(manager);this.runs=runs;this.results=results;this.roots=roots;this.rounds=rounds;this.rules=rules;this.funds=funds;this.auth=auth;this.identities=identities;this.authz=authz;this.source=source;this.json=json;this.audit=audit;
 }
 @Override public String phienBan(){return VERSION;}
 private record DaNhan(long id,long round,long term,long scope,int revision,long rule,long actor,long role,AuthAccess.Principal principal,
  String policy,String basis,String sourceRevision,String fundRevision,int total,String pipeline) {}
 private record DoiChieuNguon(Long academicId,Long tuitionId,String valuesHash,String studentNumber,String studentName,JsonNode tuition,JsonNode sourceBasis) {}
 private DaNhan accepted(LanXet r){return new DaNhan(r.getId(),r.getDotXetId(),r.getHocKyId(),r.getPhamViId(),r.getInputRevision(),r.getQuyTacId(),r.getNguoiChayId(),r.getVaiTroChayId(),new AuthAccess.Principal(r.getAcceptedIssuer(),r.getAcceptedAccountId(),r.getAcceptedTokenVersion()),r.getCauHinhJson(),r.getCanCuDuLieu(),r.getSourceRevision(),r.getFundRevision(),r.getTotal(),r.getPipelineVersion());}
 @Override public void hoanTat(long id,long generation,UUID owner){
  var accepted=tx.execute(s->accepted(runs.doc(id)));kiemTraAuth(accepted);
  if(!hoTro(accepted.pipeline()))throw new HocBongFailure(503,"ENGINE_VERSION_UNAVAILABLE");
  boolean split=tachHocPhi(accepted.pipeline());boolean signedPaid=thucNopCoDau(accepted.pipeline());boolean optional=hocPhiTuyChon(accepted.pipeline());boolean warnings=canhBaoHocVu(accepted.pipeline());
  if(Boolean.TRUE.equals(tx.execute(s->{var r=runs.doc(id);return "succeeded".equals(r.getTrangThai())&&Objects.equals(r.getPublishedGeneration(),generation);})))return;
  tx.executeWithoutResult(s->runs.phanDoan(id,generation,owner,"ranking",0));
  var basis=tree(accepted.basis());boolean graduation=basis.path("applyGraduationEligibility").asBoolean();String filter=basis.path("programTypeFilter").asText();
  var digest=sha();digest.update(bytes(List.of(warnings?"hocbong:full-output:5":optional?"hocbong:full-output:4":signedPaid?"hocbong:full-output:3":split?"hocbong:full-output:2":"hocbong:full-output:1",id,generation,accepted.policy(),accepted.basis(),accepted.sourceRevision(),accepted.fundRevision())));
  var metadata=new ArrayList<XepHangKetQua.Dong>();var refs=new HashMap<Long,DoiChieuNguon>();var expected=new HashSet<Long>();for(var v:basis.path("studentIds"))if(!expected.add(Long.parseLong(v.asText())))throw integrity();
  var validator=new KiemTraKetQua(json);long after=0;
  while(true){if(Thread.currentThread().isInterrupted())throw new HocBongFailure(409,"RUN_FENCE_LOST");long cursor=after;var page=tx.execute(s->{runs.yeuCauSoHuu(id,generation,owner);return results.trang(id,generation,cursor);});if(page.isEmpty())break;
   for(var row:page){
    if(!expected.remove(row.studentId())||row.term()!=accepted.term()||!tree(row.sourceBasis()).path("sourceRevision").asText().equals(accepted.sourceRevision()))throw integrity();
    boolean group=false;for(var g:basis.path("groups"))if(g.path("cohortId").asLong()==row.cohortId()&&g.path("groupId").asLong()==row.groupId()&&g.path("fundVersionId").asLong()==row.fundVersionId())for(var p:g.path("programmeIds"))if(p.asLong()==row.programmeId())group=true;
    if(!group||row.format()!=(warnings?6:optional?5:signedPaid?4:split?3:2))throw integrity();var provenance=warnings?treeExact(row.sourceBasis()):tree(row.sourceBasis());Long academic=provenance.path("academicId").isNull()?null:provenance.path("academicId").asLong();Long tuition=provenance.path("tuitionId").isNull()?null:provenance.path("tuitionId").asLong();if(!warnings&&(academic==null||academic<1)||academic!=null&&academic<1||tuition!=null&&tuition<1||!optional&&tuition==null)throw integrity();
    refs.put(row.studentId(),new DoiChieuNguon(academic,tuition,BamDuLieuXet.dauVao(json,validator.dauVao(row)),provenance.path("studentNumber").textValue(),provenance.path("studentName").textValue(),optional?provenance.get("tuition"):null,provenance));
    metadata.add(validator.kiemTra(row,accepted.policy(),graduation,filter));digest.update(bytes(split?Arrays.asList(row,TienHocBong.canonical(row.tuitionDue())):row));
   }after=page.getLast().id();tx.executeWithoutResult(s->runs.phanDoan(id,generation,owner,"ranking",metadata.size()));
  }
  if(!expected.isEmpty()||metadata.size()!=accepted.total())throw integrity();
  var snapshots=json.convertValue(basis.path("funds"),new com.fasterxml.jackson.core.type.TypeReference<List<XepHangKetQua.QuyDaDung>>(){});
  var manifest=XepHangKetQua.tao(signedPaid,optional).lap(metadata,snapshots,Base64.getUrlEncoder().withoutPadding().encodeToString(digest.digest()));String positions=encode(positions(manifest));String output=encode(manifest);String hash=hash(json,manifest);
  tx.executeWithoutResult(s->runs.phanDoan(id,generation,owner,"publishing",metadata.size()));
  kiemTraAuth(accepted);
  tx.executeWithoutResult(s->{
   var identity=identities.identify(accepted.principal(),false);var decision=authz.checkManagement(identity.userId(),FoundationAuthzPort.SubsystemCode.HOC_BONG,pbl6.ctsv.hocbong.access.QuyenHocBong.MANAGE);
   if(identity.userId()!=accepted.actor()||!decision.allowed())throw new HocBongFailure(403,"ACCEPTED_WORK_FORBIDDEN");
   rules.khoaGhi();roots.khoaGhi();var view=rounds.doc(accepted.round());
   if(!(view.body() instanceof DotXetNhomDtos.DotXet round)||!"draft".equals(round.status())||round.inputRevision()!=accepted.revision()||!round.scope().id().equals(""+accepted.scope())||!round.ruleVersionId().equals(""+accepted.rule())||round.applyGraduationEligibility()!=graduation||!round.programTypeFilter().equals(filter))throw stale();
   rounds.kiemTraNhomTheoNguon(round);
   if(runs.sinhVienDaXet(accepted.term(),accepted.round(),metadata.stream().map(XepHangKetQua.Dong::studentId).collect(java.util.stream.Collectors.toSet())))throw stale();
   rules.kiemTraLuaChon(accepted.rule(),graduation,filter);var run=runs.khoa(id);
   if("succeeded".equals(run.getTrangThai())&&Objects.equals(run.getPublishedGeneration(),generation))return;
   if(!accepted.pipeline().equals(run.getPipelineVersion()))throw new HocBongFailure(503,"ENGINE_VERSION_UNAVAILABLE");runs.yeuCauSoHuu(id,generation,owner);
   var saved=funds.danhSach(accepted.round());if(!hash(json,Arrays.asList("hocbong:run-funds:groups-1",saved.semesterId(),pbl6.ctsv.hocbong.kkht.cauhinh.quy.mapper.QuyMapper.duLieuBam(saved))).equals(accepted.fundRevision()))throw stale();
   if(!json.valueToTree(saved.groups().stream().map(XepHangKetQua.QuyDaDung::tu).toList()).equals(basis.path("funds")))throw integrity();
   var programmes=new ArrayList<Long>();basis.path("programmeIds").forEach(p->programmes.add(p.asLong()));boolean courses=false;for(var c:tree(accepted.policy()).path("conditions"))if(c.path("type").asText().equals("COURSE_FINAL_GRADE_MIN"))courses=true;
   var reader=new DuLieuLanXetReader(source,json,split,signedPaid,optional,warnings);
   var pages=json.convertValue(basis.path("pages"),new com.fasterxml.jackson.core.type.TypeReference<List<DuLieuLanXetReader.TrangDaDung>>(){});
   if(pages.isEmpty()||!reader.revision(accepted.term(),programmes,pages).equals(accepted.sourceRevision()))throw integrity();
   for(var expectedPage:pages){var page=reader.doc(accepted.term(),programmes,expectedPage.afterStudentId());
    if(!page.duLieu().phienDuLieu().equals(expectedPage.sourceRevision())||!page.sinhVienIds().equals(expectedPage.studentIds())||!Objects.equals(page.nextAfterStudentId(),expectedPage.nextAfterStudentId()))throw stale();
    var data=page.duLieu();
    if(warnings){
     var prepared=new HocVuXet(data);prepared.kiemTra(graduation,courses,filter);
     for(long student:prepared.studentIds()){var ref=refs.get(student);var v=prepared.doc(student);if(ref==null||!ref.sourceBasis().equals(treeExact(encode(HocVuXet.canCu(v,accepted.sourceRevision())))))throw integrity();}
     continue;
    }
    var academics=new HashMap<Long,HocVuHocBongTheoKySource.HocVu>();data.hocVu().forEach(h->academics.put(h.hocVu().sinhVienId(),h));var fees=new HashMap<Long,HocVuHocBongTheoKySource.HocPhi>();data.hocPhi().forEach(h->fees.put(h.sinhVienId(),h));var programmesById=new HashMap<Long,HocVuHocBongSource.ChuongTrinh>();data.chuongTrinh().forEach(p->programmesById.put(p.id(),p));
    var grades=data.diemHocPhan().stream().collect(java.util.stream.Collectors.groupingBy(HocVuHocBongSource.DiemHocPhan::sinhVienId));
    for(var student:data.sinhVien()){
     var h=academics.get(student.id());var f=fees.get(student.id());var a=h.hocVu();var ref=refs.get(student.id());var p=programmesById.get(a.chuongTrinhId());
     var input=new DieuKienEngine.DauVao(student.id(),a.chuongTrinhId(),a.diemTrungBinhHocBong(),a.diemTrungBinhHocBong()==null?null:new java.math.BigDecimal(a.diemRenLuyenNguon()),h.duDieuKienTotNghiep(),p.loaiChuongTrinh(),optional?HocPhiXet.thucNop(f):f.hocPhiDaNop(),a.diemTrungBinhHocBong()==null?List.of():grades.getOrDefault(student.id(),List.of()).stream().map(c->new DieuKienEngine.HocPhan(c.id(),c.diemNguon(),c.hocLaiNguon())).toList(),split&&f!=null?f.hocPhi():null,split,signedPaid,optional);
     if(ref==null||ref.academicId()!=a.id()||!Objects.equals(ref.tuitionId(),f==null?null:f.id())||!ref.valuesHash().equals(BamDuLieuXet.dauVao(json,input))||!Objects.equals(ref.studentNumber(),student.mssv())||!Objects.equals(ref.studentName(),student.hoTen())||optional&&!Objects.equals(ref.tuition(),json.valueToTree(HocPhiXet.canCu(f))))throw integrity();
    }}
   if(results.dem(id,generation)!=accepted.total())throw integrity();
   if(results.ghiThuTu(id,generation,positions)!=accepted.total())throw integrity();
   var before=LanXetService.ack(run);runs.hoanTat(run,generation,owner,output,hash);runs.chamDot(accepted.round());var completed=runs.doc(id);
   audit.ghi(new NhatKyHocBongWriter.SuKien(accepted.actor(),accepted.role(),"kkht_lan_xet",id,"foundation-semester:"+accepted.term(),"run.succeeded",before,LanXetService.ack(completed),completed.getCompletedAt(),completed.getRequestId()));
  });
 }
 // One transient JDBC payload. Never include these derived fields in the signed manifest.
 static List<long[]> positions(XepHangKetQua.Manifest manifest){
  var rows=new ArrayList<long[]>();
  for(var group:manifest.groups()){
   var ranks=new HashMap<Long,Integer>();
   for(long id:group.eligibleResultIds())ranks.put(id,ranks.size()+1);
   int position=0;
   for(long id:group.resultIds())rows.add(new long[]{id,++position,ranks.getOrDefault(id,0)});
  }
  return rows;
 }
 public static String hash(ObjectMapper json,Object value){return Base64.getUrlEncoder().withoutPadding().encodeToString(sha().digest(encodeBytes(json,value)));}
 private void kiemTraAuth(DaNhan accepted){try{auth.requireAcceptedWorkAccess(accepted.principal(),accepted.principal().accountId());}catch(pbl6.ctsv.auth.AuthFailure e){if(e.status()==401||e.status()==403)throw new HocBongFailure(403,"ACCEPTED_WORK_FORBIDDEN");throw e;}}
 private static MessageDigest sha(){try{return MessageDigest.getInstance("SHA-256");}catch(Exception e){throw new IllegalStateException(e);}}
 private byte[] bytes(Object value){return encodeBytes(json,value);}private static byte[] encodeBytes(ObjectMapper json,Object value){try{return json.writeValueAsBytes(value);}catch(Exception e){throw new IllegalStateException(e);}}
 private String encode(Object value){try{return json.writeValueAsString(value);}catch(Exception e){throw new IllegalStateException(e);}}
 private JsonNode tree(String text){try{return json.readTree(text);}catch(Exception e){throw integrity();}}
 private JsonNode treeExact(String text){try{return json.reader().with(DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS).readTree(text);}catch(Exception e){throw integrity();}}
 private static HocBongFailure integrity(){return new HocBongFailure(409,"RESULT_INTEGRITY_FAILED");}private static HocBongFailure stale(){return new HocBongFailure(409,"PREPARED_DATA_CHANGED");}
}

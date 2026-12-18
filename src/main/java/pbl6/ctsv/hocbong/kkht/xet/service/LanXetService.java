package pbl6.ctsv.hocbong.kkht.xet.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.HocVuHocBongTheoKySource;
import pbl6.ctsv.hocbong.access.HocBongAccess;
import pbl6.ctsv.hocbong.api.*;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.cauhinh.quy.service.QuyService;
import pbl6.ctsv.hocbong.kkht.dotxet.dto.DotXetNhomDtos;
import pbl6.ctsv.hocbong.kkht.dotxet.repository.DotXetRepository;
import pbl6.ctsv.hocbong.kkht.dotxet.service.DotXetNhomService;
import pbl6.ctsv.hocbong.kkht.phamvi.service.PhamViNhomService;
import pbl6.ctsv.hocbong.kkht.xet.dto.LanXetDtos.*;
import pbl6.ctsv.hocbong.kkht.xet.entity.LanXet;
import pbl6.ctsv.hocbong.kkht.xet.repository.LanXetRepository;
import pbl6.ctsv.hocbong.nhatky.NhatKyHocBongWriter;
import pbl6.ctsv.hocbong.validation.HocBongEtagGuard;

/** Authorized caller owns enqueue/read transaction. Availability requires the registered complete pipeline. */
public final class LanXetService {
 private final LanXetRepository repo;private final DotXetRepository roots;private final DotXetNhomService rounds;
 private final QuyTacApDungAccess policy;private final QuyService funds;private final PhamViNhomService catalogue;
 private final HocVuHocBongTheoKySource facts;private final ObjectMapper json;private final NhatKyHocBongWriter audit;
 private final List<HoanTatQuyTrinh> pipelines;private final ChinhSachThuLai retry;
 private final java.util.function.BooleanSupplier workerReady;
 public LanXetService(LanXetRepository repo,DotXetRepository roots,DotXetNhomService rounds,QuyTacApDungAccess policy,QuyService funds,
  PhamViNhomService catalogue,HocVuHocBongTheoKySource facts,ObjectMapper json,NhatKyHocBongWriter audit,List<HoanTatQuyTrinh> pipelines,ChinhSachThuLai retry,java.util.function.BooleanSupplier workerReady){
  this.repo=repo;this.roots=roots;this.rounds=rounds;this.policy=policy;this.funds=funds;this.catalogue=catalogue;this.facts=facts;this.json=json;this.audit=audit;this.pipelines=List.copyOf(pipelines);this.retry=retry;
  this.workerReady=workerReady;
  if(pipelines.size()>1)throw new IllegalStateException("Exactly one complete run pipeline is supported");
 }
 public void khoaGhi(){policy.khoaGhi();roots.khoaGhi();}
 public NguCanh nguCanh(long id){
  khoaGhi();var view=rounds.doc(id);var reasons=new ArrayList<String>();var latest=repo.danhSach(id,new int[]{0,1});
  var active=repo.hoatDong().stream().filter(r->r.getDotXetId()==id).findFirst();
  if(active.isPresent())reasons.add("ROUND_RUN_ACTIVE");String context=null,fund=null;
  if(view.body() instanceof DotXetNhomDtos.DotXet r){
   if(!"draft".equals(r.status()))reasons.add("ROUND_NOT_EDITABLE");
   try{rounds.kiemTraNhomTheoNguon(r);}catch(HocBongFailure e){if(e.status()==409)reasons.add("SCOPE_SOURCE_CHANGED");else throw e;}
   if(r.inputRevision()<1||r.scope().groups().isEmpty())reasons.add("LEGACY_ROUND_RECONCILIATION_REQUIRED");
   var saved=funds.danhSach(id);if(saved.groups().stream().anyMatch(g->g.fund().needsConfirmation()||g.fund().current()==null||g.fund().current().basis().path("membershipRevision").asInt()!=g.group().membershipRevision()))reasons.add("FUND_DATA_NOT_READY");
   else fund=hash(Arrays.asList("hocbong:run-funds:groups-1",saved.semesterId(),pbl6.ctsv.hocbong.kkht.cauhinh.quy.mapper.QuyMapper.duLieuBam(saved)));
   context=hash(Arrays.asList("hocbong:run-context:groups-1",r,view.etag(),fund));
   if(overlaps(r,null))reasons.add("SCOPE_GROUP_UNAVAILABLE");
  }else reasons.add("LEGACY_ROUND_RECONCILIATION_REQUIRED");
  if(pipelines.isEmpty()||!workerReady.getAsBoolean())reasons.add("RUN_ENGINE_UNAVAILABLE");
  return new NguCanh(view.etag(),context,fund,reasons.isEmpty(),reasons,active.map(r->r.getId().toString()).orElse(null),latest.isEmpty()?null:latest.getFirst().getId().toString());
 }
 public DaNhan gui(long id,String tag,Lenh command,HocBongAccess.Actor actor,AuthAccess.Principal principal){
  // Format validation still applies to replay, while matching the current root does not.
  HocBongEtagGuard.match(tag,tag);String hash=hash(List.of("hocbong:run:groups-1",actor.userId(),id,command.contextRevision(),command.fundRevision()));
  khoaGhi();var old=repo.receipt(actor.userId(),command.requestId());
  if(old.isPresent()){
   if(!MessageDigest.isEqual(hash.getBytes(StandardCharsets.US_ASCII),old.get().getRequestHash().getBytes(StandardCharsets.US_ASCII)))throw new HocBongFailure(409,"KEY_REUSED");
   return new DaNhan(ack(old.get()),true);
  }
  var context=nguCanh(id);HocBongEtagGuard.match(context.roundEtag(),tag);
  if(context.blockingReasons().contains("ROUND_RUN_ACTIVE"))throw new HocBongFailure(409,"ROUND_RUN_ACTIVE");
  if(context.blockingReasons().contains("LEGACY_ROUND_RECONCILIATION_REQUIRED"))throw new HocBongFailure(409,"LEGACY_ROUND_RECONCILIATION_REQUIRED");
  if(context.blockingReasons().contains("ROUND_NOT_EDITABLE"))throw new HocBongFailure(409,"ROUND_NOT_EDITABLE");
  if(context.blockingReasons().contains("SCOPE_SOURCE_CHANGED"))throw new HocBongFailure(409,"SCOPE_SOURCE_CHANGED");
  if(!Objects.equals(context.contextRevision(),command.contextRevision()))throw new HocBongFailure(409,"PREPARED_DATA_CHANGED");
  if(context.fundRevision()==null||!context.fundRevision().equals(command.fundRevision()))throw new HocBongFailure(409,"FUND_DATA_NOT_READY");
  if(context.blockingReasons().contains("SCOPE_GROUP_UNAVAILABLE"))throw new HocBongFailure(409,"SCOPE_GROUP_UNAVAILABLE");
  if(pipelines.isEmpty()||!workerReady.getAsBoolean())throw new HocBongFailure(503,"RUN_ENGINE_UNAVAILABLE");
  if(repo.hoatDong().size()>=100)throw new HocBongFailure(503,"DEPENDENCY_UNAVAILABLE");
  var r=(DotXetNhomDtos.DotXet)rounds.doc(id).body();
  var available=catalogue.khaDung(Long.parseLong(r.semester().id()),id).items();
  for(var g:r.scope().groups())if(available.stream().noneMatch(a->a.selectable()&&a.group().equals(g)))throw new HocBongFailure(409,"SCOPE_GROUP_UNAVAILABLE");
  policy.kiemTraLuaChon(Long.parseLong(r.ruleVersionId()),r.applyGraduationEligibility(),r.programTypeFilter());
  var saved=funds.danhSach(id);
  var ids=r.scope().groups().stream().flatMap(g->g.programmes().stream()).map(p->Long.valueOf(p.id())).sorted().toList();
  var rule=policy.chup(Long.parseLong(r.ruleVersionId()));boolean warnings=HoanTatLanXetService.canhBaoHocVu(pipelines.getFirst().phienBan());var reader=new DuLieuLanXetReader(facts,json,HoanTatLanXetService.tachHocPhi(pipelines.getFirst().phienBan()),HoanTatLanXetService.thucNopCoDau(pipelines.getFirst().phienBan()),HoanTatLanXetService.hocPhiTuyChon(pipelines.getFirst().phienBan()),warnings);
  var manifest=reader.lap(Long.parseLong(r.semester().id()),ids,r.applyGraduationEligibility(),rule.dieuKien().contains("COURSE_FINAL_GRADE_MIN"),r.programTypeFilter());
  if(warnings){for(var g:r.scope().groups()){
   var financial=reader.lapTaiChinh(Long.parseLong(r.semester().id()),g.programmes().stream().map(p->Long.valueOf(p.id())).sorted().toList());
   funds.kiemTraNguonChoLanXetNhom(id,Long.parseLong(g.cohortId()),Long.parseLong(g.groupId()),financial.rows(),financial.excludedStudents());
  }}else funds.kiemTraNguonChoLanXet(id,manifest.financial(),manifest.excludedStudents());
  if(overlaps(r,new HashSet<>(manifest.studentIds())))throw new HocBongFailure(409,"SCOPE_GROUP_UNAVAILABLE");
  var basis=new LinkedHashMap<String,Object>();basis.put("formatVersion",1);if(HoanTatLanXetService.tachHocPhi(pipelines.getFirst().phienBan()))basis.put("amountCalculation","TUITION_DUE");basis.put("applyGraduationEligibility",r.applyGraduationEligibility());basis.put("programTypeFilter",r.programTypeFilter());
  basis.put("programmeIds",ids.stream().map(String::valueOf).toList());basis.put("studentIds",manifest.studentIds().stream().map(String::valueOf).toList());basis.put("pages",manifest.pages());
  basis.put("groups",saved.groups().stream().map(g->Map.of("cohortId",g.group().cohortId(),"groupId",g.group().groupId(),"membershipRevision",g.group().membershipRevision(),"programmeIds",g.group().programmes().stream().map(p->p.id()).sorted().toList(),"fundVersionId",g.fund().current().id())).toList());
  basis.put("funds",saved.groups().stream().map(XepHangKetQua.QuyDaDung::tu).toList());
  basis.put("scopeGroups",r.scope().groups());
  var run=new LanXet();run.setDotXetId(id);run.setHocKyId(Long.valueOf(r.semester().id()));run.setLanChay(repo.soTiep(id));run.setRequestId(command.requestId());run.setRequestHash(hash);run.setContractVersion("groups-1");
  run.setNguoiChayId(actor.userId());run.setVaiTroChayId(actor.roleId());run.setAcceptedIssuer(principal.issuer());run.setAcceptedAccountId(principal.accountId());run.setAcceptedTokenVersion(principal.tokenVersion());
  run.setPhamViId(Long.valueOf(r.scope().id()));run.setInputRevision(r.inputRevision());run.setQuyTacId(Long.valueOf(r.ruleVersionId()));run.setCauHinhJson(rule.json());
  run.setContextRevision(command.contextRevision());run.setSourceRevision(manifest.sourceRevision());run.setFundRevision(command.fundRevision());run.setCanCuDuLieu(encode(basis));
  run.setPipelineVersion(pipelines.getFirst().phienBan());run.setManifestVersion(1);run.setRetryPolicyJson(encode(retry));run.setMaxAttempts(retry.maxAttempts());run.setTrangThai("queued");run.setPhase("queued");run.setDangHoatDong(true);
  run.setTotal(manifest.total());run.setRequestedAt(repo.bayGio());run.setUpdatedAt(run.getRequestedAt());run.setAttemptHistoryJson("[]");
  repo.them(run);repo.chamDot(id);audit.ghi(new NhatKyHocBongWriter.SuKien(actor.userId(),actor.roleId(),"kkht_lan_xet",run.getId(),"foundation-semester:"+run.getHocKyId(),"run.enqueued",null,ack(run),run.getRequestedAt(),command.requestId()));
  return new DaNhan(ack(run),false);
 }
 public XacNhan traCuu(long round,UUID key,long actor){var run=repo.receipt(actor,key).filter(r->r.getDotXetId()==round).orElseThrow(()->new HocBongFailure(404,"NOT_FOUND"));return ack(run);}
 public ChiTiet doc(long round,long id){var run=repo.doc(id);if(run.getDotXetId()!=round)throw new HocBongFailure(404,"NOT_FOUND");return view(run);}
 public Trang danhSach(long round,int[] page){rounds.doc(round);return new Trang(repo.danhSach(round,page).stream().map(LanXetService::view).toList(),page[0],page[1],repo.dem(round));}
 private boolean overlaps(DotXetNhomDtos.DotXet round,Set<Long> students){
  if(students!=null&&repo.sinhVienDaXet(Long.parseLong(round.semester().id()),Long.parseLong(round.id()),students))return true;
  var programmes=round.scope().groups().stream().flatMap(g->g.programmes().stream()).map(p->p.id()).collect(java.util.stream.Collectors.toSet());
  for(var other:repo.hoatDong())if(other.getDotXetId()!=Long.parseLong(round.id())&&other.getHocKyId()==Long.parseLong(round.semester().id())){
   try{var n=json.readTree(other.getCanCuDuLieu());for(var p:n.path("programmeIds"))if(programmes.contains(p.asText()))return true;
    if(students!=null)for(var s:n.path("studentIds"))if(students.contains(Long.parseLong(s.asText())))return true;
   }catch(Exception e){throw new HocBongFailure(503,"DEPENDENCY_UNAVAILABLE");}
  }return false;
 }
 public static XacNhan ack(LanXet r){return new XacNhan(r.getId().toString(),r.getDotXetId().toString(),r.getRequestId(),r.getTrangThai(),"/api/ctsv/hoc-bong/kkht/dot-xet/"+r.getDotXetId()+"/lan-xet/"+r.getId());}
 private static ChiTiet view(LanXet r){boolean done="succeeded".equals(r.getTrangThai());return new ChiTiet(r.getId().toString(),r.getDotXetId().toString(),r.getRequestId(),r.getLanChay(),r.getTrangThai(),r.getPhase(),r.getAttempt(),new TienDo(r.getProcessed(),r.getTotal()),r.getRequestedAt(),r.getStartedAt(),r.getUpdatedAt(),r.getCompletedAt(),r.getLastErrorCode()==null?null:new Loi(r.getLastErrorCode(),LanXetRepository.thongBao(r.getLastErrorCode()),r.getRetryable()),done,r.getDangHoatDong()?2:0,new CanCu(r.getInputRevision(),r.getPhamViId().toString(),r.getContextRevision(),r.getSourceRevision(),r.getFundRevision(),r.getPipelineVersion()));}
 public String hash(Object value){try{return Base64.getUrlEncoder().withoutPadding().encodeToString(MessageDigest.getInstance("SHA-256").digest(json.writeValueAsBytes(value)));}catch(Exception e){throw new IllegalStateException("Cannot fingerprint run",e);}}
 private String encode(Object value){try{return json.writeValueAsString(value);}catch(Exception e){throw new IllegalStateException("Cannot encode run",e);}}
}

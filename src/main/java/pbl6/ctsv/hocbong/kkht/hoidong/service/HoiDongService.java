package pbl6.ctsv.hocbong.kkht.hoidong.service;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.util.*;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.hocbong.access.*;
import pbl6.ctsv.hocbong.api.*;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.banxuat.service.BanXuatService;
import pbl6.ctsv.hocbong.kkht.dotxet.repository.DotXetRepository;
import pbl6.ctsv.hocbong.kkht.hoidong.dto.HoiDongDtos.*;
import pbl6.ctsv.hocbong.kkht.hoidong.entity.PhienKetQuaHoiDong;
import pbl6.ctsv.hocbong.kkht.hoidong.repository.HoiDongRepository;
import pbl6.ctsv.hocbong.kkht.xet.entity.LanXet;
import pbl6.ctsv.hocbong.kkht.xet.repository.LanXetRepository;
import pbl6.ctsv.hocbong.kkht.xet.dto.KetQuaDtos.TongHopNhom;
import pbl6.ctsv.hocbong.kkht.xet.service.*;
import pbl6.ctsv.hocbong.kkht.hoidong.service.HoiDongEngine.*;
import pbl6.ctsv.hocbong.nhatky.NhatKyHocBongWriter;
import pbl6.ctsv.hocbong.validation.HocBongEtagGuard;

/** Caller owns one short transaction. Historical decisions/basis stay immutable; row display may resolve the current class through Foundation. */
public final class HoiDongService implements PhienHoiDongAccess {
 private final HoiDongRepository repo;private final LanXetRepository runs;private final DotXetRepository rounds;private final QuyTacApDungAccess rules;
 private final KetQuaHoanTatService proofs;private final BanXuatService exports;private final FoundationAuthzPort authz;private final ObjectMapper json;private final NhatKyHocBongWriter audit;
 public HoiDongService(HoiDongRepository repo,LanXetRepository runs,DotXetRepository rounds,QuyTacApDungAccess rules,KetQuaHoanTatService proofs,BanXuatService exports,FoundationAuthzPort authz,ObjectMapper json,NhatKyHocBongWriter audit){this.repo=repo;this.runs=runs;this.rounds=rounds;this.rules=rules;this.proofs=proofs;this.exports=exports;this.authz=authz;this.json=json;this.audit=audit;}
 private void permission(HocBongAccess.Actor actor){var d=authz.checkManagement(actor.userId(),FoundationAuthzPort.SubsystemCode.HOC_BONG,QuyenHocBong.DECISION);if(!d.allowed())throw HocBongFailure.authorization(d);}
 private LanXet ownedRun(long round,long id){var r=runs.doc(id);if(r.getDotXetId()!=round)throw missing();return r;}
 private LanXet run(long round,long id){var r=ownedRun(round,id);proofs.manifest(r);return r;}
 private PhienKetQuaHoiDong owned(long round,long run,long id){var p=repo.doc(id);if(p.getDotXetId()!=round||p.getLanXetId()!=run)throw missing();return p;}
 private String currentTag(long run,LanXet r,PhienKetQuaHoiDong p){return "\"hb-council-"+run+"-"+(p==null?"0-"+r.getResultHash():p.getId()+"-"+p.getBamTapDuLieu())+"\"";}
 private String tag(PhienKetQuaHoiDong p){return "\"hb-council-"+p.getLanXetId()+"-"+p.getId()+"-"+p.getBamTapDuLieu()+"\"";}
 public NguCanh nguCanh(long round,long run){rules.khoaGhi();rounds.khoaGhi();repo.khoa(run,false);var r=run(round,run);var p=repo.moiNhat(run).orElse(null);var reasons=blocking(round,run);return new NguCanh(""+run,r.getResultHash(),p==null?null:view(p).body(),currentTag(run,r,p),reasons.isEmpty(),reasons);}
 private List<String> blocking(long round,long run){if(!"draft".equals(rounds.dotXet(round).getStatus()))return List.of("ROUND_NOT_EDITABLE");if(runs.dangChay(round))return List.of("ROUND_RUN_ACTIVE");if(proofs.lanHoanTatMoiNhat(round).filter(p->p.runId()==run).isEmpty())return List.of("PREPARED_DATA_CHANGED");return List.of();}
 private record Tinh(LanXet run,PhienKetQuaHoiDong base,Long exportId,KetQua value,XemTruoc preview){}
 private Tinh tinh(long round,long id,Lenh command,PhienKetQuaHoiDong base){
  var r=ownedRun(round,id);var m=proofs.manifest(r);if(!r.getResultHash().equals(command.resultHash()))throw new HocBongFailure(409,"PREPARED_DATA_CHANGED");if(!Objects.equals(command.baseRevisionId(),base==null?null:base.getId()))throw new HocBongFailure(412,"VERSION_CONFLICT");
  var ordered=m.groups().stream().flatMap(g->g.eligibleResultIds().stream()).toList();var map=new HashMap<Long,Nguoi>();
  for(var person:repo.eligible(id,r.getPublishedGeneration()))map.put(person.id(),person);
  if(!map.keySet().containsAll(ordered))throw corrupt();
  if(map.size()!=ordered.size())throw corrupt();var people=ordered.stream().map(map::get).toList();var previous=base==null?List.<Dong>of():repo.cacDong(base.getId());Set<Long> selected;Long export=null;
  switch(command.selection().mode()){
   case "all"->selected=new HashSet<>(ordered);
   case "none"->selected=Set.of();
   case "explicit"->selected=new HashSet<>(command.selection().resultIds());
   case "previous"->{if(base==null)throw HocBongFailure.invalid("baseRevisionId");selected=new HashSet<>(previous.stream().filter(v->v.decision().equals("CAP")).map(Dong::resultId).toList());export=base.getBanXuatId();}
   case "export"->{export=command.selection().exportId();var saved=exports.chuanBi(round,id,export);selected=saved.selectedIds();}
   default->throw HocBongFailure.invalid("selection");
  }
  var value=HoiDongEngine.lap(people,previous,selected,command.changes());var groups=summaries(m,value.rows());var total=value.rows().stream().filter(v->v.decision().equals("CAP")).map(Dong::finalAmount).reduce(BigDecimal.ZERO,BigDecimal::add);
  return new Tinh(r,base,export,value,new XemTruoc(""+id,r.getResultHash(),str(export),people.size(),selected.size(),TienHocBong.canonical(total),groups,value.affectedAdjustmentResultIds().stream().map(String::valueOf).toList()));
 }
 public XemTruoc xemTruoc(long round,long run,Lenh command,HocBongAccess.Actor actor){permission(actor);rules.khoaGhi();rounds.khoaGhi();repo.khoa(run,false);run(round,run);var reasons=blocking(round,run);if(!reasons.isEmpty())throw new HocBongFailure(409,reasons.getFirst());return tinh(round,run,command,repo.moiNhat(run).orElse(null)).preview();}
 public DaLuu luu(long round,long run,Lenh command,UUID key,String etag,HocBongAccess.Actor actor){
  permission(actor);rules.khoaGhi();rounds.khoaGhi();repo.khoaLenh(actor.userId(),key);repo.khoa(run,true);
  String hash=intent(round,run,command);var old=repo.lenh(actor.userId(),key);if(old.isPresent()){if(!hash.equals(old.get().getBamLenh()))throw reused();owned(round,run,old.get().getId());return new DaLuu(view(old.get()),true,false);}
  var noop=repo.lenhKhongDoi(actor.userId(),key);if(noop.isPresent()){if(!hash.equals(noop.get().intent()))throw reused();return new DaLuu(view(owned(round,run,noop.get().revision())),true,true);}
  var r=run(round,run);var base=repo.moiNhat(run).orElse(null);HocBongEtagGuard.match(currentTag(run,r,base),etag);var reasons=blocking(round,run);if(!reasons.isEmpty())throw new HocBongFailure(409,reasons.getFirst());var calculated=tinh(round,run,command,base);
  if(!calculated.value().affectedAdjustmentResultIds().isEmpty()&&!command.confirmAdjustmentRemoval())throw new HocBongFailure(409,"ADJUSTMENT_CONFIRMATION_REQUIRED");
  if(base!=null&&base.getCheDoChon().equals(command.selection().mode())&&Objects.equals(base.getBanXuatId(),calculated.exportId())&&same(repo.cacDong(base.getId()),calculated.value().rows())){
   audit.ghi(new NhatKyHocBongWriter.SuKien(actor.userId(),actor.roleId(),"hb_phien_ket_qua_hoi_dong",base.getId(),"foundation-semester:"+r.getHocKyId(),"council.noop",null,Map.of("requestHash",hash),runs.bayGio(),key));return new DaLuu(view(base),false,true);
  }
  if(base!=null&&base.getPhienBan()==Integer.MAX_VALUE)throw new HocBongFailure(409,"RESULT_INTEGRITY_FAILED");
  var h=new PhienKetQuaHoiDong(round,run,r.getPublishedGeneration(),r.getHocKyId(),r.getPhamViId(),base==null?1:base.getPhienBan()+1,base==null?null:base.getId(),calculated.exportId(),r.getResultHash(),command.selection().mode(),actor.userId(),key,hash,runs.bayGio(),calculated.value().rows().size());repo.them(h);long id=h.getId();repo.themDong(id,calculated.value().rows());var after=view(repo.hoanTat(id));
  audit.ghi(new NhatKyHocBongWriter.SuKien(actor.userId(),actor.roleId(),"hb_phien_ket_qua_hoi_dong",id,"foundation-semester:"+r.getHocKyId(),"council.saved",null,after.body(),h.getTaoLuc(),key));return new DaLuu(after,false,false);
 }
 public BienNhan lenh(long round,long run,UUID key,HocBongAccess.Actor actor){repo.khoa(run,false);var saved=repo.lenh(actor.userId(),key);long id=saved.map(PhienKetQuaHoiDong::getId).orElseGet(()->repo.lenhKhongDoi(actor.userId(),key).orElseThrow(HoiDongService::missing).revision());owned(round,run,id);return new BienNhan(key.toString(),""+id);}
 public Trang<Phien> lichSu(long round,long run,int[] page){
  repo.khoa(run,false);
  var r=ownedRun(round,run);
  var manifest=proofs.manifest(r);
  var headers=repo.lichSu(run,page);
  var totals=repo.totals(headers.stream().map(PhienKetQuaHoiDong::getId).toList()).stream()
    .collect(java.util.stream.Collectors.groupingBy(HoiDongRepository.Totals::revision));
  return new Trang<>(headers.stream().map(h->summaryView(h,manifest,totals.getOrDefault(h.getId(),List.of())).body()).toList(),
    page[0],page[1],repo.dem(run));
 }
 public record SelectionIds(String resultHash,String revisionId,String throughId,List<String> resultIds){}
 public SelectionIds selectionIds(long round,long run,Long revision,Long through){
  if(revision!=null&&through!=null)throw HocBongFailure.invalid("selection");
  var r=ownedRun(round,run);
  var manifest=proofs.manifest(r);
  Set<Long> granted=null;
  if(revision!=null){
   var h=owned(round,run,revision);
   if(h.getGeneration()!=r.getPublishedGeneration()||!h.getResultHash().equals(r.getResultHash()))throw corrupt();
   granted=repo.grantedIds(revision);
  }
  var ids=selection(manifest,granted,through);
  return new SelectionIds(r.getResultHash(),str(revision),str(through),ids);
 }
 static List<String> selection(XepHangKetQua.Manifest m,Set<Long> granted,Long through){
  var ids=new ArrayList<String>();
  for(var group:m.groups()){
   var eligible=group.eligibleResultIds();
   if(through!=null){
    int end=eligible.indexOf(through);
    if(end>=0)return eligible.subList(0,end+1).stream().map(String::valueOf).toList();
   }else for(var id:eligible)if(granted==null||granted.contains(id))ids.add(id.toString());
  }
  if(through!=null)throw HocBongFailure.invalid("throughId");
  if(granted!=null&&ids.size()!=granted.size())throw corrupt();
  return ids;
 }
 public List<String> taiLieu(long round,long run,long revision){owned(round,run,revision);return repo.taiLieu(revision);}
 public View doc(long round,long run,long revision){return view(owned(round,run,revision));}
 public Trang<SinhVien> danhSach(long round,long run,long revision,int[] page,String decision,Long group,String query){
  var h=owned(round,run,revision);
  var r=ownedRun(round,run);
  var m=proofs.manifest(r);
  if(h.getGeneration()!=r.getPublishedGeneration()||!h.getResultHash().equals(r.getResultHash())
     ||h.getSoSinhVien()!=m.groups().stream().mapToLong(XepHangKetQua.Nhom::eligibleCount).sum())throw corrupt();
  if(group!=null&&m.groups().stream().noneMatch(g->g.fund().groupId().equals(""+group)))throw HocBongFailure.invalid("groupId");
  return repo.trang(h,page,decision,group,query==null?null:pbl6.ctsv.hocbong.kkht.xet.validation.KetQuaValidator.chuanHoaTen(query));
 }
 private View view(PhienKetQuaHoiDong h){
  var m=proofs.manifest(ownedRun(h.getDotXetId(),h.getLanXetId()));
  return summaryView(h,m,repo.totals(List.of(h.getId())));
 }
 private View summaryView(PhienKetQuaHoiDong h,XepHangKetQua.Manifest m,List<HoiDongRepository.Totals> rows){
  var map=new HashMap<Long,HoiDongRepository.Totals>();
  for(var row:rows)map.put(row.groupId(),row);
  var groups=new ArrayList<TongHopNhom>();
  int count=0,seen=0;
  BigDecimal total=BigDecimal.ZERO;
  for(var g:m.groups()){
   var f=g.fund();
   var row=map.remove(Long.valueOf(f.groupId()));
   if((row==null?0:row.rows())!=g.eligibleCount())throw corrupt();
   int grants=row==null?0:row.grants();
   var amount=row==null?BigDecimal.ZERO:row.amount();
   if(amount==null)throw corrupt();
   count+=grants;seen+=g.eligibleCount();total=total.add(amount);
   groups.add(new TongHopNhom(f.group(),f.cohortId(),f.groupId(),f.versionId(),g.studentCount(),g.eligibleCount(),
     g.failedCount(),g.notAssessedCount(),grants,f.totalTuition(),f.budget(),TienHocBong.canonical(amount),
     TienHocBong.canonical(new BigDecimal(f.budget()).subtract(amount))));
  }
  if(!map.isEmpty()||seen!=h.getSoSinhVien())throw corrupt();
  return new View(new Phien(h.getId().toString(),""+h.getLanXetId(),h.getPhienBan(),str(h.getPhienTruocId()),h.getResultHash(),str(h.getBanXuatId()),h.getBamTapDuLieu(),h.getTrangThai(),""+h.getNguoiNhapId(),h.getTaoLuc().toInstant().toString(),h.getSoSinhVien(),count,TienHocBong.canonical(total),groups),tag(h));}
 private List<TongHopNhom> summaries(XepHangKetQua.Manifest manifest,List<Dong> rows){var result=new ArrayList<TongHopNhom>();var map=new HashMap<Long,List<Dong>>();for(var r:rows)map.computeIfAbsent(r.groupId(),k->new ArrayList<>()).add(r);
  for(var g:manifest.groups()){var f=g.fund();var granted=map.getOrDefault(Long.valueOf(f.groupId()),List.of()).stream().filter(r->r.decision().equals("CAP")).toList();var total=granted.stream().map(Dong::finalAmount).reduce(BigDecimal.ZERO,BigDecimal::add);result.add(new TongHopNhom(f.group(),f.cohortId(),f.groupId(),f.versionId(),g.studentCount(),g.eligibleCount(),g.failedCount(),g.notAssessedCount(),granted.size(),f.totalTuition(),f.budget(),TienHocBong.canonical(total),TienHocBong.canonical(new BigDecimal(f.budget()).subtract(total))));}return List.copyOf(result);
 }
 @Override public CanCu canCu(long round,long run,long revision){var h=owned(round,run,revision);return new CanCu(h.getId(),round,run,h.getPhamViId(),h.getBamTapDuLieu(),tag(h));}
 private static boolean same(List<Dong> a,List<Dong> b){var sort=Comparator.comparingLong(Dong::resultId);return a.stream().sorted(sort).toList().equals(b.stream().sorted(sort).toList());}
 private String intent(long round,long run,Lenh c){var selected=new LuaChon(c.selection().mode(),c.selection().resultIds().stream().sorted().toList(),c.selection().exportId());var normalized=new Lenh(c.resultHash(),c.baseRevisionId(),selected,c.changes().stream().sorted(Comparator.comparingLong(ThayDoi::resultId)).toList(),c.confirmAdjustmentRemoval());return HoanTatLanXetService.hash(json,List.of("hocbong:council:1",round,run,normalized));}

 private static String str(Long v){return v==null?null:v.toString();}
 private static HocBongFailure corrupt(){return new HocBongFailure(409,"RESULT_INTEGRITY_FAILED");}private static HocBongFailure reused(){return new HocBongFailure(409,"KEY_REUSED");}private static HocBongFailure missing(){return new HocBongFailure(404,"NOT_FOUND");}
}

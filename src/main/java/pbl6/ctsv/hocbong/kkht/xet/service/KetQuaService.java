package pbl6.ctsv.hocbong.kkht.xet.service;
import com.fasterxml.jackson.databind.*;
import java.math.BigDecimal;
import java.util.*;
import pbl6.ctsv.hocbong.access.HocBongAccess;
import pbl6.ctsv.hocbong.api.*;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.dotxet.repository.DotXetRepository;
import pbl6.ctsv.hocbong.kkht.xet.dto.KetQuaDtos.*;
import pbl6.ctsv.hocbong.kkht.xet.entity.*;
import pbl6.ctsv.hocbong.kkht.xet.repository.*;
import pbl6.ctsv.hocbong.nhatky.NhatKyHocBongWriter;
import pbl6.ctsv.hocbong.validation.HocBongEtagGuard;
import pbl6.ctsv.hocbong.kkht.xet.validation.KetQuaValidator;

/** Authorized caller owns read/selection transaction. Historical reads never require current proof. */
public final class KetQuaService {
 private final pbl6.ctsv.foundation.api.StudentClassSource classes;private final LanXetRepository runs;private final KetQuaRepository results;private final LuaChonXuatRepository selections;
 private final DotXetRepository roots;private final QuyTacApDungAccess rules;private final KetQuaHoanTatService proofs;private final ObjectMapper json;private final NhatKyHocBongWriter audit;
 public KetQuaService(LanXetRepository runs,KetQuaRepository results,LuaChonXuatRepository selections,DotXetRepository roots,QuyTacApDungAccess rules,KetQuaHoanTatService proofs,ObjectMapper json,NhatKyHocBongWriter audit,pbl6.ctsv.foundation.api.StudentClassSource classes){this.classes=classes;this.runs=runs;this.results=results;this.selections=selections;this.roots=roots;this.rules=rules;this.proofs=proofs;this.json=json;this.audit=audit;}
 private LanXet run(long round,long id){var r=runs.doc(id);if(r.getDotXetId()!=round)throw new HocBongFailure(404,"NOT_FOUND");return r;}
 public Trang danhSach(long round,long id,int[] page,String status,Long cohort,Long major,String query){return danhSach(round,id,page,status,cohort,major,query,false);}
 public Trang danhSach(long round,long id,int[] page,String status,Long cohort,Long major,String query,boolean needsReview){var r=run(round,id);var m=proofs.manifest(r);String name=KetQuaValidator.tenTimKiem(query),term=name==null?null:KetQuaValidator.chuanHoaTen(name);
  var slice=results.trangThuTu(id,r.getPublishedGeneration(),page,status,cohort,major,needsReview,term);
  if(cohort==null&&status==null&&!needsReview&&term==null&&slice.total()!=r.getTotal())throw new HocBongFailure(409,"RESULT_INTEGRITY_FAILED");
  var ranks=slice.ranks()==null?pageRanks(m,slice.ids()):slice.ranks();
  var values=results.listRows(id,r.getPublishedGeneration(),slice.ids());
  var labels=classes.labels(values.stream().map(KetQuaRepository.Row::studentId).distinct().toList());
  return new Trang(""+id,r.getResultHash(),m.groups().stream().map(g->summary(g,g.eligibleCount(),TongTienHocBong.doc(g.totalAmount()))).toList(),
   values.stream().map(row->listItem(row,ranks.get(row.id())).withClassName(labels.get(row.studentId()))).toList(),page[0],page[1],slice.total());
 }
 private SinhVien listItem(KetQuaRepository.Row r,Integer rank){
  if("DAT".equals(r.status())!=(rank!=null))throw new HocBongFailure(409,"RESULT_INTEGRITY_FAILED");
  var reasons=new ArrayList<String>();
  if(r.issues()!=null)tree(r.issues()).forEach(v->reasons.add(v.asText()));
  return new SinhVien(""+r.id(),""+r.studentId(),r.number(),r.name(),""+r.programme(),""+r.cohort(),""+r.group(),
   r.status(),r.reason(),TienHocBong.canonical(r.average()),TienHocBong.canonical(r.conduct()),TienHocBong.canonical(r.paid()),
   r.level(),TienHocBong.canonical(r.multiplier()),TienHocBong.canonical(r.amount()),rank,!reasons.isEmpty(),reasons);
 }
 public ChiTiet doc(long round,long id,long result){var r=run(round,id);var m=proofs.manifest(r);if(m.groups().stream().noneMatch(g->g.resultIds().contains(result)))throw new HocBongFailure(404,"NOT_FOUND");var row=results.cacDong(id,r.getPublishedGeneration(),List.of(result)).getFirst();
  var source=json.createObjectNode();var original=tree(row.sourceBasis());for(String f:List.of("sourceRevision","academicId","tuitionId","graduationEligible","programType","courses","tuition","academic","fundContribution"))if(original.has(f))source.set(f,original.get(f));
  return new ChiTiet(r.getResultHash(),item(row,pageRanks(m,List.of(result)).get(result)).withClassName(classes.labels(List.of(row.studentId())).get(row.studentId())),row.conditions(),tree(row.classification()),row.amountBasis()==null?null:tree(row.amountBasis()),source);
 }
 public XemTruoc xemTruoc(long round,long id,LuaChon command){var r=run(round,id);var m=proofs.manifest(r);if(!r.getResultHash().equals(command.resultHash()))throw new HocBongFailure(409,"PREPARED_DATA_CHANGED");
  var eligible=new LinkedHashSet<Long>();m.groups().forEach(g->eligible.addAll(g.eligibleResultIds()));var requested=new HashSet<>(command.resultIds());if(!command.mode().equals("all")&&!eligible.containsAll(requested))throw HocBongFailure.invalid("resultIds");
  var ids=eligible.stream().filter(v->command.mode().equals("all")||requested.contains(v)).toList();var amounts=results.selectedAmounts(id,r.getPublishedGeneration(),ids);
  var groups=new ArrayList<TongHopNhom>();for(var g:m.groups()){var chosen=g.eligibleResultIds().stream().filter(amounts::containsKey).toList();groups.add(summary(g,chosen.size(),TongTienHocBong.cong(chosen.stream().map(amounts::get).toList())));}
  return new XemTruoc(""+id,r.getResultHash(),ids.stream().map(String::valueOf).toList(),groups,ids.size(),TienHocBong.canonical(TongTienHocBong.cong(amounts.values())));
 }
 public KetQuaLuu luu(long round,long id,LuaChon command,UUID key,String tag,HocBongAccess.Actor actor){
  HocBongEtagGuard.match(tag,tag);String hash=HoanTatLanXetService.hash(json,List.of("hocbong:export-selection:groups-1",actor.userId(),round,id,command.resultHash(),command.mode(),command.resultIds().stream().sorted().toList()));
  rules.khoaGhi();roots.khoaGhi();var old=selections.receipt(actor.userId(),key);if(old.isPresent()){if(!old.get().getRequestHash().equals(hash))throw new HocBongFailure(409,"KEY_REUSED");return new KetQuaLuu(saved(old.get()),true);}
  var r=run(round,id);HocBongEtagGuard.match("\""+r.getResultHash()+"\"",tag);
  if(!"draft".equals(roots.dotXet(round).getStatus()))throw new HocBongFailure(409,"ROUND_NOT_EDITABLE");if(runs.dangChay(round))throw new HocBongFailure(409,"ROUND_RUN_ACTIVE");
  if(proofs.lanHoanTatMoiNhat(round).filter(p->p.runId()==id).isEmpty())throw new HocBongFailure(409,"PREPARED_DATA_CHANGED");var preview=xemTruoc(round,id,command);
  var row=new LuaChonXuat(round,id,selections.soTiep(id),actor.userId(),key,hash,r.getResultHash(),encode(preview.resultIds()),encode(preview),runs.bayGio());selections.them(row);var result=saved(row);
  audit.ghi(new NhatKyHocBongWriter.SuKien(actor.userId(),actor.roleId(),"kkht_lua_chon_xuat",row.getId(),"foundation-semester:"+r.getHocKyId(),"selection.saved",null,result,row.getTaoLuc(),key));return new KetQuaLuu(result,false);
 }
 public DaLuu luaChon(long round,long run,long id){run(round,run);return saved(selections.doc(round,run,id));}
 public LichSu lichSu(long round,long id,int[] page){run(round,id);return new LichSu(selections.danhSach(id,page).stream().map(this::saved).toList(),page[0],page[1],selections.dem(id));}
 private DaLuu saved(LuaChonXuat row){try{var p=json.readValue(row.getTongHopJson(),XemTruoc.class);var ids=json.readValue(row.getResultIdsJson(),new com.fasterxml.jackson.core.type.TypeReference<List<String>>(){});
  if(!p.runId().equals(""+row.getLanXetId())||!p.resultHash().equals(row.getResultHash())||!p.resultIds().equals(ids)||p.selectedCount()!=ids.size())throw new IllegalStateException("Selection reference mismatch");
  return new DaLuu(row.getId().toString(),""+row.getLanXetId(),row.getPhienBan(),row.getRequestId(),row.getResultHash(),ids,p.groups(),p.selectedCount(),p.totalAmount(),""+row.getNguoiTaoId(),row.getTaoLuc());}catch(Exception e){throw new HocBongFailure(409,"RESULT_INTEGRITY_FAILED");}}
 // Keep only ranks requested for this page. Ranks restart for each group.
 static Map<Long,Integer> pageRanks(XepHangKetQua.Manifest manifest,List<Long> selected){
  if(selected.isEmpty())return Map.of();
  var wanted=new HashSet<>(selected);
  if(wanted.size()!=selected.size())throw new HocBongFailure(409,"RESULT_INTEGRITY_FAILED");
  var ranks=new HashMap<Long,Integer>();
  for(var group:manifest.groups()){
   int rank=0;
   for(var id:group.eligibleResultIds()){
    rank++;
    if(wanted.contains(id)&&ranks.putIfAbsent(id,rank)!=null)throw new HocBongFailure(409,"RESULT_INTEGRITY_FAILED");
   }
  }
  return ranks;
 }
 private SinhVien item(KetQuaRepository.Dong r,Integer rank){
  if("DAT".equals(r.status())!=(rank!=null))throw new HocBongFailure(409,"RESULT_INTEGRITY_FAILED");
  var source=tree(r.sourceBasis());
  var reasons=new ArrayList<String>();source.path("academic").path("issues").forEach(v->reasons.add(v.asText()));
  return new SinhVien(""+r.id(),""+r.studentId(),source.path("studentNumber").isTextual()?source.path("studentNumber").textValue():null,source.path("studentName").isTextual()?source.path("studentName").textValue():null,""+r.programmeId(),""+r.cohortId(),""+r.groupId(),r.status(),r.reason(),TienHocBong.canonical(r.average()),TienHocBong.canonical(r.conduct()),TienHocBong.canonical(r.tuition()),r.level(),TienHocBong.canonical(r.multiplier()),TienHocBong.canonical(r.amount()),rank,!reasons.isEmpty(),reasons);
 }
 private TongHopNhom summary(XepHangKetQua.Nhom g,int count,BigDecimal amount){var f=g.fund();return new TongHopNhom(f.group(),f.cohortId(),f.groupId(),f.versionId(),g.studentCount(),g.eligibleCount(),g.failedCount(),g.notAssessedCount(),count,f.totalTuition(),f.budget(),TienHocBong.canonical(amount),TienHocBong.canonical(TongTienHocBong.conLai(f.budget(),amount)));}
 private JsonNode tree(String s){try{return json.readTree(s);}catch(Exception e){throw new HocBongFailure(409,"RESULT_INTEGRITY_FAILED");}}
 private String encode(Object o){try{return json.writeValueAsString(o);}catch(Exception e){throw new IllegalStateException(e);}}
}

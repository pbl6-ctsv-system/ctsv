package pbl6.ctsv.hocbong.kkht.xet.service;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import pbl6.ctsv.hocbong.api.KetQuaXetHoanTatAccess;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.cauhinh.quy.mapper.QuyMapper;
import pbl6.ctsv.hocbong.kkht.cauhinh.quy.repository.QuyRepository;
import pbl6.ctsv.hocbong.kkht.dotxet.repository.DotXetRepository;
import pbl6.ctsv.hocbong.kkht.xet.entity.LanXet;
import pbl6.ctsv.hocbong.kkht.xet.repository.*;

/** No dependency on round/fund application services: completion reads cannot form a service cycle. */
public final class KetQuaHoanTatService implements KetQuaXetHoanTatAccess {
 private final LanXetRepository runs;private final KetQuaRepository results;private final DotXetRepository roots;private final QuyRepository funds;private final ObjectMapper json;
 public KetQuaHoanTatService(LanXetRepository runs,KetQuaRepository results,DotXetRepository roots,QuyRepository funds,ObjectMapper json){this.runs=runs;this.results=results;this.roots=roots;this.funds=funds;this.json=json;}
 @Override public Optional<Proof> lanHoanTatMoiNhat(long round){
  roots.khoaGhi();var root=roots.dotXet(round);var latest=runs.danhSach(round,new int[]{0,1});if(latest.isEmpty())return Optional.empty();var r=latest.getFirst();
  if(!complete(r)||root.getHocKyFoundationId()==null||!root.getHocKyFoundationId().equals(r.getHocKyId())||!Objects.equals(root.getPhamViHienTaiId(),r.getPhamViId())||!Objects.equals(root.getInputRevision(),r.getInputRevision())||!Objects.equals(root.getPhienQuyTacId(),r.getQuyTacId()))return Optional.empty();
  if(!results.phamViHienHanh(r.getPhamViId()))return Optional.empty();
  var basis=tree(r.getCanCuDuLieu());if(!Objects.equals(root.getApplyGraduationEligibility(),basis.path("applyGraduationEligibility").asBoolean())||!Objects.equals(root.getProgramTypeFilter(),basis.path("programTypeFilter").asText()))return Optional.empty();
  for(var group:manifest(r).groups()){
   var f=group.fund();var now=funds.khoa(r.getHocKyId(),Long.parseLong(f.cohortId()),Long.parseLong(f.groupId()),false);
   if(now==null||!now.getId().toString().equals(f.rootId())||!Objects.equals(now.getPhienHienTaiId(),Long.valueOf(f.versionId()))||!QuyMapper.etag(json,r.getHocKyId(),f.cohortId(),f.groupId(),now).equals(f.etag()))return Optional.empty();
  }
  return Optional.of(new Proof(round,r.getId(),r.getPhamViId(),r.getInputRevision(),r.getCompletedAt()));
 }
 public XepHangKetQua.Manifest manifest(LanXet run){try{
  if(!complete(run))throw new HocBongFailure(409,"RESULT_NOT_AVAILABLE");
  var node=json.readTree(run.getKetQuaCongBoJson());if(!HoanTatLanXetService.hash(json,node).equals(run.getResultHash()))throw new HocBongFailure(409,"RESULT_INTEGRITY_FAILED");
  var manifest=json.treeToValue(node,XepHangKetQua.Manifest.class);
  validateOrder(manifest,run.getTotal());
  return manifest;
 }catch(HocBongFailure e){throw e;}catch(Exception e){throw new HocBongFailure(409,"RESULT_INTEGRITY_FAILED");}}
 // Historical display order and eligible rank are independent. Never re-sort a saved run.
 private static void validateOrder(XepHangKetQua.Manifest manifest,int total){
  var seen=new HashSet<Long>();
  var groups=new HashSet<String>();
  for(var g:manifest.groups()){
   var fund=g.fund();
   if(!groups.add(fund.cohortId()+":"+fund.groupId())
      ||g.studentCount()!=g.resultIds().size()||g.eligibleCount()!=g.eligibleResultIds().size()
      ||g.failedCount()<0||g.notAssessedCount()<0
      ||(long)g.eligibleCount()+g.failedCount()+g.notAssessedCount()!=g.studentCount())throw invalidOrder();
   var ranked=new HashSet<>(g.eligibleResultIds());
   if(ranked.size()!=g.eligibleCount())throw invalidOrder();
   for(long id:g.resultIds()){
    if(id<1||!seen.add(id))throw invalidOrder();
    ranked.remove(id);
   }
   if(!ranked.isEmpty())throw invalidOrder();
  }
  if(seen.size()!=total)throw invalidOrder();
 }
 private static HocBongFailure invalidOrder(){return new HocBongFailure(409,"RESULT_INTEGRITY_FAILED");}
 private static boolean complete(LanXet r){return HoanTatLanXetService.hoTroPhien(r.getPipelineVersion())&&"succeeded".equals(r.getTrangThai())&&r.getPublishedGeneration()!=null&&r.getPublishedGeneration()==r.getGeneration()&&r.getCompletedAt()!=null&&r.getKetQuaCongBoJson()!=null&&r.getResultHash()!=null;}
 @Override public Set<NhomKey> cacNhomKhoaNganhDaXetNgoaiDot(long term,Long current){roots.khoaGhi();return Set.copyOf(results.nhomDaXet(term,current));}
 @Override public Set<GroupKey> cacNhomDaXet(long legacyTerm){return Set.of();}
 @Override public Set<Long> cacChuongTrinhDaXetHocKyFoundationNgoaiDot(long term,Long current){roots.khoaGhi();return Set.copyOf(results.chuongTrinhDaXetIds(term,current));}
 @Override public Set<GroupKey> cacNhomDaXetHocKyFoundation(long term){return cacNhomDaXetHocKyFoundationNgoaiDot(term,null);}
 @Override public Set<GroupKey> cacNhomDaXetHocKyFoundationNgoaiDot(long term,Long current){roots.khoaGhi();return Set.copyOf(results.chuongTrinhDaXet(term,current));}
 private com.fasterxml.jackson.databind.JsonNode tree(String text){try{return json.readTree(text);}catch(Exception e){throw new HocBongFailure(409,"RESULT_INTEGRITY_FAILED");}}
}

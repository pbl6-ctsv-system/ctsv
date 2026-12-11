package pbl6.ctsv.hocbong.kkht.banxuat.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import pbl6.ctsv.hocbong.access.HocBongAccess;
import pbl6.ctsv.hocbong.api.QuyTacApDungAccess;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.banxuat.dto.BanXuatDtos.*;
import pbl6.ctsv.hocbong.kkht.banxuat.entity.BanXuat;
import pbl6.ctsv.hocbong.kkht.banxuat.repository.BanXuatRepository;
import pbl6.ctsv.hocbong.kkht.dotxet.repository.DotXetRepository;
import pbl6.ctsv.hocbong.kkht.xet.entity.LanXet;
import pbl6.ctsv.hocbong.kkht.xet.repository.*;
import pbl6.ctsv.hocbong.kkht.xet.service.*;
import pbl6.ctsv.hocbong.nhatky.NhatKyHocBongWriter;
import pbl6.ctsv.hocbong.validation.HocBongEtagGuard;

/** Caller HocBongAccess owns short transactions. Reads refer to immutable history, never current source. */
public final class BanXuatService {
 private final BanXuatRepository exports;private final LanXetRepository runs;private final KetQuaRepository rows;private final KetQuaService results;
 private final KetQuaHoanTatService proofs;private final DotXetRepository roots;private final QuyTacApDungAccess rules;private final NhatKyHocBongWriter audit;private final ObjectMapper json;
 public BanXuatService(BanXuatRepository exports,LanXetRepository runs,KetQuaRepository rows,KetQuaService results,KetQuaHoanTatService proofs,DotXetRepository roots,QuyTacApDungAccess rules,NhatKyHocBongWriter audit,ObjectMapper json){this.exports=exports;this.runs=runs;this.rows=rows;this.results=results;this.proofs=proofs;this.roots=roots;this.rules=rules;this.audit=audit;this.json=json;}
 public KetQua xacNhan(long round,long runId,XacNhan command,String tag,HocBongAccess.Actor actor){
  HocBongEtagGuard.match(tag,tag);
  if(!BanXuatExcel.VERSION.equals(command.templateVersion()))throw HocBongFailure.invalid("templateVersion");
  String hash=HoanTatLanXetService.hash(json,List.of("hocbong:export:references-1",actor.userId(),round,runId,command.selectionId(),command.templateVersion()));
  rules.khoaGhi();roots.khoaGhi();var old=exports.receipt(actor.userId(),command.requestId());
  if(old.isPresent()){if(!hash.equals(old.get().getRequestHash()))throw new HocBongFailure(409,"KEY_REUSED");return new KetQua(dto(old.get()),true);}
  var run=run(round,runId);if(run.getPublishedGeneration()==null||run.getResultHash()==null)throw new HocBongFailure(409,"RESULT_NOT_AVAILABLE");HocBongEtagGuard.match("\""+run.getResultHash()+"\"",tag);
  if(!"draft".equals(roots.dotXet(round).getStatus()))throw new HocBongFailure(409,"ROUND_NOT_EDITABLE");
  if(runs.dangChay(round))throw new HocBongFailure(409,"ROUND_RUN_ACTIVE");
  if(proofs.lanHoanTatMoiNhat(round).filter(p->p.runId()==runId).isEmpty())throw new HocBongFailure(409,"PREPARED_DATA_CHANGED");
  validate(round,run,command.selectionId());
  var row=new BanXuat(runId,command.selectionId(),command.templateVersion(),actor.userId(),command.requestId(),hash,runs.bayGio());exports.them(row);
  var body=dto(row);audit.ghi(new NhatKyHocBongWriter.SuKien(actor.userId(),actor.roleId(),"hb_ban_xuat",row.getId(),"foundation-semester:"+run.getHocKyId(),"export.confirmed",null,body,row.getTaoLuc(),command.requestId()));
  return new KetQua(body,false);
 }
 public ChiTiet doc(long round,long run,long id){run(round,run);return dto(exports.doc(run,id));}
 public ChiTiet lenh(long round,long run,UUID request,HocBongAccess.Actor actor){run(round,run);var found=exports.receipt(actor.userId(),request).orElseThrow(()->new HocBongFailure(404,"NOT_FOUND"));if(found.getLanXetId()!=run)throw new HocBongFailure(404,"NOT_FOUND");return dto(found);}
 public Trang lichSu(long round,long run,int[] page){run(round,run);return new Trang(exports.danhSach(run,page).stream().map(BanXuatService::dto).toList(),page[0],page[1],exports.dem(run));}
 public NguCanh chuanBi(long round,long runId,long id){var run=run(round,runId);var e=exports.doc(runId,id);var context=validate(round,run,e.getLuaChonXuatId());return new NguCanh(dto(e),context.selection(),context.manifest(),run.getPublishedGeneration(),round,context.selectedIds());}
 public List<KetQuaRepository.Dong> trang(long round,long runId,NguCanh context,List<Long> ids){
  // The accepted read context and referenced outputs are immutable. Do not reload the full run manifest per batch.
  if(context.roundId()!=round||!context.export().runId().equals(""+runId)||!context.selection().runId().equals(""+runId)||ids.size()>200||!context.selectedIds().containsAll(ids))throw invalid();
  return rows.cacDong(runId,context.generation(),ids);
 }
 private NguCanh validate(long round,LanXet run,long selectionId){
  var selected=results.luaChon(round,run.getId(),selectionId);var manifest=proofs.manifest(run);
  if(!run.getResultHash().equals(selected.resultHash()))throw invalid();
  var ids=new HashSet<>(selected.resultIds());var ordered=manifest.groups().stream().flatMap(g->g.eligibleResultIds().stream()).map(String::valueOf).filter(ids::contains).toList();
  if(!ordered.equals(selected.resultIds())||ids.size()!=selected.selectedCount())throw invalid();
  return new NguCanh(null,selected,manifest,run.getPublishedGeneration(),round,selected.resultIds().stream().map(Long::valueOf).collect(java.util.stream.Collectors.toUnmodifiableSet()));
 }
 private LanXet run(long round,long id){var value=runs.doc(id);if(value.getDotXetId()!=round)throw new HocBongFailure(404,"NOT_FOUND");return value;}
 private static ChiTiet dto(BanXuat r){return new ChiTiet(r.getId().toString(),""+r.getLanXetId(),""+r.getLuaChonXuatId(),r.getPhienMau(),""+r.getNguoiTaoId(),r.getTaoLuc());}
 private static HocBongFailure invalid(){return new HocBongFailure(409,"RESULT_INTEGRITY_FAILED");}
}

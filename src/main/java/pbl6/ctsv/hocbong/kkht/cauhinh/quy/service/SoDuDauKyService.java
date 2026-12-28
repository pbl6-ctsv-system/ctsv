package pbl6.ctsv.hocbong.kkht.cauhinh.quy.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.time.*;
import java.util.*;
import pbl6.ctsv.foundation.api.AcademicSemesterSource;
import pbl6.ctsv.hocbong.access.HocBongAccess;
import pbl6.ctsv.hocbong.api.*;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.cauhinh.nhomctdt.repository.NhomCtdtRepository;
import pbl6.ctsv.hocbong.kkht.cauhinh.quy.dto.SoDuDauKyDtos.*;
import pbl6.ctsv.hocbong.kkht.cauhinh.quy.mapper.QuyMapper;
import pbl6.ctsv.hocbong.kkht.cauhinh.quy.repository.*;
import pbl6.ctsv.hocbong.kkht.dotxet.repository.DotXetRepository;
import pbl6.ctsv.hocbong.nhatky.NhatKyHocBongWriter;
import pbl6.ctsv.hocbong.validation.HocBongEtagGuard;

/** Absolute replacement, never additive. Caller owns authorization and atomic audit transaction. */
public final class SoDuDauKyService {
 private final NhomCtdtRepository groups;private final QuyRepository funds;private final SoDuDauKyRepository repo;
 private final QuyTacApDungAccess rules;private final DotXetRepository rounds;private final pbl6.ctsv.hocbong.kkht.hocky.service.HocKyHeThongService terms;
 private final List<DauVaoDotXetGuard> guards;private final ObjectMapper json;private final NhatKyHocBongWriter audit;private final Clock clock;
 public SoDuDauKyService(NhomCtdtRepository groups,QuyRepository funds,SoDuDauKyRepository repo,QuyTacApDungAccess rules,DotXetRepository rounds,
  AcademicSemesterSource terms,List<DauVaoDotXetGuard> guards,ObjectMapper json,NhatKyHocBongWriter audit,Clock clock){
  this.groups=groups;this.funds=funds;this.repo=repo;this.rules=rules;this.rounds=rounds;this.terms=new pbl6.ctsv.hocbong.kkht.hocky.service.HocKyHeThongService(terms);this.guards=List.copyOf(guards);this.json=json;this.audit=audit;this.clock=clock;
 }
 private void fence(){rules.khoaGhi();rounds.khoaGhi();groups.khoa(false);}
 public DanhSach danhSach(long group){
  fence();var g=groups.doc(group);var ids=repo.cacKy(group);
  var periods=terms.docNhieu(ids);
  var keys=ids.stream().map(id->new QuyRepository.Key(id,g.getKhoaHocId(),group)).toList();
  var snapshots=funds.snapshots(keys,false);var reasons=repo.lyDoTheoKy(group);
  return new DanhSach(keys.stream().map(key->{
   var t=periods.get(key.term());var item=snapshots.get(key);var root=item==null?null:item.root();
   String reason=g.isDaXoa()?"GROUP_DELETED":!t.selectable()?"SEMESTER_NOT_SELECTABLE":reasons.get(key.term());
   String tag=QuyMapper.etag(json,key.term(),""+key.cohort(),""+group,root);
   return new SoDu(""+group,""+key.term(),t.code(),t.name(),root==null?null:QuyMapper.tien(root.getSoDuKyTruoc()),reason==null,reason,tag);
  }).toList());
 }
 public View doc(long group,long term){fence();return docDaKhoa(group,term);}
 private View docDaKhoa(long group,long term){
  var g=groups.doc(group);var t=terms.doc(term);
  var root=funds.khoa(term,g.getKhoaHocId(),group,false);String reason=g.isDaXoa()?"GROUP_DELETED":!t.selectable()?"SEMESTER_NOT_SELECTABLE":repo.khoaLyDo(group,term);
  String tag=QuyMapper.etag(json,term,""+g.getKhoaHocId(),""+group,root);
  return new View(new SoDu(""+group,""+term,t.code(),t.name(),root==null?null:QuyMapper.tien(root.getSoDuKyTruoc()),reason==null,reason,tag),tag);
 }
 public View sua(long group,long term,BigDecimal amount,String tag,HocBongAccess.Actor actor){
  fence();var g=groups.doc(group);var root=funds.khoa(term,g.getKhoaHocId(),group,true);var before=docDaKhoa(group,term);
  HocBongEtagGuard.match(before.etag(),tag);
  if(!before.body().editable())throw new HocBongFailure(409,before.body().lockReason());
  guards.forEach(guard->guard.yeuCauDuocSuaQuy(term,g.getKhoaHocId(),group));
  if(root!=null&&root.getSoDuKyTruoc()!=null&&root.getSoDuKyTruoc().compareTo(amount)==0)return before;
  var key=UUID.randomUUID();var now=OffsetDateTime.ofInstant(clock.instant(),ZoneOffset.UTC);
  String basis;try{basis=json.writeValueAsString(Map.of("kind","OPENING_BALANCE_EDIT","actorId",""+actor.userId(),"at",now.toString(),"requestId",key.toString()));}catch(Exception e){throw new IllegalStateException(e);}
  repo.luu(root,term,g.getKhoaHocId(),group,amount,basis);var after=docDaKhoa(group,term);
  var saved=funds.khoa(term,g.getKhoaHocId(),group,false);
  audit.ghi(new NhatKyHocBongWriter.SuKien(actor.userId(),actor.roleId(),"kkht_nhom_quy",saved.getId(),"foundation-semester:"+term,"fund.opening-balance-updated",before.body(),after.body(),now,key));
  return after;
 }
}

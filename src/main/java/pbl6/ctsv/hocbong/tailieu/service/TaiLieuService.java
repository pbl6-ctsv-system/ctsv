package pbl6.ctsv.hocbong.tailieu.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.security.MessageDigest;
import java.time.*;
import java.util.*;
import org.springframework.beans.factory.ObjectProvider;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.hocbong.access.*;
import pbl6.ctsv.hocbong.api.*;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.phamvi.entity.NhomPhamVi;
import pbl6.ctsv.hocbong.kkht.phamvi.repository.PhamViRepository;
import pbl6.ctsv.hocbong.kkht.xet.entity.LanXet;
import pbl6.ctsv.hocbong.kkht.xet.repository.LanXetRepository;
import pbl6.ctsv.hocbong.nhatky.NhatKyHocBongWriter;
import pbl6.ctsv.hocbong.tailieu.dto.TaiLieuDtos.*;
import pbl6.ctsv.hocbong.tailieu.entity.*;
import pbl6.ctsv.hocbong.tailieu.repository.TaiLieuRepository;
import pbl6.ctsv.hocbong.validation.HocBongEtagGuard;
import pbl6.ctsv.shared.files.ManagedFiles;

/** All SQL, binding and audit share the transaction owned by HocBongAccess/the calling use case.
 * The file boundary is metadata-only here; no network call is made in this service. */
public final class TaiLieuService implements TaiLieuHocBongAccess,TepHocBongReference {
 private final TaiLieuRepository repo;private final LanXetRepository runs;private final PhamViRepository scopes;
 private final ObjectProvider<TepHocBongAccess> bind;private final ObjectProvider<ManagedFiles> files;
 private final FoundationAuthzPort authz;private final ObjectMapper json;private final NhatKyHocBongWriter audit;private final Clock clock;private final ObjectProvider<PhienHoiDongAccess> councils;
 public TaiLieuService(TaiLieuRepository repo,LanXetRepository runs,PhamViRepository scopes,ObjectProvider<TepHocBongAccess> bind,ObjectProvider<ManagedFiles> files,FoundationAuthzPort authz,ObjectMapper json,NhatKyHocBongWriter audit,Clock clock,ObjectProvider<PhienHoiDongAccess> councils){
  this.repo=repo;this.runs=runs;this.scopes=scopes;this.bind=bind;this.files=files;this.authz=authz;this.json=json;this.audit=audit;this.clock=clock;this.councils=councils;
 }
 private LanXet context(long round,long run){var r=runs.doc(run);if(r.getDotXetId()!=round)throw new HocBongFailure(404,"NOT_FOUND");if(!"succeeded".equals(r.getTrangThai())||r.getPublishedGeneration()==null||r.getResultHash()==null)throw new HocBongFailure(409,"RESULT_NOT_AVAILABLE");return r;}
 private TaiLieuNghiepVu owned(long round,long run,long document){var d=repo.doc(document);if(d.getDotXetId()!=round||d.getLanXetId()!=run)throw new HocBongFailure(404,"NOT_FOUND");repo.vanBan(d.getVanBanId());return d;}
 private void permission(long user,String code){var decision=authz.checkManagement(user,FoundationAuthzPort.SubsystemCode.HOC_BONG,code);if(!decision.allowed())throw HocBongFailure.authorization(decision);}
 public Created tao(long round,long run,Tao input,UUID request,String resultTag,HocBongAccess.Actor actor){
  return tao(round,run,input,request,resultTag,actor,null);
 }
 public Created taoChoHoiDong(long round,long run,long revision,Tao input,UUID request,String tag,HocBongAccess.Actor actor){permission(actor.userId(),QuyenHocBong.DECISION);return tao(round,run,input,request,tag,actor,council(round,run,revision));}
 private Created tao(long round,long run,Tao input,UUID request,String resultTag,HocBongAccess.Actor actor,PhienHoiDongAccess.CanCu council){
  permission(actor.userId(),QuyenHocBong.DECISION);repo.khoaLenh(actor.userId(),request);repo.khoa(run);byte[] intent=council==null?hash(List.of("hocbong:document-create:1",round,run,input)):hash(List.of("hocbong:document-create:2",round,run,council.id(),input));
  var prior=repo.lenh(actor.userId(),request);
  if(prior.isPresent()){
   if(!MessageDigest.isEqual(intent,prior.get().getRequestHash()))throw new HocBongFailure(409,"IDEMPOTENCY_KEY_REUSED");
   return new Created(doc(round,run,prior.get().getId()),true);
  }
  var r=context(round,run);HocBongEtagGuard.match(council==null?"\""+r.getResultHash()+"\"":council.etag(),resultTag);
  if(council!=null&&council.scopeId()!=r.getPhamViId())throw new HocBongFailure(409,"RESULT_INTEGRITY_FAILED");
  Long selected=selectedGroup(r.getPhamViId(),input.scope());var binding=bind.getIfAvailable();if(binding==null)throw new HocBongFailure(503,"DEPENDENCY_UNAVAILABLE");
  // Validate and lock before writing a business reference. The real FK is created in this same TX.
  binding.requireBindableForDecision(actor,input.fileId(),input.sha256());var now=now();
  var document=new VanBanHocBong();document.setMaVanBan(UUID.randomUUID());document.setMaPhanHe("HOC_BONG");document.setLoaiVanBan(input.type());document.setTieuDe(title(input.type(),round));document.setNguoiTaoId(actor.userId());document.setTaoLuc(now);document.setCapNhatLuc(now);repo.them(document);
  var d=new TaiLieuNghiepVu();d.setVanBanId(document.getId());d.setDotXetId(round);d.setLanXetId(run);d.setPhamViId(r.getPhamViId());d.setLoaiTaiLieu(input.type());d.setLoaiPhamVi(input.scope().kind());d.setNhomPhamViId(selected);d.setNganhQuocGiaId(number(input.scope().nationalMajorId()));d.setChuongTrinhId(number(input.scope().programmeId()));d.setTrangThai("draft");d.setNguoiTaoId(actor.userId());d.setTaoLuc(now);d.setCapNhatLuc(now);d.setRequestId(request);d.setRequestHash(intent);if(council!=null)d.setPhienKetQuaId(council.id());repo.them(d);
  append(d,1,input.fileId(),actor.userId(),now);var after=doc(round,run,d.getId());event(actor,"document.created",d.getId(),round,null,after.body(),now,request);return new Created(after,false);
 }
 public View thay(long round,long run,long id,Thay input,String etag,HocBongAccess.Actor actor){
  permission(actor.userId(),QuyenHocBong.DECISION);repo.khoa(run);owned(round,run,id);var d=repo.khoaTaiLieu(id);var before=view(d);HocBongEtagGuard.match(before.etag(),etag);
  var latest=repo.moiNhat(d.getVanBanId());if(!"draft".equals(d.getTrangThai())||latest.getKhoaLuc()!=null)throw new HocBongFailure(409,"DOCUMENT_LOCKED");
  if(latest.getTepId()==input.fileId()){
   if(!metadataFiles().describe(input.fileId()).sha256().equals(input.sha256()))throw new HocBongFailure(409,"FILE_INTEGRITY_FAILED");return before;
  }
  if(latest.getSoPhienBan()==Integer.MAX_VALUE)throw new HocBongFailure(409,"DOCUMENT_VERSION_EXHAUSTED");
  var binding=bind.getIfAvailable();if(binding==null)throw new HocBongFailure(503,"DEPENDENCY_UNAVAILABLE");binding.requireBindableForDecision(actor,input.fileId(),input.sha256());
  var now=now();append(d,latest.getSoPhienBan()+1,input.fileId(),actor.userId(),now);repo.doi(id,d.getPhienBanKyThuat(),"draft",now);var after=doc(round,run,id);event(actor,"document.replaced",id,round,before.body(),after.body(),now,UUID.randomUUID());return after;
 }
 public View doc(long round,long run,long id){repo.docNhatQuan(run);return view(owned(round,run,id));}
 public Page<TaiLieu> danhSach(long round,long run,int[] page){repo.docNhatQuan(run);context(round,run);return new Page<>(repo.danhSach(round,run,page).stream().map(d->view(d).body()).toList(),page[0],page[1],repo.dem(round,run));}
 public Lenh lenh(long round,long run,UUID key,HocBongAccess.Actor actor){repo.docNhatQuan(run);var d=repo.lenh(actor.userId(),key).orElseThrow(()->new HocBongFailure(404,"NOT_FOUND"));owned(round,run,d.getId());return new Lenh(key.toString(),d.getId().toString());}
 public Page<Phien> lichSu(long round,long run,long id,int[] page){repo.docNhatQuan(run);var d=owned(round,run,id);return new Page<>(repo.cacPhien(d.getVanBanId(),page).stream().map(this::version).toList(),page[0],page[1],repo.demPhien(d.getVanBanId()));}
 public Phien phien(long round,long run,long id,int number){repo.docNhatQuan(run);var d=owned(round,run,id);return version(repo.phien(d.getVanBanId(),number));}
 @Override public Phien khoa(long round,long run,long id,long versionId,String sha256,String etag,HocBongAccess.Actor actor){
  permission(actor.userId(),QuyenHocBong.DECISION);repo.khoa(run);owned(round,run,id);var d=repo.khoaTaiLieu(id);var before=view(d);HocBongEtagGuard.match(before.etag(),etag);var latest=repo.moiNhat(d.getVanBanId());
  if(latest.getId()!=versionId)throw new HocBongFailure(409,"FILE_INTEGRITY_FAILED");
  // Match the bind order: document -> file -> version. Never lock the version before its file.
  var file=metadataFiles().forBinding(pbl6.ctsv.hocbong.files.TepHocBongService.SCOPE,latest.getTepId());
  if(!Objects.equals(file.file().sha256(),sha256))throw new HocBongFailure(409,"FILE_INTEGRITY_FAILED");
  if(!file.file().ready())throw new HocBongFailure(409,"FILE_NOT_READY");
  if("locked".equals(d.getTrangThai()))return version(latest);
  var now=now();repo.khoaPhien(versionId,actor.userId(),now);repo.doi(id,d.getPhienBanKyThuat(),"locked",now);var after=doc(round,run,id);event(actor,"document.locked",id,round,before.body(),after.body(),now,UUID.randomUUID());return after.body().version();
 }
 @Override public Map<Long,Boolean> canReadBatch(Set<Long> ids,HocBongAccess.Actor actor){
  var scopes=repo.documentScopes(ids);
  if(scopes.isEmpty())return Map.of();
  boolean permitted=authz.checkManagement(actor.userId(),FoundationAuthzPort.SubsystemCode.HOC_BONG,QuyenHocBong.READ).allowed();
  scopes.replaceAll((id,valid)->permitted&&valid);
  return scopes;
 }
 @Override public Optional<Boolean> canRead(long file,HocBongAccess.Actor actor){
  var refs=repo.thamChieuTep(file);if(refs.isEmpty())return Optional.empty();
  boolean permitted=authz.checkManagement(actor.userId(),FoundationAuthzPort.SubsystemCode.HOC_BONG,QuyenHocBong.READ).allowed();
  if(!permitted)return Optional.of(false);
  var source=files.getIfAvailable();if(source==null)return Optional.of(false);var info=source.describe(file);
  refs.forEach(d->repo.vanBan(d.getVanBanId()));return Optional.of(info.ready());
 }
 private View view(TaiLieuNghiepVu d){
  var body=new TaiLieu(d.getId().toString(),d.getDotXetId().toString(),d.getLanXetId().toString(),d.getLoaiTaiLieu(),scope(d),d.getTrangThai(),d.getNguoiTaoId().toString(),iso(d.getTaoLuc()),version(repo.moiNhat(d.getVanBanId())));
  byte[] revision=d.getPhienBanKyThuat();if(revision==null)throw new HocBongFailure(503,"DEPENDENCY_UNAVAILABLE");return new View(body,"\"hb-document-"+d.getId()+"-"+Base64.getUrlEncoder().withoutPadding().encodeToString(revision)+"\"");
 }
 private Phien version(PhienBanVanBanHocBong v){
  var f=metadataFiles().describeScoped(v.getTepId());
  if(!pbl6.ctsv.hocbong.files.TepHocBongService.SCOPE.equals(f.scope()))throw new HocBongFailure(409,"FILE_INTEGRITY_FAILED");
  if(!f.file().ready())throw new HocBongFailure(409,"FILE_NOT_READY");
  var info=f.file();var file=new TepHocBongAccess.Tep(""+info.id(),info.name(),"application/pdf",""+info.size(),info.sha256(),info.ready()?"ready":"unavailable");
  return new Phien(v.getId().toString(),v.getSoPhienBan(),file,v.getNguoiTaoId().toString(),iso(v.getTaoLuc()),v.getNguoiKhoaId()==null?null:v.getNguoiKhoaId().toString(),iso(v.getKhoaLuc()));
 }
 private Long selectedGroup(long scopeId,PhamVi selected){
  var groups=scopes.cacNhomPhamVi(scopeId);
  return switch(selected.kind()){
   case "round"->null;
   case "national-major"->{if(groups.stream().noneMatch(g->Objects.equals(g.getNationalMajorId(),number(selected.nationalMajorId()))))throw HocBongFailure.invalid("scope");yield null;}
   case "group","programme"->{var group=groups.stream().filter(g->g.getGroupId().equals(number(selected.groupId()))).findFirst().orElseThrow(()->HocBongFailure.invalid("scope"));
    if(selected.kind().equals("programme"))try{boolean found=false;for(var p:json.readTree(group.getProgrammesJson()))if(p.path("id").asText().equals(selected.programmeId()))found=true;if(!found)throw HocBongFailure.invalid("scope");}catch(com.fasterxml.jackson.core.JsonProcessingException e){throw new HocBongFailure(503,"DEPENDENCY_UNAVAILABLE");}
    yield group.getId();}
   default->throw HocBongFailure.invalid("scope");
  };
 }
 private PhamVi scope(TaiLieuNghiepVu d){NhomPhamVi group=d.getNhomPhamViId()==null?null:scopes.cacNhomPhamVi(d.getPhamViId()).stream().filter(g->g.getId().equals(d.getNhomPhamViId())).findFirst().orElseThrow(()->new HocBongFailure(503,"DEPENDENCY_UNAVAILABLE"));return new PhamVi(d.getLoaiPhamVi(),group==null?null:group.getGroupId().toString(),d.getNganhQuocGiaId()==null?null:d.getNganhQuocGiaId().toString(),d.getChuongTrinhId()==null?null:d.getChuongTrinhId().toString());}
 private void append(TaiLieuNghiepVu d,int number,long file,long actor,OffsetDateTime now){var v=new PhienBanVanBanHocBong();v.setVanBanId(d.getVanBanId());v.setSoPhienBan(number);v.setTieuDe(title(d.getLoaiTaiLieu(),d.getDotXetId()));v.setTepId(file);v.setThamChieu("hocbong:document:"+d.getId());v.setTrangThai("draft");v.setNguoiTaoId(actor);v.setTaoLuc(now);if(d.getPhienKetQuaId()!=null)v.setBamDuLieu(council(d.getDotXetId(),d.getLanXetId(),d.getPhienKetQuaId()).datasetHash());repo.them(v);}
 private PhienHoiDongAccess.CanCu council(long round,long run,long revision){var c=councils.getIfAvailable();if(c==null)throw new HocBongFailure(503,"DEPENDENCY_UNAVAILABLE");return c.canCu(round,run,revision);}
 private ManagedFiles metadataFiles(){var f=files.getIfAvailable();if(f==null)throw new HocBongFailure(503,"DEPENDENCY_UNAVAILABLE");return f;}
 private byte[] hash(Object body){try{return MessageDigest.getInstance("SHA-256").digest(json.writeValueAsBytes(body));}catch(Exception e){throw new IllegalStateException(e);}}
 private static Long number(String value){return value==null?null:Long.valueOf(value);}
 private static String title(String type,long round){return (type.equals("BIEN_BAN_HOI_DONG")?"Biên bản Hội đồng KKHT — Đợt ":"Danh sách kết quả KKHT — Đợt ")+round;}
 private static String iso(OffsetDateTime value){return value==null?null:value.toInstant().toString();}
 private OffsetDateTime now(){return OffsetDateTime.ofInstant(clock.instant(),ZoneOffset.UTC);}
 private void event(HocBongAccess.Actor actor,String action,long id,long round,Object before,Object after,OffsetDateTime at,UUID request){audit.ghi(new NhatKyHocBongWriter.SuKien(actor.userId(),actor.roleId(),"hb_tai_lieu_nghiep_vu",id,"kkht-round:"+round,action,before,after,at,request));}
}

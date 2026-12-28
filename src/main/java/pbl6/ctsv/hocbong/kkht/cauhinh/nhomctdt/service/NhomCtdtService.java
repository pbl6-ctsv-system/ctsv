package pbl6.ctsv.hocbong.kkht.cauhinh.nhomctdt.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.*;
import java.util.*;
import pbl6.ctsv.foundation.api.*;
import pbl6.ctsv.hocbong.access.HocBongAccess;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.cauhinh.nhomctdt.dto.NhomCtdtDtos.*;
import pbl6.ctsv.hocbong.kkht.cauhinh.nhomctdt.entity.NhomCtdt;
import pbl6.ctsv.hocbong.kkht.cauhinh.nhomctdt.repository.NhomCtdtRepository;
import pbl6.ctsv.hocbong.kkht.cauhinh.nhomctdt.validation.NhomCtdtValidator;
import pbl6.ctsv.hocbong.kkht.phamvi.dto.PhamViNhomDtos.ChuongTrinh;
import pbl6.ctsv.hocbong.nhatky.NhatKyHocBongWriter;
import pbl6.ctsv.hocbong.validation.HocBongEtagGuard;

/** Caller owns the transaction. Changing membership never silently edits scopes or recalculates funds. */
public final class NhomCtdtService {
 private final NhomCtdtRepository repo;private final NhomCtdtDanhMucSource source;private final AcademicSemesterSource semesters;
 private final ObjectMapper json;private final NhatKyHocBongWriter audit;private final Clock clock;
 public NhomCtdtService(NhomCtdtRepository repo,NhomCtdtDanhMucSource source,AcademicSemesterSource semesters,ObjectMapper json,NhatKyHocBongWriter audit,Clock clock){this.repo=repo;this.source=source;this.semesters=semesters;this.json=json;this.audit=audit;this.clock=clock;}
 private record Context(NhomCtdtDanhMucSource.DanhMuc data,List<NhomCtdt> rows,List<pbl6.ctsv.hocbong.kkht.cauhinh.nhomctdt.entity.ThanhVienNhomCtdt> members,String revision){}
 private Context context(){
  repo.khoa(false);var data=source.doc();var rows=repo.tatCa();var members=repo.thanhVien();
  return new Context(data,rows,members,hash(Arrays.asList("hocbong:configured-groups:catalogue:2",data.revision(),rows.stream().map(r->Arrays.asList(r.getId(),r.getPhienBan())).toList(),members.stream().map(m->List.of(m.getNhomId(),m.getChuongTrinhId())).toList())));
 }
 public Nguon nguon(Long cohort,Long faculty,Long programmeId,Long own){
  var c=context();Integer year=cohort==null?null:c.data().cohorts().stream().filter(k->k.id()==cohort).findFirst().map(k->NhomCtdtValidator.nam(k.year())).orElse(null);
  var owners=new HashMap<Long,NhomCtdt>();
  var active=new HashMap<Long,NhomCtdt>();
  for(var row:c.rows())if(!row.isDaXoa())active.put(row.getId(),row);
  for(var member:c.members()){
   var owner=active.get(member.getNhomId());
   if(owner!=null)owners.put(member.getChuongTrinhId(),owner);
  }
  var choices=new ArrayList<LuaChon>();
  if(cohort!=null&&faculty!=null&&year!=null){
   for(var p:c.data().programmes()){
    if(!Objects.equals(p.facultyId(),faculty)||!Objects.equals(NhomCtdtValidator.namBatDau(p.year()),year)||programmeId!=null&&p.id()!=programmeId)continue;
    var owner=owners.get(p.id());boolean valid=p.facultyPresent()&&NhomCtdtValidator.hopLe(p,year)&&c.data().faculties().stream().anyMatch(f->f.id()==faculty);
    boolean mine=owner==null||Objects.equals(owner.getId(),own);
    choices.add(new LuaChon(programme(p),owner==null?null:owner.getId().toString(),owner==null?null:owner.getTen(),valid&&mine,!valid?"SCOPE_SOURCE_UNAVAILABLE":!mine?"PROGRAMME_ALREADY_GROUPED":null));
   }
  }
  if(own!=null)c.rows().stream().filter(g->Objects.equals(g.getId(),own)&&Objects.equals(g.getKhoaHocId(),cohort)).findFirst().ifPresent(g->{
   for(var m:c.members())if(m.getNhomId()==own&&choices.stream().noneMatch(p->p.programme().id().equals(""+m.getChuongTrinhId()))){
    var p=c.data().programmes().stream().filter(v->v.id()==m.getChuongTrinhId()).findFirst().map(NhomCtdtService::programme).orElseGet(()->new ChuongTrinh(""+m.getChuongTrinhId(),null,null,null,null,null));
    choices.add(new LuaChon(p,""+own,g.getTen(),false,"SCOPE_SOURCE_UNAVAILABLE"));
   }
  });
  choices.sort(Comparator.comparingLong(p->Long.parseLong(p.programme().id())));
  return new Nguon(c.revision(),c.data().cohorts().stream().map(k->new KhoaHoc(""+k.id(),k.code(),k.year())).toList(),c.data().faculties().stream().map(k->new Khoa(""+k.id(),k.code(),k.name())).toList(),
   c.data().majors().stream().map(n->new Nganh(""+n.id(),n.code(),n.name(),null,null,null,n.present())).toList(),choices);
 }
 public Trang danhSach(Long cohort,Long faculty,Long programmeId,String query,int[] page){
  return page(cohort,faculty,programmeId,query,page,false).value();
 }
 public record CatalogPage(String revision,Trang value){}
 public CatalogPage page(Long cohort,Long faculty,Long programmeId,String query,int[] page,boolean scope){
  return page(cohort,faculty,programmeId,query,page,scope,null);
 }
 public CatalogPage page(Long cohort,Long faculty,Long programmeId,String query,int[] page,boolean scope,List<Long> requested){
  repo.khoa(false);
  var data=scope&&query!=null?source.doc():null;
  String matches=null;
  if(scope&&query!=null){
   var refs=new ArrayList<List<Object>>();
   String term=query.toLowerCase(Locale.ROOT);
   java.util.function.Predicate<String> match=s->s!=null&&s.toLowerCase(Locale.ROOT).contains(term);
   for(var c:data.cohorts())if(match.test(c.code()))refs.add(List.of("c",c.id()));
   for(var f:data.faculties())if(match.test(f.name()))refs.add(List.of("f",f.id()));
   for(var p:data.programmes())if(match.test(p.code())||match.test(p.name()))refs.add(List.of("p",p.id()));
   if(!refs.isEmpty())matches=encode(refs);
  }
  var slice=repo.page(cohort,faculty,programmeId,query,matches,page,requested==null?null:encode(requested));
  var ids=slice.rows().stream().map(NhomCtdt::getId).toList();
  var members=repo.members(ids);
  if(data==null)data=source.labels(slice.rows().stream().map(NhomCtdt::getKhoaHocId).distinct().toList(),
    slice.rows().stream().map(NhomCtdt::getFacultyId).filter(Objects::nonNull).distinct().toList(),
    slice.rows().stream().map(NhomCtdt::getNganhQuocGiaId).filter(Objects::nonNull).distinct().toList(),
    members.stream().map(m->m.getChuongTrinhId()).toList());
  var context=new Context(data,slice.rows(),members,scope?scopeRevision():null);
  return new CatalogPage(context.revision(),new Trang(details(context,!scope),page[0],page[1],slice.total()));
 }
 private String scopeRevision(){
  return hash(List.of("scope:groups:3",source.scopeStamp(),repo.scopeStamp()));
 }
 public record DanhMuc(String revision,List<ChiTiet> groups){}
 public DanhMuc danhMuc(){
  repo.khoa(false);
  var data=source.doc();
  var c=new Context(data,repo.tatCa(),repo.thanhVien(),scopeRevision());
  return new DanhMuc(c.revision(),details(c,false));
 }
 private List<ChiTiet> details(Context c,boolean opening){
  if(c.rows().isEmpty())return List.of();
  var balances=opening?repo.balances(encode(c.rows().stream().map(NhomCtdt::getId).toList())):Map.<Long,SoDu>of();
  var byGroup=new HashMap<Long,List<Long>>();
  for(var m:c.members())byGroup.computeIfAbsent(m.getNhomId(),ignored->new ArrayList<>()).add(m.getChuongTrinhId());
  var byId=programmes(c);
  return c.rows().stream().map(r->detail(r,c,byGroup.getOrDefault(r.getId(),List.of()),balances.get(r.getId()),byId)).toList();
 }
 private static Map<Long,ChuongTrinh> programmes(Context c){
  var map=new HashMap<Long,ChuongTrinh>();
  for(var p:c.data().programmes())map.put(p.id(),programme(p));
  return map;
 }
 public List<ChiTiet> tatCa(){return danhMuc().groups();}
 public View doc(long id){var c=context();return view(repo.doc(id),c);}
 public Lenh lenh(long actor,UUID key){repo.khoa(false);var row=repo.lenh(actor,key).orElseThrow(()->new HocBongFailure(404,"NOT_FOUND"));return new Lenh(key.toString(),row.getId().toString());}
 public Created tao(NhomCtdtValidator.Tao cmd,UUID request,HocBongAccess.Actor actor){
  repo.khoa(true);String intent=hash(List.of("hocbong:configured-group:create:2",actor.userId(),cmd));var prior=repo.lenh(actor.userId(),request);
  if(prior.isPresent()){sameIntent(intent,prior.get());return new Created(doc(prior.get().getId()),true);}
  var c=context();if(!cmd.catalogRevision().equals(c.revision()))throw stale();
  NhomCtdtValidator.chon(c.data(),cmd.cohortId(),cmd.facultyId(),cmd.programmeIds());owners(c,cmd.programmeIds(),null);
  var term=semesters.findById(cmd.semesterId()).filter(t->t.present()&&t.code()!=null&&t.code().matches("[0-9]{2}(10|20|21)")).orElseThrow(NhomCtdtService::stale);
  var now=now();var row=new NhomCtdt(cmd.name(),cmd.cohortId(),cmd.facultyId(),actor.userId(),request,intent,now);
  repo.them(row,cmd.programmeIds(),term.id(),cmd.openingBalance(),encode(Map.of("kind","GROUP_CREATION","requestId",request,"actorId",""+actor.userId(),"at",now.toString())));
  var after=doc(row.getId());ghi(actor,row.getId(),"group.created",null,after.body(),request,now);return new Created(after,false);
 }
 /** Existing create:1 receipts remain replayable; this lane cannot create another group. */
 public Created replayLegacy(NhomCtdtValidator.LegacyTao cmd,UUID request,HocBongAccess.Actor actor){
  repo.khoa(true);var prior=repo.lenh(actor.userId(),request).orElseThrow(()->new HocBongFailure(409,"CONTRACT_UPGRADE_REQUIRED"));
  sameIntent(hash(List.of("hocbong:configured-group:create:1",actor.userId(),cmd)),prior);
  return new Created(doc(prior.getId()),true);
 }
 public View sua(long id,NhomCtdtValidator.Sua cmd,String tag,HocBongAccess.Actor actor){
  repo.khoa(true);var row=repo.khoaNhom(id);var c=context();var before=view(row,c);HocBongEtagGuard.match(before.etag(),tag);editable(row);
  if(!cmd.catalogRevision().equals(c.revision()))throw stale();
  Long faculty=cmd.facultyId()==null?row.getFacultyId():cmd.facultyId();
  if(faculty==null||row.getFacultyId()!=null&&!Objects.equals(row.getFacultyId(),faculty))throw stale();
  NhomCtdtValidator.chon(c.data(),row.getKhoaHocId(),faculty,cmd.programmeIds());owners(c,cmd.programmeIds(),id);
  if(repo.thanhVien(id).equals(cmd.programmeIds())&&Objects.equals(row.getFacultyId(),faculty))return before;
  var now=now();repo.sua(row,cmd.programmeIds(),false,faculty,now);var after=doc(id);
  ghi(actor,id,"group.members-updated",before.body(),after.body(),UUID.randomUUID(),now);return after;
 }
 public View xoa(long id,String tag,HocBongAccess.Actor actor){
  repo.khoa(true);var row=repo.khoaNhom(id);var before=doc(id);HocBongEtagGuard.match(before.etag(),tag);editable(row);
  var now=now();repo.sua(row,List.of(),true,null,now);var after=doc(id);ghi(actor,id,"group.deleted",before.body(),after.body(),UUID.randomUUID(),now);return after;
 }
 private static void owners(Context c,List<Long> ids,Long own){
  if(c.members().stream().anyMatch(m->ids.contains(m.getChuongTrinhId())&&!Objects.equals(own,m.getNhomId())))throw new HocBongFailure(409,"PROGRAMME_ALREADY_GROUPED");
 }
 private ChiTiet detail(NhomCtdt r,Context c,List<Long> ids,SoDu balance,Map<Long,ChuongTrinh> byId){
  var cohort=c.data().cohorts().stream().filter(k->k.id()==r.getKhoaHocId()).findFirst().orElse(null);
  var faculty=c.data().faculties().stream().filter(k->Objects.equals(k.id(),r.getFacultyId())).findFirst().orElse(null);
  // National-major labels are retained solely for legacy rows; they never choose or validate the faculty.
  var major=c.data().majors().stream().filter(n->Objects.equals(n.id(),r.getNganhQuocGiaId())).findFirst().orElse(null);
  var programmes=ids.stream().map(id->byId.getOrDefault(id,new ChuongTrinh(""+id,null,null,null,null,null))).toList();
  String reason=r.isDaXoa()?"GROUP_DELETED":r.getKhoaThanhVienLuc()!=null?"GROUP_MEMBERSHIP_LOCKED":null;
  return new ChiTiet(r.getId().toString(),r.getTen(),""+r.getKhoaHocId(),cohort==null?null:cohort.code(),cohort==null?null:NhomCtdtValidator.nam(cohort.year()),
   string(r.getFacultyId()),faculty==null?null:faculty.code(),faculty==null?null:faculty.name(),
   string(r.getNganhQuocGiaId()),major==null?null:major.code(),major==null?null:major.name(),r.getPhienThanhVien(),r.isDaXoa(),reason==null,reason,valid(c,r,ids),programmes,balance);
 }
 private boolean valid(Context c,NhomCtdt row,List<Long> ids){
  if(row.isDaXoa()||row.getFacultyId()==null)return false;
  try{NhomCtdtValidator.chon(c.data(),row.getKhoaHocId(),row.getFacultyId(),ids);return true;}
  catch(HocBongFailure e){if(e.status()==409)return false;throw e;}
 }
 private View view(NhomCtdt row,Context c){var detail=detail(row,c,c.members().stream().filter(m->m.getNhomId()==row.getId()).map(m->m.getChuongTrinhId()).toList(),repo.soDu(row.getId()),programmes(c));return new View(detail,"\"" +hash(Arrays.asList("hocbong:configured-group:view:2",row.getPhienBan(),detail))+"\"");}
 private static ChuongTrinh programme(NhomCtdtDanhMucSource.ChuongTrinh p){return new ChuongTrinh(""+p.id(),p.code(),p.name(),p.type(),string(p.startSemesterId()),p.startSemesterCode());}
 private static String string(Long id){return id==null?null:id.toString();}
 private static void editable(NhomCtdt row){if(row.isDaXoa())throw new HocBongFailure(409,"GROUP_DELETED");if(row.getKhoaThanhVienLuc()!=null||row.getPhienThanhVien()==Integer.MAX_VALUE)throw new HocBongFailure(409,"GROUP_MEMBERSHIP_LOCKED");}
 private static void sameIntent(String hash,NhomCtdt row){if(!java.security.MessageDigest.isEqual(hash.getBytes(java.nio.charset.StandardCharsets.US_ASCII),row.getRequestHash().getBytes(java.nio.charset.StandardCharsets.US_ASCII)))throw new HocBongFailure(409,"IDEMPOTENCY_KEY_REUSED");}
 private void ghi(HocBongAccess.Actor actor,long id,String action,Object before,Object after,UUID key,OffsetDateTime now){audit.ghi(new NhatKyHocBongWriter.SuKien(actor.userId(),actor.roleId(),"hb_nhom_ctdt",id,"HOC_BONG",action,before,after,now,key));}
 private OffsetDateTime now(){return OffsetDateTime.ofInstant(clock.instant(),ZoneOffset.UTC);}
 private String hash(Object value){try{return Base64.getUrlEncoder().withoutPadding().encodeToString(java.security.MessageDigest.getInstance("SHA-256").digest(json.writeValueAsBytes(value)));}catch(Exception e){throw new IllegalStateException(e);}}
 private String encode(Object value){try{return json.writeValueAsString(value);}catch(Exception e){throw new IllegalStateException(e);}}
 private static HocBongFailure stale(){return new HocBongFailure(409,"SCOPE_SOURCE_CHANGED");}
}

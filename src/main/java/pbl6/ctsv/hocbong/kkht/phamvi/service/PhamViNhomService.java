package pbl6.ctsv.hocbong.kkht.phamvi.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.security.MessageDigest;
import java.time.OffsetDateTime;
import java.util.*;
import pbl6.ctsv.hocbong.access.HocBongAccess;
import pbl6.ctsv.hocbong.api.KetQuaXetHoanTatAccess;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.hocky.service.HocKyHeThongService;
import pbl6.ctsv.hocbong.kkht.cauhinh.nhomctdt.service.NhomCtdtService;
import pbl6.ctsv.hocbong.kkht.cauhinh.nhomctdt.dto.NhomCtdtDtos.ChiTiet;
import pbl6.ctsv.hocbong.kkht.phamvi.dto.PhamViNhomDtos.*;
import pbl6.ctsv.hocbong.kkht.phamvi.entity.*;
import pbl6.ctsv.hocbong.kkht.phamvi.repository.PhamViRepository;
import pbl6.ctsv.hocbong.kkht.phamvi.validation.PhamViNhomValidator.*;
import pbl6.ctsv.hocbong.kkht.phamvi.validation.PhamViValidator;

/** No inferred groups: current membership is read under the configuration fence; writes also save immutable JSON. */
public final class PhamViNhomService {
 public record DanhMuc(String revision,List<LuaChon> items){public DanhMuc{items=List.copyOf(items);}}
 public record DaChon(String revision,List<Nhom> groups){public DaChon{groups=List.copyOf(groups);}}
 private final NhomCtdtService config;private final HocKyHeThongService hocKy;private final KetQuaXetHoanTatAccess completed;
 private final ObjectMapper json;private final PhamViRepository repo;
 public PhamViNhomService(NhomCtdtService config,HocKyHeThongService hocKy,KetQuaXetHoanTatAccess completed,ObjectMapper json,PhamViRepository repo){this.config=config;this.hocKy=hocKy;this.completed=completed;this.json=json;this.repo=repo;}
 public DanhMuc khaDung(long period,Long currentRound){
  var term=hocKy.doc(period);if(!term.selectable())throw new HocBongFailure(409,term.unavailableReason());
  var taken=completed.cacChuongTrinhDaXetHocKyFoundationNgoaiDot(period,currentRound);var data=config.danhMuc();
  var items=data.groups().stream().filter(g->!g.deleted()).map(g->{var value=group(g,g.membershipRevision());String reason=null;
   if(!g.sourceAvailable()||g.programmes().isEmpty()||g.admissionYear()==null||g.facultyId()==null||g.programmes().stream().anyMatch(p->p.startSemesterCode()==null||p.startSemesterCode().compareTo(term.code())>0))reason="SCOPE_SOURCE_UNAVAILABLE";
   else if(g.programmes().stream().anyMatch(p->taken.contains(Long.parseLong(p.id()))))reason="SCOPE_GROUP_UNAVAILABLE";
   return new LuaChon(value,reason==null,reason);}).toList();
  return new DanhMuc(hash(List.of("hocbong:configured-scope-catalogue:2",data.revision(),term.code(),items)),items);
 }
 public Catalog catalog(long period,Long cohort,Long faculty,Long programmeId,String query,int[] page,Long currentRound){
  var data=khaDung(period,currentRound);String q=query==null?null:query.toLowerCase(Locale.ROOT);
  var values=data.items().stream().filter(i->cohort==null||i.group().cohortId().equals(""+cohort)).filter(i->faculty==null||Objects.equals(i.group().facultyId(),""+faculty))
   .filter(i->programmeId==null||i.group().programmes().stream().anyMatch(p->p.id().equals(""+programmeId))).filter(i->q==null||match(i.group().groupName(),q)||match(i.group().cohortCode(),q)||match(i.group().facultyName(),q)||i.group().programmes().stream().anyMatch(p->match(p.code(),q)||match(p.name(),q))).toList();
  int first=Math.min(values.size(),page[0]*page[1]);return new Catalog(data.revision(),values.subList(first,Math.min(values.size(),first+page[1])),page[0],page[1],values.size());
 }
 public DaChon xacDinh(long period,String revision,Selection selection,Long currentRound){
  var data=khaDung(period,currentRound);if(!data.revision().equals(revision))throw new HocBongFailure(409,"SCOPE_SOURCE_CHANGED");
  if(selection.groups().isEmpty())throw new HocBongFailure(409,"SCOPE_EMPTY");var seen=new HashSet<String>();var groups=new ArrayList<Nhom>();
  for(var key:selection.groups().stream().sorted(Comparator.comparingLong(Key::groupId)).toList()){
   var item=data.items().stream().filter(i->i.group().groupId().equals(""+key.groupId())).findFirst().orElseThrow(()->new HocBongFailure(409,"SCOPE_GROUP_UNAVAILABLE"));
   if(!item.selectable()||item.group().membershipRevision()!=key.membershipRevision()||!seen.add(item.group().groupId()))throw new HocBongFailure(409,"SCOPE_SOURCE_CHANGED");groups.add(item.group());
  }
  var ids=new HashSet<String>();for(var g:groups)for(var p:g.programmes())if(!ids.add(p.id()))throw new HocBongFailure(409,"SCOPE_SOURCE_CHANGED");
  if(ids.size()>PhamViValidator.LIMIT)throw HocBongFailure.invalid("scope");return new DaChon(revision,groups);
 }
 public long luu(long round,int revision,DaChon selected,HocBongAccess.Actor actor,OffsetDateTime now){
  var header=new PhienPhamViDotXet();header.setDotXetId(round);header.setRevision(revision);header.setMode("groups");header.setCatalogRevision(selected.revision());header.setMembershipRevision(fingerprint(selected.groups()));header.setCreatedBy(actor.userId());header.setCreatedAt(now);repo.persist(header);
  for(var g:selected.groups()){
   var row=new NhomPhamVi();row.setPhamViId(header.getId());row.setGroupId(Long.valueOf(g.groupId()));row.setGroupName(g.groupName());row.setMembershipRevision(g.membershipRevision());
   row.setCohortId(Long.valueOf(g.cohortId()));row.setCohortCode(g.cohortCode());row.setNationalMajorId(g.nationalMajorId()==null?null:Long.valueOf(g.nationalMajorId()));row.setFacultyId(Long.valueOf(g.facultyId()));row.setFacultyCode(g.facultyCode());row.setFacultyName(g.facultyName());row.setNationalMajorCode(g.nationalMajorCode());row.setNationalMajorName(g.nationalMajorName());row.setAdmissionYear(g.admissionYear());
   try{row.setProgrammesJson(json.writeValueAsString(g.programmes()));}catch(java.io.IOException e){throw new IllegalStateException(e);}repo.persist(row);
  }return header.getId();
 }
 public PhamVi doc(long id){
  var header=repo.phamVi(id);var current=config.danhMuc().groups();
  var groups=repo.cacNhomPhamVi(id).stream().map(p->{var g=current.stream().filter(c->c.id().equals(""+p.getGroupId())).findFirst().orElseThrow(()->new HocBongFailure(503,"DEPENDENCY_UNAVAILABLE"));return group(g,p.getMembershipRevision());}).toList();
  return new PhamVi(""+id,header.getRevision(),"groups",header.getCatalogRevision(),header.getMembershipRevision(),groups);
 }
 private Nhom group(ChiTiet g,int selected){return new pbl6.ctsv.hocbong.kkht.phamvi.mapper.NhomDanhMucMapper().map(g,selected);}
 private String fingerprint(List<Nhom> groups){return hash(groups.stream().map(g->List.of(g.groupId(),g.membershipRevision(),g.programmes())).toList());}
 private String hash(Object value){try{return Base64.getUrlEncoder().withoutPadding().encodeToString(MessageDigest.getInstance("SHA-256").digest(json.writeValueAsBytes(value)));}catch(Exception e){throw new IllegalStateException(e);}}
 private static boolean match(String value,String q){return value!=null&&value.toLowerCase(Locale.ROOT).contains(q);}
}

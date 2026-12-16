package pbl6.ctsv.shcn.xemlich.service;

import java.util.*;
import java.util.function.*;
import org.springframework.transaction.*;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.FoundationAccess;
import pbl6.ctsv.shcn.lichhop.repository.LichHopRepository;
import pbl6.ctsv.shcn.shared.access.ShcnParticipantRolePort;
import pbl6.ctsv.shcn.xemlich.dto.XemLichDtos.*;
import pbl6.ctsv.shcn.xemlich.exception.XemLichFailure;
import pbl6.ctsv.shcn.xemlich.repository.XemLichRepository;
import static pbl6.ctsv.shcn.xemlich.dto.XemLichDtos.*;

public final class XemLichService {
 private final TransactionTemplate tx;private final FoundationAccess access;private final ShcnParticipantRolePort roles;private final XemLichRepository repo;private final LichHopRepository schedules;
 public XemLichService(PlatformTransactionManager manager,FoundationAccess access,ShcnParticipantRolePort roles,XemLichRepository repo,LichHopRepository schedules){tx=new TransactionTemplate(manager);tx.setIsolationLevel(TransactionDefinition.ISOLATION_SERIALIZABLE);tx.setReadOnly(true);this.access=access;this.roles=roles;this.repo=repo;this.schedules=schedules;}
 private record Actor(FoundationAccess.Identity identity,Grants grants){boolean student(){return identity.studentId()!=null;}boolean canRead(){return student()||grants.has(READ_OWN);}}
 private <T>T execute(AuthAccess.Principal principal,boolean requireSchedule,Function<Actor,T> action){return tx.execute(status->{var who=access.identify(principal,true);var actor=new Actor(who,repo.permissions(who));if(requireSchedule&&!actor.canRead())throw new XemLichFailure(403,"FORBIDDEN");return action.apply(actor);});}
 private Optional<ShcnParticipantRolePort.StaffIdentity> staff(Actor actor){var result=roles.resolveStaffIdentity(actor.identity().userId());if(result.isPresent()&&(result.get().userId()!=actor.identity().userId()||result.get().maCb()==null||result.get().maCb().isBlank()))throw XemLichFailure.unavailable();return result;}
 public Page list(AuthAccess.Principal principal,Supplier<Query> input){return execute(principal,true,actor->{
  var query=input.get();if(actor.student()&&query.cheDo()!=Mode.TAT_CA)return empty(query,null);
  Scope scope;long source;
  if(actor.student()){
   source=repo.source();var classes=new LinkedHashMap<String,ShcnParticipantRolePort.StudentClassIdentity>();
   for(String semester:repo.semesters(source,query))roles.resolveStudentClass(actor.identity().userId(),semester).ifPresent(s->{
    if(s.userId()!=actor.identity().userId()||s.studentId()!=actor.identity().studentId()||s.maLop()==null||s.maLop().isBlank())throw XemLichFailure.unavailable();classes.put(semester,s);
   });scope=new Scope(true,null,Set.of(),classes,false);
  }else{
   var who=staff(actor);if(who.isEmpty())return empty(query,"Tài khoản chưa liên kết hồ sơ cán bộ");
   source=repo.source();String code=who.get().maCb();scope=new Scope(false,code,roles.resolveCurrentActiveHomeroomClasses(code),Map.of(),actor.grants().has(SIGN));
  }
  var page=repo.page(source,scope,query);if(page.rows().isEmpty())return new Page(List.of(),query.page(),query.size(),page.total(),null);
  if(page.rows().size()>query.size()||page.rows().stream().anyMatch(r->!scope.visible(r,query.cheDo())))throw XemLichFailure.unavailable();
  var ids=page.rows().stream().map(Stored::id).toList();if(new HashSet<>(ids).size()!=ids.size())throw XemLichFailure.unavailable();
  var hydrated=new HashMap<Long,LichHopRepository.Row>();for(var row:schedules.publishedRows(ids,source))if(hydrated.putIfAbsent(row.id(),row)!=null)throw XemLichFailure.unavailable();
  if(hydrated.size()!=ids.size()||!hydrated.keySet().equals(new HashSet<>(ids)))throw XemLichFailure.unavailable();
  var items=page.rows().stream().map(r->item(r,hydrated.get(r.id()),scope)).toList();return new Page(items,query.page(),query.size(),page.total(),null);
 });}
 private static Page empty(Query query,String message){return new Page(List.of(),query.page(),query.size(),0,message);}
 private static String label(String name,String code){return name==null||name.isBlank()?code:name;}
 private static Item item(Stored root,LichHopRepository.Row row,Scope scope){
  if(root.dotId()!=row.roundId()||!root.classroom().equals(row.classCode())||!root.teacher().equals(row.teacher()))throw XemLichFailure.unavailable();
  String kind=scope.kind(row.classCode(),row.teacher());boolean handover=Mode.HO_SO_BAN_GIAO.name().equals(kind);
  boolean sign=!scope.student()&&!handover&&Objects.equals(scope.teacher(),row.teacher())&&scope.canSign()&&"CHO_GVCN_KY".equals(root.minutesState())&&(root.signer()==null||root.signer().equals(scope.teacher()));
  boolean president=scope.student()&&scope.students().get(root.semester()).laLopTruong();boolean online="ONLINE".equals(row.mode());
  return new Item(Long.toString(row.id()),Long.toString(root.dotId()),root.title(),root.semester(),root.semesterName(),root.year(),root.state(),row.classCode(),label(row.className(),row.classCode()),row.faculty(),label(row.facultyName(),row.faculty()),row.teacher(),label(row.teacherName(),row.teacher()),row.mode(),row.date(),row.first(),row.last(),online?null:row.room(),online?"Trực tuyến / Ms Teams":row.room(),root.template(),president,kind,handover,sign,root.minutesId()==null?null:Long.toString(root.minutesId()),root.minutesState());
 }
 public Quyen permissions(AuthAccess.Principal principal,Runnable validation){return execute(principal,false,actor->{
  validation.run();var g=actor.grants();long user=actor.identity().userId();boolean lecturer=g.has(READ_OWN);
  boolean staff=lecturer&&staff(actor).isPresent();boolean minutes=actor.student()&&g.president()&&g.global().contains(MINUTES)||staff&&g.has(MINUTES);
  if(!minutes&&g.faculty().contains(MINUTES))minutes=!repo.secretaryMinutesScopes(actor.identity()).isEmpty();
  boolean reports=g.global().contains(REPORTS)||g.faculty().contains(REPORTS)&&!roles.resolveFacultyRoleScopes(user,REPORTS).isEmpty();
  String role=actor.student()?g.president()?"LOP_TRUONG":"SINH_VIEN":lecturer?"GVCN":null;
  return new Quyen(actor.canRead(),minutes,reports,g.global().contains(RECOMMENDATIONS),role);
 });}
}

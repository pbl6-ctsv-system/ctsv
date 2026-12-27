package pbl6.ctsv.hocbong.sponsorship.publication;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.*;
import java.util.*;
import java.util.function.Supplier;
import org.springframework.beans.factory.ObjectProvider;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.*;
import pbl6.ctsv.hocbong.access.HocBongAccess;
import pbl6.ctsv.hocbong.access.HocBongAccess.Actor;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.nhatky.NhatKyHocBongWriter;
import pbl6.ctsv.hocbong.sponsorship.application.ApplicationService;
import pbl6.ctsv.hocbong.sponsorship.award.AwardRules;
import pbl6.ctsv.hocbong.validation.HocBongEtagGuard;
import pbl6.ctsv.shared.files.ManagedFiles;
import static pbl6.ctsv.hocbong.sponsorship.publication.PublicationDtos.*;

public class PublicationService {
 private final PublicationRepository repo;private final FoundationRoleAccess roles;private final FoundationAuthzPort authz;
 private final ApplicationService applications;private final NhatKyHocBongWriter audit;private final ObjectMapper json;private final Clock clock;
 private final HocBongAccess access;private final AuthAccess auth;private final ObjectProvider<ManagedFiles> storage;
 public PublicationService(PublicationRepository repo,FoundationRoleAccess roles,FoundationAuthzPort authz,ApplicationService applications,NhatKyHocBongWriter audit,ObjectMapper json,Clock clock,HocBongAccess access,AuthAccess auth,ObjectProvider<ManagedFiles> storage){this.repo=repo;this.roles=roles;this.authz=authz;this.applications=applications;this.audit=audit;this.json=json;this.clock=clock;this.access=access;this.auth=auth;this.storage=storage;}
 public long requireManagement(Actor a){return roles.findActiveGlobalRole(a.userId(),"HOC_BONG","cv_ctsv").orElseThrow(()->new HocBongFailure(403,"FORBIDDEN")).roleId();}
 public void requireStudent(Actor a){applications.require(a,false);}
 private boolean publishPermission(Actor a){return authz.checkManagement(a.userId(),FoundationAuthzPort.SubsystemCode.HOC_BONG,PUBLISH).allowed();}
 private String hash(Object value){try{return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(json.writeValueAsBytes(value)));}catch(Exception e){throw new IllegalStateException(e);}}
 private String tag(PublicationRepository.Source s,Publication p){return "\"hbtt-publication-"+hash(List.of(s.notice(),s.revision()==null?"":s.revision(),s.version(),s.confirmed(),s.minutes(),s.signed(),s.request()==null?"":s.request(),s.file()==null?"":s.file(),p==null?"":p.id()))+"\"";}
 public Status status(long notice,Actor a){requireManagement(a);repo.readFence(notice);var s=repo.source(notice);var p=repo.byNotice(notice);return new Status(""+notice,s.revision()==null?null:s.revision().toString(),s.title(),s.year(),s.minutes(),s.signed(),p==null&&s.confirmed()&&s.minutes()&&s.signed()&&s.creator()==a.userId()&&publishPermission(a),p,tag(s,p));}
 public Written publish(long notice,UUID key,String etag,Actor a){
  long role=requireManagement(a);if(!publishPermission(a))throw new HocBongFailure(403,"FORBIDDEN");
  repo.commandFence(a.userId(),key);String digest=hash(List.of("HBTT_PUBLICATION",notice,etag==null?"":etag));
  var old=repo.receipt(a.userId(),key);if(old!=null){if(old.notice()!=notice||!Objects.equals(old.hash(),digest))throw new HocBongFailure(409,"KEY_REUSED");return new Written(repo.byNotice(notice),true);}
  repo.noticeFence(notice);var s=repo.source(notice);if(s.creator()!=a.userId())throw new HocBongFailure(403,"FORBIDDEN");
  if(repo.byNotice(notice)!=null)throw new HocBongFailure(409,"ALREADY_PUBLISHED");HocBongEtagGuard.match(tag(s,null),etag);
  if(!s.confirmed()||!s.minutes()||!s.signed()||s.file()==null||s.request()==null)throw new HocBongFailure(409,"SIGNING_NOT_READY");
  repo.ledgerFences(s.awards());var now=OffsetDateTime.now(clock).withOffsetSameInstant(ZoneOffset.UTC);now=now.withNano(now.getNano()/100*100);
  var publication=repo.insert(s,a.userId(),key,digest,now);
  audit.ghi(new NhatKyHocBongWriter.SuKien(a.userId(),role,"hbtt_publication",Long.valueOf(publication.id()),"HOC_BONG","tt-publication.published",null,publication,now,key));
  return new Written(publication,false);
 }
 public Publication lookup(UUID key,Actor a){requireManagement(a);var receipt=repo.receipt(a.userId(),key);if(receipt==null||receipt.notice()==0)throw new HocBongFailure(404,"NOT_FOUND");return repo.byNotice(receipt.notice());}
 public Report report(String year,Long notice,int page,int size,Actor a){return report(year,notice,null,page,size,a);}
 public Report report(String year,Long notice,String query,int page,int size,Actor a){requireManagement(a);return repo.report(AwardRules.yearFilter(year),notice,pbl6.ctsv.hocbong.web.HocBongListFilters.search(query),page,size);}
 public OwnPage own(int page,int size,Actor a){requireStudent(a);return repo.own(a.studentId(),page,size);}
 private Publication readable(long id,boolean management,Actor a){if(management){requireManagement(a);return repo.get(id);}requireStudent(a);return repo.ownPublication(id,a.studentId());}
 /** Storage read is outside SQL; re-identify and reauthorize after the network call. */
 public ManagedFiles.Pdf pdf(HocBongAccess.Caller caller,Supplier<Long> parse,boolean management){
  auth.requireCtsvAccess(caller.principal(),caller.principal().accountId());
  record Before(Actor actor,Publication publication){}
  var before=access.execute(caller,management?READ:null,a->{if(management)requireManagement(a);else requireStudent(a);return new Before(a,readable(parse.get(),management,a));});
  var files=storage.getIfAvailable();if(files==null)throw new HocBongFailure(503,"DEPENDENCY_UNAVAILABLE");
  var p=before.publication();var pdf=files.read(Long.parseLong(p.file().id()));
  auth.requireCtsvAccess(caller.principal(),caller.principal().accountId());
  access.execute(new HocBongAccess.Caller(caller.principal(),null),management?READ:null,a->{if(a.userId()!=before.actor().userId()||!Objects.equals(a.studentId(),before.actor().studentId()))throw new HocBongFailure(403,"FORBIDDEN");if(!p.equals(readable(Long.parseLong(p.id()),management,a))||!p.file().sha256().equals(pdf.sha256())||pdf.id()!=Long.parseLong(p.file().id()))throw new HocBongFailure(409,"FILE_INTEGRITY_FAILED");return null;});
  return pdf;
 }
}

package pbl6.ctsv.mghp.application;
import pbl6.ctsv.mghp.authz.MghpActors;

import com.fasterxml.jackson.databind.JsonNode;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.ZoneOffset;
import java.util.*;
import java.util.function.Function;
import org.springframework.stereotype.Service;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.FoundationAccess;
import static pbl6.ctsv.mghp.application.BackpayReads.*;
import static pbl6.ctsv.mghp.application.BackpayEntities.*;

@Service @ConditionalOnProperty(name="ctsv.mghp.applications.enabled",havingValue="true")
class BackpayService {
 final BackpayRepository repo;final BackpayReads reads;final MghpActors access;final TransactionTemplate tx;final Clock clock;final AuthAccess auth;
 BackpayService(BackpayRepository repo,BackpayReads reads,MghpActors access,PlatformTransactionManager manager,Clock clock,AuthAccess auth){this.repo=repo;this.reads=reads;this.access=access;this.tx=new TransactionTemplate(manager);this.clock=clock;this.auth=auth;}
 <T>T authorized(AuthAccess.Principal principal,Function<FoundationAccess.Identity,T> action){return tx.execute(s->action.apply(access.management(principal)));}
 Map<String,Object> rounds(AuthAccess.Principal p,String q,int page,int size){return authorized(p,a->{String where="""
  FROM dbo.mghp_dot_xet r JOIN dbo.hoc_ky h ON h.id=r.hoc_ky_id
  WHERE r.trang_thai=N'completed' AND EXISTS(SELECT 1 FROM dbo.mghp_quyet_dinh d JOIN dbo.mghp_phien_ban_qd v ON v.quyet_dinh_id=d.id JOIN dbo.mghp_cong_bo c ON c.phien_ban_qd_id=v.id WHERE d.dot_xet_id=r.id)
   AND (r.ten COLLATE Vietnamese_100_CI_AI LIKE ? ESCAPE '\\' OR r.ma_dot_xet LIKE ? ESCAPE '\\')
  """;var literal=BackpayRepository.literal(q);long total=repo.count("SELECT COUNT_BIG(*) "+where,literal,literal);var items=repo.rows("SELECT r.id,r.ma_dot_xet code,r.ten name,h.id semesterId,h.ma semesterCode,h.ten semesterName,h.nam_hoc_nguon academicYear "+where+" ORDER BY h.ngay_bat_dau DESC,r.id DESC OFFSET ? ROWS FETCH NEXT ? ROWS ONLY",literal,literal,(long)page*size,size).stream().map(reads::source).toList();return reads.page(items,page,size,total);});}
 Map<String,Object> suggestions(AuthAccess.Principal p,long roundId,String query,int page,int size){return authorized(p,a->{
  var round=repo.round(roundId);var candidates=new LinkedHashMap<Long,Map<String,Object>>();long scanned=0,missingTuition=0;
  // Scan scalar IDs in bounded batches; only the page's student DTOs are materialized.
  for(int offset=0;;offset+=256){var ids=repo.sourceIds(roundId,query,offset,256);if(ids.isEmpty())break;scanned+=ids.size();var facts=reads.fees.read(ids);var rates=repo.rates(ids);var claims=repo.claims(ids);
   var confirmed=new HashMap<Long,Map<String,Object>>();for(var row:repo.rows("SELECT sinh_vien_id studentId,lan_sua_doi revision,(SELECT COUNT_BIG(*) FROM dbo.mghp_truy_linh_ky k WHERE k.xac_nhan_id=x.id) periodCount FROM dbo.mghp_truy_linh_xac_nhan x WHERE dot_xet_id=? AND sinh_vien_id IN ("+BackpayRepository.marks(ids.size())+")",concat(roundId,ids)))confirmed.put(number(row.get("studentId")),row);
   for(long id:ids){if(facts.stream().noneMatch(f->f.studentId()==id))missingTuition++;var terms=reads.terms(round,id,facts,rates,claims);long count=terms.stream().filter(t->Boolean.TRUE.equals(t.get("eligible"))).count();if(count>0||confirmed.containsKey(id))candidates.put(id,values("candidateCount",count,"sourceWarnings",terms.stream().filter(t->"source_unverified".equals(t.get("reason"))).count(),"confirmation",confirmed.containsKey(id)?values("revision",confirmed.get(id).get("revision"),"periodCount",confirmed.get(id).get("periodCount")):null));}
   if(ids.size()<256)break;
  }
  List<Map<String,Object>> items=new ArrayList<>();if(!candidates.isEmpty()){
   // Database applies deterministic pagination after eligibility has been established through the public tuition port.
   var ids=repo.rows("SELECT CONVERT(bigint,[value]) id FROM OPENJSON(?) ORDER BY CONVERT(bigint,[value]) OFFSET ? ROWS FETCH NEXT ? ROWS ONLY",reads.write(candidates.keySet()),(long)page*size,size);
   for(var row:ids){long id=number(row.get("id"));var policies=repo.source(roundId,id).stream().map(reads::source).toList();var first=policies.getFirst();var m=values("studentId",Long.toString(id),"studentCode",first.get("studentCode"),"fullName",first.get("fullName"),"classCode",first.get("classCode"),"recognizedPolicies",policies);m.putAll(candidates.get(id));items.add(m);}
  }
  var result=reads.page(items,page,size,candidates.size());result.put("round",reads.source(round));result.put("scannedStudents",scanned);result.put("missingTuitionStudents",missingTuition);return result;
 });}
 static Object[] concat(long round,List<Long> ids){var args=new ArrayList<Object>();args.add(round);args.addAll(ids);return args.toArray();}
 BackpayReads.Context detail(AuthAccess.Principal p,long round,long student){return authorized(p,a->reads.detail(round,student));}
 BackpayReads.Context confirm(AuthAccess.Principal p,long round,long student,JsonNode body,String tag){return authorized(p,a->{
  IntakeRules.shape(body,Set.of("semesterIds","note"));if(!body.get("semesterIds").isArray())throw IntakeProblem.invalid("semesterIds");var ids=new ArrayList<Long>();for(var id:body.get("semesterIds"))ids.add(IntakeRules.id(id,"semesterIds"));var note=IntakeRules.text(body.get("note"),"note",2000,false);if(note!=null)note=note.strip();
  repo.studentLock(student);var current=reads.detail(round,student);ApplicationReads.matchTag(current.tag(),tag);
  @SuppressWarnings("unchecked") var terms=(List<Map<String,Object>>)current.body().get("terms");var allowed=new HashSet<Long>();for(var term:terms)if(Boolean.TRUE.equals(term.get("eligible")))allowed.add(Long.parseLong(term.get("semesterId").toString()));
  for(long id:ids)if(terms.stream().anyMatch(t->t.get("semesterId").equals(Long.toString(id))&&"already_confirmed".equals(t.get("reason"))))throw IntakeProblem.conflict("BACKPAY_PERIOD_ALREADY_CONFIRMED");
  var selected=BackpayRules.selection(ids,allowed);String selectionHash=reads.hash(Arrays.asList(selected,note));var c=repo.confirmation(round,student);
  if(c!=null&&selectionHash.equals(c.selectionHash)&&current.sourceHash().equals(c.sourceHash))return current;
  var snapshot=values("round",current.body().get("round"),"student",current.body().get("student"),"recognizedPolicies",current.body().get("recognizedPolicies"),"actorName",auth.accountLabel(p));var now=clock.instant().atOffset(ZoneOffset.UTC);
  if(c==null){c=new Confirmation();c.roundId=round;c.studentId=student;c.note=note;c.revision=1;c.sourceHash=current.sourceHash();c.selectionHash=selectionHash;c.sourceJson=reads.write(snapshot);c.actorId=a.userId();c.confirmedAt=now;repo.save(c);}
  else repo.updateConfirmation(c,note,current.sourceHash(),selectionHash,reads.write(snapshot),a.userId(),now);
  var periods=new ArrayList<Period>();for(var t:terms)if(selected.contains(Long.parseLong(t.get("semesterId").toString()))){var period=new Period();period.semesterId=Long.parseLong(t.get("semesterId").toString());period.tuitionId=Long.parseLong(t.get("tuitionId").toString());period.paid=new BigDecimal(t.get("paidTuition").toString());period.rate=BigDecimal.ZERO;period.sourceHash=t.get("sourceHash").toString();period.dataJson=reads.write(t);periods.add(period);}
  repo.replacePeriods(c,periods);repo.audit(a.userId(),"MGHP_BACKPAY_CONFIRM","mghp_truy_linh_xac_nhan",c.id,c.revision,reads.write(values("source",snapshot,"semesterIds",selected.stream().map(Object::toString).toList(),"note",note,"sourceHash",current.sourceHash())));repo.flush();repo.clear();return reads.detail(round,student);
 });}
 Map<String,Object> confirmations(AuthAccess.Principal p,long round,String query,int page,int size){return authorized(p,a->{repo.existingRound(round);String where=" FROM dbo.mghp_truy_linh_xac_nhan x WHERE x.dot_xet_id=? AND (JSON_VALUE(x.nguon_json,'$.student.code') LIKE ? ESCAPE '\\' OR JSON_VALUE(x.nguon_json,'$.student.name') COLLATE Vietnamese_100_CI_AI LIKE ? ESCAPE '\\')";var q=BackpayRepository.literal(query);long total=repo.count("SELECT COUNT_BIG(*) "+where,round,q,q);var rows=repo.rows("SELECT x.id,x.sinh_vien_id studentId "+where+" ORDER BY x.id DESC OFFSET ? ROWS FETCH NEXT ? ROWS ONLY",round,q,q,(long)page*size,size);var items=rows.stream().map(r->{var c=repo.findConfirmation(number(r.get("id")));var m=reads.confirmation(c);m.put("source",reads.tree(c.sourceJson));return m;}).toList();return reads.page(items,page,size,total);});}
}

package pbl6.ctsv.mghp.application;
import com.fasterxml.jackson.databind.JsonNode;import java.time.*;import java.util.*;
import org.springframework.stereotype.Service;import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import pbl6.ctsv.foundation.api.FoundationAccess.Identity;import pbl6.ctsv.mghp.configuration.IntakeConfiguration;
import static pbl6.ctsv.mghp.application.IntakeRules.*;

@Service @ConditionalOnProperty(name="ctsv.mghp.applications.enabled",havingValue="true")
class OnlineChecklistService {
 private final IntakeRepository repo;private final ApplicationReads reads;private final IntakeConfiguration config;private final OnlineChecklistRepository snapshots;private final Clock clock;
 OnlineChecklistService(IntakeRepository repo,ApplicationReads reads,IntakeConfiguration config,OnlineChecklistRepository snapshots,Clock clock){this.repo=repo;this.reads=reads;this.config=config;this.snapshots=snapshots;this.clock=clock;}
 ApplicationReads.Detail save(Identity actor,long id,JsonNode input,String tag){
  shape(input,List.of("submissionId","policyVersionId","definitionVersion","checkedKeys"));
  long sourceId=id(input.get("submissionId"),"submissionId"),policyId=id(input.get("policyVersionId"),"policyVersionId");
  String version=text(input.get("definitionVersion"),"definitionVersion",128,true);
  config.lockWrites();long round=((Number)repo.row("SELECT TOP(1) COALESCE(v.dot_tiep_nhan_id,h.dot_xet_id) roundId FROM dbo.mghp_ho_so h JOIN dbo.mghp_phien_ban_ho_so v ON v.ho_so_id=h.id WHERE h.id=? ORDER BY v.lan_sua_doi DESC,v.id DESC",id).get("roundId")).longValue();config.lock(round);
  var root=reads.scoped(actor,id);config.requireIntakeOpen(round);reads.match(root,tag);
  if(!ApplicationDispositionRules.accepts(root.status)||"approved".equals(root.status)||repo.confirmed(root))throw IntakeProblem.conflict("APPLICATION_NOT_REVIEWABLE");
  var source=repo.versions(id).getFirst();if(source.id!=sourceId||source.policyVersionId!=policyId||!OnlineChecklistDefinition.VERSION.equals(version))throw IntakeProblem.conflict("ONLINE_CHECKLIST_SOURCE_CONFLICT");
  String code=config.policyCode(policyId);if(!input.get("checkedKeys").isArray()||input.get("checkedKeys").size()>1000)throw IntakeProblem.invalid("checkedKeys");var keys=new ArrayList<String>();for(var key:input.get("checkedKeys")){if(!key.isTextual())throw IntakeProblem.invalid("checkedKeys");keys.add(key.asText());}
  List<String> checked;try{checked=OnlineChecklistDefinition.normalize(code,config.policy(policyId),keys);}catch(IllegalArgumentException e){throw IntakeProblem.invalid("checkedKeys");}
  var old=snapshots.latest(id,sourceId,policyId,false);
  var row=old!=null&&"draft".equals(old.status)&&version.equals(old.definitionVersion)&&snapshots.checked(old).equals(checked)?old:snapshots.append(id,sourceId,policyId,code,checked,"draft",actor.userId(),clock.instant().atOffset(ZoneOffset.UTC));
  if(row!=old)repo.change(root,root.status,clock.instant().atOffset(ZoneOffset.UTC),null);
  return new ApplicationReads.Detail(snapshots.view(row),reads.detail(root).tag());
 }
}

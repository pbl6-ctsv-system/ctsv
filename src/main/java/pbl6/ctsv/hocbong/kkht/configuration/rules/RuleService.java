package pbl6.ctsv.hocbong.kkht.configuration.rules;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.Base64;
import java.util.UUID;
import pbl6.ctsv.hocbong.kkht.configuration.rules.entity.RuleVersion;
import pbl6.ctsv.hocbong.api.RulePolicyAccess;
import pbl6.ctsv.hocbong.kkht.round.RoundAccess;
import pbl6.ctsv.hocbong.kkht.round.RoundFailure;
import pbl6.ctsv.hocbong.kkht.round.RoundRules;
import pbl6.ctsv.hocbong.kkht.round.entity.ScholarshipAudit;

class RuleService implements RulePolicyAccess {
    private final RuleRepository repository;
    private final ObjectMapper json;
    private final Clock clock;
    RuleService(RuleRepository repository,ObjectMapper json,Clock clock) { this.repository=repository;this.json=json;this.clock=clock; }
    RuleDtos.Page list(int[] page) { return list(2,page); }
    RuleDtos.View get(long id) { return view(repository.get(id)); }
    @Override public void serializeWrites(){repository.serializeWrites();}
    @Override public void validateSelection(long ruleId,boolean graduation,String type){
        var row=repository.lock(ruleId);
        if(row.getFormatVersion()!=2)throw new RoundFailure(409,"LEGACY_RULE_REVIEW_REQUIRED");
        var types=command2(row).conditions().stream().map(RuleDtos.Condition::type).toList();
        if(graduation&&!types.contains("GRADUATION_ELIGIBLE")||!"KHONG_LOC".equals(type)&&!types.contains("PROGRAM_TYPE"))throw new RoundFailure(409,"RULE_OPTIONS_INVALID");
    }
    RuleDtos.Page list(int format,int[] page){return new RuleDtos.Page(repository.list(format,page[0],page[1]).stream().map(this::detail).toList(),page[0],page[1],repository.count(format));}
    RuleDtos.View createV2(RuleDtos.CommandV2 command,RoundAccess.Actor actor){
        repository.serializeWrites();
        if(command.parentVersionId()==null){
            if(repository.count(2)>0)throw new RoundFailure(409,"RULE_ROOT_ALREADY_EXISTS");
            RuleV2Rules.bootstrap(command);
        }else{
            var parent=repository.lock(command.parentVersionId());
            if(parent.getFormatVersion()!=2)throw new RoundFailure(409,"LEGACY_RULE_REVIEW_REQUIRED");
            RuleV2Rules.subset(command,command2(parent));
        }
        var row=new RuleVersion();row.setFormatVersion((byte)2);row.setNumber(repository.nextNumber());row.setStatus("draft");apply2(row,command);repository.save(row);
        var result=view(row);audit(actor,"rule.created",null,result.body());return result;
    }
    RuleDtos.View updateV2(long id,RuleDtos.CommandV2 command,String tag,RoundAccess.Actor actor){
        repository.serializeWrites();var row=repository.lock(id);var before=view(row);RoundRules.match(before.etag(),tag);
        if(row.getFormatVersion()!=2)throw new RoundFailure(409,"LEGACY_RULE_REVIEW_REQUIRED");
        if(row.getUsedAt()!=null||!"draft".equals(row.getStatus()))throw new RoundFailure(409,"RULE_VERSION_IN_USE");
        if(repository.hasChildren(id))throw new RoundFailure(409,"RULE_HAS_DESCENDANTS");
        if(!java.util.Objects.equals(row.getParentVersionId(),command.parentVersionId())||!row.getDecisionNumber().equals(command.decisionNumber()))throw new RoundFailure(409,"RULE_INHERITANCE_INVALID");
        if(command.parentVersionId()==null)RuleV2Rules.bootstrap(command);
        else {
            var parent=repository.lock(command.parentVersionId());RuleV2Rules.subset(command,command2(parent));
            // Native lock clears the persistence context. Reload the child before mutating it.
            row=repository.get(id);
        }
        if(command.equals(command2(row)))return before;
        apply2(row,command);repository.save(row);var after=view(row);audit(actor,"rule.updated",before.body(),after.body());return after;
    }
    private void apply2(RuleVersion row,RuleDtos.CommandV2 c){
        row.setDecisionNumber(c.decisionNumber());row.setParentVersionId(c.parentVersionId());row.setLegalBasis(c.legalBasis());row.setEffectiveFrom(c.effectiveFrom());row.setEffectiveTo(c.effectiveTo());
        row.setConditionsJson(encode(c.conditions()));row.setLevelsJson(encode(c.levels()));
        var calculation=RuleDtos.calculation();row.setPriorityJson(encode(new RuleDtos.Priority(calculation.levelOrder(),calculation.rankingOrder(),calculation.fallback())));
        row.setTuitionJson(encode(new RuleDtos.TuitionBasis(calculation.tuitionBasis(),calculation.rounding())));
        row.setTieJson(null);row.setLastSlotRatio(null);row.setLastSlotMode(null);
    }
    private RuleDtos.CommandV2 command2(RuleVersion row){
        try{
            var n=json.createObjectNode().put("decisionNumber",row.getDecisionNumber()).put("legalBasis",row.getLegalBasis()).put("effectiveFrom",row.getEffectiveFrom().toString());
            if(row.getEffectiveTo()==null)n.putNull("effectiveTo");else n.put("effectiveTo",row.getEffectiveTo().toString());
            if(row.getParentVersionId()==null)n.putNull("parentVersionId");else n.put("parentVersionId",row.getParentVersionId().toString());
            n.set("conditions",json.readTree(row.getConditionsJson()));n.set("levels",json.readTree(row.getLevelsJson()));
            var expected=RuleDtos.calculation();
            if(!json.readTree(row.getPriorityJson()).equals(json.valueToTree(new RuleDtos.Priority(expected.levelOrder(),expected.rankingOrder(),expected.fallback())))
                ||!json.readTree(row.getTuitionJson()).equals(json.valueToTree(new RuleDtos.TuitionBasis(expected.tuitionBasis(),expected.rounding())))
                ||row.getTieJson()!=null||row.getLastSlotRatio()!=null||row.getLastSlotMode()!=null)throw new IllegalStateException("Invalid format2 calculation");
            return RuleV2Rules.command(n);
        }catch(Exception e){throw new IllegalStateException("Stored rule format2 is invalid",e);}
    }
    RuleDtos.View create(RuleDtos.Command command,RoundAccess.Actor actor) {
        throw new RoundFailure(409,"CONTRACT_UPGRADE_REQUIRED");
    }
    RuleDtos.View update(long id,RuleDtos.Command command,String ifMatch,RoundAccess.Actor actor) {
        repository.serializeWrites();var row=repository.lock(id);var before=view(row);RoundRules.match(before.etag(),ifMatch);
        throw new RoundFailure(409,"CONTRACT_UPGRADE_REQUIRED");
    }
    private RuleDtos.ReadModel detail(RuleVersion row) {
        if(row.getFormatVersion()==2){
            var c=command2(row);String reason=row.getUsedAt()!=null||!"draft".equals(row.getStatus())?"USED":repository.hasChildren(row.getId())?"HAS_DESCENDANTS":null;
            return new RuleDtos.DetailV2(row.getId().toString(),row.getNumber(),2,c.decisionNumber(),c.legalBasis(),c.effectiveFrom().toString(),c.effectiveTo()==null?null:c.effectiveTo().toString(),c.parentVersionId()==null?null:c.parentVersionId().toString(),c.conditions(),c.levels(),row.getStatus(),row.getUsedAt()==null?null:row.getUsedAt().toInstant().toString(),reason==null,reason,RuleDtos.calculation());
        }
        if(row.getFormatVersion()!=1)throw new IllegalStateException("Unknown stored rule format");
        try {
            var node=json.createObjectNode().put("legalBasis",row.getLegalBasis()).put("effectiveFrom",row.getEffectiveFrom().toString());
            if(row.getEffectiveTo()==null)node.putNull("effectiveTo");else node.put("effectiveTo",row.getEffectiveTo().toString());
            node.set("conditions",json.readTree(row.getConditionsJson()));node.set("levels",json.readTree(row.getLevelsJson()));node.set("priority",json.readTree(row.getPriorityJson()));
            node.set("tuitionBasis",json.readTree(row.getTuitionJson()));node.set("tiePolicy",json.readTree(row.getTieJson()));
            node.putObject("lastSlot").put("minimumRemainderRatio",row.getLastSlotRatio().toPlainString()).put("comparison","GT").put("amountMode",row.getLastSlotMode());
            var c=RuleRules.command(node);
            return new RuleDtos.Detail(row.getId().toString(),row.getNumber(),c.legalBasis(),c.effectiveFrom().toString(),c.effectiveTo()==null?null:c.effectiveTo().toString(),
                    c.conditions(),c.levels(),c.priority(),c.tuitionBasis(),c.tiePolicy(),c.lastSlot(),row.getStatus(),
                    row.getUsedAt()==null?null:row.getUsedAt().toInstant().toString());
        } catch(Exception e) { throw new IllegalStateException("Stored rule version is invalid",e); }
    }
    private RuleDtos.View view(RuleVersion row) {
        var body=detail(row);
        try {
            var hash=MessageDigest.getInstance("SHA-256");hash.update(("hocbong:rule:"+row.getId()+"|application/json|").getBytes(StandardCharsets.UTF_8));hash.update(row.getVersion());
            return new RuleDtos.View(body,"\""+Base64.getUrlEncoder().withoutPadding().encodeToString(hash.digest(json.writeValueAsBytes(body)))+"\"");
        } catch(Exception e) { throw new IllegalStateException("Cannot encode rule representation",e); }
    }
    private String encode(Object body) { try { return json.writeValueAsString(body); } catch(Exception e) { throw new IllegalStateException("Cannot encode rule JSON",e); } }
    private void audit(RoundAccess.Actor actor,String action,RuleDtos.ReadModel before,RuleDtos.ReadModel after) {
        var event=new ScholarshipAudit();event.setUserId(actor.userId());event.setRoleId(actor.roleId());event.setObjectType("rule_version");event.setObjectId(Long.parseLong(after.id()));
        event.setScope("HOC_BONG");event.setAction(action);event.setBeforeData(before==null?null:encode(before));event.setAfterData(encode(after));
        event.setOccurredAt(OffsetDateTime.now(clock));event.setCorrelationId(UUID.randomUUID());repository.audit(event);
    }
}

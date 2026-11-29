package pbl6.ctsv.hocbong.kkht.round;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.*;
import java.util.*;
import pbl6.ctsv.foundation.api.ScholarshipScopeSource;
import pbl6.ctsv.hocbong.kkht.scope.entity.*;

/** Programme catalogue and selected-roster snapshots. Caller owns Auth/TX/root fencing. */
class ScopeService {
    private final RoundRepository repo;
    private final RoundService rounds;
    private final ScholarshipScopeSource source;
    private final CompletedAssessmentLookup completed;
    private final ObjectMapper json;
    ScopeService(RoundRepository repo,RoundService rounds,ScholarshipScopeSource source,CompletedAssessmentLookup completed,
            List<RoundScopeUsage> legacyUsages,ObjectMapper json,Clock clock) {
        this.repo=repo;this.rounds=rounds;this.source=source;this.completed=completed;this.json=json;
    }
    ScopeDtos.Catalog catalog(long sourceId,Long major,Long program,String q,int[] page) {
        var semester=requireSource(sourceId);
        var catalog=eligible(sourceId,semester.scholarshipSemesterId()==null?null:Long.parseLong(semester.scholarshipSemesterId()));
        var text=q==null?null:q.toLowerCase(Locale.ROOT);
        var groups=catalog.programs().stream().filter(g->major==null||g.nationalMajorId()==major)
            .filter(g->program==null||g.programId()==program)
            .filter(g->text==null||contains(g.nationalMajorCode(),text)||contains(g.nationalMajorName(),text)||contains(g.programCode(),text)||contains(g.programName(),text))
            .sorted(DISPLAY).toList();
        int from=Math.min(groups.size(),page[0]*page[1]);
        return new ScopeDtos.Catalog(3,catalog.revision(),groups.subList(from,Math.min(groups.size(),from+page[1])).stream().map(ScopeService::dto).toList(),page[0],page[1],groups.size());
    }
    ScopeDtos.CreationLookup lookup(UUID key,RoundAccess.Actor actor) {
        var row=repo.creation(actor.userId(),key).orElseThrow(()->new RoundFailure(404,"NOT_FOUND"));
        return new ScopeDtos.CreationLookup(key.toString(),row.getId().toString());
    }
    ScopeDtos.View scope(long round) {
        var parent=rounds.detail(round);
        return new ScopeDtos.View(Long.toString(round),parent.etag(),version(repo.round(round).getCurrentScopeId()));
    }
    /** Compatibility only: never create another cohort-based root while writer0.5 awaits g. */
    ScopeDtos.Created create(ScopeRules.Create command,UUID key,RoundAccess.Actor actor) {
        repo.serializeWrites();
        var prior=repo.creation(actor.userId(),key).orElseThrow(()->new RoundFailure(409,"CONTRACT_UPGRADE_REQUIRED"));
        if(!java.security.MessageDigest.isEqual(prior.getCreationHash(),ScopeRules.intentHash(command))) throw new RoundFailure(409,"IDEMPOTENCY_KEY_REUSED");
        return new ScopeDtos.Created(rounds.detail(prior.getId()),true);
    }
    RoundDtos.View update(long id,ScopeRules.Update command,String tag,RoundAccess.Actor actor) {
        repo.serializeWrites();var before=rounds.detail(id);RoundRules.match(before.etag(),tag);
        if(!"draft".equals(repo.round(id).getStatus())) throw new RoundFailure(409,"ROUND_NOT_EDITABLE");
        throw new RoundFailure(409,"CONTRACT_UPGRADE_REQUIRED");
    }
    private RoundDtos.SourceSemesterDto requireSource(long id) {
        var semester=rounds.sourceById(id);
        if(!semester.selectable()) {
            String reason=semester.unavailableReason();
            throw new RoundFailure(409,Set.of("SEMESTER_MAPPING_REQUIRED","SEMESTER_MAPPING_CONFLICT").contains(reason)?reason:"SOURCE_SEMESTER_UNAVAILABLE");
        }
        return semester;
    }
    private ScholarshipScopeSource.ProgramCatalog eligible(long sourceId,Long period) {
        var catalog=source.programCatalog(sourceId);
        var assessed=period==null?Set.<CompletedAssessmentLookup.GroupKey>of():completed.assessedGroups(period);
        var excluded=assessed.stream().map(CompletedAssessmentLookup.GroupKey::programId).sorted().distinct().toList();
        var programs=catalog.programs().stream().filter(p->!excluded.contains(p.programId())).toList();
        try {
            var digest=java.security.MessageDigest.getInstance("SHA-256");
            var revision=Base64.getUrlEncoder().withoutPadding().encodeToString(digest.digest(json.writeValueAsBytes(List.of("hocbong:programme-eligibility:v3",catalog.revision(),excluded))));
            return new ScholarshipScopeSource.ProgramCatalog(revision,programs);
        } catch(Exception e) {throw new IllegalStateException("Cannot fingerprint programme eligibility",e);}
    }
    record ResolvedV3(String mode,String catalogRevision,String membershipRevision,List<ScopeDtos.ProgramGroup> groups) {
        ResolvedV3 {groups=List.copyOf(groups);}
    }
    /** Source holds catalogue and selected roster locks until caller commits all root/config/audit. */
    ResolvedV3 resolveV3(long sourceId,String revision,ScopeRules.ProgramSelection selection,Long period) {
        requireSource(sourceId);var catalog=eligible(sourceId,period);
        if(!catalog.revision().equals(revision)) throw new RoundFailure(409,"SCOPE_SOURCE_CHANGED");
        var available=new HashMap<ScopeRules.ProgramKey,ScholarshipScopeSource.Program>();
        catalog.programs().forEach(p->available.put(new ScopeRules.ProgramKey(p.nationalMajorId(),p.programId()),p));
        List<ScholarshipScopeSource.Program> programs;
        if("all".equals(selection.mode())) {
            if(available.isEmpty()) throw new RoundFailure(409,"SCOPE_EMPTY");
            if(available.size()>ScopeRules.LIMIT) throw RoundFailure.invalid("scope");
            programs=available.values().stream().sorted(IDS).toList();
        } else programs=selection.groups().stream().map(key->{var p=available.get(key);if(p==null)throw new RoundFailure(409,"SCOPE_GROUP_UNAVAILABLE");return p;}).toList();
        var roster=source.programRoster(sourceId,programs.stream().map(ScholarshipScopeSource.Program::programId).toList());
        var counts=new HashMap<Long,Integer>();
        for(var count:roster.counts()) if(count.studentCount()<0||counts.put(count.programId(),count.studentCount())!=null)
            throw new pbl6.ctsv.foundation.api.FoundationAccess.Failure(503,"SCOPE_SOURCE_UNAVAILABLE","sourceSemesterId");
        if(!counts.keySet().equals(new HashSet<>(programs.stream().map(ScholarshipScopeSource.Program::programId).toList())))
            throw new pbl6.ctsv.foundation.api.FoundationAccess.Failure(503,"SCOPE_SOURCE_UNAVAILABLE","sourceSemesterId");
        if(counts.values().stream().mapToLong(Integer::longValue).sum()==0) throw new RoundFailure(409,"SCOPE_EMPTY");
        var groups=programs.stream().map(p->{
            Integer count=counts.get(p.programId());if(count==null||count<0)throw new pbl6.ctsv.foundation.api.FoundationAccess.Failure(503,"SCOPE_SOURCE_UNAVAILABLE","sourceSemesterId");
            return new ScopeDtos.ProgramGroup(""+p.nationalMajorId(),p.nationalMajorCode(),p.nationalMajorName(),""+p.programId(),p.programCode(),p.programName(),p.programType(),""+p.startSemesterId(),p.startSemesterCode(),count);
        }).toList();
        return new ResolvedV3(selection.mode(),revision,roster.revision(),groups);
    }
    /** Internal append only, NOT an endpoint. g must lock/match root and atomically save config/counter/pointer/audit. */
    RoundScopeVersion appendV3(long round,int revision,ResolvedV3 resolved,RoundAccess.Actor actor,OffsetDateTime now) {
        var scope=new RoundScopeVersion();scope.setFormatVersion((byte)3);scope.setRoundId(round);scope.setRevision(revision);scope.setMode(resolved.mode());
        scope.setCatalogRevision(resolved.catalogRevision());scope.setMembershipRevision(resolved.membershipRevision());scope.setCreatedBy(actor.userId());scope.setCreatedAt(now);repo.persist(scope);
        for(var value:resolved.groups()) {
            var group=new RoundScopeGroup();group.setFormatVersion((byte)3);group.setScopeId(scope.getId());
            group.setNationalMajorId(Long.parseLong(value.nationalMajorId()));group.setProgramId(Long.parseLong(value.programId()));
            group.setMajorCode(value.nationalMajorCode());group.setMajorName(value.nationalMajorName());group.setProgramCode(value.programCode());group.setProgramName(value.programName());
            group.setProgramType(value.programType());group.setProgramStartSemesterId(Long.parseLong(value.startSemesterId()));group.setProgramStartSemesterCode(value.startSemesterCode());group.setStudentCount(value.studentCount());repo.persist(group);
        }
        return scope;
    }
    private ScopeDtos.SavedScope version(Long id) {
        if(id==null)return null;var row=repo.scope(id);var stored=repo.scopeGroups(id);
        if(row.getFormatVersion()==3) {
            var groups=stored.stream().map(g->new ScopeDtos.ProgramGroup(""+g.getNationalMajorId(),g.getMajorCode(),g.getMajorName(),""+g.getProgramId(),g.getProgramCode(),g.getProgramName(),g.getProgramType(),""+g.getProgramStartSemesterId(),g.getProgramStartSemesterCode(),g.getStudentCount())).toList();
            return new ScopeDtos.ProgramVersion(3,""+row.getId(),row.getRevision(),row.getMode(),row.getCatalogRevision(),row.getMembershipRevision(),groups,row.getCreatedAt().toString(),""+row.getCreatedBy());
        }
        List<? extends ScopeDtos.SnapshotGroup> groups;
        if(row.getFormatVersion()==1) groups=stored.stream().map(g->new ScopeDtos.Group(""+g.getCohortId(),g.getCohortCode(),""+g.getMajorId(),g.getMajorCode(),g.getMajorName(),g.getStudentCount())).toList();
        else groups=stored.stream().map(g->new ScopeDtos.GroupV2(""+g.getCohortId(),g.getCohortCode(),""+g.getNationalMajorId(),g.getMajorCode(),g.getMajorName(),""+g.getProgramId(),g.getProgramCode(),g.getProgramName(),null,g.getStudentCount())).toList();
        return new ScopeDtos.Version(row.getFormatVersion(),""+row.getId(),row.getRevision(),row.getMode(),row.getCatalogRevision(),groups,row.getCreatedAt().toString(),""+row.getCreatedBy());
    }
    private static ScopeDtos.Programme dto(ScholarshipScopeSource.Program p) {
        return new ScopeDtos.Programme(""+p.nationalMajorId(),p.nationalMajorCode(),p.nationalMajorName(),""+p.programId(),p.programCode(),p.programName(),p.programType(),""+p.startSemesterId(),p.startSemesterCode());
    }
    private static boolean contains(String value,String text) {return value!=null&&value.toLowerCase(Locale.ROOT).contains(text);}
    private static final Comparator<ScholarshipScopeSource.Program> IDS=Comparator.comparingLong(ScholarshipScopeSource.Program::nationalMajorId).thenComparingLong(ScholarshipScopeSource.Program::programId);
    private static final Comparator<ScholarshipScopeSource.Program> DISPLAY=Comparator.comparing(ScholarshipScopeSource.Program::nationalMajorCode,Comparator.nullsLast(Comparator.naturalOrder()))
        .thenComparing(ScholarshipScopeSource.Program::programCode,Comparator.nullsLast(Comparator.naturalOrder())).thenComparing(IDS);
}

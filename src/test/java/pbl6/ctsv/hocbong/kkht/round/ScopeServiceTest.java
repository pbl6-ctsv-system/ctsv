package pbl6.ctsv.hocbong.kkht.round;

import com.fasterxml.jackson.databind.*;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.test.util.ReflectionTestUtils;
import pbl6.ctsv.foundation.api.*;
import pbl6.ctsv.hocbong.kkht.round.entity.*;
import pbl6.ctsv.hocbong.kkht.scope.entity.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Contract0.5/N01-N13. I/O mocked; real provider/SQL/locks are separate suites. */
class ScopeServiceTest {
    final RoundRepository repo=mock(RoundRepository.class);
    final RoundService rounds=mock(RoundService.class);
    final ScholarshipScopeSource source=mock(ScholarshipScopeSource.class);
    final CompletedAssessmentLookup completed=mock(CompletedAssessmentLookup.class);
    final pbl6.ctsv.hocbong.api.RulePolicyAccess policy=mock(pbl6.ctsv.hocbong.api.RulePolicyAccess.class);
    final RoundInputGuard inputGuard=mock(RoundInputGuard.class);
    final ObjectMapper json=new ObjectMapper();
    final ScopeService service=new ScopeService(repo,rounds,source,completed,policy,List.of(inputGuard),json,Clock.systemUTC());
    final RoundAccess.Actor actor=new RoundAccess.Actor(301,null,401L);
    final UUID key=UUID.fromString("a1234567-1234-4234-8234-123456789012");
    final String revision="A".repeat(43),membership="B".repeat(42)+"A";
    final ScopeRules.ProgramSelection all=new ScopeRules.ProgramSelection("all",List.of());
    final List<ScholarshipScopeSource.Program> programs=List.of(program(30,"P30"),program(31,"P31"));
    final Map<Long,RoundScopeVersion> scopes=new HashMap<>();
    final List<RoundScopeGroup> groups=new ArrayList<>();
    long next=500;
    @BeforeEach void fixture() {
        when(rounds.sourceById(21)).thenReturn(new RoundDtos.SourceSemesterDto("21","2510",null,"2025-2026",1,"2025-09-01",null,null,true,null));
        when(source.programCatalog(21)).thenReturn(new ScholarshipScopeSource.ProgramCatalog(revision,programs));
        when(source.programRoster(eq(21L),anyList())).thenAnswer(call->new ScholarshipScopeSource.ProgramRoster(membership,
            ((List<Long>)call.getArgument(1)).stream().map(id->new ScholarshipScopeSource.ProgramCount(id,id==30?2:1)).toList()));
        when(rounds.detail(anyLong())).thenAnswer(call->view(call.getArgument(0),"\"tag\""));
        when(repo.round(1001)).thenReturn(root());
        doAnswer(call->{var row=call.getArgument(0);ReflectionTestUtils.setField(row,"id",++next);
            if(row instanceof RoundScopeVersion s)scopes.put(next,s);else if(row instanceof RoundScopeGroup g)groups.add(g);return null;}).when(repo).persist(any());
        when(repo.scope(anyLong())).thenAnswer(call->scopes.get(call.getArgument(0)));
        when(repo.scopeGroups(anyLong())).thenAnswer(call->groups.stream().filter(g->g.getScopeId().equals(call.getArgument(0))).toList());
    }
    @Test void programmeCatalogueHasNoCohortOrStudentCountBeforeConfirmation() {
        var result=service.catalog(21,null,null,null,new int[]{0,20});
        assertThat(result.formatVersion()).isEqualTo(3);assertThat(result.items()).hasSize(2);
        JsonNode body=json.valueToTree(result);assertThat(body.at("/items/0").has("cohortId")).isFalse();
        assertThat(body.at("/items/0").has("studentCount")).isFalse();
        assertThat(body.at("/items/0/startSemesterId").asText()).isEqualTo("99");
        verify(source,never()).programRoster(anyLong(),anyList());verify(source,never()).catalog(anyLong());verify(source,never()).catalogV2(anyLong());
    }
    @Test void filteringSearchPagingUseOneFullCatalogueRevision() {
        var first=service.catalog(21,null,null,null,new int[]{0,1});
        var second=service.catalog(21,20L,31L,"P31",new int[]{0,20});
        assertThat(second.items()).extracting(ScopeDtos.Programme::programId).containsExactly("31");
        assertThat(second.catalogRevision()).isEqualTo(first.catalogRevision());
        assertThat(service.catalog(21,99L,31L,null,new int[]{0,20}).items()).isEmpty();
        assertThat(service.catalog(21,null,null,"%_",new int[]{0,20}).items()).isEmpty();
        assertThat(service.catalog(21,null,null,null,new int[]{1,1}).items().getFirst().programId()).isEqualTo("31");
        verify(source,never()).programRoster(anyLong(),anyList());
    }
    @Test void selectedRosterReadsOnlyTheSelectedProgramme() {
        var resolved=service.resolveV3(21,rev(),new ScopeRules.ProgramSelection("groups",List.of(new ScopeRules.ProgramKey(20,31))),null);
        assertThat(resolved.groups()).singleElement().satisfies(g->{assertThat(g.programId()).isEqualTo("31");assertThat(g.studentCount()).isOne();});
        assertThat(resolved.membershipRevision()).isEqualTo(membership);verify(source).programRoster(21,List.of(31L));
        verify(repo,never()).persist(any());
    }
    @Test void staleOrWrongParentDoesNotReadRosterOrWriteAnything() {
        failure(()->service.resolveV3(21,"C".repeat(43),all,null),"SCOPE_SOURCE_CHANGED");
        failure(()->service.resolveV3(21,rev(),new ScopeRules.ProgramSelection("groups",List.of(new ScopeRules.ProgramKey(99,30))),null),"SCOPE_GROUP_UNAVAILABLE");
        verify(source,never()).programRoster(anyLong(),anyList());verify(repo,never()).persist(any());
    }
    @Test void completedProgrammeCannotReturnThroughAnotherNationalMajorMapping() {
        when(rounds.sourceById(21)).thenReturn(new RoundDtos.SourceSemesterDto("21","2510",null,"2025-2026",1,"2025-09-01",null,"88",true,null));
        String before=rev();when(completed.assessedGroups(88)).thenReturn(Set.of(new CompletedAssessmentLookup.GroupKey(999,30)));
        var result=service.catalog(21,null,null,null,new int[]{0,20});assertThat(result.items()).extracting(ScopeDtos.Programme::programId).containsExactly("31");
        assertThat(result.catalogRevision()).isNotEqualTo(before);
    }
    @Test void emptyAndOverLimitAllSelectionsAreNeverTruncated() {
        when(source.programCatalog(21)).thenReturn(new ScholarshipScopeSource.ProgramCatalog(revision,List.of()));
        failure(()->service.resolveV3(21,rev(),all,null),"SCOPE_EMPTY");
        var large=java.util.stream.LongStream.rangeClosed(1,2001).mapToObj(id->program(id,"P")).toList();
        when(source.programCatalog(21)).thenReturn(new ScholarshipScopeSource.ProgramCatalog(revision,large));
        assertThatThrownBy(()->service.resolveV3(21,rev(),all,null)).isInstanceOfSatisfying(RoundFailure.class,e->assertThat(e.status).isEqualTo(400));
        verify(source,never()).programRoster(anyLong(),anyList());
    }
    @Test void emptyRosterAndBrokenCountContractRemainDifferent() {
        when(source.programRoster(eq(21L),anyList())).thenReturn(new ScholarshipScopeSource.ProgramRoster(membership,List.of(new ScholarshipScopeSource.ProgramCount(30,0),new ScholarshipScopeSource.ProgramCount(31,0))));
        failure(()->service.resolveV3(21,rev(),all,null),"SCOPE_EMPTY");
        when(source.programRoster(eq(21L),anyList())).thenReturn(new ScholarshipScopeSource.ProgramRoster(membership,List.of()));
        assertThatThrownBy(()->service.resolveV3(21,rev(),all,null)).isInstanceOfSatisfying(FoundationAccess.Failure.class,e->assertThat(e.code()).isEqualTo("SCOPE_SOURCE_UNAVAILABLE"));
    }
    @Test void appendFormat3StoresNoCohortAndReadbackIsAnImmutableSnapshot() {
        var row=service.appendV3(1001,1,service.resolveV3(21,rev(),all,null),actor,OffsetDateTime.now(ZoneOffset.UTC));
        assertThat(row.getFormatVersion()).isEqualTo((byte)3);assertThat(row.getMembershipRevision()).isEqualTo(membership);
        assertThat(groups).hasSize(2).allSatisfy(g->{assertThat(g.getCohortId()).isNull();assertThat(g.getMajorId()).isNull();assertThat(g.getProgramStartSemesterId()).isEqualTo(99);});
        var root=root();root.setCurrentScopeId(row.getId());when(repo.round(1001)).thenReturn(root);clearInvocations(source);
        JsonNode read=json.valueToTree(service.scope(1001));assertThat(read.at("/scope/membershipRevision").asText()).isEqualTo(membership);
        assertThat(read.at("/scope/groups/0/programName").asText()).isEqualTo("Chương trình30");assertThat(read.at("/scope/groups/0").has("cohortId")).isFalse();
        verifyNoInteractions(source);verify(repo,never()).changeScope(anyLong(),any(),anyLong());verify(repo,never()).persistAudit(any());
    }
    @Test void legacyScope1And2RemainTypedAndNeverJoinFoundation() {
        for(byte format:new byte[]{1,2}) {
            var s=new RoundScopeVersion();ReflectionTestUtils.setField(s,"id",88L);s.setFormatVersion(format);s.setRoundId(1001L);s.setRevision(1);s.setMode("all");s.setCatalogRevision(revision);s.setCreatedAt(OffsetDateTime.now());s.setCreatedBy(301L);scopes.put(88L,s);
            groups.clear();var g=new RoundScopeGroup();g.setScopeId(88L);g.setCohortId(10L);g.setStudentCount(2);if(format==1)g.setMajorId(20L);else{g.setNationalMajorId(20L);g.setProgramId(30L);}groups.add(g);
            var root=root();root.setCurrentScopeId(88L);when(repo.round(1001)).thenReturn(root);
            JsonNode read=json.valueToTree(service.scope(1001));assertThat(read.at("/scope/formatVersion").asInt()).isEqualTo(format);
            assertThat(read.at("/scope/groups/0/cohortId").asText()).isEqualTo("10");assertThat(read.at("/scope/groups/0").has("majorId")).isEqualTo(format==1);
            assertThat(read.at("/scope").has("membershipRevision")).isFalse();
        }
        verifyNoInteractions(source);
    }
    @Test void noScopeIsNullAndKeepsTheCurrentParentTag() {
        var view=service.scope(1001);assertThat(view.scope()).isNull();assertThat(view.roundEtag()).isEqualTo("\"tag\"");verifyNoInteractions(source);
    }
    @Test void legacyReplayAndActorLookupPrecedeSourceAndNeverMutate() {
        var row=root();row.setCreationHash(ScopeRules.intentHash(command()));when(repo.creation(actor.userId(),key)).thenReturn(Optional.of(row));
        assertThat(service.create(command(),key,actor).replayed()).isTrue();assertThat(service.lookup(key,actor).roundId()).isEqualTo("1001");
        failure(()->service.create(new ScopeRules.Create(22,revision,new ScopeRules.Selection("all",List.of())),key,actor),"IDEMPOTENCY_KEY_REUSED");
        assertThatThrownBy(()->service.lookup(key,new RoundAccess.Actor(302,null,401L))).isInstanceOfSatisfying(RoundFailure.class,e->assertThat(e.status).isEqualTo(404));
        verifyNoInteractions(source,completed);verify(repo,never()).persist(any());verify(repo,never()).persistAudit(any());
    }
    @Test void newLegacyCommandsAreClosedUntilFullConfigurationWriterExists() {
        failure(()->service.create(command(),key,actor),"CONTRACT_UPGRADE_REQUIRED");
        failure(()->service.update(1001,new ScopeRules.Update(revision,new ScopeRules.Selection("all",List.of())),"\"tag\"",actor),"CONTRACT_UPGRADE_REQUIRED");
        verifyNoInteractions(source,completed);verify(repo,never()).persist(any());
    }
    @Test void updateChecksStaleTagAndStateBeforeUpgradeResponse() {
        assertThatThrownBy(()->service.update(1001,null,"\"stale\"",actor)).isInstanceOfSatisfying(RoundFailure.class,e->assertThat(e.status).isEqualTo(412));
        var root=root();root.setStatus("published");when(repo.round(1001)).thenReturn(root);
        failure(()->service.update(1001,null,"\"tag\"",actor),"ROUND_NOT_EDITABLE");verifyNoInteractions(source);
    }
    @Test void proofNeedsRealCounterAndProductionProviderRemainsClosed() {
        var proof=new CompletedAssessmentLookup.Proof(1,2,3,4,OffsetDateTime.now());assertThat(proof.matches(1,3,4)).isTrue();
        assertThat(proof.matches(1,3,0)).isFalse();assertThat(proof.matches(1,3,5)).isFalse();assertThat(proof.matches(9,3,4)).isFalse();
        var production=new ScholarshipConfiguration().scholarshipCompletedAssessments();assertThat(production.latestCompleted(1)).isEmpty();assertThat(production.assessedGroups(1)).isEmpty();
    }
    private ScopeRules.UpdateV3 currentInputs(int counter){
        var resolved=service.resolveV3(21,rev(),all,88L);var s=service.appendV3(1001,1,resolved,actor,OffsetDateTime.now(ZoneOffset.UTC));
        var r=root();r.setInputRevision(counter);r.setCurrentScopeId(s.getId());r.setRuleVersionId(77L);r.setApplyGraduationEligibility(false);r.setProgramTypeFilter("KHONG_LOC");when(repo.round(1001)).thenReturn(r);
        var body=new RoundDtos.RoundDetail("1001","21",1,"SYN","draft","301",view(1001,"\"tag\"").body().semester(),null,null,null,"77",false,"KHONG_LOC",counter);
        when(rounds.detail(1001)).thenReturn(new RoundDtos.View(body,"\"tag\""));
        clearInvocations(repo,policy,inputGuard,source);
        return new ScopeRules.UpdateV3(resolved.catalogRevision(),all,77,false,"KHONG_LOC");
    }
    @Test void inputCounterExhaustionRejectsChangeButAllowsCanonicalNoop(){
        var c=currentInputs(Integer.MAX_VALUE);assertThat(service.updateV3(1001,c,"\"tag\"",actor).body().inputRevision()).isEqualTo(Integer.MAX_VALUE);
        failure(()->service.updateV3(1001,new ScopeRules.UpdateV3(c.catalogRevision(),c.scope(),77,true,"CN"),"\"tag\"",actor),"ROUND_INPUT_REVISION_EXHAUSTED");
        verify(repo,never()).changeInputs(anyLong(),any(),anyLong(),anyLong(),anyBoolean(),anyString(),anyInt());verify(repo,never()).persistAudit(any());
    }
    @Test void realInProgressGuardAndStaleTagPrecedeSourceOrMutation(){
        var c=currentInputs(1);failure(()->service.updateV3(1001,c,"\"stale\"",actor),"VERSION_CONFLICT");verifyNoInteractions(source);
        doThrow(new RoundFailure(409,"ROUND_INPUT_IN_PROGRESS")).when(inputGuard).requireEditable(1001);
        failure(()->service.updateV3(1001,c,"\"tag\"",actor),"ROUND_INPUT_IN_PROGRESS");verifyNoInteractions(source);verify(repo,never()).persist(any());
    }
    @Test void fullReplayUsesAllChoicesAndSkipsCurrentSourceAndPolicySelection(){
        var c=new ScopeRules.CreateV3(21,revision,all,77,false,"KHONG_LOC");var r=root();r.setCreationHash(ScopeRules.intentHashV3(21,revision,all,77,false,"KHONG_LOC"));when(repo.creation(actor.userId(),key)).thenReturn(Optional.of(r));
        assertThat(service.createV3(c,key,actor).replayed()).isTrue();failure(()->service.createV3(new ScopeRules.CreateV3(21,revision,all,77,true,"KHONG_LOC"),key,actor),"IDEMPOTENCY_KEY_REUSED");
        verifyNoInteractions(source,completed);verify(policy,never()).validateSelection(anyLong(),anyBoolean(),anyString());verify(repo,never()).persist(any());
    }
    String rev(){return service.catalog(21,null,null,null,new int[]{0,20}).catalogRevision();}
    static ScholarshipScopeSource.Program program(long id,String code){return new ScholarshipScopeSource.Program(20,"N","Ngành",id,code,"Chương trình"+id,null,99,"2510");}
    ScholarshipRound root(){var row=new ScholarshipRound();ReflectionTestUtils.setField(row,"id",1001L);row.setSemesterId(88L);row.setNumber(1);row.setStatus("draft");row.setCreationRequestId(key);row.setCreationHash(new byte[32]);return row;}
    ScopeRules.Create command(){return new ScopeRules.Create(21,revision,new ScopeRules.Selection("all",List.of()));}
    RoundDtos.View view(long id,String tag){return new RoundDtos.View(new RoundDtos.RoundDetail(""+id,"21",1,"SYN","draft","301",new RoundDtos.SemesterDto("88","2025-2026",1,"2025-09-01",null,"draft"),null,null,null,null),tag);}
    void failure(Runnable action,String code){assertThatThrownBy(action::run).isInstanceOfSatisfying(RoundFailure.class,e->assertThat(e.code).isEqualTo(code));}
}

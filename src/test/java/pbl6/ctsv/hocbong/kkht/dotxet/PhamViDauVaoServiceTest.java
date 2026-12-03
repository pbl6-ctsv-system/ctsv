package pbl6.ctsv.hocbong.kkht.dotxet;
import pbl6.ctsv.hocbong.kkht.dotxet.idempotency.YDinhTaoDotXetHasher;
import pbl6.ctsv.hocbong.access.HocBongAccess;
import pbl6.ctsv.hocbong.api.DauVaoDotXetGuard;
import pbl6.ctsv.hocbong.api.KetQuaXetHoanTatAccess;
import pbl6.ctsv.hocbong.api.QuyTacApDungAccess;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.dotxet.config.DotXetConfiguration;
import pbl6.ctsv.hocbong.kkht.dotxet.dto.DotXetDtos;
import pbl6.ctsv.hocbong.kkht.dotxet.entity.DotXet;
import pbl6.ctsv.hocbong.kkht.dotxet.repository.DotXetRepository;
import pbl6.ctsv.hocbong.kkht.dotxet.service.DauVaoDotXetService;
import pbl6.ctsv.hocbong.kkht.dotxet.service.TruyVanDotXetService;
import pbl6.ctsv.hocbong.kkht.dotxet.validation.DauVaoDotXetValidator;
import pbl6.ctsv.hocbong.kkht.hocky.dto.HocKyDtos;
import pbl6.ctsv.hocbong.kkht.hocky.repository.HocKyRepository;
import pbl6.ctsv.hocbong.kkht.hocky.service.HocKyService;
import pbl6.ctsv.hocbong.kkht.phamvi.dto.PhamViDtos;
import pbl6.ctsv.hocbong.kkht.phamvi.entity.NhomPhamVi;
import pbl6.ctsv.hocbong.kkht.phamvi.entity.PhienPhamViDotXet;
import pbl6.ctsv.hocbong.kkht.phamvi.repository.PhamViRepository;
import pbl6.ctsv.hocbong.kkht.phamvi.service.PhamViService;
import pbl6.ctsv.hocbong.kkht.phamvi.validation.PhamViValidator;
import pbl6.ctsv.hocbong.nhatky.NhatKyHocBongWriter;

import com.fasterxml.jackson.databind.*;
import java.time.*;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.test.util.ReflectionTestUtils;
import pbl6.ctsv.foundation.api.*;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

/** Contract0.5/N01-N13. I/O mocked; real provider/SQL/locks are separate suites. */
class PhamViDauVaoServiceTest {
    final NhatKyHocBongWriter nhatKy=mock(NhatKyHocBongWriter.class);
    final DotXetRepository repo=mock(DotXetRepository.class);
    final HocKyRepository hocKyRepo=mock(HocKyRepository.class);
    final HocKyService hocKy=mock(HocKyService.class);
    final PhamViRepository phamViRepo=mock(PhamViRepository.class);
    final ScholarshipScopeSource source=mock(ScholarshipScopeSource.class);
    final KetQuaXetHoanTatAccess completed=mock(KetQuaXetHoanTatAccess.class);
    final QuyTacApDungAccess policy=mock(QuyTacApDungAccess.class);
    final DauVaoDotXetGuard inputGuard=mock(DauVaoDotXetGuard.class);
    final ObjectMapper json=new ObjectMapper();
    final PhamViService phamVi=new PhamViService(phamViRepo,hocKy,source,completed,json);
    final TruyVanDotXetService truyVanDotXet=spy(new TruyVanDotXetService(repo,hocKyRepo,hocKy,phamVi,json));
    final DauVaoDotXetService service=new DauVaoDotXetService(repo,truyVanDotXet,hocKyRepo,hocKy,phamVi,completed,policy,List.of(inputGuard),nhatKy,Clock.systemUTC());
    final HocBongAccess.Actor actor=new HocBongAccess.Actor(301,null,401L);
    final UUID key=UUID.fromString("a1234567-1234-4234-8234-123456789012");
    final String revision="A".repeat(43),membership="B".repeat(42)+"A";
    final PhamViValidator.ProgramSelection all=new PhamViValidator.ProgramSelection("all",List.of());
    final List<ScholarshipScopeSource.Program> programs=List.of(program(30,"P30"),program(31,"P31"));
    final Map<Long,PhienPhamViDotXet> cacPhamVi=new HashMap<>();
    final List<NhomPhamVi> groups=new ArrayList<>();
    long next=500;
    @BeforeEach void fixture() {
        when(hocKy.yeuCauHocKyKhaDung(21)).thenReturn(new HocKyDtos.HocKyNguonDto("21","2510",null,"2025-2026",1,"2025-09-01",null,null,true,null));
        when(source.programCatalog(21)).thenReturn(new ScholarshipScopeSource.ProgramCatalog(revision,programs));
        when(source.programRoster(eq(21L),anyList())).thenAnswer(call->new ScholarshipScopeSource.ProgramRoster(membership,
            ((List<Long>)call.getArgument(1)).stream().map(id->new ScholarshipScopeSource.ProgramCount(id,id==30?2:1)).toList()));
        doAnswer(call->view(call.getArgument(0),"\"tag\"")).when(truyVanDotXet).detail(anyLong());
        when(repo.dotXet(1001)).thenReturn(root());
        doAnswer(call->{var row=call.getArgument(0);ReflectionTestUtils.setField(row,"id",++next);
            if(row instanceof PhienPhamViDotXet s)cacPhamVi.put(next,s);else if(row instanceof NhomPhamVi g)groups.add(g);return null;}).when(phamViRepo).persist(any());
        when(phamViRepo.phamVi(anyLong())).thenAnswer(call->cacPhamVi.get(call.getArgument(0)));
        when(phamViRepo.cacNhomPhamVi(anyLong())).thenAnswer(call->groups.stream().filter(g->g.getPhamViId().equals(call.getArgument(0))).toList());
    }
    @Test void programmeCatalogueHasNoCohortOrStudentCountBeforeConfirmation() {
        var result=phamVi.catalog(21,null,null,null,new int[]{0,20});
        assertThat(result.formatVersion()).isEqualTo(3);assertThat(result.items()).hasSize(2);
        JsonNode body=json.valueToTree(result);assertThat(body.at("/items/0").has("cohortId")).isFalse();
        assertThat(body.at("/items/0").has("studentCount")).isFalse();
        assertThat(body.at("/items/0/startSemesterId").asText()).isEqualTo("99");
        verify(source,never()).programRoster(anyLong(),anyList());verify(source,never()).catalog(anyLong());verify(source,never()).catalogV2(anyLong());
    }
    @Test void filteringSearchPagingUseOneFullCatalogueRevision() {
        var first=phamVi.catalog(21,null,null,null,new int[]{0,1});
        var second=phamVi.catalog(21,20L,31L,"P31",new int[]{0,20});
        assertThat(second.items()).extracting(PhamViDtos.Programme::programId).containsExactly("31");
        assertThat(second.catalogRevision()).isEqualTo(first.catalogRevision());
        assertThat(phamVi.catalog(21,99L,31L,null,new int[]{0,20}).items()).isEmpty();
        assertThat(phamVi.catalog(21,null,null,"%_",new int[]{0,20}).items()).isEmpty();
        assertThat(phamVi.catalog(21,null,null,null,new int[]{1,1}).items().getFirst().programId()).isEqualTo("31");
        verify(source,never()).programRoster(anyLong(),anyList());
    }
    @Test void selectedRosterReadsOnlyTheSelectedProgramme() {
        var resolved=phamVi.xacDinhPhamVi(21,rev(),new PhamViValidator.ProgramSelection("groups",List.of(new PhamViValidator.ProgramKey(20,31))),null);
        assertThat(resolved.groups()).singleElement().satisfies(g->{assertThat(g.programId()).isEqualTo("31");assertThat(g.studentCount()).isOne();});
        assertThat(resolved.membershipRevision()).isEqualTo(membership);verify(source).programRoster(21,List.of(31L));
        verify(repo,never()).persist(any());
    }
    @Test void staleOrWrongParentDoesNotReadRosterOrWriteAnything() {
        failure(()->phamVi.xacDinhPhamVi(21,"C".repeat(43),all,null),"SCOPE_SOURCE_CHANGED");
        failure(()->phamVi.xacDinhPhamVi(21,rev(),new PhamViValidator.ProgramSelection("groups",List.of(new PhamViValidator.ProgramKey(99,30))),null),"SCOPE_GROUP_UNAVAILABLE");
        verify(source,never()).programRoster(anyLong(),anyList());verify(repo,never()).persist(any());
    }
    @Test void completedProgrammeCannotReturnThroughAnotherNationalMajorMapping() {
        when(hocKy.yeuCauHocKyKhaDung(21)).thenReturn(new HocKyDtos.HocKyNguonDto("21","2510",null,"2025-2026",1,"2025-09-01",null,"88",true,null));
        String before=rev();when(completed.cacNhomDaXet(88)).thenReturn(Set.of(new KetQuaXetHoanTatAccess.GroupKey(999,30)));
        var result=phamVi.catalog(21,null,null,null,new int[]{0,20});assertThat(result.items()).extracting(PhamViDtos.Programme::programId).containsExactly("31");
        assertThat(result.catalogRevision()).isNotEqualTo(before);
    }
    @Test void emptyAndOverLimitAllSelectionsAreNeverTruncated() {
        when(source.programCatalog(21)).thenReturn(new ScholarshipScopeSource.ProgramCatalog(revision,List.of()));
        failure(()->phamVi.xacDinhPhamVi(21,rev(),all,null),"SCOPE_EMPTY");
        var large=java.util.stream.LongStream.rangeClosed(1,2001).mapToObj(id->program(id,"P")).toList();
        when(source.programCatalog(21)).thenReturn(new ScholarshipScopeSource.ProgramCatalog(revision,large));
        assertThatThrownBy(()->phamVi.xacDinhPhamVi(21,rev(),all,null)).isInstanceOfSatisfying(HocBongFailure.class,e->assertThat(e.status()).isEqualTo(400));
        verify(source,never()).programRoster(anyLong(),anyList());
    }
    @Test void emptyRosterAndBrokenCountContractRemainDifferent() {
        when(source.programRoster(eq(21L),anyList())).thenReturn(new ScholarshipScopeSource.ProgramRoster(membership,List.of(new ScholarshipScopeSource.ProgramCount(30,0),new ScholarshipScopeSource.ProgramCount(31,0))));
        failure(()->phamVi.xacDinhPhamVi(21,rev(),all,null),"SCOPE_EMPTY");
        when(source.programRoster(eq(21L),anyList())).thenReturn(new ScholarshipScopeSource.ProgramRoster(membership,List.of()));
        assertThatThrownBy(()->phamVi.xacDinhPhamVi(21,rev(),all,null)).isInstanceOfSatisfying(FoundationAccess.Failure.class,e->assertThat(e.code()).isEqualTo("SCOPE_SOURCE_UNAVAILABLE"));
    }
    @Test void appendFormat3StoresNoCohortAndReadbackIsAnImmutableSnapshot() {
        var row=phamVi.themPhien(1001,1,phamVi.xacDinhPhamVi(21,rev(),all,null),actor,OffsetDateTime.now(ZoneOffset.UTC));
        assertThat(row.getFormatVersion()).isEqualTo((byte)3);assertThat(row.getMembershipRevision()).isEqualTo(membership);
        assertThat(groups).hasSize(2).allSatisfy(g->{assertThat(g.getCohortId()).isNull();assertThat(g.getMajorId()).isNull();assertThat(g.getProgramStartSemesterId()).isEqualTo(99);});
        var root=root();root.setPhamViHienTaiId(row.getId());when(repo.dotXet(1001)).thenReturn(root);clearInvocations(source);
        JsonNode read=json.valueToTree(truyVanDotXet.phamVi(1001));assertThat(read.at("/scope/membershipRevision").asText()).isEqualTo(membership);
        assertThat(read.at("/scope/groups/0/programName").asText()).isEqualTo("Chương trình30");assertThat(read.at("/scope/groups/0").has("cohortId")).isFalse();
        verifyNoInteractions(source);verify(repo,never()).changeInputs(anyLong(),any(),anyLong(),anyLong(),anyBoolean(),anyString(),anyInt());verify(nhatKy,never()).ghi(any());
    }
    @Test void legacyScope1And2RemainTypedAndNeverJoinFoundation() {
        for(byte format:new byte[]{1,2}) {
            var s=new PhienPhamViDotXet();ReflectionTestUtils.setField(s,"id",88L);s.setFormatVersion(format);s.setDotXetId(1001L);s.setRevision(1);s.setMode("all");s.setCatalogRevision(revision);s.setCreatedAt(OffsetDateTime.now());s.setCreatedBy(301L);cacPhamVi.put(88L,s);
            groups.clear();var g=new NhomPhamVi();g.setPhamViId(88L);g.setCohortId(10L);g.setStudentCount(2);if(format==1)g.setMajorId(20L);else{g.setNationalMajorId(20L);g.setProgramId(30L);}groups.add(g);
            var root=root();root.setPhamViHienTaiId(88L);when(repo.dotXet(1001)).thenReturn(root);
            JsonNode read=json.valueToTree(truyVanDotXet.phamVi(1001));assertThat(read.at("/scope/formatVersion").asInt()).isEqualTo(format);
            assertThat(read.at("/scope/groups/0/cohortId").asText()).isEqualTo("10");assertThat(read.at("/scope/groups/0").has("majorId")).isEqualTo(format==1);
            assertThat(read.at("/scope").has("membershipRevision")).isFalse();
        }
        verifyNoInteractions(source);
    }
    @Test void noScopeIsNullAndKeepsTheCurrentParentTag() {
        var view=truyVanDotXet.phamVi(1001);assertThat(view.phamVi()).isNull();assertThat(view.roundEtag()).isEqualTo("\"tag\"");verifyNoInteractions(source);
    }
    @Test void legacyReplayAndActorLookupPrecedeSourceAndNeverMutate() {
        var row=root();row.setBamLenhTao(YDinhTaoDotXetHasher.bamYDinh03(command()));when(repo.timLenhTao(actor.userId(),key)).thenReturn(Optional.of(row));
        assertThat(service.create(command(),key,actor).replayed()).isTrue();assertThat(truyVanDotXet.lookup(key,actor).dotXetId()).isEqualTo("1001");
        failure(()->service.create(new DauVaoDotXetValidator.Create(22,revision,new PhamViValidator.Selection("all",List.of())),key,actor),"IDEMPOTENCY_KEY_REUSED");
        assertThatThrownBy(()->truyVanDotXet.lookup(key,new HocBongAccess.Actor(302,null,401L))).isInstanceOfSatisfying(HocBongFailure.class,e->assertThat(e.status()).isEqualTo(404));
        verifyNoInteractions(source,completed);verify(repo,never()).persist(any());verify(nhatKy,never()).ghi(any());
    }
    @Test void newLegacyCommandsAreClosedUntilFullConfigurationWriterExists() {
        failure(()->service.create(command(),key,actor),"CONTRACT_UPGRADE_REQUIRED");
        failure(()->service.update(1001,new DauVaoDotXetValidator.Update(revision,new PhamViValidator.Selection("all",List.of())),"\"tag\"",actor),"CONTRACT_UPGRADE_REQUIRED");
        verifyNoInteractions(source,completed);verify(repo,never()).persist(any());
    }
    @Test void updateChecksStaleTagAndStateBeforeUpgradeResponse() {
        assertThatThrownBy(()->service.update(1001,null,"\"stale\"",actor)).isInstanceOfSatisfying(HocBongFailure.class,e->assertThat(e.status()).isEqualTo(412));
        var root=root();root.setStatus("published");when(repo.dotXet(1001)).thenReturn(root);
        failure(()->service.update(1001,null,"\"tag\"",actor),"ROUND_NOT_EDITABLE");verifyNoInteractions(source);
    }
    @Test void proofNeedsRealCounterAndMissingRunDoesNotProduceProof() {
        var proof=new KetQuaXetHoanTatAccess.Proof(1,2,3,4,OffsetDateTime.now());assertThat(proof.matches(1,3,4)).isTrue();
        assertThat(proof.matches(1,3,0)).isFalse();assertThat(proof.matches(1,3,5)).isFalse();assertThat(proof.matches(9,3,4)).isFalse();
        var runs=mock(pbl6.ctsv.hocbong.kkht.xet.repository.LanXetRepository.class);
        when(repo.dotXet(1)).thenReturn(root());when(runs.danhSach(eq(1L),any())).thenReturn(List.of());
        var production=new pbl6.ctsv.hocbong.kkht.xet.service.KetQuaHoanTatService(runs,mock(pbl6.ctsv.hocbong.kkht.xet.repository.KetQuaRepository.class),repo,mock(pbl6.ctsv.hocbong.kkht.cauhinh.quy.repository.QuyRepository.class),json);
        assertThat(production.lanHoanTatMoiNhat(1)).isEmpty();assertThat(production.cacNhomDaXet(1)).isEmpty();
    }
    private DauVaoDotXetValidator.UpdateV3 currentInputs(int counter){
        var resolved=phamVi.xacDinhPhamVi(21,rev(),all,88L);var s=phamVi.themPhien(1001,1,resolved,actor,OffsetDateTime.now(ZoneOffset.UTC));
        var r=root();r.setInputRevision(counter);r.setPhamViHienTaiId(s.getId());r.setPhienQuyTacId(77L);r.setApplyGraduationEligibility(false);r.setProgramTypeFilter("KHONG_LOC");when(repo.dotXet(1001)).thenReturn(r);
        var body=new DotXetDtos.ChiTietDotXet("1001","21",1,"SYN","draft","301",view(1001,"\"tag\"").body().hocKy(),null,null,null,"77",false,"KHONG_LOC",counter);
        when(truyVanDotXet.detail(1001)).thenReturn(new DotXetDtos.View(body,"\"tag\""));
        clearInvocations(repo,policy,inputGuard,source);
        return new DauVaoDotXetValidator.UpdateV3(resolved.catalogRevision(),all,77,false,"KHONG_LOC");
    }
    @Test void inputCounterExhaustionRejectsChangeButAllowsCanonicalNoop(){
        var c=currentInputs(Integer.MAX_VALUE);assertThat(service.capNhat(1001,c,"\"tag\"",actor).body().inputRevision()).isEqualTo(Integer.MAX_VALUE);
        failure(()->service.capNhat(1001,new DauVaoDotXetValidator.UpdateV3(c.catalogRevision(),c.phamVi(),77,true,"CN"),"\"tag\"",actor),"ROUND_INPUT_REVISION_EXHAUSTED");
        verify(repo,never()).changeInputs(anyLong(),any(),anyLong(),anyLong(),anyBoolean(),anyString(),anyInt());verify(nhatKy,never()).ghi(any());
    }
    @Test void realInProgressGuardAndStaleTagPrecedeSourceOrMutation(){
        var c=currentInputs(1);failure(()->service.capNhat(1001,c,"\"stale\"",actor),"VERSION_CONFLICT");verifyNoInteractions(source);
        doThrow(new HocBongFailure(409,"ROUND_INPUT_IN_PROGRESS")).when(inputGuard).yeuCauDuocSua(1001);
        failure(()->service.capNhat(1001,c,"\"tag\"",actor),"ROUND_INPUT_IN_PROGRESS");verifyNoInteractions(source);verify(repo,never()).persist(any());
    }
    @Test void fullReplayUsesAllChoicesAndSkipsCurrentSourceAndPolicySelection(){
        var c=new DauVaoDotXetValidator.CreateV3(21,revision,all,77,false,"KHONG_LOC");var r=root();r.setBamLenhTao(YDinhTaoDotXetHasher.bamYDinh05(21,revision,all,77,false,"KHONG_LOC"));when(repo.timLenhTao(actor.userId(),key)).thenReturn(Optional.of(r));
        assertThat(service.tao(c,key,actor).replayed()).isTrue();failure(()->service.tao(new DauVaoDotXetValidator.CreateV3(21,revision,all,77,true,"KHONG_LOC"),key,actor),"IDEMPOTENCY_KEY_REUSED");
        verifyNoInteractions(source,completed);verify(policy,never()).kiemTraLuaChon(anyLong(),anyBoolean(),anyString());verify(repo,never()).persist(any());
    }
    String rev(){return phamVi.catalog(21,null,null,null,new int[]{0,20}).catalogRevision();}
    static ScholarshipScopeSource.Program program(long id,String code){return new ScholarshipScopeSource.Program(20,"N","Ngành",id,code,"Chương trình"+id,null,99,"2510");}
    DotXet root(){var row=new DotXet();ReflectionTestUtils.setField(row,"id",1001L);row.setHocKyId(88L);row.setNumber(1);row.setStatus("draft");row.setMaLenhTao(key);row.setBamLenhTao(new byte[32]);return row;}
    DauVaoDotXetValidator.Create command(){return new DauVaoDotXetValidator.Create(21,revision,new PhamViValidator.Selection("all",List.of()));}
    DotXetDtos.View view(long id,String tag){return new DotXetDtos.View(new DotXetDtos.ChiTietDotXet(""+id,"21",1,"SYN","draft","301",new HocKyDtos.HocKyDto("88","2025-2026",1,"2025-09-01",null,"draft"),null,null,null,null,null,null,0),tag);}
    void failure(Runnable action,String code){assertThatThrownBy(action::run).isInstanceOfSatisfying(HocBongFailure.class,e->assertThat(e.code()).isEqualTo(code));}
}

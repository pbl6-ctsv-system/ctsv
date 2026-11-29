package pbl6.ctsv.hocbong.kkht.round;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.*;
import java.util.function.Consumer;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.orm.jpa.*;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.foundation.repository.FoundationRepository;
import pbl6.ctsv.foundation.repository.ScholarshipScopeRepository;
import pbl6.ctsv.hocbong.kkht.round.entity.*;
import pbl6.ctsv.hocbong.kkht.scope.entity.*;
import static org.assertj.core.api.Assertions.*;

/** Contract 0.3 SQL suite. Dedicated guarded HB DB only; every fixture/mutation rolls back.
 * Real SQL/JPA/provider/audit. Auth is represented by an already resolved synthetic actor.
 * Concurrent multi-session races remain a separate required gate; this suite never claims them.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ScholarshipRoundSqlIT {
    JdbcTemplate jdbc;
    EntityManager em;
    LocalContainerEntityManagerFactoryBean factory;
    TransactionTemplate tx;
    RoundRepository repo;
    RoundService rounds;
    ScholarshipScopeRepository source;
    final ObjectMapper json=new ObjectMapper();
    @BeforeAll void verifiedDatabaseAndHibernateValidation() throws Exception {
        var ds=ScholarshipTestDatabase.migrate();jdbc=new JdbcTemplate(ds);
        factory=new LocalContainerEntityManagerFactoryBean();factory.setDataSource(ds);
        factory.setPackagesToScan("pbl6.ctsv.foundation","pbl6.ctsv.hocbong.kkht.round.entity","pbl6.ctsv.hocbong.kkht.scope.entity");
        factory.setJpaVendorAdapter(new HibernateJpaVendorAdapter());factory.getJpaPropertyMap().put("hibernate.hbm2ddl.auto","validate");factory.afterPropertiesSet();
        var manager=new JpaTransactionManager(factory.getObject());manager.setDataSource(ds);manager.afterPropertiesSet();
        em=SharedEntityManagerCreator.createSharedEntityManager(factory.getObject());tx=new TransactionTemplate(manager);
        repo=new RoundRepository(em,jdbc);var terms=new FoundationRepository(em,jdbc);
        rounds=new RoundService(repo,terms,json,Clock.systemUTC());source=new ScholarshipScopeRepository(jdbc,terms,json);
    }
    @AfterAll void close() {if(factory!=null)factory.destroy();}
    // New creates/PUT0.3 are intentionally closed by contract0.5. Seed historical rows
    // directly, then exercise real reads/replay/upgrade/CAS/history instead of a copied writer.
    @Test void historicalScopeReadsSnapshotEvenWhenItsOldFoundationCohortIsAbsent() {
        fixture(f->{jdbc.update("UPDATE dbo.khoa_hoc SET dang_hien_dien_nguon=0 WHERE id=?",f.cohort());
            var read=writer(repo,List.of()).scope(f.round());assertThat(read.scope().formatVersion()).isEqualTo(1);
            var group=(ScopeDtos.Group)read.scope().groups().getFirst();assertThat(group.majorName()).isEqualTo("SYN legacy");assertThat(group.studentCount()).isEqualTo(2);
        });
    }
    @Test void replayPrecedesCurrentSourceAvailabilityAndKeepsHashAndAudit() {
        fixture(f->{jdbc.update("UPDATE dbo.hoc_ky SET dang_hien_dien_nguon=0 WHERE id=?",f.source());em.clear();
            var service=writer(repo,List.of());var before=rounds.detail(f.round());
            var replay=service.create(command(f),f.key(),f.actor());assertThat(replay.replayed()).isTrue();assertThat(replay.view()).isEqualTo(before);
            assertThat(repo.round(f.round()).getCreationHash()).isEqualTo(ScopeRules.intentHash(command(f)));
            assertThat(count("SELECT COUNT_BIG(*) FROM dbo.hb_nhat_ky WHERE nguoi_dung_id=?",f.actor().userId())).isZero();
        });
    }
    @Test void commandLookupIsBoundToActorOnRealSql() {
        fixture(f->{var service=writer(repo,List.of());assertThat(service.lookup(f.key(),f.actor()).roundId()).isEqualTo(""+f.round());
            assertFailure(()->service.lookup(f.key(),new RoundAccess.Actor(f.otherActor(),null,f.actor().roleId())),404,"NOT_FOUND");});
    }
    @Test void reusedKeyWithAnotherIntentIsRejectedWithoutMutation() {
        fixture(f->{var service=writer(repo,List.of());var before=rounds.detail(f.round());
            assertFailure(()->service.create(new ScopeRules.Create(f.source()+1,"A".repeat(43),new ScopeRules.Selection("all",List.of())),f.key(),f.actor()),409,"IDEMPOTENCY_KEY_REUSED");
            assertThat(rounds.detail(f.round())).isEqualTo(before);});
    }
    @Test void newLegacyCreateIsRejectedBeforeAnySourceOrPartialRoundWrite() {
        fixture(f->{long before=count("SELECT COUNT_BIG(*) FROM dbo.kkht_dot_xet");
            assertFailure(()->writer(repo,List.of()).create(command(f),UUID.randomUUID(),f.actor()),409,"CONTRACT_UPGRADE_REQUIRED");
            assertThat(count("SELECT COUNT_BIG(*) FROM dbo.kkht_dot_xet")).isEqualTo(before);});
    }
    @Test void legacyPutCannotAppendAnotherCohortScopeOrAudit() {
        fixture(f->{var service=writer(repo,List.of());var before=rounds.detail(f.round());
            assertFailure(()->service.update(f.round(),new ScopeRules.Update("A".repeat(43),new ScopeRules.Selection("all",List.of())),before.etag(),f.actor()),409,"CONTRACT_UPGRADE_REQUIRED");
            assertThat(rounds.detail(f.round())).isEqualTo(before);assertThat(count("SELECT COUNT_BIG(*) FROM dbo.kkht_pham_vi_dot WHERE dot_xet_id=?",f.round())).isOne();});
    }
    @Test void stalePutIs412BeforeTheUpgradeResponse() {
        fixture(f->{assertFailure(()->writer(repo,List.of()).update(f.round(),null,"\"stale\"",f.actor()),412,"VERSION_CONFLICT");});
    }
    @Test void nonDraftRootIsReadOnlyEvenInTheCompatibilityWindow() {
        fixture(f->{jdbc.update("UPDATE dbo.kkht_dot_xet SET trang_thai=N'published' WHERE id=?",f.round());em.clear();
            assertFailure(()->writer(repo,List.of()).update(f.round(),null,rounds.detail(f.round()).etag(),f.actor()),409,"ROUND_NOT_EDITABLE");});
    }
    @Test void rootPointerMustBelongToTheSameRound() {
        fixture(f->{var root=repo.round(f.round());long scope=root.getCurrentScopeId();
            var other=new ScholarshipRound();other.setSemesterId(root.getSemesterId());other.setSourceMappingId(root.getSourceMappingId());other.setNumber(2);other.setName("SYN other");other.setStatus("draft");other.setCreatedBy(f.actor().userId());repo.persist(other);
            assertThatThrownBy(()->jdbc.update("UPDATE dbo.kkht_dot_xet SET pham_vi_hien_tai_id=? WHERE id=?",scope,other.getId())).hasMessageContaining("fk_kkht_dot_xet_current_scope");});
    }
    @ParameterizedTest @ValueSource(strings={"kkht_pham_vi_dot","kkht_nhom_pham_vi"})
    void historicalScopeRemainsAppendOnly(String table) {
        fixture(f->{long scope=repo.round(f.round()).getCurrentScopeId();
            String predicate=table.equals("kkht_pham_vi_dot")?"id":"pham_vi_id";
            String column=table.equals("kkht_pham_vi_dot")?"cach_chon":"so_sv_nguon";
            assertThatThrownBy(()->jdbc.update("UPDATE dbo."+table+" SET "+column+"="+column+" WHERE "+predicate+"=?",scope))
                .hasStackTraceContaining("append-only");});
    }
    @Test void failedLegacyFixtureTransactionLeavesNoCommittedRootsOrScopes() {
        long roots=count("SELECT COUNT_BIG(*) FROM dbo.kkht_dot_xet"),scopes=count("SELECT COUNT_BIG(*) FROM dbo.kkht_pham_vi_dot");
        assertThatThrownBy(()->fixture(f->{throw new IllegalStateException("synthetic rollback");})).isInstanceOf(IllegalStateException.class);
        assertThat(count("SELECT COUNT_BIG(*) FROM dbo.kkht_dot_xet")).isEqualTo(roots);assertThat(count("SELECT COUNT_BIG(*) FROM dbo.kkht_pham_vi_dot")).isEqualTo(scopes);
    }
    private ScopeRules.Create command(Fixture f){return new ScopeRules.Create(f.source(),"A".repeat(43),new ScopeRules.Selection("all",List.of()));}
    private ScopeService writer(RoundRepository repository,List<RoundScopeUsage> usages){return new ScopeService(repository,rounds,source,new ScholarshipConfiguration().scholarshipCompletedAssessments(),usages,json,Clock.systemUTC());}
    private void fixture(Consumer<Fixture> action) {
        tx.executeWithoutResult(status->{status.setRollbackOnly();
            assertThat(count("SELECT COUNT_BIG(*) FROM dbo.hoc_ky WHERE ma=N'9410'")).isZero();
            long actor=insert("INSERT dbo.nguoi_dung(dia_chi_email,dang_hoat_dong) OUTPUT INSERTED.id VALUES(?,1)","SYN-HB05-legacy-"+UUID.randomUUID()+"@example.invalid");
            long other=insert("INSERT dbo.nguoi_dung(dia_chi_email,dang_hoat_dong) OUTPUT INSERTED.id VALUES(?,1)","SYN-HB05-other-"+UUID.randomUUID()+"@example.invalid");
            long role=jdbc.queryForObject("SELECT id FROM dbo.vai_tro WHERE ma=N'hoc_bong_chuyen_vien'",Long.class);
            long term=insert("INSERT dbo.hoc_ky(ma,ngay_bat_dau) OUTPUT INSERTED.id VALUES(N'9410','2094-08-01')");
            long cohort=insert("INSERT dbo.khoa_hoc(ma) OUTPUT INSERTED.id VALUES(?)","SYN-legacy-"+UUID.randomUUID());
            long major=insert("INSERT dbo.nganh_noi_bo(ma) OUTPUT INSERTED.id VALUES(?)","SYN-legacy-"+UUID.randomUUID());
            var now=OffsetDateTime.now(java.time.ZoneOffset.UTC);
            var semester=new ScholarshipSemester();semester.setAcademicYear("2094-2095");semester.setSemesterOrder(1);semester.setStartDate(java.time.LocalDate.of(2094,8,1));semester.setStatus("draft");repo.persist(semester);
            var mapping=new SourceSemesterMapping();mapping.setSourceSystem("CTSV");mapping.setSourceKind("ctsv_hoc_ky_id");mapping.setSourceSemesterCode(""+term);mapping.setSemesterId(semester.getId());mapping.setConfirmedBy(actor);mapping.setConfirmedAt(now);repo.persist(mapping);
            UUID key=UUID.randomUUID();var command=new ScopeRules.Create(term,"A".repeat(43),new ScopeRules.Selection("all",List.of()));
            var root=new ScholarshipRound();root.setSemesterId(semester.getId());root.setSourceMappingId(mapping.getId());root.setNumber(1);root.setName("SYN legacy");root.setStatus("draft");root.setCreatedBy(actor);root.setCreationRequestId(key);root.setCreationHash(ScopeRules.intentHash(command));repo.persist(root);
            var scope=new RoundScopeVersion();scope.setRoundId(root.getId());scope.setRevision(1);scope.setMode("all");scope.setCatalogRevision("A".repeat(43));scope.setCreatedBy(actor);scope.setCreatedAt(now);repo.persist(scope);
            var group=new RoundScopeGroup();group.setScopeId(scope.getId());group.setCohortId(cohort);group.setMajorId(major);group.setMajorName("SYN legacy");group.setStudentCount(2);repo.persist(group);
            repo.changeScope(root.getId(),repo.lockRound(root.getId()),scope.getId());
            action.accept(new Fixture(term,new RoundAccess.Actor(actor,null,role),other,root.getId(),cohort,key));
        });
    }
    private long insert(String sql,Object...args){return jdbc.queryForObject(sql,Long.class,args);}
    private long count(String sql,Object...args){return jdbc.queryForObject(sql,Long.class,args);}
    private void assertFailure(Runnable work,int status,String code){assertThatThrownBy(work::run).isInstanceOfSatisfying(RoundFailure.class,e->{assertThat(e.status).isEqualTo(status);assertThat(e.code).isEqualTo(code);});}
    private record Fixture(long source,RoundAccess.Actor actor,long otherActor,long round,long cohort,UUID key){}
}

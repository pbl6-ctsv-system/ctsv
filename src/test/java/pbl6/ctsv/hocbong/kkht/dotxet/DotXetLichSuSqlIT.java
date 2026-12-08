package pbl6.ctsv.hocbong.kkht.dotxet;
import pbl6.ctsv.hocbong.kkht.dotxet.idempotency.YDinhTaoDotXetHasher;
import pbl6.ctsv.hocbong.access.HocBongAccess;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.dotxet.config.DotXetConfiguration;
import pbl6.ctsv.hocbong.kkht.dotxet.dto.DotXetDtos;
import pbl6.ctsv.hocbong.kkht.dotxet.entity.DotXet;
import pbl6.ctsv.hocbong.kkht.dotxet.repository.DotXetRepository;
import pbl6.ctsv.hocbong.kkht.dotxet.service.DauVaoDotXetService;
import pbl6.ctsv.hocbong.kkht.dotxet.service.TruyVanDotXetService;
import pbl6.ctsv.hocbong.kkht.dotxet.validation.DauVaoDotXetValidator;
import pbl6.ctsv.hocbong.kkht.hocky.entity.AnhXaHocKyNguon;
import pbl6.ctsv.hocbong.kkht.hocky.entity.HocKyHocBong;
import pbl6.ctsv.hocbong.kkht.hocky.repository.HocKyRepository;
import pbl6.ctsv.hocbong.kkht.hocky.service.HocKyService;
import pbl6.ctsv.hocbong.kkht.phamvi.dto.PhamViDtos;
import pbl6.ctsv.hocbong.kkht.phamvi.entity.NhomPhamVi;
import pbl6.ctsv.hocbong.kkht.phamvi.entity.PhienPhamViDotXet;
import pbl6.ctsv.hocbong.kkht.phamvi.validation.PhamViValidator;
import pbl6.ctsv.hocbong.nhatky.NhatKyHocBongWriter;
import pbl6.ctsv.hocbong.kkht.round.ScholarshipTestDatabase;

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
import static org.assertj.core.api.Assertions.*;

/** Contract 0.3 SQL suite. Dedicated guarded HB DB only; every fixture/mutation rolls back.
 * Real SQL/JPA/provider/ghiNhatKy. Auth is represented by an already resolved synthetic actor.
 * Concurrent multi-session races remain a separate required gate; this suite never claims them.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class DotXetLichSuSqlIT {
    JdbcTemplate jdbc;
    EntityManager em;
    LocalContainerEntityManagerFactoryBean factory;
    TransactionTemplate tx;
    DotXetRepository repo;
    TruyVanDotXetService truyVanDotXet;
    ScholarshipScopeRepository source;
    final ObjectMapper json=new ObjectMapper();
    @BeforeAll void verifiedDatabaseAndHibernateValidation() throws Exception {
        var ds=ScholarshipTestDatabase.migrate();jdbc=new JdbcTemplate(ds);
        factory=new LocalContainerEntityManagerFactoryBean();factory.setDataSource(ds);
        factory.setPackagesToScan("pbl6.ctsv.foundation","pbl6.ctsv.hocbong","pbl6.ctsv.hocbong");
        factory.setJpaVendorAdapter(new HibernateJpaVendorAdapter());factory.getJpaPropertyMap().put("hibernate.hbm2ddl.auto","validate");factory.afterPropertiesSet();
        var manager=new JpaTransactionManager(factory.getObject());manager.setDataSource(ds);manager.afterPropertiesSet();
        em=SharedEntityManagerCreator.createSharedEntityManager(factory.getObject());tx=new TransactionTemplate(manager);
        repo=new DotXetRepository(em,jdbc);var terms=new FoundationRepository(em,jdbc);
        truyVanDotXet=new TruyVanDotXetService(repo,new HocKyRepository(em),new HocKyService(new HocKyRepository(em),terms,Clock.systemUTC()),RefactorSqlFixtureServices.phamVi(em,jdbc,json),json);source=new ScholarshipScopeRepository(jdbc,terms,json);
    }
    @AfterAll void close() {if(factory!=null)factory.destroy();}
    @Test void listsAllRoundNumbersWithinSemesterAndKeepsPageBoundaries() {
        fixture(f->{
            var first=repo.dotXet(f.dotXet());var second=new DotXet();
            second.setHocKyId(first.getHocKyId());second.setSourceMappingId(first.getSourceMappingId());
            second.setNumber(2);second.setName("SYN legacy second");second.setStatus("draft");second.setCreatedBy(f.actor().userId());
            second.setMaLenhTao(UUID.randomUUID());second.setBamLenhTao(first.getBamLenhTao());repo.persist(second);
            var page=truyVanDotXet.list(first.getHocKyId(),null,new int[]{0,1});
            assertThat(page.totalElements()).isEqualTo(2);assertThat(page.items()).extracting(DotXetDtos.TomTatDotXet::id).containsExactly(""+f.dotXet());
            var next=truyVanDotXet.list(first.getHocKyId(),null,new int[]{1,1});
            assertThat(next.totalElements()).isEqualTo(2);assertThat(next.items()).extracting(DotXetDtos.TomTatDotXet::id).containsExactly(""+second.getId());
            assertThat(truyVanDotXet.list(null,f.source(),new int[]{0,20}).items()).extracting(DotXetDtos.TomTatDotXet::number).containsExactly(1,2);
        });
    }
    // New creates/PUT0.3 are intentionally closed by contract0.5. Seed historical rows
    // directly, then exercise real reads/replay/upgrade/CAS/history instead of a copied writer.
    @Test void historicalScopeReadsSnapshotEvenWhenItsOldFoundationCohortIsAbsent() {
        fixture(f->{jdbc.update("UPDATE dbo.khoa_hoc SET dang_hien_dien_nguon=0 WHERE id=?",f.cohort());
            var read=truyVanDotXet.phamVi(f.dotXet());assertThat(read.phamVi().formatVersion()).isEqualTo(1);
            var group=(PhamViDtos.Group)read.phamVi().groups().getFirst();assertThat(group.majorName()).isEqualTo("SYN legacy");assertThat(group.studentCount()).isEqualTo(2);
        });
    }
    @Test void replayPrecedesCurrentSourceAvailabilityAndKeepsHashAndAudit() {
        fixture(f->{jdbc.update("UPDATE dbo.hoc_ky SET dang_hien_dien_nguon=0 WHERE id=?",f.source());em.clear();
            var service=writer(repo);var before=truyVanDotXet.detail(f.dotXet());
            var replay=service.create(command(f),f.key(),f.actor());assertThat(replay.replayed()).isTrue();assertThat(replay.view()).isEqualTo(before);
            assertThat(repo.dotXet(f.dotXet()).getBamLenhTao()).isEqualTo(YDinhTaoDotXetHasher.bamYDinh03(command(f)));
            assertThat(count("SELECT COUNT_BIG(*) FROM dbo.hb_nhat_ky WHERE nguoi_dung_id=?",f.actor().userId())).isZero();
        });
    }
    @Test void commandLookupIsBoundToActorOnRealSql() {
        fixture(f->{var service=writer(repo);assertThat(truyVanDotXet.lookup(f.key(),f.actor()).dotXetId()).isEqualTo(""+f.dotXet());
            assertFailure(()->truyVanDotXet.lookup(f.key(),new HocBongAccess.Actor(f.otherActor(),null,f.actor().roleId())),404,"NOT_FOUND");});
    }
    @Test void reusedKeyWithAnotherIntentIsRejectedWithoutMutation() {
        fixture(f->{var service=writer(repo);var before=truyVanDotXet.detail(f.dotXet());
            assertFailure(()->service.create(new DauVaoDotXetValidator.Create(f.source()+1,"A".repeat(43),new PhamViValidator.Selection("all",List.of())),f.key(),f.actor()),409,"IDEMPOTENCY_KEY_REUSED");
            assertThat(truyVanDotXet.detail(f.dotXet())).isEqualTo(before);});
    }
    @Test void newLegacyCreateIsRejectedBeforeAnySourceOrPartialRoundWrite() {
        fixture(f->{long before=count("SELECT COUNT_BIG(*) FROM dbo.kkht_dot_xet");
            assertFailure(()->writer(repo).create(command(f),UUID.randomUUID(),f.actor()),409,"CONTRACT_UPGRADE_REQUIRED");
            assertThat(count("SELECT COUNT_BIG(*) FROM dbo.kkht_dot_xet")).isEqualTo(before);});
    }
    @Test void legacyPutCannotAppendAnotherCohortScopeOrAudit() {
        fixture(f->{var service=writer(repo);var before=truyVanDotXet.detail(f.dotXet());
            assertFailure(()->service.update(f.dotXet(),new DauVaoDotXetValidator.Update("A".repeat(43),new PhamViValidator.Selection("all",List.of())),before.etag(),f.actor()),409,"CONTRACT_UPGRADE_REQUIRED");
            assertThat(truyVanDotXet.detail(f.dotXet())).isEqualTo(before);assertThat(count("SELECT COUNT_BIG(*) FROM dbo.kkht_pham_vi_dot WHERE dot_xet_id=?",f.dotXet())).isOne();});
    }
    @Test void stalePutIs412BeforeTheUpgradeResponse() {
        fixture(f->{assertFailure(()->writer(repo).update(f.dotXet(),null,"\"stale\"",f.actor()),412,"VERSION_CONFLICT");});
    }
    @Test void nonDraftRootIsReadOnlyEvenInTheCompatibilityWindow() {
        fixture(f->{jdbc.update("UPDATE dbo.kkht_dot_xet SET trang_thai=N'published' WHERE id=?",f.dotXet());em.clear();
            assertFailure(()->writer(repo).update(f.dotXet(),null,truyVanDotXet.detail(f.dotXet()).etag(),f.actor()),409,"ROUND_NOT_EDITABLE");});
    }
    @Test void rootPointerMustBelongToTheSameRound() {
        fixture(f->{var root=repo.dotXet(f.dotXet());long phamVi=root.getPhamViHienTaiId();
            var other=new DotXet();other.setHocKyId(root.getHocKyId());other.setSourceMappingId(root.getSourceMappingId());other.setNumber(2);other.setName("SYN other");other.setStatus("draft");other.setCreatedBy(f.actor().userId());repo.persist(other);
            assertThatThrownBy(()->jdbc.update("UPDATE dbo.kkht_dot_xet SET pham_vi_hien_tai_id=? WHERE id=?",phamVi,other.getId())).hasMessageContaining("fk_kkht_dot_xet_current_scope");});
    }
    @ParameterizedTest @ValueSource(strings={"kkht_pham_vi_dot","kkht_nhom_pham_vi"})
    void historicalScopeRemainsAppendOnly(String table) {
        fixture(f->{long phamVi=repo.dotXet(f.dotXet()).getPhamViHienTaiId();
            String predicate=table.equals("kkht_pham_vi_dot")?"id":"pham_vi_id";
            String column=table.equals("kkht_pham_vi_dot")?"cach_chon":"so_sv_nguon";
            assertThatThrownBy(()->jdbc.update("UPDATE dbo."+table+" SET "+column+"="+column+" WHERE "+predicate+"=?",phamVi))
                .hasStackTraceContaining("append-only");});
    }
    @Test void failedLegacyFixtureTransactionLeavesNoCommittedRootsOrScopes() {
        long roots=count("SELECT COUNT_BIG(*) FROM dbo.kkht_dot_xet"),cacPhamVi=count("SELECT COUNT_BIG(*) FROM dbo.kkht_pham_vi_dot");
        assertThatThrownBy(()->fixture(f->{throw new IllegalStateException("synthetic rollback");})).isInstanceOf(IllegalStateException.class);
        assertThat(count("SELECT COUNT_BIG(*) FROM dbo.kkht_dot_xet")).isEqualTo(roots);assertThat(count("SELECT COUNT_BIG(*) FROM dbo.kkht_pham_vi_dot")).isEqualTo(cacPhamVi);
    }
    private DauVaoDotXetValidator.Create command(Fixture f){return new DauVaoDotXetValidator.Create(f.source(),"A".repeat(43),new PhamViValidator.Selection("all",List.of()));}
    private DauVaoDotXetService writer(DotXetRepository repository){return new DauVaoDotXetService(repository,truyVanDotXet,new HocKyRepository(em),new HocKyService(new HocKyRepository(em),new FoundationRepository(em,jdbc),Clock.systemUTC()),RefactorSqlFixtureServices.phamVi(em,new HocKyService(new HocKyRepository(em),new FoundationRepository(em,jdbc),Clock.systemUTC()),source,new DotXetConfiguration().ketQuaXetHoanTatAccess(em,jdbc,new pbl6.ctsv.hocbong.kkht.dotxet.repository.DotXetRepository(em,jdbc),json),json),new DotXetConfiguration().ketQuaXetHoanTatAccess(em,jdbc,new pbl6.ctsv.hocbong.kkht.dotxet.repository.DotXetRepository(em,jdbc),json),null,List.of(),new NhatKyHocBongWriter(em,json),Clock.systemUTC());}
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
            var hocKy=new HocKyHocBong();hocKy.setAcademicYear("2094-2095");hocKy.setSemesterOrder(1);hocKy.setStartDate(java.time.LocalDate.of(2094,8,1));hocKy.setStatus("draft");repo.persist(hocKy);
            var anhXa=new AnhXaHocKyNguon();anhXa.setSourceSystem("CTSV");anhXa.setSourceKind("ctsv_hoc_ky_id");anhXa.setSourceSemesterCode(""+term);anhXa.setHocKyId(hocKy.getId());anhXa.setConfirmedBy(actor);anhXa.setConfirmedAt(now);repo.persist(anhXa);
            UUID key=UUID.randomUUID();var command=new DauVaoDotXetValidator.Create(term,"A".repeat(43),new PhamViValidator.Selection("all",List.of()));
            var root=new DotXet();root.setHocKyId(hocKy.getId());root.setSourceMappingId(anhXa.getId());root.setNumber(1);root.setName("SYN legacy");root.setStatus("draft");root.setCreatedBy(actor);root.setMaLenhTao(key);root.setBamLenhTao(YDinhTaoDotXetHasher.bamYDinh03(command));repo.persist(root);
            var phamVi=new PhienPhamViDotXet();phamVi.setDotXetId(root.getId());phamVi.setRevision(1);phamVi.setMode("all");phamVi.setCatalogRevision("A".repeat(43));phamVi.setCreatedBy(actor);phamVi.setCreatedAt(now);repo.persist(phamVi);
            var group=new NhomPhamVi();group.setPhamViId(phamVi.getId());group.setCohortId(cohort);group.setMajorId(major);group.setMajorName("SYN legacy");group.setStudentCount(2);repo.persist(group);
            RefactorSqlFixtureServices.ganPhamViLichSu(em,jdbc,root.getId(),repo.khoaDotXet(root.getId()),phamVi.getId());
            action.accept(new Fixture(term,new HocBongAccess.Actor(actor,null,role),other,root.getId(),cohort,key));
        });
    }
    private long insert(String sql,Object...args){return jdbc.queryForObject(sql,Long.class,args);}
    private long count(String sql,Object...args){return jdbc.queryForObject(sql,Long.class,args);}
    private void assertFailure(Runnable work,int status,String code){assertThatThrownBy(work::run).isInstanceOfSatisfying(HocBongFailure.class,e->{assertThat(e.status()).isEqualTo(status);assertThat(e.code()).isEqualTo(code);});}
    private record Fixture(long source,HocBongAccess.Actor actor,long otherActor,long dotXet,long cohort,UUID key){}
}

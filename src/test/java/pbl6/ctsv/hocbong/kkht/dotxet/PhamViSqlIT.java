package pbl6.ctsv.hocbong.kkht.dotxet;
import pbl6.ctsv.hocbong.kkht.dotxet.idempotency.YDinhTaoDotXetHasher;
import pbl6.ctsv.hocbong.access.HocBongAccess;
import pbl6.ctsv.hocbong.exception.HocBongFailure;
import pbl6.ctsv.hocbong.kkht.dotxet.config.DotXetConfiguration;
import pbl6.ctsv.hocbong.kkht.dotxet.controller.DotXetController;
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
import pbl6.ctsv.hocbong.kkht.phamvi.entity.PhienPhamViDotXet;
import pbl6.ctsv.hocbong.kkht.phamvi.repository.PhamViRepository;
import pbl6.ctsv.hocbong.kkht.phamvi.validation.PhamViValidator;
import pbl6.ctsv.hocbong.nhatky.NhatKyHocBongWriter;
import pbl6.ctsv.hocbong.validation.HocBongEtagGuard;
import pbl6.ctsv.hocbong.web.HocBongErrors;
import pbl6.ctsv.hocbong.kkht.round.ScholarshipTestDatabase;
import pbl6.ctsv.hocbong.kkht.cauhinh.quytac.QuyTacSqlFixtures;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityManager;
import java.time.*;
import java.util.*;
import java.util.function.Consumer;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.orm.jpa.*;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.foundation.repository.FoundationRepository;
import pbl6.ctsv.foundation.repository.ScholarshipScopeRepository;
import static org.assertj.core.api.Assertions.*;

/** HB04-002/003/009/011/013/014/038 phamVi portion. Real SQL/JPA/provider/CAS;
 * actor already resolved, no full 0.4 dotXet writer. Every phamVi/ghiNhatKy fixture rolls back. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class PhamViSqlIT {
    javax.sql.DataSource ds;
    JdbcTemplate jdbc;
    EntityManager em;
    LocalContainerEntityManagerFactoryBean factory;
    TransactionTemplate tx;
    JpaTransactionManager manager;
    DotXetRepository repo;
    TruyVanDotXetService truyVanDotXet;
    DauVaoDotXetService dauVaoDotXet;
    final ObjectMapper json=new ObjectMapper();
    final PhamViValidator.ProgramSelection all=new PhamViValidator.ProgramSelection("all",List.of());
    @BeforeAll void guardedCurrentSchemaAndHibernate() throws Exception {
        ds=ScholarshipTestDatabase.source();
        var flyway=Flyway.configure().dataSource(ds).cleanDisabled(true).load();flyway.validate();
        assertThat(flyway.info().pending()).isEmpty();
        jdbc=new JdbcTemplate(ds);factory=new LocalContainerEntityManagerFactoryBean();factory.setDataSource(ds);
        factory.setPackagesToScan("pbl6.ctsv.foundation","pbl6.ctsv.hocbong","pbl6.ctsv.hocbong");
        factory.setJpaVendorAdapter(new HibernateJpaVendorAdapter());factory.getJpaPropertyMap().put("hibernate.hbm2ddl.auto","validate");factory.afterPropertiesSet();
        manager=new JpaTransactionManager(factory.getObject());manager.setDataSource(ds);manager.afterPropertiesSet();
        em=SharedEntityManagerCreator.createSharedEntityManager(factory.getObject());tx=new TransactionTemplate(manager);repo=new DotXetRepository(em,jdbc);
        var terms=new FoundationRepository(em,jdbc);truyVanDotXet=new TruyVanDotXetService(repo,new HocKyRepository(em),new HocKyService(new HocKyRepository(em),terms,Clock.systemUTC()),RefactorSqlFixtureServices.phamVi(em,jdbc,json),json);
        var source=new ScholarshipScopeRepository(jdbc,terms,json);
        dauVaoDotXet=new DauVaoDotXetService(repo,truyVanDotXet,new HocKyRepository(em),new HocKyService(new HocKyRepository(em),new FoundationRepository(em,jdbc),Clock.systemUTC()),RefactorSqlFixtureServices.phamVi(em,new HocKyService(new HocKyRepository(em),new FoundationRepository(em,jdbc),Clock.systemUTC()),source,new DotXetConfiguration().ketQuaXetHoanTatAccess(em,jdbc,new pbl6.ctsv.hocbong.kkht.dotxet.repository.DotXetRepository(em,jdbc),json),json),new DotXetConfiguration().ketQuaXetHoanTatAccess(em,jdbc,new pbl6.ctsv.hocbong.kkht.dotxet.repository.DotXetRepository(em,jdbc),json),null,List.of(),new NhatKyHocBongWriter(em,json),Clock.systemUTC());
    }
    @AfterAll void close() {if(factory!=null)factory.destroy();}
    @Test void realCatalogAppendAndReadbackKeepTwoProgramsAndSnapshotLabels() {
        fixture(f->{
            var catalog=RefactorSqlFixtureServices.phamVi(em,jdbc,json).catalog(f.term(),f.major(),null,null,new int[]{0,20});
            assertThat(catalog.formatVersion()).isEqualTo(3);
            assertThat(catalog.items()).extracting(PhamViDtos.Programme::programId).containsExactly(""+f.p1(),""+f.p2());
            assertThat(json.valueToTree(catalog).at("/items/0").has("studentCount")).isFalse();
            assertThat(RefactorSqlFixtureServices.phamVi(em,jdbc,json).catalog(f.term(),f.major(),f.p2(),"Kỹ sư",new int[]{0,1}).items()).hasSize(1);
            assertThat(RefactorSqlFixtureServices.phamVi(em,jdbc,json).catalog(f.term(),null,null,null,new int[]{1,1}).catalogRevision()).isEqualTo(catalog.catalogRevision());
            repo.khoaGhi();var before=truyVanDotXet.detail(f.dotXet());
            assertScopeApi(f,0,before.etag());
            HocBongEtagGuard.match(before.etag(),before.etag());byte[] tag=repo.khoaDotXet(f.dotXet());
            var next=RefactorSqlFixtureServices.phamVi(em,jdbc,json).themPhien(f.dotXet(),1,RefactorSqlFixtureServices.phamVi(em,jdbc,json).xacDinhPhamVi(f.term(),catalog.catalogRevision(),all,f.period()),f.actor(),OffsetDateTime.now(ZoneOffset.UTC));
            repo.changeInputs(f.dotXet(),tag,next.getId(),f.quyTac(),false,"KHONG_LOC",1);
            var saved=truyVanDotXet.phamVi(f.dotXet());
            assertThat(saved.roundEtag()).isEqualTo(truyVanDotXet.detail(f.dotXet()).etag()).isNotEqualTo(before.etag());
            assertThat(saved.phamVi().formatVersion()).isEqualTo(3);
            assertThat(saved.phamVi().groups()).hasSize(2);
            assertThat(saved.phamVi().groups()).extracting(PhamViDtos.SnapshotGroup::studentCount).containsExactly(2,1);
            assertScopeApi(f,3,saved.roundEtag());
            assertThat(json.valueToTree(saved).at("/scope/groups/0/programId").asText()).isEqualTo(""+f.p1());
            jdbc.update("UPDATE dbo.chuong_trinh_dao_tao SET ten=N'changed source' WHERE id=?",f.p1());
            em.clear();
            assertThat(json.valueToTree(truyVanDotXet.phamVi(f.dotXet())).at("/scope/groups/0/programName").asText()).isEqualTo("SYN Cử nhân");
            assertThat(repo.dotXet(f.dotXet()).getMaLenhTao()).isEqualTo(f.key());
            assertThat(repo.dotXet(f.dotXet()).getBamLenhTao()).isEqualTo(f.hash());
            assertThatThrownBy(()->HocBongEtagGuard.match(truyVanDotXet.detail(f.dotXet()).etag(),before.etag()))
                .isInstanceOfSatisfying(HocBongFailure.class,e->assertThat(e.status()).isEqualTo(412));
        });
    }
    @Test void staleRevisionAndWrongTripleLeaveRootScopeAndAuditUntouched() {
        fixture(f->{
            var before=truyVanDotXet.detail(f.dotXet());
            var rev=RefactorSqlFixtureServices.phamVi(em,jdbc,json).catalog(f.term(),null,null,null,new int[]{0,20}).catalogRevision();
            assertCode(()->RefactorSqlFixtureServices.phamVi(em,jdbc,json).xacDinhPhamVi(f.term(),rev,new PhamViValidator.ProgramSelection("groups",List.of(new PhamViValidator.ProgramKey(f.major()+1000,f.p1()))),f.period()),"SCOPE_GROUP_UNAVAILABLE");
            jdbc.update("UPDATE dbo.chuong_trinh_dao_tao SET loai_ctdt_nguon=N'unknown' WHERE id=?",f.p1());em.clear();
            assertCode(()->RefactorSqlFixtureServices.phamVi(em,jdbc,json).xacDinhPhamVi(f.term(),rev,all,f.period()),"SCOPE_SOURCE_CHANGED");
            assertThat(truyVanDotXet.phamVi(f.dotXet()).phamVi()).isNull();assertThat(truyVanDotXet.detail(f.dotXet())).isEqualTo(before);
            assertThat(count("SELECT COUNT_BIG(*) FROM dbo.kkht_pham_vi_dot WHERE dot_xet_id=?",f.dotXet())).isZero();
            assertThat(count("SELECT COUNT_BIG(*) FROM dbo.hb_nhat_ky WHERE nguoi_dung_id=?",f.actor().userId())).isZero();
        });
    }
    @Test void failedAuditRollsBackAppendedScopeGroupsAndPointerTogether() {
        long scopesBefore=count("SELECT COUNT_BIG(*) FROM dbo.kkht_pham_vi_dot");
        long groupsBefore=count("SELECT COUNT_BIG(*) FROM dbo.kkht_nhom_pham_vi");
        assertThatThrownBy(()->fixture(f->{
            repo.khoaGhi();byte[] tag=repo.khoaDotXet(f.dotXet());
            var rev=RefactorSqlFixtureServices.phamVi(em,jdbc,json).catalog(f.term(),null,null,null,new int[]{0,20}).catalogRevision();
            var phamVi=RefactorSqlFixtureServices.phamVi(em,jdbc,json).themPhien(f.dotXet(),1,RefactorSqlFixtureServices.phamVi(em,jdbc,json).xacDinhPhamVi(f.term(),rev,all,f.period()),f.actor(),OffsetDateTime.now(ZoneOffset.UTC));
            repo.changeInputs(f.dotXet(),tag,phamVi.getId(),f.quyTac(),false,"KHONG_LOC",1);
            new NhatKyHocBongWriter(em,json).ghi(new NhatKyHocBongWriter.SuKien(f.actor().userId(),-1L,"kkht_dot_xet",f.dotXet(),
                "semester:"+f.period(),"synthetic.fault",null,Map.of(),OffsetDateTime.now(ZoneOffset.UTC),UUID.randomUUID()));
        })).isInstanceOf(RuntimeException.class).hasStackTraceContaining("fk_hb_nhat_ky_vai_tro");
        assertThat(count("SELECT COUNT_BIG(*) FROM dbo.kkht_pham_vi_dot")).isEqualTo(scopesBefore);
        assertThat(count("SELECT COUNT_BIG(*) FROM dbo.kkht_nhom_pham_vi")).isEqualTo(groupsBefore);
    }
    @Test void legacySnapshotIsPreservedWhenInternalAppendCreatesV2() {
        fixture(f->{
            long legacyCohort=insert("INSERT dbo.khoa_hoc(ma) OUTPUT INSERTED.id VALUES(?)",f.prefix()+"-LEGACY");
            long legacyMajor=insert("INSERT dbo.nganh_noi_bo(ma,ten) OUTPUT INSERTED.id VALUES(?,N'SYN legacy major')",f.prefix()+"-OLD");
            var legacy=new pbl6.ctsv.hocbong.kkht.phamvi.entity.PhienPhamViDotXet();legacy.setDotXetId(f.dotXet());legacy.setRevision(1);
            legacy.setMode("all");legacy.setCatalogRevision("A".repeat(43));legacy.setCreatedBy(f.actor().userId());legacy.setCreatedAt(OffsetDateTime.now(ZoneOffset.UTC));repo.persist(legacy);
            long phamVi=legacy.getId();
            jdbc.update("INSERT dbo.kkht_nhom_pham_vi(pham_vi_id,khoa_hoc_id,nganh_noi_bo_id,ma_nganh_snapshot,ten_nganh_snapshot,so_sv_nguon) VALUES(?,?,?,N'OLD',N'SYN legacy major',7)",phamVi,legacyCohort,legacyMajor);
            RefactorSqlFixtureServices.ganPhamViLichSu(em,jdbc,f.dotXet(),repo.khoaDotXet(f.dotXet()),phamVi);
            var before=truyVanDotXet.phamVi(f.dotXet());
            assertScopeApi(f,1,before.roundEtag());
            assertThat(before.phamVi().formatVersion()).isEqualTo(1);
            assertThat(json.valueToTree(before).at("/scope/groups/0/majorId").asText()).isEqualTo(""+legacyMajor);
            assertThat(json.valueToTree(before).at("/scope/groups/0").has("nationalMajorId")).isFalse();
            var rev=RefactorSqlFixtureServices.phamVi(em,jdbc,json).catalog(f.term(),null,null,null,new int[]{0,20}).catalogRevision();
            var next=RefactorSqlFixtureServices.phamVi(em,jdbc,json).themPhien(f.dotXet(),2,RefactorSqlFixtureServices.phamVi(em,jdbc,json).xacDinhPhamVi(f.term(),rev,all,f.period()),f.actor(),OffsetDateTime.now(ZoneOffset.UTC));
            repo.changeInputs(f.dotXet(),repo.khoaDotXet(f.dotXet()),next.getId(),f.quyTac(),false,"KHONG_LOC",1);
            assertThat(truyVanDotXet.phamVi(f.dotXet()).phamVi().formatVersion()).isEqualTo(3);
            assertThat(new PhamViRepository(em).phamVi(phamVi).getFormatVersion()).isEqualTo((byte)1);
            assertThat(new PhamViRepository(em).cacNhomPhamVi(phamVi).getFirst().getMajorId()).isEqualTo(legacyMajor);
        });
    }
    @Test void nativeCasRejectsOldRowversionWithoutMovingThePointer() {
        fixture(f->{
            repo.khoaGhi();byte[] stale=repo.khoaDotXet(f.dotXet());
            var rev=RefactorSqlFixtureServices.phamVi(em,jdbc,json).catalog(f.term(),null,null,null,new int[]{0,20}).catalogRevision();
            var next=RefactorSqlFixtureServices.phamVi(em,jdbc,json).themPhien(f.dotXet(),1,RefactorSqlFixtureServices.phamVi(em,jdbc,json).xacDinhPhamVi(f.term(),rev,all,f.period()),f.actor(),OffsetDateTime.now(ZoneOffset.UTC));
            jdbc.update("UPDATE dbo.kkht_dot_xet SET ten_dot=ten_dot+N' changed' WHERE id=?",f.dotXet());em.clear();
            assertThatThrownBy(()->repo.changeInputs(f.dotXet(),stale,next.getId(),f.quyTac(),false,"KHONG_LOC",1)).isInstanceOfSatisfying(HocBongFailure.class,e->assertThat(e.status()).isEqualTo(412));
            assertThat(repo.dotXet(f.dotXet()).getPhamViHienTaiId()).isNull();
        });
    }
    @Test void roundWriteFenceBlocksASecondSessionUntilCallerFinishes() throws Exception {
        tx.executeWithoutResult(status->{
            status.setRollbackOnly();
            // SQL Server starts an implicit transaction on a table read, as Auth/Foundation do
            // before production scope commands. A metadata-only SP call does not start one.
            jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.vai_tro",Long.class);
            assertThat(jdbc.queryForObject("SELECT @@TRANCOUNT",Integer.class)).isGreaterThan(0);
            repo.khoaGhi();
            try { assertThat(secondSessionFence(300)).as("a real competing transaction must time out").isEqualTo(-1); }
            catch(java.sql.SQLException failure) {throw new AssertionError(failure);}
        });
        assertThat(secondSessionFence(2000)).as("transaction fence released after rollback").isGreaterThanOrEqualTo(0);
    }
    private int secondSessionFence(int timeout) throws java.sql.SQLException {
        try(var connection=ds.getConnection()) {
            connection.setAutoCommit(false);
            try(var begin=connection.createStatement();var statement=connection.prepareStatement("""
                DECLARE @result int;
                EXEC @result=sys.sp_getapplock @Resource=N'ctsv.hocbong.kkht.rounds',
                    @LockMode='Exclusive',@LockOwner='Transaction',@LockTimeout=?;
                SELECT @result
                """)) {
                try(var rows=begin.executeQuery("SELECT TOP (1) id FROM dbo.vai_tro")) {assertThat(rows.next()).isTrue();}
                statement.setInt(1,timeout);
                try(var rows=statement.executeQuery()) {assertThat(rows.next()).isTrue();return rows.getInt(1);}
            } finally {connection.rollback();}
        }
    }
    private void fixture(Consumer<Fixture> work) {
        tx.executeWithoutResult(status->{status.setRollbackOnly();work.accept(createFixture());});
    }
    /** SQL-backed MockMvc readback with the real controller/access/service/repository/TX;
     * only public Auth and identity/role timHocKyNguon are synthetic. Separate test covers TCP HTTP wire. */
    private void assertScopeApi(Fixture f,int format,String tag) {
        var auth=org.mockito.Mockito.mock(pbl6.ctsv.auth.AuthAccess.class);
        var identities=org.mockito.Mockito.mock(pbl6.ctsv.foundation.api.FoundationAccess.class);
        var roles=org.mockito.Mockito.mock(pbl6.ctsv.foundation.api.FoundationRoleAccess.class);
        var principal=new pbl6.ctsv.auth.AuthAccess.Principal("synthetic",UUID.randomUUID(),0);
        org.mockito.Mockito.when(auth.verifyAccessToken("synthetic")).thenReturn(principal);
        org.mockito.Mockito.when(identities.identify(principal,false)).thenReturn(new pbl6.ctsv.foundation.api.FoundationAccess.Identity(f.actor().userId(),null,principal));
        org.mockito.Mockito.when(roles.findActiveGlobalRole(f.actor().userId(),"HOC_BONG","cv_ctsv"))
            .thenReturn(Optional.of(new pbl6.ctsv.foundation.api.FoundationRoleAccess.ActiveRole(f.actor().roleId())));
        var mvc=org.springframework.test.web.servlet.setup.MockMvcBuilders.standaloneSetup(
            new DotXetController(auth,new HocBongAccess(manager,identities,roles,pbl6.ctsv.hocbong.access.HocBongAuthzFixture.port()),truyVanDotXet,new HocKyService(new HocKyRepository(em),new FoundationRepository(em,jdbc),Clock.systemUTC()),json,dauVaoDotXet,RefactorSqlFixtureServices.phamVi(em,jdbc,json),null,null))
            .setControllerAdvice(new HocBongErrors(),new HocBongErrors.MethodErrors()).build();
        Assertions.assertDoesNotThrow(()->{
            var response=mvc.perform(org.springframework.test.web.servlet.request.MockMvcRequestBuilders
                .get(DotXetController.BASE+"/kkht/dot-xet/"+f.dotXet()+"/pham-vi").header("Authorization","Bearer synthetic"))
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.status().isOk())
                .andExpect(org.springframework.test.web.servlet.result.MockMvcResultMatchers.header().string("Cache-Control","no-store"))
                .andReturn().getResponse();
            var body=json.readTree(response.getContentAsString(java.nio.charset.StandardCharsets.UTF_8));
            assertThat(body.path("roundEtag").asText()).isEqualTo(tag);
            if(format==0) assertThat(body.path("scope").isNull()).isTrue();
            else {
                assertThat(body.at("/scope/formatVersion").asInt()).isEqualTo(format);
                assertThat(body.at("/scope/groups/0").has("majorId")).isEqualTo(format==1);
                assertThat(body.at("/scope/groups/0").has("nationalMajorId")).isEqualTo(format>=2);
                if(format>=2) assertThat(body.at("/scope/groups/0/programId").asText()).isEqualTo(""+f.p1());
            }
        });
    }
    private Fixture createFixture() {
        assertThat(count("SELECT COUNT_BIG(*) FROM dbo.sinh_vien WHERE dang_hien_dien_nguon=1")).as("isolated synthetic catalog target").isZero();
        assertThat(count("SELECT COUNT_BIG(*) FROM dbo.hoc_ky WHERE ma=N'8810'")).isZero();
        String p="SYN-HB04D-"+UUID.randomUUID();
        long user=insert("INSERT dbo.nguoi_dung(dia_chi_email,dang_hoat_dong) OUTPUT INSERTED.id VALUES(?,1)",p+"@example.invalid");
        long role=jdbc.queryForObject("SELECT id FROM dbo.vai_tro WHERE ma=N'hoc_bong_chuyen_vien'",Long.class);
        long term=insert("INSERT dbo.hoc_ky(ma,ngay_bat_dau) OUTPUT INSERTED.id VALUES(N'8810','2088-09-01')");
        long major=insert("INSERT dbo.nganh_quoc_gia(ma,ten) OUTPUT INSERTED.id VALUES(?,N'SYN Ngành')",p+"-N");
        long p1=insert("INSERT dbo.chuong_trinh_dao_tao(ma,ten,nganh_quoc_gia_id,loai_ctdt_nguon,hoc_ky_bat_dau_id) OUTPUT INSERTED.id VALUES(?,N'SYN Cử nhân',?,N'CN',?)",p+"-P1",major,term);
        long p2=insert("INSERT dbo.chuong_trinh_dao_tao(ma,ten,nganh_quoc_gia_id,loai_ctdt_nguon,hoc_ky_bat_dau_id) OUTPUT INSERTED.id VALUES(?,N'SYN Kỹ sư',?,N'KS',?)",p+"-P2",major,term);
        for(long program:new long[]{p1,p1,p2}) jdbc.update("INSERT dbo.sinh_vien(mssv,chuong_trinh_hien_tai_id) VALUES(?,?)",p+"-"+UUID.randomUUID().toString().substring(0,8),program);
        var hocKy=new HocKyHocBong();hocKy.setAcademicYear("2088-2089");hocKy.setSemesterOrder(1);hocKy.setStartDate(LocalDate.of(2088,9,1));hocKy.setStatus("draft");repo.persist(hocKy);
        var anhXa=new AnhXaHocKyNguon();anhXa.setSourceSystem("CTSV");anhXa.setSourceKind("ctsv_hoc_ky_id");anhXa.setSourceSemesterCode(""+term);anhXa.setHocKyId(hocKy.getId());anhXa.setConfirmedBy(user);anhXa.setConfirmedAt(OffsetDateTime.now(ZoneOffset.UTC));repo.persist(anhXa);
        var root=new DotXet();root.setHocKyId(hocKy.getId());root.setSourceMappingId(anhXa.getId());root.setNumber(1);root.setName(p);root.setStatus("draft");root.setCreatedBy(user);
        UUID key=UUID.randomUUID();byte[] hash=YDinhTaoDotXetHasher.bamYDinh03(new DauVaoDotXetValidator.Create(term,"A".repeat(43),new PhamViValidator.Selection("all",List.of())));
        root.setMaLenhTao(key);root.setBamLenhTao(hash);repo.persist(root);
        long quyTac=pbl6.ctsv.hocbong.kkht.cauhinh.quytac.QuyTacSqlFixtures.bootstrap(jdbc);
        return new Fixture(p,term,major,p1,p2,root.getId(),hocKy.getId(),new HocBongAccess.Actor(user,null,role),key,hash,quyTac);
    }
    private long insert(String sql,Object...args) {return jdbc.queryForObject(sql,Long.class,args);}
    private long count(String sql,Object...args) {return jdbc.queryForObject(sql,Long.class,args);}
    private void assertCode(Runnable work,String code) {assertThatThrownBy(work::run).isInstanceOfSatisfying(HocBongFailure.class,e->assertThat(e.code()).isEqualTo(code));}
    private record Fixture(String prefix,long term,long major,long p1,long p2,long dotXet,long period,HocBongAccess.Actor actor,UUID key,byte[] hash,long quyTac) {}
}

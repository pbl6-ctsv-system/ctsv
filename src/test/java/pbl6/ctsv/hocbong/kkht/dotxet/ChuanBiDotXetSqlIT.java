package pbl6.ctsv.hocbong.kkht.dotxet;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import java.util.function.Consumer;
import javax.sql.DataSource;
import pbl6.ctsv.foundation.sync.SyncTargetTestDatabase;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.orm.jpa.*;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.*;
import pbl6.ctsv.foundation.repository.*;
import pbl6.ctsv.hocbong.api.*;
import pbl6.ctsv.hocbong.access.HocBongAccess;
import pbl6.ctsv.hocbong.kkht.cauhinh.quytac.config.QuyTacConfiguration;
import pbl6.ctsv.hocbong.kkht.dotxet.config.DotXetConfiguration;
import pbl6.ctsv.hocbong.kkht.dotxet.controller.ChuanBiDotXetController;
import pbl6.ctsv.hocbong.kkht.dotxet.service.*;
import pbl6.ctsv.hocbong.kkht.dotxet.validation.DauVaoDotXetValidator;
import pbl6.ctsv.hocbong.kkht.phamvi.service.PhamViService;
import pbl6.ctsv.hocbong.kkht.phamvi.validation.PhamViValidator;
import pbl6.ctsv.hocbong.kkht.round.ScholarshipTestDatabase;
import pbl6.ctsv.hocbong.web.HocBongErrors;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** HB037 real SQL/JPA/providers/wiring/MVC, Auth identity/role boundary mocked.
 * All synthetic business writes and audit rows roll back; no committed bootstrap/race fixture. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ChuanBiDotXetSqlIT {
    DataSource ds;
    JdbcTemplate jdbc;
    jakarta.persistence.EntityManager em;
    TransactionTemplate tx;
    LocalContainerEntityManagerFactoryBean factory;
    AnnotationConfigApplicationContext context;
    final ObjectMapper json=new ObjectMapper().findAndRegisterModules();
    ChuanBiDotXetService service;
    DauVaoDotXetService writer;
    TruyVanDotXetService query;
    PhamViService phamVi;
    final java.util.concurrent.atomic.AtomicBoolean permissionGranted=new java.util.concurrent.atomic.AtomicBoolean(true);
    final FoundationAuthzPort authz=pbl6.ctsv.hocbong.access.HocBongAuthzFixture.port(user->permissionGranted.get());
    FoundationAccess identities=mock(FoundationAccess.class);
    FoundationRoleAccess roles=mock(FoundationRoleAccess.class);
    DataSource database()throws Exception{
        return Boolean.getBoolean("hocbong.hbaz.rollback.test.enabled")
            ? HbazRollbackDatabase.migrate() : ScholarshipTestDatabase.migrate();
    }

    /** Explicit SYNC opt-in for cross-module period source regression. Both targets enforce their own guards. */
    static ChuanBiDotXetSqlIT periodSourceFixture() {
        if (!Boolean.getBoolean("sync.test.enabled")) {
            return new ChuanBiDotXetSqlIT();
        }
        return new ChuanBiDotXetSqlIT() {
            @Override
            DataSource database() throws Exception {
                return SyncTargetTestDatabase.ensureLatestSchema();
            }
        };
    }
    @BeforeAll void setup() throws Exception {
        ds=database();jdbc=new JdbcTemplate(ds);
        factory=new LocalContainerEntityManagerFactoryBean();factory.setDataSource(ds);
        factory.setPackagesToScan("pbl6.ctsv.foundation","pbl6.ctsv.hocbong");
        factory.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
        factory.getJpaPropertyMap().put("hibernate.hbm2ddl.auto","validate");factory.getJpaPropertyMap().put("hibernate.hbm2ddl.jdbc_metadata_extraction_strategy","individually");factory.afterPropertiesSet();
        var manager=new JpaTransactionManager(factory.getObject());manager.setDataSource(ds);manager.afterPropertiesSet();
        tx=new TransactionTemplate(manager);em=SharedEntityManagerCreator.createSharedEntityManager(factory.getObject());
        context=new AnnotationConfigApplicationContext();
        context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("test",Map.of("ctsv.foundation.enabled","true","ctsv.auth.origins[0]","https://ctsv.example.test")));
        context.registerBean(jakarta.persistence.EntityManager.class,()->em);context.registerBean(JdbcTemplate.class,()->jdbc);
        context.registerBean(ObjectMapper.class,()->json);context.registerBean(org.springframework.transaction.PlatformTransactionManager.class,()->manager);
        var academic=new FoundationRepository(em,jdbc);
        context.registerBean(AcademicSemesterSource.class,()->academic);
        context.registerBean(ScholarshipScopeSource.class,()->new ScholarshipScopeRepository(jdbc,academic,json));
        context.registerBean(FoundationAuthzPort.class,()->authz);
        context.registerBean(FoundationAccess.class,()->identities);context.registerBean(FoundationRoleAccess.class,()->roles);
        context.register(QuyTacConfiguration.class,DotXetConfiguration.class);context.refresh();
        service=context.getBean(ChuanBiDotXetService.class);writer=context.getBean(DauVaoDotXetService.class);
        query=context.getBean(TruyVanDotXetService.class);phamVi=context.getBean(PhamViService.class);
        assertThat(context.getBean(NguCanhChuanBiDotXetAccess.class)).isSameAs(service);
    }
    @AfterAll void close(){if(context!=null)context.close();if(factory!=null)factory.destroy();}
    record Fixture(long source,long rule,HocBongAccess.Actor actor,UUID key){}
    void fixture(Consumer<Fixture> work){tx.executeWithoutResult(s->{s.setRollbackOnly();work.accept(seed());});}
    long insert(String sql,Object... args){return jdbc.queryForObject(sql,Long.class,args);}
    Fixture seed(){
        permissionGranted.set(true);
        assertThat(jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.hoc_ky WHERE ma=N'8810'",Long.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.kkht_phien_ban_quy_tac WHERE dinh_dang_quy_tac=2",Long.class)).isZero();
        String marker="SYN-HB-T037-"+UUID.randomUUID();
        long actor=insert("INSERT dbo.nguoi_dung(dia_chi_email,dang_hoat_dong) OUTPUT INSERTED.id VALUES(?,1)",marker+"@example.invalid");
        long role=jdbc.queryForObject("SELECT id FROM dbo.vai_tro WHERE ma=N'hoc_bong_chuyen_vien'",Long.class);
        long term=insert("INSERT dbo.hoc_ky(ma,ten,ngay_bat_dau) OUTPUT INSERTED.id VALUES(N'8810',?,'2088-09-01')",marker);
        long major=insert("INSERT dbo.nganh_quoc_gia(ma,ten) OUTPUT INSERTED.id VALUES(?,N'SYN ngành T037')",marker);
        long program=insert("INSERT dbo.chuong_trinh_dao_tao(ma,ten,nganh_quoc_gia_id,hoc_ky_bat_dau_id,loai_ctdt_nguon) OUTPUT INSERTED.id VALUES(?,N'SYN CTĐT T037',?,?,N'CN')",marker,major,term);
        jdbc.update("INSERT dbo.sinh_vien(mssv,chuong_trinh_hien_tai_id) VALUES(?,?)",marker,program);
        com.fasterxml.jackson.databind.JsonNode bootstrap;
        try(var in=getClass().getResourceAsStream("/fixtures/hocbong/rules/bootstrap-v2.json")){bootstrap=json.readTree(in);}catch(Exception e){throw new AssertionError(e);}
        String priority="{\"levelOrder\":[\"A\",\"B\",\"C\"],\"rankingOrder\":[\"ACADEMIC_AVERAGE_DESC\",\"CONDUCT_SCORE_DESC\"],\"fallback\":\"HIGHEST_ELIGIBLE\"}";
        String tuition="{\"formula\":\"ACTUAL_PAID_TUITION\",\"rounding\":{\"stage\":\"FINAL_AMOUNT\",\"scale\":0,\"mode\":\"HALF_UP\"}}";
        long rule=insert("""
            DECLARE @ids TABLE(id bigint);INSERT dbo.kkht_phien_ban_quy_tac(phien_ban,can_cu,hieu_luc_tu,dieu_kien_json,muc_abc_json,thu_tu_uu_tien_json,can_cu_hoc_phi_json,trang_thai,dinh_dang_quy_tac,so_quyet_dinh)
            OUTPUT INSERTED.id INTO @ids SELECT COALESCE(MAX(phien_ban),0)+1,?,'2094-01-01',?,?,?,?,N'draft',2,N'1414/QĐ-ĐHBK' FROM dbo.kkht_phien_ban_quy_tac;SELECT id FROM @ids
            """,marker,bootstrap.get("conditions").toString(),bootstrap.get("levels").toString(),priority,tuition);
        return new Fixture(term,rule,new HocBongAccess.Actor(actor,null,role),UUID.randomUUID());
    }
    DauVaoDotXetValidator.CreateV3 command(Fixture f,boolean graduation,String type){
        return new DauVaoDotXetValidator.CreateV3(f.source(),phamVi.catalog(f.source(),null,null,null,new int[]{0,100}).catalogRevision(),new PhamViValidator.ProgramSelection("all",List.of()),f.rule(),graduation,type);
    }
    DauVaoDotXetValidator.UpdateV3 update(DauVaoDotXetValidator.CreateV3 c,boolean graduation,String type){return new DauVaoDotXetValidator.UpdateV3(c.catalogRevision(),c.phamVi(),c.phienQuyTacId(),graduation,type);}
    @ParameterizedTest @ValueSource(strings={"false:CN","false:KS","false:KHONG_LOC","true:CN","true:KS","true:KHONG_LOC"})
    void savedContextWithUsedRuleNeedsNoAcademicOrTuitionSnapshot(String choice){fixture(f->{
        var parts=choice.split(":");var created=writer.tao(command(f,Boolean.parseBoolean(parts[0]),parts[1]),f.key(),f.actor());
        long id=Long.parseLong(created.view().body().id());var before=query.phamVi(id);
        long auditCount=jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.hb_nhat_ky",Long.class);
        String used=jdbc.queryForObject("SELECT CONVERT(varchar(50),da_su_dung_luc,127) FROM dbo.kkht_phien_ban_quy_tac WHERE id=?",String.class,f.rule());
        assertThat(used).isNotNull();var first=service.doc(id);assertThat(service.doc(id)).isEqualTo(first);
        assertThat(first.body().dotXet()).isEqualTo(created.view().body());assertThat(first.body().etagDotXet()).isEqualTo(created.view().etag());
        assertThat(first.body().phamVi()).isEqualTo(before.phamVi());assertThat(first.etag()).isNotEqualTo(created.view().etag());
        assertThat(service.yeuCauHienHanh(id,created.view().etag())).isEqualTo(first.body());
        assertThat(query.detail(id)).isEqualTo(created.view());assertThat(query.phamVi(id)).isEqualTo(before);
        assertThat(jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.hb_nhat_ky",Long.class)).isEqualTo(auditCount);
        assertThat(jdbc.queryForObject("SELECT CONVERT(varchar(50),da_su_dung_luc,127) FROM dbo.kkht_phien_ban_quy_tac WHERE id=?",String.class,f.rule())).isEqualTo(used);
    });}
    @Test void oldContextFailsAfterInputChangeAndNoOpKeepsContext(){fixture(f->{
        var c=command(f,false,"KHONG_LOC");var created=writer.tao(c,f.key(),f.actor());long id=Long.parseLong(created.view().body().id());var old=service.doc(id);
        assertThat(writer.capNhat(id,update(c,false,"KHONG_LOC"),created.view().etag(),f.actor())).isEqualTo(created.view());
        assertThat(service.doc(id)).isEqualTo(old);
        var next=writer.capNhat(id,update(c,true,"KS"),created.view().etag(),f.actor());
        assertThatThrownBy(()->service.yeuCauHienHanh(id,old.body().etagDotXet())).hasMessage("VERSION_CONFLICT");
        var now=service.yeuCauHienHanh(id,next.etag());assertThat(now.dotXet().inputRevision()).isEqualTo(2);
        assertThat(now.phamVi()).isEqualTo(old.body().phamVi());assertThat(now.dotXet().programTypeFilter()).isEqualTo("KS");
    });}
    @Test void scopeChangeRejectsOldContextAndPreservesPreviousScope(){fixture(f->{
        long major=jdbc.queryForObject("SELECT nganh_quoc_gia_id FROM dbo.chuong_trinh_dao_tao WHERE hoc_ky_bat_dau_id=?",Long.class,f.source());
        long extra=insert("INSERT dbo.chuong_trinh_dao_tao(ma,ten,nganh_quoc_gia_id,hoc_ky_bat_dau_id,loai_ctdt_nguon) OUTPUT INSERTED.id VALUES(?,N'SYN CTĐT thứ hai',?,?,N'KS')","SYN-HB-T037-"+UUID.randomUUID(),major,f.source());
        jdbc.update("INSERT dbo.sinh_vien(mssv,chuong_trinh_hien_tai_id) VALUES(?,?)","SYN-HB-T037-"+UUID.randomUUID(),extra);
        var c=command(f,false,"KHONG_LOC");var created=writer.tao(c,f.key(),f.actor());long id=Long.parseLong(created.view().body().id());var old=service.doc(id);
        var selection=new PhamViValidator.ProgramSelection("groups",List.of(new PhamViValidator.ProgramKey(major,extra)));
        var next=writer.capNhat(id,new DauVaoDotXetValidator.UpdateV3(c.catalogRevision(),selection,c.phienQuyTacId(),false,"KHONG_LOC"),created.view().etag(),f.actor());
        assertThatThrownBy(()->service.yeuCauHienHanh(id,old.body().etagDotXet())).hasMessage("VERSION_CONFLICT");
        var now=service.yeuCauHienHanh(id,next.etag());assertThat(now.phamVi().id()).isNotEqualTo(old.body().phamVi().id());
        assertThat(old.body().phamVi().groups()).hasSize(2);
        assertThat(now.phamVi().groups()).singleElement().satisfies(group->assertThat(group.programId()).isEqualTo(""+extra));
        assertThat(now.dotXet().inputRevision()).isEqualTo(2);
        assertThat(phamVi.version(Long.parseLong(old.body().phamVi().id()))).isEqualTo(old.body().phamVi());
    });}
    @Test void sqlBackedMvcReturnsSavedContextAndDeniesStudent() {fixture(f->{
        var created=writer.tao(command(f,false,"KHONG_LOC"),f.key(),f.actor());
        var auth=mock(AuthAccess.class);var principal=new AuthAccess.Principal("synthetic",UUID.randomUUID(),0);
        when(auth.verifyAccessToken("synthetic")).thenReturn(principal);
        when(identities.identify(principal,false)).thenReturn(new FoundationAccess.Identity(f.actor().userId(),null,principal));
        when(roles.findActiveGlobalRole(f.actor().userId(),"HOC_BONG","cv_ctsv")).thenReturn(Optional.of(new FoundationRoleAccess.ActiveRole(f.actor().roleId())));
        var mvc=MockMvcBuilders.standaloneSetup(new ChuanBiDotXetController(auth,context.getBean(HocBongAccess.class),service,null))
            .setControllerAdvice(new HocBongErrors()).build();
        String path="/api/ctsv/hoc-bong/kkht/dot-xet/"+created.view().body().id()+"/ngu-canh-chuan-bi";
        try {
            mvc.perform(get(path).header("Authorization","Bearer synthetic")).andExpect(status().isOk())
                .andExpect(header().string("Cache-Control","no-store"))
                .andExpect(jsonPath("$.roundEtag").value(created.view().etag()))
                .andExpect(jsonPath("$.scope.formatVersion").value(3));
            when(roles.findActiveGlobalRole(f.actor().userId(),"HOC_BONG","cv_ctsv")).thenReturn(Optional.empty());
            mvc.perform(get(path).header("Authorization","Bearer synthetic")).andExpect(status().isForbidden());
        } catch(Exception e){throw new AssertionError(e);}
    });}
}

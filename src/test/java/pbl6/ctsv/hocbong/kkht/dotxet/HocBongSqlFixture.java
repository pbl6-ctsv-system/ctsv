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
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.*;
import pbl6.ctsv.foundation.repository.*;
import pbl6.ctsv.hocbong.api.*;
import pbl6.ctsv.hocbong.access.HocBongAccess;
import pbl6.ctsv.hocbong.kkht.cauhinh.quytac.config.QuyTacConfiguration;
import pbl6.ctsv.hocbong.kkht.dotxet.config.DotXetConfiguration;
import pbl6.ctsv.hocbong.kkht.dotxet.service.*;
import pbl6.ctsv.hocbong.kkht.round.ScholarshipTestDatabase;
import pbl6.ctsv.hocbong.web.HocBongErrors;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** HB037 real SQL/JPA/providers/wiring/MVC, Auth identity/role boundary mocked.
 * All synthetic business writes and audit rows roll back; no committed bootstrap/race fixture. */
class HocBongSqlFixture {
    DataSource ds;
    JdbcTemplate jdbc;
    jakarta.persistence.EntityManager em;
    TransactionTemplate tx;
    LocalContainerEntityManagerFactoryBean factory;
    AnnotationConfigApplicationContext context;
    final ObjectMapper json=new ObjectMapper().findAndRegisterModules();
    final java.util.concurrent.atomic.AtomicBoolean permissionGranted=new java.util.concurrent.atomic.AtomicBoolean(true);
    final FoundationAuthzPort authz=pbl6.ctsv.hocbong.access.HocBongAuthzFixture.port(user->permissionGranted.get());
    FoundationAccess identities=mock(FoundationAccess.class);
    FoundationRoleAccess roles=mock(FoundationRoleAccess.class);
    DataSource database()throws Exception{
        if(Boolean.getBoolean("hocbong.fund.exclusions.test.enabled")){
            var target=Nctdt07TestDatabase.source(Nctdt07TestDatabase.Target.UPGRADE);
            org.flywaydb.core.Flyway.configure().dataSource(target).cleanDisabled(true).load().validate();return target;
        }
        if(Boolean.getBoolean("hocbong.nctdt08.test.enabled"))return Nctdt08TestDatabase.migrate();
        if(Boolean.getBoolean("hocbong.nctdt07.test.enabled"))return Nctdt07TestDatabase.migrate(Nctdt07TestDatabase.Target.FRESH,null);
        return Boolean.getBoolean("hocbong.hbaz.rollback.test.enabled")
            ? HbazRollbackDatabase.migrate() : ScholarshipTestDatabase.migrate();
    }

    /** Explicit SYNC opt-in for cross-module period source regression. Both targets enforce their own guards. */
    static HocBongSqlFixture periodSourceFixture() {
        if (!Boolean.getBoolean("sync.test.enabled")) {
            return new HocBongSqlFixture();
        }
        return new HocBongSqlFixture() {
            @Override
            DataSource database() throws Exception {
                return SyncTargetTestDatabase.ensureLatestSchema();
            }
        };
    }
    void setup() throws Exception {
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
        context.registerBean(pbl6.ctsv.foundation.api.StudentClassSource.class,()->new pbl6.ctsv.foundation.repository.StudentClassRepository(jdbc));
        context.registerBean(ScholarshipScopeSource.class,()->new ScholarshipScopeRepository(jdbc,academic,json));
        context.registerBean(FoundationAuthzPort.class,()->authz);
        context.registerBean(FoundationAccess.class,()->identities);context.registerBean(FoundationRoleAccess.class,()->roles);
        context.register(QuyTacConfiguration.class,DotXetConfiguration.class);configureContext(context);context.refresh();

    }
    /** Fixture-only customization, e.g. exact V92 persistence before exercising a real schema upgrade. */
    void configureContext(AnnotationConfigApplicationContext context){}
    void close(){if(context!=null)context.close();if(factory!=null)factory.destroy();}
    record Fixture(long source,long rule,HocBongAccess.Actor actor,UUID key){}
    void fixture(Consumer<Fixture> work){tx.executeWithoutResult(s->{s.setRollbackOnly();work.accept(seed());});}
    long insert(String sql,Object... args){return jdbc.queryForObject(sql,Long.class,args);}
    // The preserved upgrade DB contains committed NCTDT-07 history at8810. Use a separate,
    // verified-unused synthetic period for this opt-in; retain the zero-row guard below.
    String semesterCode(){return Boolean.getBoolean("hocbong.fund.exclusions.test.enabled")?"8910":"8810";}
    Long bootstrapRule(){
        if(!Boolean.getBoolean("hocbong.fund.exclusions.test.enabled"))return null;
        // Reuse only the immutable, owned SYN rule referenced by the preserved upgrade fixture.
        String owned=jdbc.queryForObject("SELECT CONVERT(nvarchar(max),value) FROM sys.extended_properties WHERE class=0 AND name=N'hoc_bong_nctdt07_upgrade_fixture'",String.class);
        try{
            long id=json.readValue(owned,HsiDuLieuSqlIT.Fixture.class).base().rule();
            assertThat(jdbc.queryForObject("SELECT can_cu FROM dbo.kkht_phien_ban_quy_tac WHERE id=?",String.class,id)).startsWith("SYN-HB-T037-");
            try(var in=getClass().getResourceAsStream("/fixtures/hocbong/rules/bootstrap-v2.json")){
                var expected=json.readTree(in);
                assertThat(json.readTree(jdbc.queryForObject("SELECT dieu_kien_json FROM dbo.kkht_phien_ban_quy_tac WHERE id=?",String.class,id))).isEqualTo(expected.get("conditions"));
                assertThat(json.readTree(jdbc.queryForObject("SELECT muc_abc_json FROM dbo.kkht_phien_ban_quy_tac WHERE id=?",String.class,id))).isEqualTo(expected.get("levels"));
            }
            return id;
        }catch(java.io.IOException e){throw new IllegalStateException("Verified upgrade SYN bootstrap required; never replace it",e);}
    }
    Fixture seed(){
        permissionGranted.set(true);
        assertThat(jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.hoc_ky WHERE ma=?",Long.class,semesterCode())).isZero();

        String marker="SYN-HB-T037-"+UUID.randomUUID();
        long actor=insert("INSERT dbo.nguoi_dung(dia_chi_email,dang_hoat_dong) OUTPUT INSERTED.id VALUES(?,1)",marker+"@example.invalid");
        long role=jdbc.queryForObject("SELECT id FROM dbo.vai_tro WHERE ma=N'hoc_bong_chuyen_vien'",Long.class);
        long term=insert("INSERT dbo.hoc_ky(ma,ten,ngay_bat_dau) OUTPUT INSERTED.id VALUES(?,?,?)",semesterCode(),marker,"20"+semesterCode().substring(0,2)+"-09-01");
        long major=insert("INSERT dbo.nganh_quoc_gia(ma,ten) OUTPUT INSERTED.id VALUES(?,N'SYN ngành T037')",marker);
        long program=insert("INSERT dbo.chuong_trinh_dao_tao(ma,ten,nganh_quoc_gia_id,hoc_ky_bat_dau_id,loai_ctdt_nguon) OUTPUT INSERTED.id VALUES(?,N'SYN CTĐT T037',?,?,N'CN')",marker,major,term);
        jdbc.update("INSERT dbo.sinh_vien(mssv,chuong_trinh_hien_tai_id) VALUES(?,?)",marker,program);
        com.fasterxml.jackson.databind.JsonNode bootstrap;
        try(var in=getClass().getResourceAsStream("/fixtures/hocbong/rules/bootstrap-v2.json")){bootstrap=json.readTree(in);}catch(Exception e){throw new AssertionError(e);}
        String priority="{\"levelOrder\":[\"A\",\"B\",\"C\"],\"rankingOrder\":[\"ACADEMIC_AVERAGE_DESC\",\"CONDUCT_SCORE_DESC\"],\"fallback\":\"HIGHEST_ELIGIBLE\"}";
        String tuition="{\"formula\":\"ACTUAL_PAID_TUITION\",\"rounding\":{\"stage\":\"FINAL_AMOUNT\",\"scale\":0,\"mode\":\"HALF_UP\"}}";
        Long retainedBootstrap=bootstrapRule();
        long rule=retainedBootstrap!=null?retainedBootstrap:insert("""
            DECLARE @ids TABLE(id bigint);INSERT dbo.kkht_phien_ban_quy_tac(phien_ban,can_cu,hieu_luc_tu,dieu_kien_json,muc_abc_json,thu_tu_uu_tien_json,can_cu_hoc_phi_json,trang_thai,dinh_dang_quy_tac,so_quyet_dinh)
            OUTPUT INSERTED.id INTO @ids SELECT COALESCE(MAX(phien_ban),0)+1,?,'2094-01-01',?,?,?,?,N'draft',2,N'1414/QĐ-ĐHBK' FROM dbo.kkht_phien_ban_quy_tac;SELECT id FROM @ids
            """,marker,bootstrap.get("conditions").toString(),bootstrap.get("levels").toString(),priority,tuition);
        return new Fixture(term,rule,new HocBongAccess.Actor(actor,null,role),UUID.randomUUID());
    }
}

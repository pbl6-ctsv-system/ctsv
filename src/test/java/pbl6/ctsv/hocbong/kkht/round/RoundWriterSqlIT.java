package pbl6.ctsv.hocbong.kkht.round;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.time.*;
import java.util.*;
import java.util.function.Consumer;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.orm.jpa.*;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.foundation.repository.*;
import pbl6.ctsv.hocbong.api.RulePolicyAccess;
import static org.assertj.core.api.Assertions.*;

/** HB04-016..038/052/060: real SQL/JPA/Foundation/rule application boundary and root writer.
 * Auth actor resolved by synthetic fixture; every business row/audit rolls back. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class RoundWriterSqlIT {
    javax.sql.DataSource ds;JdbcTemplate jdbc;jakarta.persistence.EntityManager em;TransactionTemplate tx;
    LocalContainerEntityManagerFactoryBean factory;AnnotationConfigApplicationContext ruleContext;
    RoundRepository repo;RoundService rounds;ScopeService scopes;ObjectMapper json=new ObjectMapper().findAndRegisterModules();
    @BeforeAll void setup() throws Exception {
        ds=ScholarshipTestDatabase.migrate();jdbc=new JdbcTemplate(ds);factory=new LocalContainerEntityManagerFactoryBean();factory.setDataSource(ds);
        factory.setPackagesToScan("pbl6.ctsv.foundation","pbl6.ctsv.hocbong.kkht.round.entity","pbl6.ctsv.hocbong.kkht.scope.entity","pbl6.ctsv.hocbong.kkht.configuration.rules.entity");
        factory.setJpaVendorAdapter(new HibernateJpaVendorAdapter());factory.getJpaPropertyMap().put("hibernate.hbm2ddl.auto","validate");factory.afterPropertiesSet();
        var manager=new JpaTransactionManager(factory.getObject());manager.setDataSource(ds);manager.afterPropertiesSet();tx=new TransactionTemplate(manager);em=SharedEntityManagerCreator.createSharedEntityManager(factory.getObject());
        ruleContext=new AnnotationConfigApplicationContext();ruleContext.getEnvironment().getPropertySources().addFirst(new MapPropertySource("fixture",Map.of("ctsv.foundation.enabled","true","ctsv.auth.origins[0]","https://ctsv.example.test")));
        ruleContext.registerBean(jakarta.persistence.EntityManager.class,()->em);ruleContext.registerBean(JdbcTemplate.class,()->jdbc);ruleContext.registerBean(ObjectMapper.class,()->json);
        var terms=new FoundationRepository(em,jdbc);
        ruleContext.registerBean(org.springframework.transaction.PlatformTransactionManager.class,()->manager);
        ruleContext.registerBean(pbl6.ctsv.foundation.api.AcademicSemesterSource.class,()->terms);
        ruleContext.registerBean(pbl6.ctsv.foundation.api.ScholarshipScopeSource.class,()->new ScholarshipScopeRepository(jdbc,terms,json));
        ruleContext.registerBean(pbl6.ctsv.foundation.api.FoundationAccess.class,()->org.mockito.Mockito.mock(pbl6.ctsv.foundation.api.FoundationAccess.class));
        ruleContext.registerBean(pbl6.ctsv.foundation.api.FoundationRoleAccess.class,()->org.mockito.Mockito.mock(pbl6.ctsv.foundation.api.FoundationRoleAccess.class));
        // Production bean composition, with only Auth identity/role resolution outside this direct-service test.
        ruleContext.register(Class.forName("pbl6.ctsv.hocbong.kkht.configuration.rules.RuleConfiguration"),ScholarshipConfiguration.class);ruleContext.refresh();
        repo=ruleContext.getBean(RoundRepository.class);rounds=ruleContext.getBean(RoundService.class);scopes=ruleContext.getBean(ScopeService.class);
    }
    @AfterAll void close(){if(ruleContext!=null)ruleContext.close();if(factory!=null)factory.destroy();}
    private record Fixture(long source,long rule,RoundAccess.Actor actor,UUID key){}
    private void fixture(Consumer<Fixture> work){tx.executeWithoutResult(s->{s.setRollbackOnly();work.accept(seed());});}
    private long insert(String sql,Object...args){return jdbc.queryForObject(sql,Long.class,args);}
    private Fixture seed(){
        assertThat(jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.hoc_ky WHERE ma=N'8810'",Long.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.kkht_phien_ban_quy_tac WHERE dinh_dang_quy_tac=2",Long.class)).isZero();
        String prefix="SYN-HB-EFG-"+UUID.randomUUID();long actor=insert("INSERT dbo.nguoi_dung(dia_chi_email,dang_hoat_dong) OUTPUT INSERTED.id VALUES(?,1)",prefix+"@example.invalid");
        long role=jdbc.queryForObject("SELECT id FROM dbo.vai_tro WHERE ma=N'hoc_bong_chuyen_vien'",Long.class);
        long term=insert("INSERT dbo.hoc_ky(ma,ten,ngay_bat_dau) OUTPUT INSERTED.id VALUES(N'8810',?,'2088-09-01')",prefix);
        long major=insert("INSERT dbo.nganh_quoc_gia(ma,ten) OUTPUT INSERTED.id VALUES(?,N'SYN Ngành')",prefix);
        long program=insert("INSERT dbo.chuong_trinh_dao_tao(ma,ten,nganh_quoc_gia_id,hoc_ky_bat_dau_id,loai_ctdt_nguon) OUTPUT INSERTED.id VALUES(?,N'SYN CTĐT',?,?,N'CN')",prefix,major,term);
        jdbc.update("INSERT dbo.sinh_vien(mssv,chuong_trinh_hien_tai_id) VALUES(?,?)",prefix,program);
        com.fasterxml.jackson.databind.JsonNode n;try(var in=getClass().getResourceAsStream("/fixtures/hocbong/rules/bootstrap-v2.json")){n=json.readTree(in);}catch(Exception e){throw new AssertionError(e);}
        String priority="{\"levelOrder\":[\"A\",\"B\",\"C\"],\"rankingOrder\":[\"ACADEMIC_AVERAGE_DESC\",\"CONDUCT_SCORE_DESC\"],\"fallback\":\"HIGHEST_ELIGIBLE\"}";
        String tuition="{\"formula\":\"ACTUAL_PAID_TUITION\",\"rounding\":{\"stage\":\"FINAL_AMOUNT\",\"scale\":0,\"mode\":\"HALF_UP\"}}";
        long rule=insert("""
            DECLARE @ids TABLE(id bigint);INSERT dbo.kkht_phien_ban_quy_tac(phien_ban,can_cu,hieu_luc_tu,dieu_kien_json,muc_abc_json,thu_tu_uu_tien_json,can_cu_hoc_phi_json,trang_thai,dinh_dang_quy_tac,so_quyet_dinh)
            OUTPUT INSERTED.id INTO @ids SELECT COALESCE(MAX(phien_ban),0)+1,?,'2094-01-01',?,?,?, ?,N'draft',2,N'1414/QĐ-ĐHBK' FROM dbo.kkht_phien_ban_quy_tac;SELECT id FROM @ids
            """,prefix,n.get("conditions").toString(),n.get("levels").toString(),priority,tuition);
        return new Fixture(term,rule,new RoundAccess.Actor(actor,null,role),UUID.randomUUID());
    }
    private ScopeRules.CreateV3 command(Fixture f,boolean graduation,String type){return new ScopeRules.CreateV3(f.source(),scopes.catalog(f.source(),null,null,null,new int[]{0,100}).catalogRevision(),new ScopeRules.ProgramSelection("all",List.of()),f.rule(),graduation,type);}
    private ScopeRules.UpdateV3 update(ScopeRules.CreateV3 c){return new ScopeRules.UpdateV3(c.catalogRevision(),c.scope(),c.ruleVersionId(),c.applyGraduationEligibility(),c.programTypeFilter());}
    @ParameterizedTest @ValueSource(strings={"false:CN","false:KS","false:KHONG_LOC","true:CN","true:KS","true:KHONG_LOC"})
    void allSixChoicesPersistCompleteRepresentationAndRealRuleFirstUse(String choice){fixture(f->{
        var parts=choice.split(":");var c=command(f,Boolean.parseBoolean(parts[0]),parts[1]);var created=scopes.createV3(c,f.key(),f.actor());
        assertThat(created.replayed()).isFalse();assertThat(created.view().body().inputRevision()).isOne();assertThat(created.view().body().ruleVersionId()).isEqualTo(""+f.rule());
        assertThat(created.view().body().applyGraduationEligibility()).isEqualTo(c.applyGraduationEligibility());assertThat(created.view().body().programTypeFilter()).isEqualTo(c.programTypeFilter());
        long id=Long.parseLong(created.view().body().id());em.clear();assertThat(rounds.detail(id)).isEqualTo(created.view());assertThat(scopes.scope(id).scope().formatVersion()).isEqualTo(3);
        assertThat(jdbc.queryForObject("SELECT trang_thai FROM dbo.kkht_phien_ban_quy_tac WHERE id=?",String.class,f.rule())).isEqualTo("used");
        assertThat(jdbc.queryForObject("SELECT da_su_dung_luc FROM dbo.kkht_phien_ban_quy_tac WHERE id=?",java.time.OffsetDateTime.class,f.rule())).isNotNull();
    });}
    @Test void replayPrecedesSourceLookupAndNoopRetainsCounterTagScopeAndAudit(){fixture(f->{
        var c=command(f,false,"KHONG_LOC");var created=scopes.createV3(c,f.key(),f.actor());long id=Long.parseLong(created.view().body().id());
        var before=scopes.scope(id);long audits=auditCount(f);var noOp=scopes.updateV3(id,update(c),created.view().etag(),f.actor());assertThat(noOp).isEqualTo(created.view());
        assertThat(auditCount(f)).isEqualTo(audits);assertThat(scopes.scope(id)).isEqualTo(before);
        jdbc.update("UPDATE dbo.hoc_ky SET dang_hien_dien_nguon=0 WHERE id=?",f.source());em.clear();
        assertThat(scopes.createV3(c,f.key(),f.actor()).replayed()).isTrue();assertThat(auditCount(f)).isEqualTo(audits);
    });}
    @Test void configOnlyChangeKeepsScopeAndIncrementsCounterExactlyOnceWithStaleCheck(){fixture(f->{
        var c=command(f,false,"KHONG_LOC");var created=scopes.createV3(c,f.key(),f.actor());long id=Long.parseLong(created.view().body().id());var scope=scopes.scope(id);
        var next=scopes.updateV3(id,new ScopeRules.UpdateV3(c.catalogRevision(),c.scope(),c.ruleVersionId(),true,"KS"),created.view().etag(),f.actor());
        assertThat(next.body().inputRevision()).isEqualTo(2);assertThat(next.etag()).isNotEqualTo(created.view().etag());assertThat(scopes.scope(id).scope().id()).isEqualTo(scope.scope().id());
        assertThatThrownBy(()->scopes.updateV3(id,update(c),created.view().etag(),f.actor())).hasMessage("VERSION_CONFLICT");
        assertThatThrownBy(()->scopes.createV3(command(f,true,"CN"),f.key(),f.actor())).hasMessage("IDEMPOTENCY_KEY_REUSED");
    });}
    @Test void nextRoundWithoutEngineIsBlockedAndTransactionFailureRollsBackAllBusinessRows(){
        long roundsBefore=jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.kkht_dot_xet",Long.class);
        assertThatThrownBy(()->fixture(f->{var c=command(f,false,"CN");scopes.createV3(c,f.key(),f.actor());
            assertThatThrownBy(()->scopes.createV3(c,UUID.randomUUID(),f.actor())).hasMessage("ROUND_SEQUENCE_NOT_READY");throw new IllegalStateException("synthetic transaction fault");
        })).hasMessage("synthetic transaction fault");assertThat(jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.kkht_dot_xet",Long.class)).isEqualTo(roundsBefore);
    }
    private long periodAndMapping(Fixture f){
        long period=insert("INSERT dbo.hb_hoc_ky(nam_hoc,thu_tu_ky,ngay_bat_dau,trang_thai) OUTPUT INSERTED.id VALUES(N'2088-2089',1,'2088-09-01',N'draft')");
        insert("INSERT dbo.hb_anh_xa_ky_nguon(he_thong_nguon,loai_ma,ma_ky_nguon,hoc_ky_id,xac_nhan_boi,xac_nhan_luc) OUTPUT INSERTED.id VALUES(N'CTSV',N'ctsv_hoc_ky_id',?,?,?,TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00'))",""+f.source(),period,f.actor().userId());
        return period;
    }
    @Test void actualLateAuditForeignKeyFailureRollsBackScopeCounterRootAndRuleUse(){
        long before=jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.kkht_dot_xet",Long.class);
        assertThatThrownBy(()->fixture(f->{periodAndMapping(f);var c=command(f,false,"CN");
            scopes.createV3(c,f.key(),new RoundAccess.Actor(f.actor().userId(),null,-1L));
        })).hasStackTraceContaining("fk_hb_nhat_ky_vai_tro");
        assertThat(jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.kkht_dot_xet",Long.class)).isEqualTo(before);
        assertThat(jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.kkht_pham_vi_dot",Long.class)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.kkht_phien_ban_quy_tac WHERE dinh_dang_quy_tac=2",Long.class)).isZero();
    }
    @ParameterizedTest @ValueSource(ints={0,1,2})
    void legacyWithoutCreationKeyCanReselectExplicitInputsAndRetainsNullKey(int format){fixture(f->{
        long period=periodAndMapping(f),mapping=repo.mappingBySource(f.source()).orElseThrow().getId();
        long id=insert("DECLARE @ids TABLE(id bigint);INSERT dbo.kkht_dot_xet(hoc_ky_id,anh_xa_ky_nguon_id,so_dot,ten_dot,trang_thai,nguoi_tao_id) OUTPUT INSERTED.id INTO @ids VALUES(?,?,1,N'SYN legacy',N'draft',?);SELECT id FROM @ids",period,mapping,f.actor().userId());
        Long oldScope=null;
        if(format>0){
            long cohort=insert("INSERT dbo.khoa_hoc(ma) OUTPUT INSERTED.id VALUES(?)","SYN-EFG-legacy-"+UUID.randomUUID());
            oldScope=insert("DECLARE @ids TABLE(id bigint);INSERT dbo.kkht_pham_vi_dot(dot_xet_id,phien_ban,cach_chon,phien_nguon,tao_boi,tao_luc,dinh_dang_pham_vi) OUTPUT INSERTED.id INTO @ids VALUES(?,1,N'groups',?,?,TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00'),?);SELECT id FROM @ids",id,"A".repeat(43),f.actor().userId(),format);
            if(format==1){long major=insert("INSERT dbo.nganh_noi_bo(ma) OUTPUT INSERTED.id VALUES(?)","SYN-EFG-legacy-"+UUID.randomUUID());jdbc.update("INSERT dbo.kkht_nhom_pham_vi(pham_vi_id,khoa_hoc_id,nganh_noi_bo_id,so_sv_nguon) VALUES(?,?,?,7)",oldScope,cohort,major);}
            else{var p=jdbc.queryForMap("SELECT id,nganh_quoc_gia_id FROM dbo.chuong_trinh_dao_tao WHERE hoc_ky_bat_dau_id=?",f.source());jdbc.update("INSERT dbo.kkht_nhom_pham_vi(pham_vi_id,khoa_hoc_id,nganh_quoc_gia_id,chuong_trinh_dao_tao_id,so_sv_nguon,dinh_dang_pham_vi) VALUES(?,?,?,?,7,2)",oldScope,cohort,p.get("nganh_quoc_gia_id"),p.get("id"));}
            repo.changeScope(id,repo.lockRound(id),oldScope);
        }
        var before=rounds.detail(id);var c=command(f,false,"KHONG_LOC");
        assertThatThrownBy(()->scopes.createV3(c,UUID.randomUUID(),f.actor())).hasMessage("LEGACY_ROUND_RECONCILIATION_REQUIRED");
        var after=scopes.updateV3(id,update(c),before.etag(),f.actor());assertThat(after.body().inputRevision()).isOne();
        assertThat(repo.round(id).getCreationRequestId()).isNull();assertThat(repo.round(id).getCreationHash()).isNull();
        assertThat(scopes.scope(id).scope().formatVersion()).isEqualTo(3);
        if(oldScope!=null){assertThat(repo.scope(oldScope).getFormatVersion()).isEqualTo((byte)format);assertThat(repo.scopeGroups(oldScope).getFirst().getStudentCount()).isEqualTo(7);}
        assertThatThrownBy(()->scopes.createV3(c,UUID.randomUUID(),f.actor())).hasMessage("ROUND_SEQUENCE_NOT_READY");
    });}
    @ParameterizedTest @ValueSource(strings={"phien_ban_dau_vao=0,ap_dung_dieu_kien_tot_nghiep=NULL,loc_loai_ctdt=NULL","phien_ban_dau_vao=2","ap_dung_dieu_kien_tot_nghiep=NULL","loc_loai_ctdt=N'cn'","ap_dung_dieu_kien_tot_nghiep=1"})
    void rawSqlCannotDowngradeJumpOrPartiallyChangeInputs(String set){fixture(f->{
        var created=scopes.createV3(command(f,false,"KHONG_LOC"),f.key(),f.actor());long id=Long.parseLong(created.view().body().id());
        assertThatThrownBy(()->jdbc.update("UPDATE dbo.kkht_dot_xet SET "+set+" WHERE id=?",id)).isInstanceOf(org.springframework.dao.DataAccessException.class);
    });}
    @Test void ruleFormat2CannotBeAssignedToAnUnconfiguredLegacyRoot(){fixture(f->{
        long period=periodAndMapping(f),mapping=repo.mappingBySource(f.source()).orElseThrow().getId();
        assertThatThrownBy(()->insert("DECLARE @ids TABLE(id bigint);INSERT dbo.kkht_dot_xet(hoc_ky_id,anh_xa_ky_nguon_id,so_dot,ten_dot,trang_thai,nguoi_tao_id,quy_tac_id) OUTPUT INSERTED.id INTO @ids VALUES(?,?,1,N'SYN partial',N'draft',?,?);SELECT id FROM @ids",period,mapping,f.actor().userId(),f.rule()))
            .hasStackTraceContaining("complete programme inputs");
    });}
    private long auditCount(Fixture f){return jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.hb_nhat_ky WHERE nguoi_dung_id=?",Long.class,f.actor().userId());}
}

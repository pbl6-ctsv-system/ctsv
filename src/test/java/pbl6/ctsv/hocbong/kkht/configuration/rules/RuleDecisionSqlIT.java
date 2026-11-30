package pbl6.ctsv.hocbong.kkht.configuration.rules;

import java.time.Clock;
import java.util.UUID;
import java.util.function.Consumer;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.orm.jpa.*;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.hocbong.kkht.configuration.rules.entity.RuleVersion;
import pbl6.ctsv.hocbong.kkht.round.*;
import pbl6.ctsv.hocbong.kkht.round.entity.ScholarshipAudit;
import static org.assertj.core.api.Assertions.*;

/** HB04-039..059: real SQL/JPA/typed service, synthetic actor/rules/audit rolled back. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class RuleDecisionSqlIT {
    LocalContainerEntityManagerFactoryBean factory;jakarta.persistence.EntityManager em;
    JdbcTemplate jdbc;TransactionTemplate tx;RuleRepository repo;RuleService service;
    @BeforeAll void setup() throws Exception {
        var ds=ScholarshipTestDatabase.migrate();jdbc=new JdbcTemplate(ds);
        factory=new LocalContainerEntityManagerFactoryBean();factory.setDataSource(ds);
        factory.setPackagesToScan(RuleVersion.class.getPackageName(),ScholarshipAudit.class.getPackageName());
        factory.setJpaVendorAdapter(new HibernateJpaVendorAdapter());factory.getJpaPropertyMap().put("hibernate.hbm2ddl.auto","validate");factory.afterPropertiesSet();
        var manager=new JpaTransactionManager(factory.getObject());manager.setDataSource(ds);manager.afterPropertiesSet();tx=new TransactionTemplate(manager);
        em=SharedEntityManagerCreator.createSharedEntityManager(factory.getObject());repo=new RuleRepository(em,jdbc);service=new RuleService(repo,RuleFixtures.JSON,Clock.systemUTC());
    }
    @AfterAll void close(){if(factory!=null)factory.destroy();}
    private RuleDtos.CommandV2 bootstrap(){return RuleV2Rules.command(RuleV2RulesTest.body());}
    private void fixture(Consumer<RoundAccess.Actor> work){tx.executeWithoutResult(s->{s.setRollbackOnly();
        assertThat(repo.count(2)).as("test fixture expects no pre-existing format2 root; never delete user data").isZero();
        long actor=jdbc.queryForObject("INSERT dbo.nguoi_dung(dia_chi_email,dang_hoat_dong) OUTPUT INSERTED.id VALUES(?,1)",Long.class,"SYN-HB-EFG-"+UUID.randomUUID()+"@example.invalid");
        long role=jdbc.queryForObject("SELECT id FROM dbo.vai_tro WHERE ma=N'hoc_bong_chuyen_vien'",Long.class);work.accept(new RoundAccess.Actor(actor,null,role));
    });}
    private long id(RuleDtos.View v){return Long.parseLong(v.body().id());}
    @Test void bootstrapReadbackHasNoObsoletePolicyAndGlobalVersionKeepsLegacy(){fixture(actor->{
        int next=repo.nextNumber();long old=repo.count(1);var v=service.createV2(bootstrap(),actor);em.clear();
        var body=(RuleDtos.DetailV2)service.get(id(v)).body();assertThat(body.version()).isEqualTo(next);assertThat(body.formatVersion()).isEqualTo(2);
        assertThat(body.conditions()).hasSize(5);assertThat(body.editable()).isTrue();assertThat(body.calculation().tuitionBasis()).isEqualTo("ACTUAL_PAID_TUITION");
        assertThat(jdbc.queryForObject("SELECT quy_tac_bang_diem_json FROM dbo.kkht_phien_ban_quy_tac WHERE id=?",String.class,id(v))).isNull();
        assertThat(repo.count(1)).isEqualTo(old);assertThat(service.list(2,new int[]{0,20}).items()).hasSize(1);
        assertThat(service.list(1,new int[]{0,100}).items()).allSatisfy(x->assertThat(((RuleDtos.Detail)x).lockReason()).isEqualTo("LEGACY_FORMAT"));
    });}
    @Test void secondBootstrapAndBadRootParametersFailWithoutAudit(){fixture(actor->{
        var v=service.createV2(bootstrap(),actor);long audits=audits(actor);
        assertThatThrownBy(()->service.createV2(bootstrap(),actor)).hasMessage("RULE_ROOT_ALREADY_EXISTS");
        assertThat(audits(actor)).isEqualTo(audits);assertThat(service.get(id(v)).body().version()).isEqualTo(v.body().version());
    });}
    @Test void descendantsFreezeParentWithoutFakingUsedAndChildCannotRestoreRemovedCondition(){fixture(actor->{
        var root=service.createV2(bootstrap(),actor);var n=RuleV2RulesTest.body();n.put("parentVersionId",root.body().id());n.put("decisionNumber","SYN child");n.putArray("conditions");
        var child=service.createV2(RuleV2Rules.command(n),actor);em.clear();
        var parent=(RuleDtos.DetailV2)service.get(id(root)).body();assertThat(parent.lockReason()).isEqualTo("HAS_DESCENDANTS");assertThat(parent.usedAt()).isNull();
        assertThatThrownBy(()->service.updateV2(id(root),bootstrap(),service.get(id(root)).etag(),actor)).hasMessage("RULE_HAS_DESCENDANTS");
        var restore=RuleV2RulesTest.body();restore.put("parentVersionId",child.body().id());restore.put("decisionNumber","SYN grandchild");
        assertThatThrownBy(()->service.createV2(RuleV2Rules.command(restore),actor)).hasMessage("RULE_INHERITANCE_INVALID");
    });}
    @Test void canonicalNoopKeepsTagAndAuditButStaleFailsBeforeNoop(){fixture(actor->{
        var root=service.createV2(bootstrap(),actor);long audits=audits(actor);
        assertThat(service.updateV2(id(root),bootstrap(),root.etag(),actor)).isEqualTo(root);assertThat(audits(actor)).isEqualTo(audits);
        assertThatThrownBy(()->service.updateV2(id(root),bootstrap(),"\"stale\"",actor)).hasMessage("VERSION_CONFLICT");
    });}
    @Test void legacyCannotBeEditedOrSelectedAndUsedFormat2CanBeSelected(){fixture(actor->{
        var legacy=repo.list(1,0,1).getFirst();assertThatThrownBy(()->service.validateSelection(legacy.getId(),false,"KHONG_LOC")).hasMessage("LEGACY_RULE_REVIEW_REQUIRED");
        var root=service.createV2(bootstrap(),actor);service.validateSelection(id(root),true,"CN");
        var n=RuleV2RulesTest.body();n.put("parentVersionId",root.body().id());n.put("decisionNumber","SYN reduced");n.putArray("conditions");
        var reduced=service.createV2(RuleV2Rules.command(n),actor);service.validateSelection(id(reduced),false,"KHONG_LOC");
        assertThatThrownBy(()->service.validateSelection(id(reduced),true,"KHONG_LOC")).hasMessage("RULE_OPTIONS_INVALID");
        assertThatThrownBy(()->service.validateSelection(id(reduced),false,"KS")).hasMessage("RULE_OPTIONS_INVALID");
    });}
    @ParameterizedTest @ValueSource(strings={"parent","decision","format","parent-content"})
    void rawSqlCannotRetargetIdentityOrChangeParentContent(String fault){fixture(actor->{
        var root=service.createV2(bootstrap(),actor);var n=RuleV2RulesTest.body();n.put("parentVersionId",root.body().id());n.put("decisionNumber","SYN child");service.createV2(RuleV2Rules.command(n),actor);
        String set=switch(fault){case "parent"->"ke_thua_tu_id=id";case "decision"->"so_quyet_dinh=N'changed'";case "format"->"dinh_dang_quy_tac=1";default->"can_cu=N'changed'";};
        assertThatThrownBy(()->jdbc.update("UPDATE dbo.kkht_phien_ban_quy_tac SET "+set+" WHERE id=?",id(root))).isInstanceOf(org.springframework.dao.DataAccessException.class);
    });}
    @Test void childEditDoesNotMutateParentAndAuditFailureRollsBackEverything(){
        long before=repo.count(2);assertThatThrownBy(()->fixture(actor->{
            var root=service.createV2(bootstrap(),actor);var n=RuleV2RulesTest.body();n.put("parentVersionId",root.body().id());n.put("decisionNumber","SYN child");
            var child=service.createV2(RuleV2Rules.command(n),actor);n.put("legalBasis","SYN changed child");var updated=service.updateV2(id(child),RuleV2Rules.command(n),child.etag(),actor);
            assertThat(updated.etag()).isNotEqualTo(child.etag());assertThat(service.get(id(root)).body().legalBasis()).isEqualTo(bootstrap().legalBasis());
            throw new IllegalStateException("synthetic rollback fault");
        })).hasMessage("synthetic rollback fault");assertThat(repo.count(2)).isEqualTo(before);
    }
    private long audits(RoundAccess.Actor actor){return jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.hb_nhat_ky WHERE nguoi_dung_id=?",Long.class,actor.userId());}
    @Test void nativeSecondRootCannotBypassTheBootstrapUniqueIndex(){fixture(actor->{
        var root=service.createV2(bootstrap(),actor);
        assertThatThrownBy(()->jdbc.update("""
            INSERT dbo.kkht_phien_ban_quy_tac(phien_ban,can_cu,hieu_luc_tu,hieu_luc_den,dieu_kien_json,muc_abc_json,thu_tu_uu_tien_json,can_cu_hoc_phi_json,trang_thai,dinh_dang_quy_tac,so_quyet_dinh)
            SELECT phien_ban+1,can_cu,hieu_luc_tu,hieu_luc_den,dieu_kien_json,muc_abc_json,thu_tu_uu_tien_json,can_cu_hoc_phi_json,N'draft',2,so_quyet_dinh FROM dbo.kkht_phien_ban_quy_tac WHERE id=?
            """,id(root))).hasStackTraceContaining("uq_kkht_rule_bootstrap");
    });}
    @Test void bootstrapCloneAndEditShareAnActualTwoSessionTransactionFence() throws Exception {
        tx.executeWithoutResult(s->{s.setRollbackOnly();jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.kkht_phien_ban_quy_tac",Long.class);repo.serializeWrites();
            try{assertThat(otherFence(300)).isEqualTo(-1);}catch(java.sql.SQLException e){throw new AssertionError(e);}
        });assertThat(otherFence(2000)).isGreaterThanOrEqualTo(0);
    }
    private int otherFence(int timeout) throws java.sql.SQLException {
        try(var c=jdbc.getDataSource().getConnection()){c.setAutoCommit(false);
            try(var begin=c.createStatement();var cmd=c.prepareStatement("DECLARE @r int;EXEC @r=sys.sp_getapplock @Resource=N'ctsv.hocbong.rule-versions',@LockMode='Exclusive',@LockOwner='Transaction',@LockTimeout=?;SELECT @r")){
                begin.executeQuery("SELECT TOP(1) id FROM dbo.kkht_phien_ban_quy_tac").close();cmd.setInt(1,timeout);try(var r=cmd.executeQuery()){assertThat(r.next()).isTrue();return r.getInt(1);}
            }finally{c.rollback();}
        }
    }
}

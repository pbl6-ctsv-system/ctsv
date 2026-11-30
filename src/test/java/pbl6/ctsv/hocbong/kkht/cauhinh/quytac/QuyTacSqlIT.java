package pbl6.ctsv.hocbong.kkht.cauhinh.quytac;
import pbl6.ctsv.hocbong.access.HocBongAccess;
import pbl6.ctsv.hocbong.kkht.cauhinh.quytac.dto.QuyTacDtos;
import pbl6.ctsv.hocbong.kkht.cauhinh.quytac.entity.PhienQuyTac;
import pbl6.ctsv.hocbong.kkht.cauhinh.quytac.repository.QuyTacRepository;
import pbl6.ctsv.hocbong.kkht.cauhinh.quytac.service.QuyTacService;
import pbl6.ctsv.hocbong.kkht.cauhinh.quytac.validation.QuyTacLichSuValidator;
import pbl6.ctsv.hocbong.nhatky.entity.NhatKyHocBong;
import pbl6.ctsv.hocbong.nhatky.NhatKyHocBongWriter;
import pbl6.ctsv.hocbong.kkht.round.ScholarshipTestDatabase;

import jakarta.persistence.EntityManager;
import java.time.Clock;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.function.Consumer;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.LocalContainerEntityManagerFactoryBean;
import org.springframework.orm.jpa.SharedEntityManagerCreator;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.transaction.support.TransactionTemplate;
import static org.assertj.core.api.Assertions.*;

/** Guarded real SQL/JPA. Actor pre-resolved; no Auth HTTP or SIS/finance mocks called. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class QuyTacSqlIT {
    private LocalContainerEntityManagerFactoryBean factory;
    private EntityManager em;
    private JdbcTemplate jdbc;
    private TransactionTemplate tx;
    private QuyTacRepository repository;
    private QuyTacService service;
    @BeforeAll void setup() throws Exception {
        var ds=ScholarshipTestDatabase.migrate();jdbc=new JdbcTemplate(ds);
        factory=new LocalContainerEntityManagerFactoryBean();factory.setDataSource(ds);
        factory.setPackagesToScan(PhienQuyTac.class.getPackageName(),NhatKyHocBong.class.getPackageName());
        factory.setJpaVendorAdapter(new HibernateJpaVendorAdapter());factory.getJpaPropertyMap().put("hibernate.hbm2ddl.auto","validate");
        // Match DEV's per-table metadata strategy and scope to CTSV's dbo schema.
        factory.getJpaPropertyMap().put("hibernate.default_schema","dbo");
        factory.getJpaPropertyMap().put("hibernate.hbm2ddl.jdbc_metadata_extraction_strategy","individually");factory.afterPropertiesSet();
        var manager=new JpaTransactionManager(factory.getObject());manager.setDataSource(ds);manager.afterPropertiesSet();
        tx=new TransactionTemplate(manager);em=SharedEntityManagerCreator.createSharedEntityManager(factory.getObject());
        repository=new QuyTacRepository(em,jdbc);service=new QuyTacService(repository,QuyTacFixtures.JSON,Clock.systemUTC(),new NhatKyHocBongWriter(em,QuyTacFixtures.JSON));
    }
    @AfterAll void close(){if(factory!=null)factory.destroy();}

    // Format1 is a history fixture, never a production writer request after the cutover.
    private QuyTacDtos.View legacyFixture(QuyTacDtos.Command c){
        repository.khoaGhi();var r=new PhienQuyTac();r.setNumber(repository.soTiepTheo());r.setStatus("draft");
        r.setLegalBasis(c.legalBasis());r.setEffectiveFrom(c.effectiveFrom());r.setEffectiveTo(c.effectiveTo());
        r.setConditionsJson(QuyTacFixtures.JSON.valueToTree(c.conditions()).toString());r.setLevelsJson(QuyTacFixtures.JSON.valueToTree(c.levels()).toString());
        r.setPriorityJson(QuyTacFixtures.JSON.valueToTree(c.priority()).toString());r.setTuitionJson(QuyTacFixtures.JSON.valueToTree(c.tuitionBasis()).toString());r.setTieJson(QuyTacFixtures.JSON.valueToTree(c.tiePolicy()).toString());
        r.setLastSlotRatio(new java.math.BigDecimal(c.lastSlot().minimumRemainderRatio()));r.setLastSlotMode(c.lastSlot().amountMode());repository.save(r);return service.get(r.getId());
    }
    private void rollback(Consumer<HocBongAccess.Actor> work){tx.executeWithoutResult(s->{s.setRollbackOnly();work.accept(actor());});}
    @Test void historicalSnapshotKeepsUnicodeDecimalJsonAndLegacyLockMetadata(){rollback(actor->{
        var v=legacyFixture(QuyTacFixtures.command());long id=Long.parseLong(v.body().id());em.clear();
        var d=(QuyTacDtos.Detail)service.get(id).body();assertThat(d.conditions()).isEqualTo(QuyTacFixtures.command().conditions());assertThat(d.levels()).isEqualTo(QuyTacFixtures.command().levels());
        assertThat(d.tiePolicy()).isEqualTo(QuyTacFixtures.command().tiePolicy());assertThat(d.lastSlot()).isEqualTo(QuyTacFixtures.command().lastSlot());assertThat(d.editable()).isFalse();assertThat(d.lockReason()).isEqualTo("LEGACY_FORMAT");
        assertThat(jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.hb_nhat_ky WHERE nguoi_dung_id=?",Long.class,actor.userId())).isZero();
    });}
    @ParameterizedTest @ValueSource(strings={"0001-01-01","1582-10-10","9999-12-31"})
    void legacySqlDateDomainStillRoundTrips(String date){rollback(actor->{var n=QuyTacFixtures.body();n.put("effectiveFrom",date);n.putNull("effectiveTo");var v=legacyFixture(QuyTacLichSuValidator.command(n));em.clear();assertThat(service.get(Long.parseLong(v.body().id())).body().effectiveFrom()).isEqualTo(date);});}
    @Test void legacyProductionWritersAndNewPolicySelectionAreClosed(){rollback(actor->{
        var v=legacyFixture(QuyTacFixtures.command());long id=Long.parseLong(v.body().id());
        assertThatThrownBy(()->service.capNhat(id,QuyTacFixtures.commandV2(),v.etag(),actor)).hasMessage("LEGACY_RULE_REVIEW_REQUIRED");
        assertThatThrownBy(()->service.kiemTraLuaChon(id,false,"KHONG_LOC")).hasMessage("LEGACY_RULE_REVIEW_REQUIRED");
    });}
    @Test void realRoundReferenceRecordsStickyFirstUseWithoutChangingPayload(){rollback(actor->{
        var v=legacyFixture(QuyTacFixtures.command());long id=Long.parseLong(v.body().id());String original=repository.get(id).getConditionsJson();long dotXet=dotXet(actor,id);em.clear();
        var used=service.get(id);assertThat(used.body().status()).isEqualTo("used");assertThat(used.body().usedAt()).isNotNull();assertThat(used.etag()).isNotEqualTo(v.etag());
        jdbc.update("UPDATE dbo.kkht_dot_xet SET quy_tac_id=NULL WHERE id=?",dotXet);em.clear();assertThat(service.get(id).body().usedAt()).isEqualTo(used.body().usedAt());assertThat(repository.get(id).getConditionsJson()).isEqualTo(original);
    });}
    @ParameterizedTest @ValueSource(strings={"can_cu=N'changed'","dieu_kien_json=N'{}'","phien_ban=phien_ban+1000","da_su_dung_luc=NULL","trang_thai=N'draft'"})
    void usedLegacyFieldsCannotBeChangedByRawSql(String set){rollback(actor->{
        var v=legacyFixture(QuyTacFixtures.command());long id=Long.parseLong(v.body().id());dotXet(actor,id);em.clear();
        assertThatThrownBy(()->jdbc.update("UPDATE dbo.kkht_phien_ban_quy_tac SET "+set+" WHERE id=?",id)).isInstanceOf(org.springframework.dao.DataAccessException.class);
    });}
    @Test void unusedLegacyDeletionAndFakeFirstUseRemainRejected(){rollback(actor->{
        var v=legacyFixture(QuyTacFixtures.command());long id=Long.parseLong(v.body().id());
        assertThatThrownBy(()->jdbc.update("DELETE dbo.kkht_phien_ban_quy_tac WHERE id=?",id)).hasStackTraceContaining("Rule version history cannot be deleted");
    });}
    @Test void cannotMarkLegacyUsedWithoutRealRoundReference(){rollback(actor->{
        var v=legacyFixture(QuyTacFixtures.command());long id=Long.parseLong(v.body().id());
        assertThatThrownBy(()->jdbc.update("UPDATE dbo.kkht_phien_ban_quy_tac SET trang_thai=N'used',da_su_dung_luc=TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00') WHERE id=?",id)).hasStackTraceContaining("first-use metadata");
    });}
    private HocBongAccess.Actor actor(){long id=jdbc.queryForObject("INSERT dbo.nguoi_dung(dia_chi_email,dang_hoat_dong) OUTPUT INSERTED.id VALUES(?,1)",Long.class,"syn-hb-rule-"+UUID.randomUUID()+"@example.invalid");long role=jdbc.queryForObject("SELECT id FROM dbo.vai_tro WHERE ma=N'hoc_bong_chuyen_vien'",Long.class);return new HocBongAccess.Actor(id,null,role);}
    private long dotXet(HocBongAccess.Actor actor,Long quyTac){
        int year=jdbc.queryForObject("SELECT COALESCE(MAX(TRY_CONVERT(int,LEFT(nam_hoc,4))),2999)+1 FROM dbo.hb_hoc_ky WHERE TRY_CONVERT(int,LEFT(nam_hoc,4))>=3000",Integer.class);if(year>9998)throw new AssertionError("Synthetic year range exhausted");
        long hocKy=jdbc.queryForObject("INSERT dbo.hb_hoc_ky(nam_hoc,thu_tu_ky,ngay_bat_dau,ngay_ket_thuc,trang_thai) OUTPUT INSERTED.id VALUES(?,1,CONVERT(date,?,112),NULL,N'draft')",Long.class,year+"-"+(year+1),year+"0801");
        long alias=jdbc.queryForObject("INSERT dbo.hb_anh_xa_ky_nguon(he_thong_nguon,loai_ma,ma_ky_nguon,ma_dot_nguon,hoc_ky_id,xac_nhan_boi,xac_nhan_luc) OUTPUT INSERTED.id VALUES(N'SYN_RULE',N'semester',?,NULL,?,?,TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00'))",Long.class,"SYN-"+UUID.randomUUID(),hocKy,actor.userId());
        return jdbc.queryForObject("DECLARE @r TABLE(id bigint); INSERT dbo.kkht_dot_xet(hoc_ky_id,anh_xa_ky_nguon_id,so_dot,ten_dot,quy_tac_id,trang_thai,nguoi_tao_id) OUTPUT INSERTED.id INTO @r VALUES(?,?,1,N'SYNTHETIC — rule use',?,N'draft',?); SELECT id FROM @r",Long.class,hocKy,alias,quyTac,actor.userId());
    }
}

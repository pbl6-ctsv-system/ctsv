package pbl6.ctsv.hocbong.kkht.dotxet;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.*;
import java.nio.file.Path;
import java.time.Clock;
import java.util.*;
import java.util.function.Consumer;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.*;
import org.springframework.context.annotation.*;
import org.springframework.core.env.MapPropertySource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.orm.jpa.*;
import org.springframework.orm.jpa.vendor.HibernateJpaVendorAdapter;
import org.springframework.transaction.*;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.foundation.api.*;
import pbl6.ctsv.hocbong.access.HocBongAccess;
import pbl6.ctsv.hocbong.forms.*;
import pbl6.ctsv.hocbong.forms.entity.FormVersion;
import pbl6.ctsv.hocbong.nhatky.*;
import pbl6.ctsv.hocbong.nhatky.entity.NhatKyHocBong;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import static pbl6.ctsv.hocbong.forms.FormDtos.*;

/** Uses only the existing owner-marked NCTDT07 TEST. No database creation/reset/drop or DEV fallback. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class SponsoredNoticeSqlIT {
    AnnotationConfigApplicationContext context;
    DataSource source; JdbcTemplate jdbc; pbl6.ctsv.hocbong.sponsorship.notice.NoticeService service; FormService formService; TransactionTemplate tx;
    ObjectMapper json=new ObjectMapper().findAndRegisterModules(); List<String> tables; Map<String,String> baseline; String history; int historyVersion; MigrationDataSnapshot preservation;
    final Set<String> enabled=new HashSet<>(Set.of(Kind.TAI_TRO_HO_SO.permission,Kind.DU_HOC_THONG_BAO.permission,"hocbong.taitro.notice.publish"));
    static final String FIELDS="[{\"code\":\"name\",\"label\":\"Họ tên\",\"type\":\"TEXT\",\"required\":true}]";
    @BeforeAll void prepare()throws Exception{
        if(!Boolean.getBoolean("hocbong.notices.test.enabled"))throw new IllegalStateException("Explicit notices TEST opt-in required");
        source=Nctdt07TestDatabase.source(Nctdt07TestDatabase.Target.FRESH);jdbc=new JdbcTemplate(source);jdbc.setQueryTimeout(20);
        int version=jdbc.queryForObject("SELECT MAX(TRY_CONVERT(int,version)) FROM dbo.flyway_schema_history WHERE success=1",Integer.class);
        assertThat(version).isBetween(132,134);
        historyVersion=version;
        tables=jdbc.queryForList("""
            SELECT name FROM sys.tables WHERE name LIKE 'hb[_]%' OR name LIKE 'hbtt[_]%' OR name LIKE 'kkht[_]%' OR name IN
            ('yeu_cau_ky','buoc_ky','lan_goi_dich_vu_ky','bien_nhan_ky','tep_ket_qua_ky','van_ban','phien_ban_van_ban','tep_dinh_kem',
             'hoc_ky','khoa_hoc','don_vi','nganh_quoc_gia','chuong_trinh_dao_tao','sinh_vien','du_lieu_hoc_vu_dong_bo','hoc_phi_sinh_vien_ky','diem_ky_hoc',
             'nguoi_dung','he_thong_ngoai','hoc_phan','phan_quyen_nguoi_dung','phan_quyen_nguoi_dung_tu_choi','authz_idempotency_receipt') ORDER BY name
            """,String.class);
        preservation=new MigrationDataSnapshot(jdbc,tables);baseline=preservation.fingerprints(jdbc);history=history();
        if(version<134){
            String folder=jdbc.queryForObject("SELECT CONVERT(nvarchar(4000),SERVERPROPERTY('InstanceDefaultBackupPath'))",String.class);
            String backup=Path.of(folder,"hb-notices-test-v"+version+"-"+UUID.randomUUID()+".bak").toString();
            try(var c=source.getConnection()){
                for(String sql:List.of("BACKUP DATABASE [ctsv_hocbong_nctdt07_fresh_test] TO DISK=? WITH COPY_ONLY,CHECKSUM","RESTORE VERIFYONLY FROM DISK=? WITH CHECKSUM")){
                    try(var statement=c.prepareStatement(sql)){statement.setQueryTimeout(60);statement.setString(1,backup);statement.execute();}
                }
            }
            System.out.println("NOTICES_TEST_BACKUP_VERIFIED="+backup);
        }
        Flyway.configure().dataSource(source).cleanDisabled(true).baselineOnMigrate(false).target("134").load().migrate();
        Flyway.configure().dataSource(source).cleanDisabled(true).baselineOnMigrate(false).load().validate();
        assertPreserved();
        context=new AnnotationConfigApplicationContext();
        context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("forms-test",Map.of("ctsv.foundation.enabled","true")));
        context.registerBean(DataSource.class,()->source);
        context.registerBean(ObjectMapper.class,()->json);
        var authz=mock(FoundationAuthzPort.class);
        when(authz.checkManagement(anyLong(),any(),anyString())).thenAnswer(i->enabled.contains(i.getArgument(2,String.class))?FoundationAuthzPort.AuthorizationDecision.allow():FoundationAuthzPort.AuthorizationDecision.deny(FoundationAuthzPort.DenialReason.PERMISSION_DENIED));
        context.registerBean(FoundationAuthzPort.class,()->authz);
        var roles=mock(FoundationRoleAccess.class);
        long role=jdbc.queryForObject("SELECT id FROM dbo.vai_tro WHERE ma=N'cv_ctsv'",Long.class);
        when(roles.findActiveGlobalRole(anyLong(),eq("HOC_BONG"),eq("cv_ctsv"))).thenReturn(Optional.of(new FoundationRoleAccess.ActiveRole(role)));
        context.registerBean(FoundationRoleAccess.class,()->roles);
        context.register(Persistence.class,FormConfiguration.class,pbl6.ctsv.hocbong.sponsorship.notice.NoticeConfiguration.class);context.refresh();
        service=context.getBean(pbl6.ctsv.hocbong.sponsorship.notice.NoticeService.class);formService=context.getBean(FormService.class);
        tx=new TransactionTemplate(context.getBean(PlatformTransactionManager.class));tx.setTimeout(20);
        System.out.println("NOTICES_TEST_READY=134 PRESERVED="+tables.size());
    }
    @AfterAll void close()throws Exception{
        if(context!=null)context.close();
        if(baseline!=null){assertPreserved();assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM sys.foreign_keys WHERE is_disabled=1 OR is_not_trusted=1",Integer.class)).isZero();
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM sys.check_constraints WHERE is_disabled=1 OR is_not_trusted=1",Integer.class)).isZero();
            System.out.println("NOTICES_TEST_POSTFLIGHT_PRESERVED="+tables.size());}
    }
    private String history(){return jdbc.queryForObject("SELECT COALESCE((SELECT * FROM dbo.flyway_schema_history WHERE TRY_CONVERT(int,version)<=? ORDER BY installed_rank FOR JSON PATH,INCLUDE_NULL_VALUES),N'[]')",String.class,historyVersion);}
    private void assertPreserved()throws Exception{assertThat(preservation.fingerprints(jdbc)).isEqualTo(baseline);assertThat(history()).isEqualTo(history);}
    private void fixture(Consumer<HocBongAccess.Actor> action){
        tx.executeWithoutResult(status->{try{
            long user=jdbc.queryForObject("INSERT dbo.nguoi_dung(dia_chi_email,dang_hoat_dong) OUTPUT INSERTED.id VALUES(?,1)",Long.class,"syn-hb-forms-"+UUID.randomUUID()+"@example.invalid");
            action.accept(new HocBongAccess.Actor(user,null,null));
        }finally{status.setRollbackOnly();}});
    }

    private pbl6.ctsv.hocbong.sponsorship.notice.NoticeDtos.NoticeDetail draft(HocBongAccess.Actor actor){
        try{
            var form=formService.create(new Create(Kind.TAI_TRO_HO_SO,"syn_notices","Đăng ký",FormSchema.fields(json.readTree(FIELDS))),UUID.randomUUID(),actor);
            form=formService.release(Long.parseLong(form.detail().id()),UUID.randomUUID(),form.detail().etag(),actor);
            var sponsor=service.saveSponsor(null,new pbl6.ctsv.hocbong.sponsorship.notice.NoticeDtos.SponsorInput("SYN nhà tài trợ","Liên hệ nội bộ",true),UUID.randomUUID(),null,actor).receipt().sponsor();
            var time=java.time.OffsetDateTime.now(java.time.ZoneOffset.UTC).withSecond(0).withNano(0);
            var input=new pbl6.ctsv.hocbong.sponsorship.notice.NoticeDtos.NoticeInput("SYN học bổng","Nội dung","Điều kiện",Long.parseLong(sponsor.id()),"2026-2027","7000000","5000000",Long.parseLong(form.detail().id()),time.minusDays(1),time.plusDays(1));
            return service.saveNotice(null,input,UUID.randomUUID(),null,actor).receipt().notice();
        }catch(java.io.IOException e){throw new IllegalStateException(e);}
    }
    @Test void upgrade133AndJpaMappingAreReal(){
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.flyway_schema_history WHERE version='133' AND success=1",Integer.class)).isEqualTo(1);
        assertThat(context.getBean(EntityManagerFactory.class).getMetamodel().getEntities()).hasSize(4);
        for(String permission:List.of("hocbong.taitro.notice.publish","hocbong.taitro.self.read"))assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.quyen WHERE ma=?",Integer.class,permission)).isEqualTo(1);
    }
    @Test void draftPublishHideRepublishUsesExactFormAndPreservesFirstPublication(){fixture(actor->{
        var n=draft(actor);long id=Long.parseLong(n.id());
        var published=service.visibility(id,true,UUID.randomUUID(),n.etag(),actor).receipt().notice();
        assertThat(published.accepting()).isTrue();assertThat(published.form().id()).isEqualTo(published.formId());
        var hidden=service.visibility(id,false,UUID.randomUUID(),published.etag(),actor).receipt().notice();
        var again=service.visibility(id,true,UUID.randomUUID(),hidden.etag(),actor).receipt().notice();
        assertThat(again.publishedAt()).isEqualTo(published.publishedAt());
        assertThat(service.notices("DANG_HIEN","SYN học",0,20,actor).items()).extracting(pbl6.ctsv.hocbong.sponsorship.notice.NoticeDtos.NoticeItem::id).contains(n.id());
    });}
    @Test void receiptReplaySurvivesStaleEtagAndLookupIsActorScoped(){fixture(actor->{
        var n=draft(actor);var key=UUID.randomUUID();long id=Long.parseLong(n.id());
        var first=service.visibility(id,true,key,n.etag(),actor);
        assertThat(service.visibility(id,true,key,n.etag(),actor)).isEqualTo(new pbl6.ctsv.hocbong.sponsorship.notice.NoticeDtos.Written(first.receipt(),true));
        assertThat(service.lookup(key,actor)).isEqualTo(first.receipt());
        assertThatThrownBy(()->service.visibility(id,false,key,n.etag(),actor)).hasMessage("KEY_REUSED");
        assertThatThrownBy(()->service.lookup(key,new HocBongAccess.Actor(actor.userId()+100000,null,null))).hasMessage("NOT_FOUND");
    });}
    @Test void staleEtagCannotChangeVisibility(){fixture(actor->{
        var n=draft(actor);long id=Long.parseLong(n.id());service.visibility(id,true,UUID.randomUUID(),n.etag(),actor);
        assertThatThrownBy(()->service.visibility(id,false,UUID.randomUUID(),n.etag(),actor)).hasMessage("VERSION_CONFLICT");
        assertThat(service.notice(id,actor).status()).isEqualTo("DANG_HIEN");
    });}
    @Test void intakePortLocksTermsAndIsIdempotentInsideCallerTransaction(){fixture(actor->{
        var n=draft(actor);long id=Long.parseLong(n.id());service.visibility(id,true,UUID.randomUUID(),n.etag(),actor);
        var basis=service.chotCanCuTiepNhan(id);var locked=service.notice(id,actor);
        assertThat(locked.usedAt()).isNotNull();assertThat(basis.formId()).isEqualTo(Long.parseLong(n.formId()));
        assertThat(service.chotCanCuTiepNhan(id)).isEqualTo(basis);assertThat(service.notice(id,actor).etag()).isEqualTo(locked.etag());
        var hidden=service.visibility(id,false,UUID.randomUUID(),locked.etag(),actor).receipt().notice();assertThat(hidden.usedAt()).isEqualTo(locked.usedAt());
        assertThatThrownBy(()->service.chotCanCuTiepNhan(id)).hasMessage("NOTICE_NOT_ACCEPTING");
    });}
    @Test void rawSqlCannotRewriteUsedTerms(){assertThatThrownBy(()->fixture(actor->{
        var n=draft(actor);long id=Long.parseLong(n.id());service.visibility(id,true,UUID.randomUUID(),n.etag(),actor);service.chotCanCuTiepNhan(id);
        jdbc.update("UPDATE dbo.hbtt_thong_bao SET gia_tri_hb=1 WHERE id=?",id);
    })).hasStackTraceContaining("HBTT_NOTICE_IMMUTABLE");}
    @Test void rawSqlCannotRewriteReceipt(){assertThatThrownBy(()->fixture(actor->{
        draft(actor);jdbc.update("DELETE dbo.hb_nhat_ky WHERE loai_doi_tuong=N'hbtt_notice_command' AND nguoi_dung_id=?",actor.userId());
    })).hasStackTraceContaining("HBTT_RECEIPT_IMMUTABLE");}
    @Test void rawSqlCannotChangeFrozenTextCase(){assertThatThrownBy(()->fixture(actor->{
        var n=draft(actor);long id=Long.parseLong(n.id());service.visibility(id,true,UUID.randomUUID(),n.etag(),actor);service.chotCanCuTiepNhan(id);
        jdbc.update("UPDATE dbo.hbtt_thong_bao SET ten_hb=UPPER(ten_hb) WHERE id=?",id);
    })).hasStackTraceContaining("HBTT_NOTICE_IMMUTABLE");}
    @Test void rawSqlCannotAppendSpaceToFrozenText(){assertThatThrownBy(()->fixture(actor->{
        var n=draft(actor);long id=Long.parseLong(n.id());service.visibility(id,true,UUID.randomUUID(),n.etag(),actor);service.chotCanCuTiepNhan(id);
        jdbc.update("UPDATE dbo.hbtt_thong_bao SET noi_dung=noi_dung+N' ' WHERE id=?",id);
    })).hasStackTraceContaining("HBTT_NOTICE_IMMUTABLE");}
    @Test void auditFailureRollsBackNoticeAndReceipt(){
        long count=jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.hbtt_thong_bao",Long.class);
        assertThatThrownBy(()->tx.executeWithoutResult(status->{
            long user=jdbc.queryForObject("INSERT dbo.nguoi_dung(dia_chi_email,dang_hoat_dong) OUTPUT INSERTED.id VALUES(?,1)",Long.class,"syn-hb-audit-"+UUID.randomUUID()+"@example.invalid");
            var actor=new HocBongAccess.Actor(user,null,null);
            var n=draft(actor);var broken=mock(NhatKyHocBongWriter.class);doThrow(new IllegalStateException("SYN audit failure")).when(broken).ghi(any());
            var failing=new pbl6.ctsv.hocbong.sponsorship.notice.NoticeService(context.getBean(pbl6.ctsv.hocbong.sponsorship.notice.NoticeRepository.class),json,formService,context.getBean(FoundationAuthzPort.class),context.getBean(FoundationRoleAccess.class),broken,Clock.systemUTC());
            failing.visibility(Long.parseLong(n.id()),true,UUID.randomUUID(),n.etag(),actor);
            // If the failure is swallowed or audit is removed, fail inside TX to avoid committing test data.
            throw new AssertionError("Expected audit failure was not propagated");
        })).hasMessage("SYN audit failure");
        assertThat(jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.hbtt_thong_bao",Long.class)).isEqualTo(count);
    }
    @Test void secondConnectionCannotCrossNoticeWriterFence(){fixture(actor->{
        var n=draft(actor);context.getBean(pbl6.ctsv.hocbong.sponsorship.notice.NoticeRepository.class).notice(Long.parseLong(n.id()),true);
        // Observe the explicit notice fence, independently of the fixture INSERT's X row lock.
        try(var c=source.getConnection();var st=c.prepareStatement("DECLARE @r int; EXEC @r=sys.sp_getapplock @Resource=?,@LockMode='Exclusive',@LockOwner='Transaction',@LockTimeout=0; SELECT @r")){
            c.setAutoCommit(false);st.setQueryTimeout(5);st.setString(1,"ctsv:hb:tt:notice:"+n.id());
            try(var rs=st.executeQuery()){assertThat(rs.next()).isTrue();assertThat(rs.getInt(1)).isNegative();}c.rollback();
        }catch(Exception e){throw new IllegalStateException(e);}
    });}
    @Configuration(proxyBeanMethods=false)
    static class Persistence {
        @Bean LocalContainerEntityManagerFactoryBean entityManagerFactory(DataSource source){
            var factory=new LocalContainerEntityManagerFactoryBean();factory.setDataSource(source);
            factory.setPackagesToScan(FormVersion.class.getPackageName(),NhatKyHocBong.class.getPackageName(),pbl6.ctsv.hocbong.sponsorship.notice.entity.Sponsor.class.getPackageName());
            factory.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
            factory.setJpaPropertyMap(Map.of("hibernate.hbm2ddl.auto","validate","hibernate.jdbc.time_zone","UTC"));return factory;
        }
        @Bean EntityManager entityManager(EntityManagerFactory factory){return SharedEntityManagerCreator.createSharedEntityManager(factory);}
        @Bean PlatformTransactionManager transactionManager(EntityManagerFactory factory){return new JpaTransactionManager(factory);}
        @Bean JdbcTemplate jdbcTemplate(DataSource source){return new JdbcTemplate(source);}
    }
}

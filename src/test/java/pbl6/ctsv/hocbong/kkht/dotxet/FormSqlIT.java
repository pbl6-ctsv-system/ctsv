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
class FormSqlIT {
    AnnotationConfigApplicationContext context;
    DataSource source; JdbcTemplate jdbc; FormService service; FormRepository repo; TransactionTemplate tx;
    ObjectMapper json=new ObjectMapper(); List<String> tables; Map<String,String> baseline; String history; int historyVersion; MigrationDataSnapshot preservation;
    final Set<String> enabled=new HashSet<>(Set.of(Kind.TAI_TRO_HO_SO.permission,Kind.DU_HOC_THONG_BAO.permission));
    static final String FIELDS="[{\"code\":\"name\",\"label\":\"Họ tên\",\"type\":\"TEXT\",\"required\":true}]";
    @BeforeAll void prepare()throws Exception{
        if(!Boolean.getBoolean("hocbong.forms.test.enabled"))throw new IllegalStateException("Explicit forms TEST opt-in required");
        source=Nctdt07TestDatabase.source(Nctdt07TestDatabase.Target.FRESH);jdbc=new JdbcTemplate(source);jdbc.setQueryTimeout(20);
        int version=jdbc.queryForObject("SELECT MAX(TRY_CONVERT(int,version)) FROM dbo.flyway_schema_history WHERE success=1",Integer.class);
        assertThat(version).isBetween(131,134);
        historyVersion=version;
        tables=jdbc.queryForList("""
            SELECT name FROM sys.tables WHERE name LIKE 'hb[_]%' OR name LIKE 'hbtt[_]%' OR name LIKE 'kkht[_]%' OR name IN
            ('yeu_cau_ky','buoc_ky','lan_goi_dich_vu_ky','bien_nhan_ky','tep_ket_qua_ky','van_ban','phien_ban_van_ban','tep_dinh_kem',
             'hoc_ky','khoa_hoc','don_vi','nganh_quoc_gia','chuong_trinh_dao_tao','sinh_vien','du_lieu_hoc_vu_dong_bo','hoc_phi_sinh_vien_ky','diem_ky_hoc',
             'nguoi_dung','he_thong_ngoai','hoc_phan') ORDER BY name
            """,String.class);
        preservation=new MigrationDataSnapshot(jdbc,tables);baseline=preservation.fingerprints(jdbc);history=history();
        if(version<134){
            String folder=jdbc.queryForObject("SELECT CONVERT(nvarchar(4000),SERVERPROPERTY('InstanceDefaultBackupPath'))",String.class);
            String backup=Path.of(folder,"hb-forms-test-v"+version+"-"+UUID.randomUUID()+".bak").toString();
            try(var c=source.getConnection()){
                for(String sql:List.of("BACKUP DATABASE [ctsv_hocbong_nctdt07_fresh_test] TO DISK=? WITH COPY_ONLY,CHECKSUM","RESTORE VERIFYONLY FROM DISK=? WITH CHECKSUM")){
                    try(var statement=c.prepareStatement(sql)){statement.setQueryTimeout(60);statement.setString(1,backup);statement.execute();}
                }
            }
            System.out.println("FORMS_TEST_BACKUP_VERIFIED="+backup);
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
        context.register(Persistence.class,FormConfiguration.class);context.refresh();
        service=context.getBean(FormService.class);repo=context.getBean(FormRepository.class);
        tx=new TransactionTemplate(context.getBean(PlatformTransactionManager.class));tx.setTimeout(20);
        System.out.println("FORMS_TEST_READY=134 PRESERVED="+tables.size());
    }
    @AfterAll void close()throws Exception{
        if(context!=null)context.close();
        if(baseline!=null){assertPreserved();assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM sys.foreign_keys WHERE is_disabled=1 OR is_not_trusted=1",Integer.class)).isZero();
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM sys.check_constraints WHERE is_disabled=1 OR is_not_trusted=1",Integer.class)).isZero();
            System.out.println("FORMS_TEST_POSTFLIGHT_PRESERVED="+tables.size());}
    }
    private String history(){return jdbc.queryForObject("SELECT COALESCE((SELECT * FROM dbo.flyway_schema_history WHERE TRY_CONVERT(int,version)<=? ORDER BY installed_rank FOR JSON PATH,INCLUDE_NULL_VALUES),N'[]')",String.class,historyVersion);}
    private void assertPreserved()throws Exception{assertThat(preservation.fingerprints(jdbc)).isEqualTo(baseline);assertThat(history()).isEqualTo(history);}
    private void fixture(Consumer<HocBongAccess.Actor> action){
        tx.executeWithoutResult(status->{try{
            long user=jdbc.queryForObject("INSERT dbo.nguoi_dung(dia_chi_email,dang_hoat_dong) OUTPUT INSERTED.id VALUES(?,1)",Long.class,"syn-hb-forms-"+UUID.randomUUID()+"@example.invalid");
            action.accept(new HocBongAccess.Actor(user,null,null));
        }finally{status.setRollbackOnly();}});
    }
    private Create command(String code){try{return new Create(Kind.TAI_TRO_HO_SO,code,"Hồ sơ học bổng",FormSchema.fields(json.readTree(FIELDS)));}catch(Exception e){throw new IllegalStateException(e);}}
    private long id(Written row){return Long.parseLong(row.detail().id());}
    @Test void upgradeRegistersOnlyImplementedCapabilitiesAndValidatesEntitySchema(){
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.flyway_schema_history WHERE version='132' AND success=1",Integer.class)).isEqualTo(1);
        for(String permission:List.of(Kind.TAI_TRO_HO_SO.permission,Kind.DU_HOC_THONG_BAO.permission))
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.vai_tro_quyen v JOIN dbo.quyen q ON q.id=v.quyen_id JOIN dbo.vai_tro r ON r.id=v.vai_tro_id WHERE r.ma='cv_ctsv' AND q.ma=? AND v.ma_phan_he_ap_dung='HOC_BONG'",Integer.class,permission)).isEqualTo(1);
        assertThat(context.getBean(EntityManagerFactory.class).getMetamodel().getEntities()).extracting(e->e.getJavaType().getName()).contains(FormVersion.class.getName(),NhatKyHocBong.class.getName());
    }
    @Test void fullDraftReleaseInheritAndOldVersionValidationUseExactRows(){fixture(actor->{
        var created=service.create(command("syn_forms"),UUID.randomUUID(),actor);
        var edited=service.update(id(created),new Edit("Đã sửa",created.detail().fields()),UUID.randomUUID(),created.detail().etag(),actor);
        var released=service.release(id(created),UUID.randomUUID(),edited.detail().etag(),actor);
        var child=service.inherit(id(released),UUID.randomUUID(),released.detail().etag(),actor);
        assertThat(child.detail().version()).isEqualTo(2);assertThat(child.detail().parentId()).isEqualTo(released.detail().id());
        assertThat(service.banPhatHanh(id(released),"TAI_TRO_HO_SO").ten()).isEqualTo("Đã sửa");
        assertThat(service.get(id(released),actor)).isEqualTo(released.detail());
        assertThat(service.list(Kind.TAI_TRO_HO_SO,0,20,actor).items()).extracting(Item::id).contains(child.detail().id(),released.detail().id());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.hb_nhat_ky WHERE nguoi_dung_id=? AND loai_doi_tuong=N'hb_form_phien_ban'",Integer.class,actor.userId())).isEqualTo(4);
    });}
    @Test void receiptReplayIsImmutableAndKeyReuseDoesNotCreateExtraVersions(){fixture(actor->{
        var key=UUID.randomUUID();var c=command("syn_replay");var first=service.create(c,key,actor);
        assertThat(service.create(c,key,actor)).isEqualTo(new Written(first.detail(),true));
        assertThat(service.lookup(Kind.TAI_TRO_HO_SO,key,actor).detail()).isEqualTo(first.detail());
        assertThatThrownBy(()->service.create(command("syn_other"),key,actor)).hasMessage("KEY_REUSED");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.hb_form_phien_ban WHERE nguoi_tao_id=?",Integer.class,actor.userId())).isEqualTo(1);
    });}
    @Test void staleEtagAndSecondDraftAreRejectedWithoutChangingReleasedRows(){fixture(actor->{
        var c=service.create(command("syn_stale"),UUID.randomUUID(),actor);
        var r=service.release(id(c),UUID.randomUUID(),c.detail().etag(),actor);
        assertThatThrownBy(()->service.update(id(c),new Edit("Sửa sai",c.detail().fields()),UUID.randomUUID(),c.detail().etag(),actor)).hasMessage("VERSION_CONFLICT");
        var child=service.inherit(id(r),UUID.randomUUID(),r.detail().etag(),actor);
        assertThatThrownBy(()->service.inherit(id(r),UUID.randomUUID(),r.detail().etag(),actor)).hasMessage("FORM_DRAFT_EXISTS");
        assertThat(service.get(id(r),actor)).isEqualTo(r.detail());assertThat(child.detail().status()).isEqualTo("NHAP");
    });}
    @Test void rawSqlCannotChangeReleasedForm(){assertThatThrownBy(()->fixture(actor->{
        var c=service.create(command("syn_frozen"),UUID.randomUUID(),actor);service.release(id(c),UUID.randomUUID(),c.detail().etag(),actor);
        jdbc.update("UPDATE dbo.hb_form_phien_ban SET ten=N'Tampered' WHERE id=?",id(c));
    })).hasStackTraceContaining("HB_FORM_IMMUTABLE");}
    @Test void rawSqlCannotRetargetDraftIdentity(){assertThatThrownBy(()->fixture(actor->{
        var c=service.create(command("syn_identity"),UUID.randomUUID(),actor);
        jdbc.update("UPDATE dbo.hb_form_phien_ban SET loai_form='DU_HOC_THONG_BAO' WHERE id=?",id(c));
    })).hasStackTraceContaining("HB_FORM_IMMUTABLE");}
    @Test void rawSqlCannotRewriteReceipt(){assertThatThrownBy(()->fixture(actor->{
        var key=UUID.randomUUID();service.create(command("syn_receipt"),key,actor);
        jdbc.update("UPDATE dbo.hb_nhat_ky SET du_lieu_sau=N'{}' WHERE nguoi_dung_id=? AND correlation_id=?",actor.userId(),key);
    })).hasStackTraceContaining("HB_FORM_RECEIPT_IMMUTABLE");}
    @Test void auditFailureRollsBackFormAndCommandTogether(){
        long count=jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.hb_form_phien_ban",Long.class);
        assertThatThrownBy(()->fixture(actor->{
            var broken=mock(NhatKyHocBongWriter.class);doThrow(new IllegalStateException("SYN audit failure")).when(broken).ghi(any());
            var failing=new FormService(repo,json,context.getBean(FoundationAuthzPort.class),context.getBean(FoundationRoleAccess.class),broken,Clock.systemUTC());
            failing.create(command("syn_rollback"),UUID.randomUUID(),actor);
        })).hasMessage("SYN audit failure");
        assertThat(jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.hb_form_phien_ban",Long.class)).isEqualTo(count);
    }
    @Test void revocationIsCheckedBeforeReplayingExistingReceipt(){fixture(actor->{
        var key=UUID.randomUUID();var c=command("syn_revoke");service.create(c,key,actor);enabled.remove(Kind.TAI_TRO_HO_SO.permission);
        try{assertThatThrownBy(()->service.create(c,key,actor)).isInstanceOf(pbl6.ctsv.hocbong.exception.HocBongFailure.class);}
        finally{enabled.add(Kind.TAI_TRO_HO_SO.permission);}
    });}
    @Test void independentConnectionCannotEnterTheSameFamilyFence(){fixture(actor->{
        repo.familyLock("syn_lock");
        try(var c=source.getConnection()){
            c.setAutoCommit(false);
            try(var statement=c.prepareStatement("DECLARE @r int; EXEC @r=sys.sp_getapplock @Resource=N'ctsv:hb:form:family:syn_lock',@LockMode='Exclusive',@LockOwner='Transaction',@LockTimeout=0; SELECT @r")){
                statement.setQueryTimeout(5);try(var result=statement.executeQuery()){assertThat(result.next()).isTrue();assertThat(result.getInt(1)).isNegative();}
            }finally{c.rollback();}
        }catch(Exception e){throw new IllegalStateException(e);}
    });}
    @Test void generatedCodesStayStableAcrossEditingReplayAndInheritance(){fixture(actor->{
        try{
            var fields=FormSchema.inputFields(json.readTree("""
                [{"clientId":"draft_00000000000000000000000000000001","label":"Tên","type":"TEXT","required":true},
                 {"clientId":"draft_00000000000000000000000000000002","label":"Ghi chú","type":"TEXT","required":false}]
                """));
            var command=new NewCreate(Kind.TAI_TRO_HO_SO,"Tự động",fields);var key=UUID.randomUUID();
            var created=service.create(command,key,actor);var original=created.detail().fields();
            assertThat(created.detail().code()).matches("bm_[0-9a-f]{32}");
            original.forEach(f->assertThat(f.code()).matches("f_[0-9a-f]{32}"));
            assertThat(service.create(command,key,actor).detail()).isEqualTo(created.detail());
            var added=FormSchema.inputFields(json.readTree("[{\"clientId\":\"draft_00000000000000000000000000000003\",\"label\":\"Địa chỉ\",\"type\":\"TEXT\",\"required\":false}]")).getFirst();
            var changed=new NewEdit("Đổi tên",List.of(new InputField(null,original.get(1)),added,new InputField(null,original.getFirst())));
            var editKey=UUID.randomUUID();var edited=service.update(id(created),changed,editKey,created.detail().etag(),actor);
            assertThat(edited.detail().code()).isEqualTo(created.detail().code());
            assertThat(edited.detail().fields()).extracting(Field::code).containsExactly(original.get(1).code(),edited.detail().fields().get(1).code(),original.getFirst().code());
            assertThat(edited.detail().fields().get(1).code()).isNotIn(original.get(0).code(),original.get(1).code());
            assertThat(service.update(id(created),changed,editKey,created.detail().etag(),actor).detail()).isEqualTo(edited.detail());
            var released=service.release(id(created),UUID.randomUUID(),edited.detail().etag(),actor);
            var inherited=service.inherit(id(created),UUID.randomUUID(),released.detail().etag(),actor);
            assertThat(inherited.detail().code()).isEqualTo(created.detail().code());
            assertThat(inherited.detail().fields()).isEqualTo(edited.detail().fields());
            assertThat(jdbc.queryForObject("SELECT dinh_nghia_truong_json FROM dbo.hb_form_phien_ban WHERE id=?",String.class,id(created))).doesNotContain("clientId","draft_");
        }catch(java.io.IOException e){throw new IllegalStateException(e);}
    });}
    @Configuration(proxyBeanMethods=false)
    static class Persistence {
        @Bean LocalContainerEntityManagerFactoryBean entityManagerFactory(DataSource source){
            var factory=new LocalContainerEntityManagerFactoryBean();factory.setDataSource(source);
            factory.setPackagesToScan(FormVersion.class.getPackageName(),NhatKyHocBong.class.getPackageName());
            factory.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
            factory.setJpaPropertyMap(Map.of("hibernate.hbm2ddl.auto","validate","hibernate.jdbc.time_zone","UTC"));return factory;
        }
        @Bean EntityManager entityManager(EntityManagerFactory factory){return SharedEntityManagerCreator.createSharedEntityManager(factory);}
        @Bean PlatformTransactionManager transactionManager(EntityManagerFactory factory){return new JpaTransactionManager(factory);}
        @Bean JdbcTemplate jdbcTemplate(DataSource source){return new JdbcTemplate(source);}
    }
}

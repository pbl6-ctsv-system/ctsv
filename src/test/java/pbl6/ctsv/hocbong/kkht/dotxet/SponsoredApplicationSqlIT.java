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
class SponsoredApplicationSqlIT {
    AnnotationConfigApplicationContext context;
    DataSource source; JdbcTemplate jdbc; pbl6.ctsv.hocbong.sponsorship.notice.NoticeService service; FormService formService; pbl6.ctsv.hocbong.sponsorship.application.ApplicationService applications; TransactionTemplate tx;
    ObjectMapper json=new ObjectMapper().findAndRegisterModules(); List<String> tables; Map<String,String> baseline; String history; int historyVersion; Map<String,List<String>> oldColumns=new TreeMap<>();
    final Set<String> enabled=new HashSet<>(Set.of(Kind.TAI_TRO_HO_SO.permission,Kind.DU_HOC_THONG_BAO.permission,"hocbong.taitro.notice.publish"));
    static final String FIELDS="[{\"code\":\"name\",\"label\":\"Họ tên\",\"type\":\"TEXT\",\"required\":true}]";
    @BeforeAll void prepare()throws Exception{
        if(!Boolean.getBoolean("hocbong.applications.test.enabled"))throw new IllegalStateException("Explicit applications TEST opt-in required");
        source=Nctdt07TestDatabase.source(Nctdt07TestDatabase.Target.FRESH);jdbc=new JdbcTemplate(source);jdbc.setQueryTimeout(20);
        int version=jdbc.queryForObject("SELECT MAX(TRY_CONVERT(int,version)) FROM dbo.flyway_schema_history WHERE success=1",Integer.class);
        assertThat(version).isBetween(133,140);
        historyVersion=version;
        tables=jdbc.queryForList("""
            SELECT name FROM sys.tables WHERE name LIKE 'hb[_]%' OR name LIKE 'hbtt[_]%' OR name LIKE 'kkht[_]%' OR name IN
            ('yeu_cau_ky','buoc_ky','lan_goi_dich_vu_ky','bien_nhan_ky','tep_ket_qua_ky','van_ban','phien_ban_van_ban','tep_dinh_kem',
             'hoc_ky','khoa_hoc','don_vi','nganh_quoc_gia','chuong_trinh_dao_tao','sinh_vien','du_lieu_hoc_vu_dong_bo','hoc_phi_sinh_vien_ky','diem_ky_hoc',
             'lop_sinh_hoat','luot_tai_tep','lan_kiem_tra_tep','nguoi_dung','he_thong_ngoai','hoc_phan','phan_quyen_nguoi_dung','phan_quyen_nguoi_dung_tu_choi','authz_idempotency_receipt') ORDER BY name
            """,String.class);
        // Metadata and preservation reads share one short-lived connection (no network/migration in it).
        snapshot(()->{for(String table:tables)oldColumns.put(table,jdbc.queryForList("SELECT name FROM sys.columns WHERE object_id=OBJECT_ID(?) ORDER BY column_id",String.class,"dbo."+table));baseline=fingerprints();history=history();return null;});
        if(version<140){
            String folder=jdbc.queryForObject("SELECT CONVERT(nvarchar(4000),SERVERPROPERTY('InstanceDefaultBackupPath'))",String.class);
            String backup=Path.of(folder,"hb-applications-test-v"+version+"-"+UUID.randomUUID()+".bak").toString();
            try(var c=source.getConnection()){
                for(String sql:List.of("BACKUP DATABASE [ctsv_hocbong_nctdt07_fresh_test] TO DISK=? WITH COPY_ONLY,CHECKSUM","RESTORE VERIFYONLY FROM DISK=? WITH CHECKSUM")){
                    try(var statement=c.prepareStatement(sql)){statement.setQueryTimeout(60);statement.setString(1,backup);statement.execute();}
                }
            }
            System.out.println("APPLICATIONS_TEST_BACKUP_VERIFIED="+backup);
        }
        Flyway.configure().dataSource(source).cleanDisabled(true).baselineOnMigrate(false).target("140").load().migrate();
        Flyway.configure().dataSource(source).cleanDisabled(true).baselineOnMigrate(false).load().validate();
        assertPreserved();
        context=new AnnotationConfigApplicationContext();
        context.getEnvironment().getPropertySources().addFirst(new MapPropertySource("forms-test",Map.of("ctsv.foundation.enabled","true","ctsv.files.enabled","true")));
        context.registerBean(DataSource.class,()->source);
        context.registerBean(ObjectMapper.class,()->json);
        var authz=mock(FoundationAuthzPort.class);
        when(authz.checkManagement(anyLong(),any(),anyString())).thenAnswer(i->enabled.contains(i.getArgument(2,String.class))?FoundationAuthzPort.AuthorizationDecision.allow():FoundationAuthzPort.AuthorizationDecision.deny(FoundationAuthzPort.DenialReason.PERMISSION_DENIED));
        when(authz.checkDynamic(any(),any(),anyString())).thenReturn(FoundationAuthzPort.AuthorizationDecision.allow());
        context.registerBean(FoundationAuthzPort.class,()->authz);
        context.registerBean(pbl6.ctsv.auth.AuthAccess.class,()->mock(pbl6.ctsv.auth.AuthAccess.class));
        context.registerBean(FoundationAccess.class,()->mock(FoundationAccess.class));
        var roles=mock(FoundationRoleAccess.class);
        long role=jdbc.queryForObject("SELECT id FROM dbo.vai_tro WHERE ma=N'cv_ctsv'",Long.class);
        when(roles.findActiveGlobalRole(anyLong(),eq("HOC_BONG"),eq("cv_ctsv"))).thenReturn(Optional.of(new FoundationRoleAccess.ActiveRole(role)));
        long studentRole=jdbc.queryForObject("SELECT id FROM dbo.vai_tro WHERE ma=N'sinh_vien'",Long.class);
        when(roles.findActiveDynamicRole(any())).thenReturn(Optional.of(new FoundationRoleAccess.ActiveRole(studentRole)));
        context.registerBean(FoundationRoleAccess.class,()->roles);
        context.registerBean(pbl6.ctsv.shared.files.ManagedFiles.class,()->new pbl6.ctsv.shared.files.ManagedFiles(context.getBean(JdbcTemplate.class),context.getBeanProvider(pbl6.ctsv.shared.files.PrivateFileStorage.class),context.getBean(PlatformTransactionManager.class)));
        context.register(Persistence.class,FormConfiguration.class,pbl6.ctsv.hocbong.sponsorship.notice.NoticeConfiguration.class,pbl6.ctsv.hocbong.sponsorship.application.ApplicationConfiguration.class,pbl6.ctsv.hocbong.files.TepHocBongConfiguration.class,pbl6.ctsv.foundation.repository.StudentClassRepository.class,pbl6.ctsv.foundation.repository.StudentAcademicRepository.class);context.refresh();
        service=context.getBean(pbl6.ctsv.hocbong.sponsorship.notice.NoticeService.class);formService=context.getBean(FormService.class);applications=context.getBean(pbl6.ctsv.hocbong.sponsorship.application.ApplicationService.class);
        tx=new TransactionTemplate(context.getBean(PlatformTransactionManager.class));tx.setTimeout(20);
        System.out.println("APPLICATIONS_TEST_READY=140 PRESERVED="+tables.size());
    }
    @AfterAll void close()throws Exception{
        if(context!=null)context.close();
        if(baseline!=null){assertPreserved();assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM sys.foreign_keys WHERE is_disabled=1 OR is_not_trusted=1",Integer.class)).isZero();
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM sys.check_constraints WHERE is_disabled=1 OR is_not_trusted=1",Integer.class)).isZero();
            System.out.println("APPLICATIONS_TEST_POSTFLIGHT_PRESERVED="+tables.size());}
    }
    private String history(){return jdbc.queryForObject("SELECT COALESCE((SELECT * FROM dbo.flyway_schema_history WHERE TRY_CONVERT(int,version)<=? ORDER BY installed_rank FOR JSON PATH,INCLUDE_NULL_VALUES),N'[]')",String.class,historyVersion);}
    private Map<String,String> fingerprints()throws Exception{
        var result=new TreeMap<String,String>();for(String table:tables){
            var columns=oldColumns.get(table);String projection=columns.stream().map(c->"["+c+"]").collect(java.util.stream.Collectors.joining(","));
            String rows=jdbc.queryForObject("SELECT COALESCE((SELECT "+projection+" FROM dbo.["+table+"]"+(columns.contains("id")?" ORDER BY id":"")+" FOR JSON PATH,INCLUDE_NULL_VALUES),N'[]')",String.class);
            result.put(table,java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(rows.getBytes(java.nio.charset.StandardCharsets.UTF_8))));
        }return result;
    }
    @FunctionalInterface private interface Snapshot<T>{T read()throws Exception;}
    private <T>T snapshot(Snapshot<T> action)throws Exception{try(var connection=source.getConnection()){var previous=jdbc;jdbc=new JdbcTemplate(new org.springframework.jdbc.datasource.SingleConnectionDataSource(connection,true));jdbc.setQueryTimeout(20);try{return action.read();}finally{jdbc=previous;}}}
    private void assertPreserved()throws Exception{snapshot(()->{assertThat(fingerprints()).isEqualTo(baseline);assertThat(history()).isEqualTo(history);return null;});}
    void fixture(Consumer<HocBongAccess.Actor> action){
        tx.executeWithoutResult(status->{try{
            long user=jdbc.queryForObject("INSERT dbo.nguoi_dung(dia_chi_email,dang_hoat_dong) OUTPUT INSERTED.id VALUES(?,1)",Long.class,"syn-hb-forms-"+UUID.randomUUID()+"@example.invalid");
            long faculty=jdbc.queryForObject("INSERT dbo.don_vi(ma,ten) OUTPUT INSERTED.id VALUES(CONVERT(nvarchar(64),NEWID()),N'SYN faculty')",Long.class);
            long clazz=jdbc.queryForObject("INSERT dbo.lop_sinh_hoat(ma,ten,khoa_quan_ly_id) OUTPUT INSERTED.id VALUES(N'SYN_CLASS',N'SYN class',?)",Long.class,faculty);
            long student=jdbc.queryForObject("INSERT dbo.sinh_vien(nguoi_dung_id,mssv,ho_ten,lop_hien_tai_id) OUTPUT INSERTED.id VALUES(?,?,N'SYN student',?)",Long.class,user,"SYN"+UUID.randomUUID().toString().replace("-",""),clazz);
            action.accept(new HocBongAccess.Actor(user,student,null));
        }finally{status.setRollbackOnly();}});
    }


    record Setup(long noticeId,long formId,String nameField,String fileField) {}
    Setup setupNotice(HocBongAccess.Actor a){
        try{
            var fields=FormSchema.fields(json.readTree("[{\"code\":\"name\",\"label\":\"Tên\",\"type\":\"TEXT\",\"required\":true},{\"code\":\"proof\",\"label\":\"Minh chứng\",\"type\":\"FILE\",\"required\":false}]"));
            var f=formService.create(new Create(Kind.TAI_TRO_HO_SO,"syn_application","SYN form",fields),UUID.randomUUID(),a).detail();
            f=formService.release(Long.parseLong(f.id()),UUID.randomUUID(),f.etag(),a).detail();
            var sponsor=service.saveSponsor(null,new pbl6.ctsv.hocbong.sponsorship.notice.NoticeDtos.SponsorInput("SYN sponsor","",true),UUID.randomUUID(),null,a).receipt().sponsor();
            var now=java.time.OffsetDateTime.now(java.time.ZoneOffset.UTC).withSecond(0).withNano(0);
            var input=new pbl6.ctsv.hocbong.sponsorship.notice.NoticeDtos.NoticeInput("SYN notice","Content","Conditions",Long.parseLong(sponsor.id()),"2026-2027","7000000","5000000",Long.parseLong(f.id()),now.minusDays(2),now.plusDays(1));
            var n=service.saveNotice(null,input,UUID.randomUUID(),null,a).receipt().notice();service.visibility(Long.parseLong(n.id()),true,UUID.randomUUID(),n.etag(),a);
            return new Setup(Long.parseLong(n.id()),Long.parseLong(f.id()),f.fields().get(0).code(),f.fields().get(1).code());
        }catch(Exception e){throw new IllegalStateException(e);}
    }
    long file(long owner){
        String hash="a".repeat(64),asset="syn-application-"+UUID.randomUUID();
        long id=jdbc.queryForObject("INSERT dbo.tep_dinh_kem(ten_tep,kich_thuoc_tep,sha256,trang_thai_luu_tru,nguoi_so_huu_id,loai_tai_nguyen,kieu_phan_phoi,pham_vi_hien_thi) OUTPUT INSERTED.id VALUES(N'SYN evidence.pdf',10,?,'available',?,'raw','authenticated',N'module:hoc_bong')",Long.class,hash,owner);
        jdbc.update("INSERT dbo.luot_tai_tep(id,nguoi_dung_id,ten_cloud,ma_cong_khai,loai_tep,kich_thuoc,sha256,trang_thai,tep_id,ma_tai_nguyen,doi_soat_sau) VALUES(?,?,N'SYN',?,'evidence',10,?,'committed',?,?,SYSUTCDATETIME())",UUID.randomUUID(),owner,asset,hash,id,asset);return id;
    }
    pbl6.ctsv.hocbong.sponsorship.application.ApplicationDtos.Submit input(Setup n,Long file){
        var answers=json.createObjectNode().put(n.nameField(),"SYN answer");var links=new ArrayList<pbl6.ctsv.hocbong.sponsorship.application.ApplicationDtos.FileInput>();
        if(file!=null){answers.putArray(n.fileField()).add(file.toString());links.add(new pbl6.ctsv.hocbong.sponsorship.application.ApplicationDtos.FileInput(n.fileField(),file,"a".repeat(64)));}
        return new pbl6.ctsv.hocbong.sponsorship.application.ApplicationDtos.Submit(n.formId(),answers,links);
    }
    @Test void upgradeValidatesSponsoredEntitiesAndRegistersStudentInteraction(){
        assertThat(context.getBean(EntityManagerFactory.class).getMetamodel().getEntities()).hasSize(11);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.flyway_schema_history WHERE version='134' AND success=1",Integer.class)).isEqualTo(1);
    }
    @Test void firstCommandWithNoPriorSqlBeginsBeforeTransactionApplock(){
        tx.executeWithoutResult(s->{context.getBean(pbl6.ctsv.hocbong.sponsorship.application.ApplicationRepository.class).commandLock(987654321,UUID.randomUUID());s.setRollbackOnly();});
    }
    @Test void submitPinsActualProfileFormEvidenceAndSharedBinding(){fixture(a->{
        var n=setupNotice(a);long f=file(a.userId());var d=applications.submit(n.noticeId(),input(n,f),UUID.randomUUID(),a).detail();
        assertThat(d.profile().className()).isEqualTo("SYN class");assertThat(d.profile().facultyName()).isEqualTo("SYN faculty");assertThat(d.formId()).isEqualTo(Long.toString(n.formId()));assertThat(d.files()).hasSize(1);
        assertThat(context.getBean(pbl6.ctsv.shared.files.ManagedFiles.class).describeScoped(f).bound()).isTrue();
        assertThat(applications.canRead(f,a)).contains(true);assertThat(applications.canRead(f,new HocBongAccess.Actor(a.userId(),a.studentId()+999,null))).contains(false);
        assertThat(applications.byNotice(n.noticeId(),a).id()).isEqualTo(d.id());
        jdbc.update("UPDATE dbo.lop_sinh_hoat SET ten=N'SYN changed class' WHERE id=(SELECT lop_hien_tai_id FROM dbo.sinh_vien WHERE id=?)",a.studentId());
        assertThat(applications.get(Long.parseLong(d.id()),a).profile().className()).isEqualTo("SYN class");
    });}
    @Test void duplicateReplayAndActorScopedReceiptPreserveOneSubmission(){fixture(a->{
        var n=setupNotice(a);var c=input(n,null);var key=UUID.randomUUID();var first=applications.submit(n.noticeId(),c,key,a);
        assertThat(applications.submit(n.noticeId(),c,key,a).replayed()).isTrue();assertThat(applications.lookup(key,a).detail()).isEqualTo(first.detail());
        assertThatThrownBy(()->applications.submit(n.noticeId(),c,UUID.randomUUID(),a)).hasMessage("APPLICATION_EXISTS");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.hbtt_lan_nop_ho_so WHERE ho_so_tt_id=?",Integer.class,Long.parseLong(first.detail().id()))).isEqualTo(1);
    });}
    @Test void hiddenNoticeDoesNotBlockOwnReadOrWithdrawalAndOldAnswersStay(){fixture(a->{
        var n=setupNotice(a);var first=applications.submit(n.noticeId(),input(n,null),UUID.randomUUID(),a).detail();var current=service.notice(n.noticeId(),a);service.visibility(n.noticeId(),false,UUID.randomUUID(),current.etag(),a);
        var withdrawn=applications.withdraw(Long.parseLong(first.id()),"SYN withdrawal",UUID.randomUUID(),first.etag(),a).detail();
        assertThat(withdrawn.status()).isEqualTo("DA_RUT");assertThat(withdrawn.answers()).isEqualTo(first.answers());assertThat(withdrawn.withdrawnAt()).isNotNull();assertThat(applications.get(Long.parseLong(first.id()),a).reason()).isEqualTo("SYN withdrawal");
    });}
    @Test void councilPortLockBlocksWithdrawAndNewIntakeButNotRead(){fixture(a->{
        var n=setupNotice(a);var d=applications.submit(n.noticeId(),input(n,null),UUID.randomUUID(),a).detail();service.khoaRut(n.noticeId(),a);
        assertThatThrownBy(()->applications.withdraw(Long.parseLong(d.id()),"SYN",UUID.randomUUID(),d.etag(),a)).hasMessage("WITHDRAWAL_LOCKED");assertThat(applications.get(Long.parseLong(d.id()),a).status()).isEqualTo("DA_NOP");
        assertThat(applications.get(Long.parseLong(d.id()),a).canWithdraw()).isFalse();assertThat(service.publicOne(n.noticeId(),a).accepting()).isFalse();
    });}
    @Test void wrongOwnerFileRejectedBeforeApplicationWrite(){fixture(a->{
        var n=setupNotice(a);long other=jdbc.queryForObject("INSERT dbo.nguoi_dung(dia_chi_email,dang_hoat_dong) OUTPUT INSERTED.id VALUES(?,1)",Long.class,"syn-other-"+UUID.randomUUID()+"@example.invalid");
        long f=file(other);assertThatThrownBy(()->applications.submit(n.noticeId(),input(n,f),UUID.randomUUID(),a)).hasMessage("NOT_FOUND");
        assertThat(applications.list(0,20,a).items()).isEmpty();
    });}
    @Test void rawSqlCannotRewriteAnswers(){assertThatThrownBy(()->fixture(a->{var n=setupNotice(a);var d=applications.submit(n.noticeId(),input(n,null),UUID.randomUUID(),a).detail();jdbc.update("UPDATE dbo.hbtt_lan_nop_ho_so SET cau_tra_loi_json=N'{}' WHERE ho_so_tt_id=?",Long.parseLong(d.id()));})).hasStackTraceContaining("HBTT_SUBMISSION_IMMUTABLE");}
    @Test void rawSqlCannotSoftDeleteOrMoveBoundEvidence(){assertThatThrownBy(()->fixture(a->{var n=setupNotice(a);long f=file(a.userId());applications.submit(n.noticeId(),input(n,f),UUID.randomUUID(),a);jdbc.update("UPDATE dbo.tep_dinh_kem SET pham_vi_hien_thi=N'module:other' WHERE id=?",f);})).hasStackTraceContaining("HBTT_BOUND_EVIDENCE_IMMUTABLE");}
    @Test void rawSqlCannotWithdrawWithoutTimestamp(){assertThatThrownBy(()->fixture(a->{var n=setupNotice(a);var d=applications.submit(n.noticeId(),input(n,null),UUID.randomUUID(),a).detail();jdbc.update("UPDATE dbo.hbtt_ho_so SET trang_thai='DA_RUT',rut_luc=NULL,ly_do_rut=N'SYN' WHERE id=?",Long.parseLong(d.id()));})).hasStackTraceContaining("ck_hbtt_application_state");}
    @Test void auditExceptionRollsBackIntakeStampAndWholeSubmission(){
        long count=jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.hbtt_ho_so",Long.class);
        assertThatThrownBy(()->tx.executeWithoutResult(s->{
            long user=jdbc.queryForObject("INSERT dbo.nguoi_dung(dia_chi_email,dang_hoat_dong) OUTPUT INSERTED.id VALUES(?,1)",Long.class,"syn-fail-"+UUID.randomUUID()+"@example.invalid");
            long student=jdbc.queryForObject("INSERT dbo.sinh_vien(nguoi_dung_id,mssv,ho_ten) OUTPUT INSERTED.id VALUES(?,?,N'SYN')",Long.class,user,"SYN"+UUID.randomUUID());var a=new HocBongAccess.Actor(user,student,null);var n=setupNotice(a);
            var broken=mock(NhatKyHocBongWriter.class);doThrow(new IllegalStateException("SYN audit fail")).when(broken).ghi(any());
            var failing=new pbl6.ctsv.hocbong.sponsorship.application.ApplicationService(context.getBean(pbl6.ctsv.hocbong.sponsorship.application.ApplicationRepository.class),json,service,formService,context.getBean(pbl6.ctsv.hocbong.api.TepHocBongAccess.class),context.getBean(StudentClassSource.class),context.getBean(FoundationAuthzPort.class),context.getBean(FoundationRoleAccess.class),broken,Clock.systemUTC());
            failing.submit(n.noticeId(),input(n,null),UUID.randomUUID(),a);throw new AssertionError("Audit failure was swallowed");
        })).hasMessage("SYN audit fail");assertThat(jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.hbtt_ho_so",Long.class)).isEqualTo(count);
    }
    @Test void withdrawalAndCouncilUseSameNoticeFenceAcrossConnections(){fixture(a->{
        var n=setupNotice(a);service.kiemTraDuocRut(n.noticeId());
        try(var c=source.getConnection();var st=c.prepareStatement("DECLARE @r int; EXEC @r=sys.sp_getapplock @Resource=?,@LockMode='Exclusive',@LockOwner='Transaction',@LockTimeout=0; SELECT @r")){
            c.setAutoCommit(false);try(var begin=c.createStatement();var read=begin.executeQuery("SELECT COUNT(*) FROM dbo.vai_tro WHERE id=-1")){assertThat(read.next()).isTrue();}st.setString(1,"ctsv:hb:tt:notice:"+n.noticeId());try(var rs=st.executeQuery()){assertThat(rs.next()).isTrue();assertThat(rs.getInt(1)).isEqualTo(-1);}c.rollback();
        }catch(Exception e){throw new IllegalStateException(e);}
    });}
    @Configuration(proxyBeanMethods=false)
    static class Persistence {
        @Bean LocalContainerEntityManagerFactoryBean entityManagerFactory(DataSource source){
            var factory=new LocalContainerEntityManagerFactoryBean();factory.setDataSource(source);
            factory.setPackagesToScan(FormVersion.class.getPackageName(),NhatKyHocBong.class.getPackageName(),pbl6.ctsv.hocbong.sponsorship.notice.entity.Sponsor.class.getPackageName(),pbl6.ctsv.hocbong.sponsorship.application.entity.SponsoredApplication.class.getPackageName(),pbl6.ctsv.hocbong.sponsorship.review.entity.OriginalDocumentCheck.class.getPackageName(),pbl6.ctsv.hocbong.sponsorship.award.entity.SponsoredAwardLedgerEntry.class.getPackageName());
            factory.setJpaVendorAdapter(new HibernateJpaVendorAdapter());
            factory.setJpaPropertyMap(Map.of("hibernate.hbm2ddl.auto","validate","hibernate.jdbc.time_zone","UTC"));return factory;
        }
        @Bean EntityManager entityManager(EntityManagerFactory factory){return SharedEntityManagerCreator.createSharedEntityManager(factory);}
        @Bean PlatformTransactionManager transactionManager(EntityManagerFactory factory){return new JpaTransactionManager(factory);}
        @Bean JdbcTemplate jdbcTemplate(DataSource source){return new JdbcTemplate(source);}
    }
}

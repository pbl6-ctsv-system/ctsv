package pbl6.ctsv.shcn;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.Entity;
import jakarta.persistence.EntityManager;
import jakarta.persistence.EntityManagerFactory;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.*;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIf;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.autoconfigure.AutoConfigurationPackages;
import org.springframework.boot.autoconfigure.ImportAutoConfiguration;
import org.springframework.boot.autoconfigure.jdbc.JdbcTemplateAutoConfiguration;
import org.springframework.boot.autoconfigure.orm.jpa.HibernateJpaAutoConfiguration;
import org.springframework.boot.autoconfigure.transaction.TransactionAutoConfiguration;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.test.util.TestPropertyValues;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.ClassPathScanningCandidateComponentProvider;
import org.springframework.context.annotation.Import;
import org.springframework.core.type.filter.AnnotationTypeFilter;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SimpleDriverDataSource;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.orm.jpa.JpaTransactionManager;
import org.springframework.orm.jpa.SharedEntityManagerCreator;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.drl.config.DrlConfiguration;
import pbl6.ctsv.shcn.dotsinhhoat.exception.DotFailure;
import pbl6.ctsv.shcn.dotsinhhoat.repository.DotRepository;
import pbl6.ctsv.shcn.thongbaodot.entity.ThongBaoDot;
import pbl6.ctsv.shcn.bienbanlop.entity.BienBanLop;
import pbl6.ctsv.shcn.baocaokhoa.entity.BaoCaoKhoa;
import pbl6.ctsv.shcn.kiennghi.entity.KienNghi;

import static org.assertj.core.api.Assertions.*;

/**
 * SHCN-P2-01 / SQL_SERVER_REAL. Default mode requires TWO owner-provisioned test databases
 * with shcn_phase2_owner=SHCN-P2-01; migrates fresh V1->V80 and upgrade V79->V80.
 * Explicit owner-authorized DEV smoke: -Dshcn.phase2.dev.enabled=true uses only pre-migrated
 * ctsv_dev, never migrates/resets/cleans it. Each fixture is unique, SHCN-only and rolled back.
 */
@EnabledIf("enabled")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ShcnPhase2TablesIT {
    static boolean enabled() { return Boolean.getBoolean("shcn.test.enabled") || devSmoke(); }
    static boolean devSmoke() { return Boolean.getBoolean("shcn.phase2.dev.enabled"); }
    AnnotationConfigApplicationContext context;
    JdbcTemplate jdbc;
    EntityManager em;
    TransactionTemplate tx;

    @BeforeAll void prepareAndValidate() throws Exception {
        DataSource source;
        if (devSmoke()) {
            source = guardedSource("ctsv_dev", true);
            flyway(source, "80").validate();
            assertThat(flyway(source, "80").info().current().getVersion().getVersion()).isEqualTo("80");
        } else {
            String freshName = System.getenv("SHCN_PHASE2_FRESH_DATABASE");
            String upgradeName = System.getenv("SHCN_PHASE2_UPGRADE_DATABASE");
            assertThat(freshName).isNotEqualTo(upgradeName);
            var fresh = guardedSource(freshName, false);
            source = guardedSource(upgradeName, false);
            assertEmpty(fresh);
            var old = flyway(source, "79");
            if (old.info().current() == null) assertEmpty(source);
            else assertThat(old.info().current().getVersion().getVersion()).isEqualTo("79");
            old.migrate(); old.validate();
            var upgradeJdbc = new JdbcTemplate(source);
            String dboSchema = """
                SELECT t.name table_name,c.name column_name,c.column_id,ty.name type_name,
                       c.max_length,c.precision,c.scale,c.is_nullable,c.is_identity
                FROM sys.tables t JOIN sys.schemas s ON s.schema_id=t.schema_id
                JOIN sys.columns c ON c.object_id=t.object_id JOIN sys.types ty ON ty.user_type_id=c.user_type_id
                WHERE s.name='dbo' AND t.name<>'flyway_schema_history' ORDER BY t.name,c.column_id
                """;
            var before = upgradeJdbc.queryForList(dboSchema);
            assertThat(flyway(source, "80").migrate().migrationsExecuted).isEqualTo(1);
            flyway(source, "80").validate();
            assertThat(upgradeJdbc.queryForList(dboSchema)).isEqualTo(before);
            flyway(fresh, "80").migrate(); flyway(fresh, "80").validate();
            try (var freshJpa = bootJpa(fresh)) { assertAllEntitiesValidated(freshJpa); }
        }
        context = bootJpa(source);
        assertAllEntitiesValidated(context);
        jdbc = context.getBean(JdbcTemplate.class);
        em = SharedEntityManagerCreator.createSharedEntityManager(context.getBean(EntityManagerFactory.class));
        tx = new TransactionTemplate(context.getBean(JpaTransactionManager.class));
    }

    @AfterAll void close() { if (context != null) context.close(); }

    private static DataSource guardedSource(String name, boolean dev) throws Exception {
        if (!enabled() || name == null || !(dev ? name.equals("ctsv_dev")
                : name.matches("ctsv_shcn_phase2_(fresh|upgrade)_test_[A-Za-z0-9_]+")))
            throw new IllegalStateException("Explicit owned Phase 2 target required; no fallback");
        String port = System.getenv("P00_SQL_PORT");
        if (port == null || !port.matches("[1-9][0-9]{0,4}") || Integer.parseInt(port)>65535)
            throw new IllegalStateException("Verified P00_SQL_PORT required");
        var options = new Properties();
        options.setProperty("integratedSecurity", "true"); options.setProperty("encrypt", "true");
        options.setProperty("trustServerCertificate", "true");
        var source = new SimpleDriverDataSource(new com.microsoft.sqlserver.jdbc.SQLServerDriver(),
            "jdbc:sqlserver://localhost:"+port+";databaseName="+name+";connectRetryCount=0;loginTimeout=5;socketTimeout=30000", options);
        try (var c=source.getConnection(); var s=c.createStatement(); var r=s.executeQuery("""
            SELECT DB_NAME(),CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName')),
                   SUSER_SNAME(owner_sid),SUSER_SNAME(),compatibility_level,collation_name,
                   (SELECT CONVERT(nvarchar(128),value) FROM sys.extended_properties
                    WHERE class=0 AND name=N'%s')
            FROM sys.databases WHERE database_id=DB_ID()
            """.formatted(dev ? "ctsv_dev_owner" : "shcn_phase2_owner"))) {
            if (!r.next() || !name.equals(r.getString(1)) || !"DEV2022".equals(r.getString(2))
                || !Objects.equals(r.getString(3),r.getString(4)) || r.getInt(5)!=160
                || !"Vietnamese_100_CI_AS_SC".equals(r.getString(6))
                || !(dev ? "ctsv-local-dev-v1" : "SHCN-P2-01").equals(r.getString(7)))
                throw new IllegalStateException("Phase 2 DB instance/owner/marker mismatch");
        }
        return source;
    }
    private static void assertEmpty(DataSource source) {
        assertThat(new JdbcTemplate(source).queryForObject("SELECT COUNT(*) FROM sys.tables WHERE is_ms_shipped=0",Integer.class)).isZero();
    }
    private static Flyway flyway(DataSource source,String target) {
        return Flyway.configure().dataSource(source).cleanDisabled(true).baselineOnMigrate(false).target(target).load();
    }
    @TestConfiguration(proxyBeanMethods=false)
    @ImportAutoConfiguration({HibernateJpaAutoConfiguration.class,JdbcTemplateAutoConfiguration.class,TransactionAutoConfiguration.class})
    @Import(DrlConfiguration.class)
    static class SqlConfiguration {}
    private static AnnotationConfigApplicationContext bootJpa(DataSource source) {
        var app=new AnnotationConfigApplicationContext();
        TestPropertyValues.of("spring.jpa.hibernate.ddl-auto=validate","spring.jpa.open-in-view=false","spring.flyway.enabled=false").applyTo(app);
        AutoConfigurationPackages.register(app,"pbl6.ctsv");
        app.registerBean(DataSource.class,()->source);app.register(SqlConfiguration.class);
        try { app.refresh(); return app; } catch(RuntimeException failure) { app.close();throw failure; }
    }
    private static void assertAllEntitiesValidated(AnnotationConfigApplicationContext app) {
        var scanner=new ClassPathScanningCandidateComponentProvider(false);
        scanner.addIncludeFilter(new AnnotationTypeFilter(Entity.class));
        var expected=scanner.findCandidateComponents("pbl6.ctsv").stream().map(d->d.getBeanClassName()).toList();
        var emf=app.getBean(EntityManagerFactory.class);
        assertThat(emf.getMetamodel().getEntities()).extracting(e->e.getJavaType().getName()).containsExactlyInAnyOrderElementsOf(expected);
        assertThat(emf.getProperties()).containsEntry("hibernate.hbm2ddl.auto","validate");
    }
    private void rollback(Runnable action) { tx.executeWithoutResult(s->{s.setRollbackOnly();action.run();}); }
    private long insert(String sql,Object...args) {
        var keys=new GeneratedKeyHolder();
        jdbc.update(c->{var s=c.prepareStatement(sql,Statement.RETURN_GENERATED_KEYS);
            for(int i=0;i<args.length;i++)s.setObject(i+1,args[i]);return s;},keys);
        return Objects.requireNonNull(keys.getKey()).longValue();
    }
    private void rejected(int code,Runnable action) {
        assertThatThrownBy(action::run).satisfies(f->{
            Throwable cause=f;while(cause!=null && !(cause instanceof SQLException))cause=cause.getCause();
            assertThat(cause).as("SQL Server rejection").isInstanceOf(SQLException.class);
            assertThat(((SQLException)cause).getErrorCode()).isEqualTo(code);
        });
    }
    private record Fixture(long round,long template,long schedule,String khoa) {}
    private Fixture fixture() {
        String unique=UUID.randomUUID().toString().substring(0,12), khoa="P201-"+unique;
        long aggregate=insert("""
            INSERT shcn.shcn_danh_sach_phan_cong_tong_hop(nam_hoc,phien_ban,trang_thai,ma_nguoi_tong_hop,ngay_tao,ngay_cap_nhat)
            VALUES(?,1,'NHAP','P201-SYN',SYSDATETIMEOFFSET(),SYSDATETIMEOFFSET())
            ""","P201-"+unique);
        long faculty=insert("""
            INSERT shcn.shcn_danh_sach_phan_cong_khoa(ma_khoa,nam_hoc,phien_ban,hieu_luc_tu,trang_thai,ma_nguoi_lap,ngay_tao,ngay_cap_nhat)
            VALUES(?,'2098-2099',1,SYSDATETIMEOFFSET(),'NHAP','P201-SYN',SYSDATETIMEOFFSET(),SYSDATETIMEOFFSET())
            """,khoa);
        long assignment=insert("""
            INSERT shcn.shcn_phan_cong_gvcn_khoa(ma_danh_sach_khoa,ma_lop,ma_giao_vien,ngay_tao,ngay_cap_nhat)
            VALUES(?,'P201-LOP','P201-GV',SYSDATETIMEOFFSET(),SYSDATETIMEOFFSET())
            """,faculty);
        long round=insert("""
            INSERT shcn.shcn_dot_sinh_hoat(ma_hoc_ky,ten_dot,ma_danh_sach_phan_cong_tong_hop,tiet_uu_tien_dau,tiet_uu_tien_cuoi,trang_thai,ma_nguoi_tao,ngay_tao,ngay_cap_nhat)
            VALUES(?,N'P201 synthetic rollback',?,11,12,'NHAP','P201-SYN',SYSDATETIMEOFFSET(),SYSDATETIMEOFFSET())
            ""","P201-"+unique,aggregate);
        long audience=insert("""
            INSERT shcn.shcn_doi_tuong_ap_dung(ma_dot,loai_doi_tuong,ma_doi_tuong,hinh_thuc,tu_ngay,den_ngay,ngay_tao,ngay_cap_nhat)
            VALUES(?,'LOP','P201-LOP','ONLINE','2099-01-01','2099-01-31',SYSDATETIMEOFFSET(),SYSDATETIMEOFFSET())
            """,round);
        long template=insert("""
            INSERT shcn.shcn_mau_bien_ban(ma_dot,ten_mau,trang_thai,ma_nguoi_cap_nhat,ngay_tao,ngay_cap_nhat)
            VALUES(?,N'P201 template','NHAP','P201-SYN',SYSDATETIMEOFFSET(),SYSDATETIMEOFFSET())
            """,round);
        long schedule=insert("""
            INSERT shcn.shcn_lich_hop_lop(ma_dot,ma_phan_cong_khoa,ma_doi_tuong_ap_dung,ma_lop,ma_giao_vien,ma_khoa,hinh_thuc,trang_thai_xep_lich,ngay_tao,ngay_cap_nhat)
            VALUES(?,?,?,'P201-LOP','P201-GV',?,'ONLINE','CHUA_XEP_LICH',SYSDATETIMEOFFSET(),SYSDATETIMEOFFSET())
            """,round,assignment,audience,khoa);
        return new Fixture(round,template,schedule,khoa);
    }
    private void roundState(Fixture f,String state) {
        jdbc.update("UPDATE shcn.shcn_dot_sinh_hoat SET trang_thai=?,ma_nguoi_phat_hanh='P201-SYN',ngay_phat_hanh=SYSDATETIMEOFFSET() WHERE id=?",state,f.round);
    }
    private long notice(Fixture f,int version,String state) {
        return insert("""
            INSERT shcn.shcn_thong_bao_dot(ma_dot,phien_ban,trang_thai,ma_ho_so_tai_lieu,ma_nguoi_tao,ngay_trinh_ky,ma_nguoi_duyet_ky,ngay_duyet_ky,ly_do_tra_lai,ngay_tao,ngay_cap_nhat)
            VALUES(?,?,?,'P201-DOC','P201-SYN',SYSDATETIMEOFFSET(),'P201-PP',SYSDATETIMEOFFSET(),N'P201 return',SYSDATETIMEOFFSET(),SYSDATETIMEOFFSET())
            """,f.round,version,state);
    }
    private long minutes(Fixture f) {
        return insert("""
            INSERT shcn.shcn_bien_ban_lop(ma_dot,ma_khoa,ma_lich_hop,ma_mau,noi_dung,thong_tin_chot,trang_thai,ngay_tao,ngay_cap_nhat)
            VALUES(?,?,?,?,N'{}',N'{}','DANG_SOAN',SYSDATETIMEOFFSET(),SYSDATETIMEOFFSET())
            """,f.round,f.khoa,f.schedule,f.template);
    }
    private void submitMinutes(long id) {
        jdbc.update("UPDATE shcn.shcn_bien_ban_lop SET trang_thai='CHO_LOP_TRUONG_KY',tong_so_sv=10,so_sv_co_mat=9,so_sv_vang_mat=1,ma_ho_so_tai_lieu='P201-DOC',ma_sinh_vien_lop_truong='P201-SV' WHERE id=?",id);
    }
    private long report(Fixture f) {
        return insert("""
            INSERT shcn.shcn_bao_cao_khoa(ma_dot,ma_khoa,ma_thu_ky_khoa,muc_i_tong_hop,muc_ii_noi_dung,trang_thai,ngay_tao,ngay_cap_nhat)
            VALUES(?,?,'P201-TK',N'{}',N'{}','DANG_SOAN',SYSDATETIMEOFFSET(),SYSDATETIMEOFFSET())
            """,f.round,f.khoa);
    }
    private long original(Fixture f,long minutes) {
        return insert("""
            INSERT shcn.shcn_kien_nghi(ma_dot,loai_ban_ghi,ma_bien_ban,ma_khoa,noi_dung,loai_nguoi_de_xuat,duoc_chon_gui_ctsv,trang_thai_phan_loai,ma_nguoi_cap_nhat,ngay_tao,ngay_cap_nhat)
            VALUES(?,'GOC',?,?,N'P201 original','SINH_VIEN',0,'CHUA_PHAN_LOAI','P201-SYN',SYSDATETIMEOFFSET(),SYSDATETIMEOFFSET())
            """,f.round,minutes,f.khoa);
    }

    @Test void persistedRowversionsAreReadOnlyAndDefensivelyCopied() { rollback(()->{
        var f=fixture();long n=notice(f,1,"NHAP"),b=minutes(f),r=report(f),k=original(f,b);
        var notice=em.find(ThongBaoDot.class,n);var minutes=em.find(BienBanLop.class,b);
        var report=em.find(BaoCaoKhoa.class,r);var recommendation=em.find(KienNghi.class,k);
        for(var getter:List.<java.util.function.Supplier<byte[]>>of(notice::getPhienBanGhi,minutes::getPhienBanGhi,report::getPhienBanGhi,recommendation::getPhienBanGhi)) {
            byte[] expected=getter.get();assertThat(expected).hasSize(8);
            byte[] copy=getter.get();assertThat(copy).isNotSameAs(expected);copy[0]^=1;
            assertThat(getter.get()).isEqualTo(expected);
        }
    }); }
    @Test void schemaHasExactColumnsForeignKeysAndIndexes() {
        for(var table:Map.of("shcn_thong_bao_dot",13,"shcn_bien_ban_lop",17,"shcn_bao_cao_khoa",13,"shcn_kien_nghi",15).entrySet()) {
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM sys.columns WHERE object_id=OBJECT_ID(?)",Integer.class,"shcn."+table.getKey())).isEqualTo(table.getValue());
        }
        var fks=jdbc.queryForList("""
            SELECT f.name,f.delete_referential_action,f.update_referential_action,COUNT(*) columns
            FROM sys.foreign_keys f JOIN sys.foreign_key_columns c ON c.constraint_object_id=f.object_id
            WHERE f.parent_object_id IN(OBJECT_ID('shcn.shcn_thong_bao_dot'),OBJECT_ID('shcn.shcn_bien_ban_lop'),OBJECT_ID('shcn.shcn_bao_cao_khoa'),OBJECT_ID('shcn.shcn_kien_nghi'))
            GROUP BY f.name,f.delete_referential_action,f.update_referential_action
            """);
        assertThat(fks).hasSize(8);
        for(var fk:fks) { assertThat(((Number)fk.get("columns")).intValue()).isEqualTo(1);
            assertThat(((Number)fk.get("delete_referential_action")).intValue()).isZero();
            assertThat(((Number)fk.get("update_referential_action")).intValue()).isZero(); }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM sys.indexes WHERE object_id=OBJECT_ID('shcn.shcn_thong_bao_dot') AND is_unique=1 AND has_filter=1",Integer.class)).isEqualTo(3);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM sys.columns WHERE object_id=OBJECT_ID('shcn.shcn_dot_sinh_hoat') AND name IN('ma_nguoi_huy','ngay_huy','ly_do_huy')",Integer.class)).isZero();
    }
    @ParameterizedTest @ValueSource(strings={"DA_DUYET_KY","DA_PHAT_HANH"})
    void templateCanLockAtEitherPublicationOrder(String state) { rollback(()->{
        var f=fixture();roundState(f,state);
        if(state.equals("DA_DUYET_KY"))jdbc.update("UPDATE shcn.shcn_mau_bien_ban SET cau_hinh_hanh_chinh=N'{\"canCuThongBao\":\"P201\"}' WHERE id=?",f.template);
        assertThat(jdbc.update("UPDATE shcn.shcn_mau_bien_ban SET trang_thai='DA_KHOA' WHERE id=?",f.template)).isEqualTo(1);
    }); }
    @ParameterizedTest @CsvSource({"DA_DUYET_KY,ten_mau=N'changed',51803","DA_PHAT_HANH,cau_hinh_hanh_chinh=N'{}',51803","NHAP,cau_hinh_hanh_chinh=N'broken',547"})
    void templateRejectsForbiddenChanges(String state,String change,int code) { rollback(()->{
        var f=fixture();roundState(f,state);rejected(code,()->jdbc.update("UPDATE shcn.shcn_mau_bien_ban SET "+change+" WHERE id=?",f.template));
    }); }
    @Test void lockedTemplateRejectsAnyUpdate() { rollback(()->{var f=fixture();roundState(f,"DA_DUYET_KY");
        jdbc.update("UPDATE shcn.shcn_mau_bien_ban SET trang_thai='DA_KHOA' WHERE id=?",f.template);
        rejected(51802,()->jdbc.update("UPDATE shcn.shcn_mau_bien_ban SET ten_mau=ten_mau WHERE id=?",f.template));
    }); }
    @ParameterizedTest @ValueSource(strings={"UPDATE shcn.shcn_dot_sinh_hoat SET ngay_cap_nhat=ngay_cap_nhat WHERE id=?","DELETE FROM shcn.shcn_dot_sinh_hoat WHERE id=?"})
    void publishedRoundIsFullyImmutable(String sql) { rollback(()->{var f=fixture();roundState(f,"DA_PHAT_HANH");
        // DELETE may first hit an existing child FK, which also preserves the published row.
        rejected(sql.startsWith("DELETE")?547:51705,()->jdbc.update(sql,f.round));
    }); }
    @ParameterizedTest @ValueSource(strings={"NHAP","CHO_PHO_PHONG_DUYET_KY","DA_DUYET_KY"})
    void noticeFilteredUniqueness(String state) { rollback(()->{var f=fixture();notice(f,1,state);rejected(2601,()->notice(f,2,state));}); }
    @ParameterizedTest @ValueSource(strings={"BI_TRA_LAI","DA_THAY_THE"})
    void historicalNoticesRejectEvenNoOp(String state) { rollback(()->{var f=fixture();long id=notice(f,1,state);
        rejected(52103,()->jdbc.update("UPDATE shcn.shcn_thong_bao_dot SET ngay_cap_nhat=ngay_cap_nhat WHERE id=?",id));
    }); }
    @Test void approvedNoticeCanOnlyBeReplacedBeforePublication() { rollback(()->{var f=fixture();long id=notice(f,1,"DA_DUYET_KY");
        assertThat(jdbc.update("UPDATE shcn.shcn_thong_bao_dot SET trang_thai='DA_THAY_THE' WHERE id=?",id)).isEqualTo(1);
    }); }
    @Test void approvedNoticeCannotBeReplacedAfterPublication() { rollback(()->{var f=fixture();long id=notice(f,1,"DA_DUYET_KY");roundState(f,"DA_PHAT_HANH");
        rejected(52104,()->jdbc.update("UPDATE shcn.shcn_thong_bao_dot SET trang_thai='DA_THAY_THE' WHERE id=?",id));
    }); }
    @ParameterizedTest @ValueSource(strings={"tong_so_sv=10,so_sv_co_mat=9,so_sv_vang_mat=2","tong_so_sv=10","tong_so_sv=-1,so_sv_co_mat=0,so_sv_vang_mat=-1"})
    void attendanceRejectsMismatchedPartialAndNegativeCounts(String change) { rollback(()->{long id=minutes(fixture());rejected(547,()->jdbc.update("UPDATE shcn.shcn_bien_ban_lop SET "+change+" WHERE id=?",id));}); }
    @Test void submittedMinutesCannotChangeContent() { rollback(()->{long id=minutes(fixture());submitMinutes(id);
        rejected(52108,()->jdbc.update("UPDATE shcn.shcn_bien_ban_lop SET noi_dung=N'{\"changed\":true}' WHERE id=?",id));
    }); }
    @Test void completedMinutesAreFullyImmutable() { rollback(()->{long id=minutes(fixture());submitMinutes(id);
        jdbc.update("UPDATE shcn.shcn_bien_ban_lop SET trang_thai='HOAN_TAT',ma_giao_vien_ky='P201-GV' WHERE id=?",id);
        rejected(52105,()->jdbc.update("UPDATE shcn.shcn_bien_ban_lop SET ngay_cap_nhat=ngay_cap_nhat WHERE id=?",id));
    }); }
    @Test void facultyCompletionRequiresHeadSigner() { rollback(()->{long id=report(fixture());rejected(547,()->jdbc.update("UPDATE shcn.shcn_bao_cao_khoa SET trang_thai='HOAN_TAT_DA_GUI_CTSV',ma_ho_so_tai_lieu='P201-DOC',ngay_gui_ctsv=SYSDATETIMEOFFSET() WHERE id=?",id));}); }
    @Test void submittedReportContentIsImmutable() { rollback(()->{long id=report(fixture());jdbc.update("UPDATE shcn.shcn_bao_cao_khoa SET trang_thai='CHO_THU_KY_KHOA_KY',ma_ho_so_tai_lieu='P201-DOC' WHERE id=?",id);
        rejected(52112,()->jdbc.update("UPDATE shcn.shcn_bao_cao_khoa SET muc_ii_noi_dung=N'{\"changed\":true}' WHERE id=?",id));
    }); }
    @ParameterizedTest @ValueSource(strings={"UPDATE shcn.shcn_bao_cao_khoa SET ngay_cap_nhat=ngay_cap_nhat WHERE id=?","DELETE FROM shcn.shcn_bao_cao_khoa WHERE id=?"})
    void completedReportCannotBeEditedOrDeleted(String sql) { rollback(()->{long id=report(fixture());
        jdbc.update("UPDATE shcn.shcn_bao_cao_khoa SET trang_thai='HOAN_TAT_DA_GUI_CTSV',ma_truong_khoa='P201-TK',ma_ho_so_tai_lieu='P201-DOC',ngay_gui_ctsv=SYSDATETIMEOFFSET() WHERE id=?",id);
        rejected(52109,()->jdbc.update(sql,id));
    }); }
    @ParameterizedTest @ValueSource(strings={"[]","[ ]","115","{\"a\":1}","abc"})
    void recommendationRejectsEmptyOrNonArrayUnits(String units) { rollback(()->{var f=fixture();
        rejected(547,()->insert("INSERT shcn.shcn_kien_nghi(ma_dot,loai_ban_ghi,noi_dung,ds_ma_don_vi_lien_quan,trang_thai_phan_loai,ma_nguoi_cap_nhat,ngay_tao,ngay_cap_nhat) VALUES(?,'TONG_HOP',N'P201',?,'DA_GAN_DON_VI','P201',SYSDATETIMEOFFSET(),SYSDATETIMEOFFSET())",f.round,units));
    }); }
    @ParameterizedTest @ValueSource(strings={"UPDATE shcn.shcn_kien_nghi SET noi_dung=N'changed' WHERE id=?","DELETE FROM shcn.shcn_kien_nghi WHERE id=?"})
    void originalIsPreservedAfterMinutesSubmission(String sql) { rollback(()->{var f=fixture();long b=minutes(f),k=original(f,b);submitMinutes(b);rejected(52114,()->jdbc.update(sql,k));}); }
    @Test void recommendationSelectionAndClassificationFollowReportLifecycle() { rollback(()->{
        var f=fixture();long b=minutes(f),k=original(f,b),r=report(f);submitMinutes(b);
        jdbc.update("UPDATE shcn.shcn_kien_nghi SET duoc_chon_gui_ctsv=1 WHERE id=?",k);
        jdbc.update("UPDATE shcn.shcn_bao_cao_khoa SET trang_thai='HOAN_TAT_DA_GUI_CTSV',ma_truong_khoa='P201-TK',ma_ho_so_tai_lieu='P201-DOC',ngay_gui_ctsv=SYSDATETIMEOFFSET() WHERE id=?",r);
        assertThat(jdbc.update("UPDATE shcn.shcn_kien_nghi SET trang_thai_phan_loai='DA_GAN_DON_VI',ds_ma_don_vi_lien_quan=N'[\"115\",\"105\"]' WHERE id=?",k)).isEqualTo(1);
        rejected(52115,()->jdbc.update("UPDATE shcn.shcn_kien_nghi SET duoc_chon_gui_ctsv=0 WHERE id=?",k));
    }); }
    @Test void recommendationCannotBeClassifiedBeforeReportCompletion() { rollback(()->{var f=fixture();long b=minutes(f),k=original(f,b);report(f);
        jdbc.update("UPDATE shcn.shcn_kien_nghi SET duoc_chon_gui_ctsv=1 WHERE id=?",k);
        rejected(52116,()->jdbc.update("UPDATE shcn.shcn_kien_nghi SET trang_thai_phan_loai='DA_GAN_DON_VI',ds_ma_don_vi_lien_quan=N'[\"115\"]' WHERE id=?",k));
    }); }
    @Test void multiRowMutationCannotHideALockedTemplate() { rollback(()->{var a=fixture();var b=fixture();roundState(b,"DA_DUYET_KY");
        jdbc.update("UPDATE shcn.shcn_mau_bien_ban SET trang_thai='DA_KHOA' WHERE id=?",b.template);
        rejected(51802,()->jdbc.update("UPDATE shcn.shcn_mau_bien_ban SET ten_mau=N'changed' WHERE id IN(?,?)",a.template,b.template));
    }); }
    @Test void repositoryDeletesDraftNotificationWithItsRound() { rollback(()->{var f=fixture();notice(f,1,"NHAP");
        var repository=new DotRepository(em,jdbc,new ObjectMapper());
        var version=jdbc.queryForObject("SELECT phien_ban_ghi FROM shcn.shcn_dot_sinh_hoat WHERE id=?",byte[].class,f.round);
        repository.hardDeleteDraft(f.round,version);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM shcn.shcn_thong_bao_dot WHERE ma_dot=?",Integer.class,f.round)).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM shcn.shcn_dot_sinh_hoat WHERE id=?",Integer.class,f.round)).isZero();
    }); }
    @Test void nonDraftNotificationBlocksDeletionWithoutRemovingChildren() { rollback(()->{var f=fixture();notice(f,1,"CHO_PHO_PHONG_DUYET_KY");
        var repository=new DotRepository(em,jdbc,new ObjectMapper());
        assertThatThrownBy(()->repository.hardDeleteDraft(f.round,new byte[8])).isInstanceOfSatisfying(DotFailure.class,e->assertThat(e.status()).isEqualTo(409));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM shcn.shcn_lich_hop_lop WHERE ma_dot=?",Integer.class,f.round)).isEqualTo(1);
    }); }
    @Test void pendingApprovalBlocksNewDraftInSameSemester() { rollback(()->{var f=fixture();roundState(f,"CHO_PHO_PHONG_DUYET_KY");
        var semester=jdbc.queryForObject("SELECT ma_hoc_ky FROM shcn.shcn_dot_sinh_hoat WHERE id=?",String.class,f.round);
        assertThatThrownBy(()->new DotRepository(em,jdbc,new ObjectMapper()).requireNoOpenRound(semester)).isInstanceOfSatisfying(DotFailure.class,e->assertThat(e.code()).isEqualTo("SHCN_DOT_DANG_MO_DA_TON_TAI"));
    }); }
}

package pbl6.ctsv.shcn;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.*;
import java.util.*;
import javax.sql.DataSource;
import org.flywaydb.core.Flyway;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIf;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.*;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.shcn.shared.access.*;

import static org.assertj.core.api.Assertions.*;

/** SHCN-P2-02: REAL SQL. Unique synthetic fixtures always roll back. No DB create/clean/reset. */
@EnabledIf("enabled")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class ShcnPhase2RbacAndAccessIT {
    static boolean dev(){return Boolean.getBoolean("shcn.phase2.access.dev.enabled");}
    static boolean enabled(){return dev() || Boolean.getBoolean("shcn.test.enabled");}
    static final String ISSUER="https://p202.example.invalid";
    static final String TEST_HASH=new org.springframework.security.crypto.argon2.Argon2PasswordEncoder(16,32,1,19456,2).encode(UUID.randomUUID().toString());
    static final Map<String,List<String>> MATRIX=Map.ofEntries(
        Map.entry("shcn_lop_truong",List.of("shcn.bienBanLop.read","shcn.bienBanLop.prepare","shcn.bienBanLop.signLopTruong")),
        Map.entry("shcn_giang_vien",List.of("shcn.lichHop.readOwn","shcn.bienBanLop.read","shcn.bienBanLop.signGvcn")),
        Map.entry("shcn_thu_ky_khoa",List.of("shcn.bienBanLop.read","shcn.baoCaoKhoa.read","shcn.baoCaoKhoa.prepare","shcn.baoCaoKhoa.signThuKy")),
        Map.entry("shcn_truong_khoa",List.of("shcn.bienBanLop.read","shcn.baoCaoKhoa.read","shcn.baoCaoKhoa.signTruongKhoa")),
        Map.entry("shcn_chuyen_vien",List.of("shcn.thongBaoDot.read","shcn.thongBaoDot.prepare","shcn.thongBaoDot.submit","shcn.dot.publish","shcn.bienBanLop.read","shcn.baoCaoKhoa.read","shcn.kienNghi.read","shcn.kienNghi.manage","shcn.kienNghi.export")),
        Map.entry("shcn_pho_phong",List.of("shcn.thongBaoDot.read","shcn.thongBaoDot.approveSign"))
    );
    JdbcTemplate jdbc;
    TransactionTemplate tx;
    String script;
    @BeforeAll void prepare() throws Exception {
        String name=dev()?"ctsv_dev":System.getenv("SHCN_PHASE2_ACCESS_DATABASE");
        String port=System.getenv("P00_SQL_PORT");
        if(!enabled() || name==null || !(dev()?name.equals("ctsv_dev"):name.matches("ctsv_shcn_phase2_access_test_[A-Za-z0-9_]+"))
            || port==null || !port.matches("[1-9][0-9]{0,4}") || Integer.parseInt(port)>65535)
            throw new IllegalStateException("Explicit owned Phase 2 access DB and verified port required");
        var props=new Properties();props.setProperty("integratedSecurity","true");props.setProperty("encrypt","true");props.setProperty("trustServerCertificate","true");
        DataSource source=new SimpleDriverDataSource(new com.microsoft.sqlserver.jdbc.SQLServerDriver(),
            "jdbc:sqlserver://localhost:"+port+";databaseName="+name+";connectRetryCount=0;loginTimeout=5;socketTimeout=30000",props);
        jdbc=new JdbcTemplate(source);
        var meta=jdbc.queryForMap("""
            SELECT DB_NAME() dbname,CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName')) instance_name,
                CASE WHEN owner_sid=SUSER_SID() THEN 1 ELSE 0 END owned,compatibility_level,collation_name,
                (SELECT CONVERT(nvarchar(128),value) FROM sys.extended_properties WHERE class=0 AND name=?) marker
            FROM sys.databases WHERE database_id=DB_ID()
            """,dev()?"ctsv_dev_owner":"shcn_phase2_access_owner");
        assertThat(meta.get("dbname")).isEqualTo(name);assertThat(meta.get("instance_name")).isEqualTo("DEV2022");
        assertThat(((Number)meta.get("owned")).intValue()).isEqualTo(1);
        assertThat(((Number)meta.get("compatibility_level")).intValue()).isEqualTo(160);
        assertThat(meta.get("collation_name")).isEqualTo("Vietnamese_100_CI_AS_SC");
        assertThat(meta.get("marker")).isEqualTo(dev()?"ctsv-local-dev-v1":"SHCN-P2-02");
        if(!dev()) {
            var at80=flyway(source,"80");
            if(at80.info().current()==null)assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM sys.tables WHERE is_ms_shipped=0",Integer.class)).isZero();
            else assertThat(at80.info().current().getVersion().getVersion()).isEqualTo("80");
            at80.migrate();at80.validate();var before=protectedState();
            assertThat(flyway(source,"81").migrate().migrationsExecuted).isEqualTo(1);
            assertThat(protectedState()).isEqualTo(before);
        }
        flyway(source,"81").validate();
        assertThat(flyway(source,"81").info().current().getVersion().getVersion()).isEqualTo("81");
        tx=new TransactionTemplate(new DataSourceTransactionManager(source));
        try(var input=getClass().getResourceAsStream("/db/migration/V81__shcn_phase2_rbac_catalog.sql")){
            script=new String(Objects.requireNonNull(input).readAllBytes(),java.nio.charset.StandardCharsets.UTF_8);
        }
    }
    private static Flyway flyway(DataSource source,String version){return Flyway.configure().dataSource(source).target(version).cleanDisabled(true).baselineOnMigrate(false).load();}
    private List<Map<String,Object>> protectedState(){
        return jdbc.queryForList("""
            SELECT 'accounts' resource,COUNT_BIG(*) total FROM dbo.TaiKhoan UNION ALL
            SELECT 'account_roles',COUNT_BIG(*) FROM dbo.TaiKhoan_VaiTro UNION ALL
            SELECT 'users',COUNT_BIG(*) FROM dbo.nguoi_dung UNION ALL
            SELECT 'scopes',COUNT_BIG(*) FROM dbo.phan_quyen_nguoi_dung UNION ALL
            SELECT 'standby_permissions',COUNT_BIG(*) FROM dbo.quyen UNION ALL
            SELECT 'standby_ceilings',COUNT_BIG(*) FROM dbo.vai_tro_tran_quyen UNION ALL
            SELECT 'standby_templates',COUNT_BIG(*) FROM dbo.vai_tro_quyen
            """);
    }
    private void rollback(Runnable action){tx.executeWithoutResult(s->{s.setRollbackOnly();action.run();});}
    private long insert(String sql,Object...args){
        var keys=new GeneratedKeyHolder();jdbc.update(c->{var q=c.prepareStatement(sql,Statement.RETURN_GENERATED_KEYS);
            for(int i=0;i<args.length;i++)q.setObject(i+1,args[i]);return q;},keys);
        return Objects.requireNonNull(keys.getKey()).longValue();
    }
    private String key(){return "P202-"+UUID.randomUUID().toString().substring(0,8);}
    private record Fixture(long source,long semester,String semesterCode,long faculty,long normalClass,long remedialClass,String normalCode,String remedialCode,JdbcShcnParticipantRoleAdapter adapter){}
    private Fixture fixture(){
        String key=key();long src=insert("INSERT dbo.he_thong_ngoai(ma,ten,loai_he_thong,dang_hoat_dong) VALUES(?,N'P202 synthetic',N'SIS',1)",key);
        long faculty=insert("INSERT dbo.don_vi(ma,ten,he_thong_nguon_id,dang_hien_dien_nguon,ma_bo_phan_nguon) VALUES(?,N'P202 faculty',?,1,N'199')",key,src);
        long ky=insert("INSERT dbo.hoc_ky(ma,ten,nam_hoc_nguon,he_thong_nguon_id,dang_hien_dien_nguon) VALUES(?,N'P202 semester',N'2098-2099',?,1)",key,src);
        String normal=key+"-A",remedial=key+"-RL";
        long a=insert("INSERT dbo.lop_sinh_hoat(ma,ten,khoa_quan_ly_id,he_thong_nguon_id,dang_hien_dien_nguon,hinh_thuc_dao_tao_nguon) VALUES(?,N'P202 class',?,?,1,N'HT1')",normal,faculty,src);
        long b=insert("INSERT dbo.lop_sinh_hoat(ma,ten,khoa_quan_ly_id,he_thong_nguon_id,dang_hien_dien_nguon,lop_ghep_nguon) VALUES(?,N'P202 remedial',?,?,1,N'1')",remedial,faculty,src);
        return new Fixture(src,ky,key,faculty,a,b,normal,remedial,new JdbcShcnParticipantRoleAdapter(jdbc,new ObjectMapper(),key,ISSUER));
    }
    private record Actor(long user,UUID account){}
    private Actor actor(){
        String key=key();UUID account=UUID.randomUUID();
        jdbc.update("""
            INSERT dbo.TaiKhoan(ID,TenDangNhap,TenDangNhapChuanHoa,MatKhauHash,TrangThai,PhienBanToken,ThoiDiemTao,ThoiDiemCapNhat)
            VALUES(?,?,?,?,1,0,TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00'),TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00'))
            """,account,key.toLowerCase(Locale.ROOT),key.toLowerCase(Locale.ROOT),TEST_HASH);
        long user=insert("INSERT dbo.nguoi_dung(dia_chi_email,ho_ten,dang_hoat_dong) VALUES(?,N'P202 actor',1)",key+"@example.invalid");
        jdbc.update("INSERT dbo.dinh_danh_dang_nhap(nguoi_dung_id,ma_nha_cung_cap,ma_chu_the_dang_nhap,thoi_diem_xac_minh) VALUES(?,?,?,TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00'))",user,ISSUER,account.toString());
        return new Actor(user,account);
    }
    private long student(Fixture f,Actor actor){
        long id=insert("INSERT dbo.sinh_vien(mssv,ho_ten,nguoi_dung_id,lop_hien_tai_id,he_thong_nguon_id,dang_hien_dien_nguon) VALUES(?,N'P202 student',?,?,?,1)",key(),actor.user,f.normalClass,f.source);
        jdbc.update("INSERT dbo.du_lieu_hoc_vu_dong_bo(he_thong_nguon_id,sinh_vien_id,hoc_ky_id,hp_dang_ky,dang_hien_dien_nguon) VALUES(?,?,?,1,1)",f.source,id,f.semester);
        return id;
    }
    private long staff(Fixture f,Actor actor,String code){
        return insert("INSERT dbo.can_bo(ma_cb,ho_ten,dia_chi_email,nguoi_dung_id,he_thong_nguon_id) VALUES(?,N'P202 staff',?,?,?)",code,code+"@example.invalid",actor.user,f.source);
    }
    private long grant(Actor a,String role,Long scope,boolean subtree){
        jdbc.update("INSERT dbo.TaiKhoan_VaiTro(TaiKhoanID,VaiTroID) SELECT ?,ID FROM dbo.VaiTro WHERE MaVaiTro=?",a.account,role);
        return insert("""
            INSERT dbo.phan_quyen_nguoi_dung(nguoi_dung_id,vai_tro_id,ma_phan_he,don_vi_id,bao_gom_don_vi_con,hieu_luc_tu,la_grant_chuan)
            SELECT ?,id,N'SHCN',?,?,DATEADD(day,-2,TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00')),0 FROM dbo.vai_tro WHERE ma=?
            """,a.user,scope,subtree,role);
    }

    @Test void registersExactPhase2MatrixWithoutPrivilegingBghOrAuthAdmin(){
        var expected=new HashSet<String>();MATRIX.values().forEach(expected::addAll);assertThat(expected).hasSize(17);
        for(var entry:MATRIX.entrySet()){
            var actual=jdbc.queryForList("""
                SELECT c.MaChucNang FROM dbo.VaiTro r JOIN dbo.VaiTro_ChucNang m ON m.VaiTroID=r.ID
                JOIN dbo.ChucNang c ON c.ID=m.ChucNangID AND c.TrangThai=1 WHERE r.MaVaiTro=?
                """,String.class,entry.getKey());
            assertThat(actual.stream().filter(expected::contains)).containsExactlyInAnyOrderElementsOf(entry.getValue());
        }
        for(String role:List.of("shcn_lop_truong","shcn_thu_ky_khoa")){
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.VaiTro WHERE MaVaiTro=? AND TrangThai=1",Integer.class,role)).isEqualTo(1);
            assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.vai_tro WHERE ma=? AND dang_hoat_dong=1",Integer.class,role)).isEqualTo(1);
        }
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM dbo.NhatKyAuth WHERE TacNhanHeThong='migration' AND HanhDong='RBAC_SEEDED' AND LyDo LIKE N'SHCN-P2-02 V81%'",Integer.class)).isEqualTo(1);
        for(String role:List.of("AUTH_ADMIN","shcn_pho_hieu_truong")){
            var actual=jdbc.queryForList("SELECT c.MaChucNang FROM dbo.VaiTro r JOIN dbo.VaiTro_ChucNang m ON m.VaiTroID=r.ID JOIN dbo.ChucNang c ON c.ID=m.ChucNangID WHERE r.MaVaiTro=?",String.class,role);
            assertThat(actual).doesNotContainAnyElementsOf(expected);
        }
    }
    @Test void catalogReplayDoesNotCreateAccountsScopesOrDuplicateMappings(){rollback(()->{
        var before=protectedState();var mappings=jdbc.queryForList("SELECT VaiTroID,ChucNangID FROM dbo.VaiTro_ChucNang ORDER BY VaiTroID,ChucNangID");
        jdbc.execute(script);assertThat(protectedState()).isEqualTo(before);
        assertThat(jdbc.queryForList("SELECT VaiTroID,ChucNangID FROM dbo.VaiTro_ChucNang ORDER BY VaiTroID,ChucNangID")).isEqualTo(mappings);
    });}
    @Test void inactivePhase1RoleStopsInsteadOfReactivation(){rollback(()->{
        jdbc.update("UPDATE dbo.vai_tro SET dang_hoat_dong=0 WHERE ma=N'shcn_giang_vien'");
        assertThatThrownBy(()->jdbc.execute(script)).hasMessageContaining("52020");
    });}
    @Test void ordinaryStudentNeedsNoBusinessRoleAndUsesCurrentClass(){rollback(()->{
        var f=fixture();var a=actor();long sv=student(f,a);
        var identity=f.adapter.resolveStudentClass(a.user,f.semesterCode).orElseThrow();
        assertThat(identity.studentId()).isEqualTo(sv);assertThat(identity.maLop()).isEqualTo(f.normalCode);assertThat(identity.laLopTruong()).isFalse();
    });}
    @Test void semesterMembershipOverridesCurrentClass(){rollback(()->{
        var f=fixture();var a=actor();long sv=student(f,a);
        jdbc.update("INSERT dbo.phan_lop_ren_luyen(he_thong_nguon_id,ma_dinh_danh_ben_ngoai,hoc_ky_id,sinh_vien_id,lop_ren_luyen_id,dang_hien_dien_nguon) VALUES(?,?,?,?,?,1)",f.source,key(),f.semester,sv,f.remedialClass);
        assertThat(f.adapter.resolveStudentClass(a.user,f.semesterCode).orElseThrow().maLop()).isEqualTo(f.remedialCode);
    });}
    @Test void combinedClassCannotBypassAcademicEligibility(){rollback(()->{
        var f=fixture();var a=actor();long sv=student(f,a);
        jdbc.update("INSERT dbo.phan_lop_ren_luyen(he_thong_nguon_id,ma_dinh_danh_ben_ngoai,hoc_ky_id,sinh_vien_id,lop_ren_luyen_id,dang_hien_dien_nguon) VALUES(?,?,?,?,?,1)",f.source,key(),f.semester,sv,f.remedialClass);
        jdbc.update("UPDATE dbo.du_lieu_hoc_vu_dong_bo SET hp_dang_ky=0 WHERE sinh_vien_id=? AND hoc_ky_id=?",sv,f.semester);
        assertThat(f.adapter.resolveStudentClass(a.user,f.semesterCode)).isEmpty();
    });}
    @Test void roleWithoutLinkedStudentNeverConfersClassPresidency(){rollback(()->{
        var f=fixture();var a=actor();grant(a,"shcn_lop_truong",null,false);
        assertThat(f.adapter.resolveStudentClass(a.user,f.semesterCode)).isEmpty();
        assertThat(f.adapter.findActiveClassPresidentsByClasses(f.semesterCode,List.of(f.normalCode)).get(f.normalCode)).isEmpty();
    });}
    @Test void batchReturnsBothPresidentsAndAnExplicitEmptyClass(){rollback(()->{
        var f=fixture();var a=actor();var b=actor();student(f,a);student(f,b);grant(a,"shcn_lop_truong",null,false);grant(b,"shcn_lop_truong",null,false);
        var map=f.adapter.findActiveClassPresidentsByClasses(f.semesterCode,List.of(f.normalCode,f.remedialCode));
        assertThat(map.get(f.normalCode)).extracting(ShcnParticipantRolePort.ClassPresidentIdentity::userId).containsExactlyInAnyOrder(a.user,b.user);
        assertThat(map.get(f.remedialCode)).isEmpty();assertThat(f.adapter.resolveStudentClass(a.user,f.semesterCode).orElseThrow().laLopTruong()).isTrue();
        assertThatThrownBy(()->map.get(f.normalCode).clear()).isInstanceOf(UnsupportedOperationException.class);
    });}
    @ParameterizedTest @ValueSource(strings={
        "UPDATE dbo.phan_quyen_nguoi_dung SET hieu_luc_den=DATEADD(day,-1,TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00')) WHERE id=?",
        "UPDATE dbo.phan_quyen_nguoi_dung SET hieu_luc_tu=DATEADD(day,1,TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00')) WHERE id=?",
        "UPDATE dbo.phan_quyen_nguoi_dung SET ma_phan_he=N'MGHP' WHERE id=?"})
    void expiredFutureOrWrongModuleGrantsDoNotCount(String sql){rollback(()->{
        var f=fixture();var a=actor();student(f,a);long id=grant(a,"shcn_lop_truong",null,false);jdbc.update(sql,id);
        assertThat(f.adapter.findActiveClassPresidentsByClasses(f.semesterCode,List.of(f.normalCode)).get(f.normalCode)).isEmpty();
    });}
    @ParameterizedTest @ValueSource(strings={"account","user","authRole","scope","issuer"})
    void everyIdentityAndScopeBoundaryIsRequired(String boundary){rollback(()->{
        var f=fixture();var a=actor();student(f,a);long g=grant(a,"shcn_lop_truong",null,false);
        switch(boundary){
            case "account"->jdbc.update("UPDATE dbo.TaiKhoan SET TrangThai=0,PhienBanToken=PhienBanToken+1,ThoiDiemCapNhat=TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00') WHERE ID=?",a.account);
            case "user"->jdbc.update("UPDATE dbo.nguoi_dung SET dang_hoat_dong=0 WHERE id=?",a.user);
            case "authRole"->jdbc.update("DELETE FROM dbo.TaiKhoan_VaiTro WHERE TaiKhoanID=?",a.account);
            case "scope"->jdbc.update("UPDATE dbo.phan_quyen_nguoi_dung SET don_vi_id=? WHERE id=?",f.faculty,g);
            case "issuer"->jdbc.update("UPDATE dbo.dinh_danh_dang_nhap SET ma_nha_cung_cap=N'other-issuer' WHERE nguoi_dung_id=?",a.user);
        }
        assertThat(f.adapter.findActiveClassPresidentsByClasses(f.semesterCode,List.of(f.normalCode)).get(f.normalCode)).isEmpty();
    });}
    @Test void facultyScopeNeedsStaffIdentityMatchingRoleAndPermission(){rollback(()->{
        var f=fixture();var a=actor();grant(a,"shcn_thu_ky_khoa",f.faculty,false);
        assertThat(f.adapter.resolveFacultyRoleScopes(a.user,"shcn.baoCaoKhoa.prepare")).isEmpty();
        staff(f,a,key());assertThat(f.adapter.resolveFacultyRoleScopes(a.user,"shcn.baoCaoKhoa.prepare")).containsExactly(f.semesterCode);
        assertThat(f.adapter.resolveFacultyRoleScopes(a.user,"shcn.baoCaoKhoa.signTruongKhoa")).isEmpty();
    });}
    @Test void facultySubtreeChecksActiveSourceAndStopsCycles(){rollback(()->{
        var f=fixture();var a=actor();staff(f,a,key());grant(a,"shcn_thu_ky_khoa",f.faculty,true);
        String child=key();long childId=insert("INSERT dbo.don_vi(ma,ten,don_vi_cha_id,he_thong_nguon_id,dang_hien_dien_nguon) VALUES(?,N'P202 child',?,?,1)",child,f.faculty,f.source);
        jdbc.update("UPDATE dbo.don_vi SET don_vi_cha_id=? WHERE id=?",childId,f.faculty);
        assertThat(f.adapter.resolveFacultyRoleScopes(a.user,"shcn.baoCaoKhoa.prepare")).containsExactlyInAnyOrder(f.semesterCode,child);
    });}
    @Test void noGlobalFacultyScopeAndNoCrossSourceStaff(){rollback(()->{
        var f=fixture();var other=fixture();var a=actor();staff(other,a,key());grant(a,"shcn_thu_ky_khoa",null,false);
        assertThat(f.adapter.resolveStaffIdentity(a.user)).isEmpty();assertThat(f.adapter.resolveFacultyRoleScopes(a.user,"shcn.baoCaoKhoa.prepare")).isEmpty();
    });}
    @Test void unknownSemesterDoesNotFallBackAcrossTerms(){rollback(()->{
        var f=fixture();var a=actor();student(f,a);assertThat(f.adapter.resolveStudentClass(a.user,"missing")).isEmpty();
    });}
    private void effectiveAssignment(Fixture f,String teacher,int day){
        String year=key();
        long faculty=insert("INSERT shcn.shcn_danh_sach_phan_cong_khoa(ma_khoa,nam_hoc,phien_ban,hieu_luc_tu,trang_thai,ma_nguoi_lap,ngay_tao,ngay_cap_nhat) VALUES(?,?,1,TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00'),'NHAP','P202',TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00'),TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00'))",f.semesterCode,year);
        jdbc.update("INSERT shcn.shcn_phan_cong_gvcn_khoa(ma_danh_sach_khoa,ma_lop,ma_giao_vien,ngay_tao,ngay_cap_nhat) VALUES(?,?,?,TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00'),TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00'))",faculty,f.normalCode,teacher);
        long root=insert("INSERT shcn.shcn_danh_sach_phan_cong_tong_hop(nam_hoc,phien_ban,trang_thai,ma_nguoi_tong_hop,ngay_tao,ngay_cap_nhat) VALUES(?,1,'NHAP','P202',TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00'),TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00'))",year);
        jdbc.update("INSERT shcn.shcn_tong_hop_nguon_khoa(ma_danh_sach_tong_hop,ma_danh_sach_khoa,ma_khoa) VALUES(?,?,?)",root,faculty,f.semesterCode);
        jdbc.update("UPDATE shcn.shcn_danh_sach_phan_cong_tong_hop SET trang_thai='CO_HIEU_LUC',ma_nguoi_xac_nhan='P202',ngay_xac_nhan=TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00'),ma_ho_so_tai_lieu='P202',ngay_co_hieu_luc=DATEADD(day,?,TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00')) WHERE id=?",day,root);
    }
    @Test void currentGvcnComesOnlyFromNewestEffectiveAssignment(){rollback(()->{
        var f=fixture();var a=actor();var b=actor();String old=key(),current=key();staff(f,a,old);staff(f,b,current);
        effectiveAssignment(f,old,9);effectiveAssignment(f,current,10);
        assertThat(f.adapter.resolveCurrentActiveHomeroomClasses(old)).isEmpty();
        assertThat(f.adapter.resolveCurrentActiveHomeroomClasses(current)).containsExactly(f.normalCode);
    });}
}

package pbl6.ctsv.hocbong.kkht.dotxet;

import java.math.BigDecimal;
import java.util.*;
import java.util.function.Consumer;
import org.junit.jupiter.api.*;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;
import pbl6.ctsv.foundation.api.*;
import pbl6.ctsv.foundation.repository.HocVuHocBongRepository;
import pbl6.ctsv.hocbong.api.NguCanhChuanBiDotXetAccess;
import pbl6.ctsv.hocbong.kkht.dotxet.validation.DauVaoDotXetValidator;
import pbl6.ctsv.hocbong.kkht.phamvi.validation.PhamViValidator;
import pbl6.ctsv.hocbong.kkht.hocvu.config.HocVuConfiguration;
import pbl6.ctsv.hocbong.kkht.hocvu.service.HocVuService;
import static org.assertj.core.api.Assertions.*;

/** T04.1 actual SQL projections + consumer/context/policy/provider, all fixture writes rollback.
 * Reuses T03.7's existing package-local setup/seed functions by composition; its @Test methods
 * are not run here. Auth is the direct synthetic actor; no HTTP/JWT/SIS claim.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class HocVuNguonSqlIT {
    final ChuanBiDotXetSqlIT db=new ChuanBiDotXetSqlIT();
    AnnotationConfigApplicationContext wiring;
    HocVuHocBongSource source;
    HocVuService service;
    @BeforeAll void setup() throws Exception {
        db.setup();source=new HocVuHocBongRepository(db.jdbc,db.context.getBean(ScholarshipScopeSource.class),db.json);
        wiring=new AnnotationConfigApplicationContext();
        wiring.getEnvironment().getPropertySources().addFirst(new MapPropertySource("fixture",Map.of("ctsv.foundation.enabled","true")));
        wiring.registerBean(NguCanhChuanBiDotXetAccess.class,()->db.service);
        wiring.registerBean(HocVuHocBongSource.class,()->source);
        wiring.register(HocVuConfiguration.class);wiring.refresh();service=wiring.getBean(HocVuService.class);
    }
    @AfterAll void close(){if(wiring!=null)wiring.close();db.close();}
    record Fixture(ChuanBiDotXetSqlIT.Fixture base,long program,long student,long nullStudent,long external,long course,long mark,long round,String tag){}
    void fixture(Consumer<Fixture> work){db.fixture(base->{
        String marker="SYN-HB-T041-"+UUID.randomUUID();
        long program=db.jdbc.queryForObject("SELECT id FROM dbo.chuong_trinh_dao_tao WHERE hoc_ky_bat_dau_id=?",Long.class,base.source());
        long student=db.jdbc.queryForObject("SELECT id FROM dbo.sinh_vien WHERE chuong_trinh_hien_tai_id=?",Long.class,program);
        long nullStudent=db.insert("INSERT dbo.sinh_vien(mssv,chuong_trinh_hien_tai_id) OUTPUT INSERTED.id VALUES(?,?)",marker,program);
        long external=db.insert("INSERT dbo.he_thong_ngoai(ma) OUTPUT INSERTED.id VALUES(?)",marker);
        long course=db.insert("INSERT dbo.hoc_phan(he_thong_nguon_id,ma_dinh_danh_ben_ngoai,ma_hoc_phan_nguon,ten_hoc_phan_nguon) OUTPUT INSERTED.id VALUES(?,?,N'SYN-HP',N'Học phần SYN')",external,marker);
        academic(student,base.source(),program,new BigDecimal("9.1234567890"),"90",marker);
        academic(nullStudent,base.source(),program,null,null,marker+"-null");
        long mark=grade(student,base.source(),external,course,new BigDecimal("4.5"),"1");
        grade(student,base.source(),external,course,new BigDecimal("8.5"),"0");
        var catalog=db.phamVi.catalog(base.source(),null,null,null,new int[]{0,100});
        long major=Long.parseLong(catalog.items().stream().filter(p->p.programId().equals(""+program)).findFirst().orElseThrow().nationalMajorId());
        var command=new DauVaoDotXetValidator.CreateV3(base.source(),catalog.catalogRevision(),
            new PhamViValidator.ProgramSelection("groups",List.of(new PhamViValidator.ProgramKey(major,program))),base.rule(),true,"KHONG_LOC");
        var created=db.writer.tao(command,base.key(),base.actor());
        work.accept(new Fixture(base,program,student,nullStudent,external,course,mark,Long.parseLong(created.view().body().id()),created.view().etag()));
    });}
    long academic(long student,long semester,long programme,BigDecimal average,String conduct,String key){
        return db.insert("""
            INSERT dbo.du_lieu_hoc_vu_dong_bo(sinh_vien_id,hoc_ky_id,chuong_trinh_dao_tao_id,diem_tb_hoc_bong,diem_ren_luyen_nguon,ma_dinh_danh_ben_ngoai,phien_ban_anh_xa,thoi_diem_cap_nhat_nguon)
            OUTPUT INSERTED.id VALUES(?,?,?,?,?,?,N'SYN-map-v1','2026-12-01T00:00:00+00:00')
            """,student,semester,programme,average,conduct,key);
    }
    long grade(long student,long semester,long external,long course,BigDecimal point,String retake){
        return db.insert("""
            INSERT dbo.diem_ky_hoc(he_thong_nguon_id,ma_dinh_danh_ben_ngoai,hoc_ky_id,sinh_vien_id,hoc_phan_id,hoc_phan_tuong_duong_id,diem_nguon,co_hoc_lai_nguon)
            OUTPUT INSERTED.id VALUES(?,?,?,?,?,?,?,?)
            """,external,"SYN-HB-T041-"+UUID.randomUUID(),semester,student,course,course,point,retake);
    }
    @Test void keepsNullAverageStudentRetakesCourseLabelsAndActualSourceProvenance(){fixture(f->{
        var result=service.doc(f.round(),f.tag());var data=result.duLieu();
        assertThat(data.sinhVien()).hasSize(2);assertThat(data.hocVu()).hasSize(2);assertThat(data.diemHocPhan()).hasSize(2);
        var academic=data.hocVu().stream().filter(r->r.sinhVienId()==f.student()).findFirst().orElseThrow();
        assertThat(academic.diemTrungBinhHocBong()).isEqualByComparingTo("9.1234567890");
        assertThat(academic.nguon().phienAnhXa()).isEqualTo("SYN-map-v1");assertThat(academic.nguon().capNhatNguon()).isNotNull();
        assertThat(academic.nguon().dongBo()).isNull();
        assertThat(data.hocVu().stream().filter(r->r.sinhVienId()==f.nullStudent()).findFirst().orElseThrow().diemTrungBinhHocBong()).isNull();
        assertThat(data.diemHocPhan()).extracting(HocVuHocBongSource.DiemHocPhan::hocLaiNguon).containsExactly("1","0");
        assertThat(data.diemHocPhan()).allSatisfy(r->{assertThat(r.maHocPhan()).isEqualTo("SYN-HP");assertThat(r.tenHocPhan()).isEqualTo("Học phần SYN");});
        assertThat(result.nguCanh().dotXet().applyGraduationEligibility()).isTrue();
    });}
    @Test void unchangedReadIsStableAndDoesNotMutateRootOrAudit(){fixture(f->{
        var root=db.query.detail(f.round());long audit=db.jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.hb_nhat_ky",Long.class);
        var first=service.doc(f.round(),f.tag());assertThat(service.doc(f.round(),f.tag())).isEqualTo(first);
        assertThat(db.query.detail(f.round())).isEqualTo(root);assertThat(db.jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.hb_nhat_ky",Long.class)).isEqualTo(audit);
        db.jdbc.update("UPDATE dbo.diem_ky_hoc SET diem_nguon=7.5 WHERE id=?",f.mark());
        assertThat(service.doc(f.round(),f.tag()).duLieu().phienDuLieu()).isNotEqualTo(first.duLieu().phienDuLieu());
    });}
    @Test void filtersOtherSemestersAndAbsentSourceRowsWithoutReadingExemptGrades(){fixture(f->{
        long other=db.insert("INSERT dbo.hoc_ky(ma) OUTPUT INSERTED.id VALUES(?)","SYN-HB-T041-"+UUID.randomUUID());
        academic(f.student(),other,f.program(),BigDecimal.TEN,"100","SYN-HB-T041-"+UUID.randomUUID());
        grade(f.student(),other,f.external(),f.course(),BigDecimal.TEN,"0");
        long lost=grade(f.student(),f.base().source(),f.external(),f.course(),BigDecimal.TEN,"0");
        db.jdbc.update("UPDATE dbo.diem_ky_hoc SET dang_hien_dien_nguon=0 WHERE id=?",lost);
        db.jdbc.update("INSERT dbo.diem_mien(he_thong_nguon_id,ma_dinh_danh_ben_ngoai,hoc_ky_id,sinh_vien_id,hoc_phan_id,hoc_phan_tuong_duong_id,diem_nguon) VALUES(?,?,?,?,?,?,?)",f.external(),"SYN-HB-T041-"+UUID.randomUUID(),f.base().source(),f.student(),f.course(),f.course(),BigDecimal.TEN);
        var data=service.doc(f.round(),f.tag()).duLieu();assertThat(data.hocVu()).hasSize(2);assertThat(data.diemHocPhan()).hasSize(2);
    });}
    @Test void doesNotChooseAmongDuplicateAcademicRows(){fixture(f->{
        academic(f.student(),f.base().source(),f.program(),new BigDecimal("6.5"),"70","SYN-HB-T041-"+UUID.randomUUID());
        var data=service.doc(f.round(),f.tag()).duLieu();assertThat(data.hocVu()).hasSize(3);
        assertThat(data.hocVu().stream().filter(h->h.sinhVienId()==f.student()).toList()).hasSize(2);
    });}
    @Test void changedMembershipRejectsSavedContextAndDoesNotDropNewStudentSilently(){fixture(f->{
        db.jdbc.update("INSERT dbo.sinh_vien(mssv,chuong_trinh_hien_tai_id) VALUES(?,?)","SYN-HB-T041-"+UUID.randomUUID(),f.program());
        assertThatThrownBy(()->service.doc(f.round(),f.tag())).hasMessage("SCOPE_SOURCE_CHANGED");
        assertThat(db.query.detail(f.round()).etag()).isEqualTo(f.tag());
    });}
    @Test void unrelatedProgrammeAndAbsentStudentCannotLeakIntoSource(){fixture(f->{
        var before=service.doc(f.round(),f.tag()).duLieu();
        // Deliberately incomplete metadata outside selection must not require a global catalogue read.
        long outsideProgram=db.insert("INSERT dbo.chuong_trinh_dao_tao(ma) OUTPUT INSERTED.id VALUES(?)","SYN-HB-T041-"+UUID.randomUUID());
        long outside=db.insert("INSERT dbo.sinh_vien(mssv,chuong_trinh_hien_tai_id) OUTPUT INSERTED.id VALUES(?,?)","SYN-HB-T041-"+UUID.randomUUID(),outsideProgram);
        academic(outside,f.base().source(),outsideProgram,BigDecimal.TEN,"100","SYN-HB-T041-"+UUID.randomUUID());
        grade(outside,f.base().source(),f.external(),f.course(),BigDecimal.TEN,"0");
        assertThat(service.doc(f.round(),f.tag()).duLieu()).isEqualTo(before);
        long absent=db.insert("INSERT dbo.sinh_vien(mssv,chuong_trinh_hien_tai_id,dang_hien_dien_nguon) OUTPUT INSERTED.id VALUES(?,?,0)","SYN-HB-T041-"+UUID.randomUUID(),f.program());
        academic(absent,f.base().source(),f.program(),BigDecimal.TEN,"100","SYN-HB-T041-"+UUID.randomUUID());
        grade(absent,f.base().source(),f.external(),f.course(),BigDecimal.TEN,"0");
        var data=source.doc(f.base().source(),List.of(f.program()));
        assertThat(data.sinhVien()).extracting(HocVuHocBongSource.SinhVien::id).containsExactly(f.student(),f.nullStudent());
        assertThat(data.hocVu()).hasSize(2);assertThat(data.diemHocPhan()).hasSize(2);
    });}
    @Test void changedMajorOfEmptySelectedProgrammeInvalidatesSource(){fixture(f->{
        long major=db.jdbc.queryForObject("SELECT nganh_quoc_gia_id FROM dbo.chuong_trinh_dao_tao WHERE id=?",Long.class,f.program());
        long empty=db.insert("INSERT dbo.chuong_trinh_dao_tao(ma,nganh_quoc_gia_id,hoc_ky_bat_dau_id) OUTPUT INSERTED.id VALUES(?,?,?)","SYN-HB-T041-"+UUID.randomUUID(),major,f.base().source());
        var catalog=db.phamVi.catalog(f.base().source(),null,null,null,new int[]{0,100});
        var selection=new PhamViValidator.ProgramSelection("groups",List.of(new PhamViValidator.ProgramKey(major,f.program()),new PhamViValidator.ProgramKey(major,empty)));
        var updated=db.writer.capNhat(f.round(),new DauVaoDotXetValidator.UpdateV3(catalog.catalogRevision(),selection,f.base().rule(),true,"KHONG_LOC"),f.tag(),f.base().actor());
        var before=service.doc(f.round(),updated.etag()).duLieu();assertThat(before.chuongTrinh()).hasSize(2);
        long replacement=db.insert("INSERT dbo.nganh_quoc_gia(ma) OUTPUT INSERTED.id VALUES(?)","SYN-HB-T041-"+UUID.randomUUID());
        db.jdbc.update("UPDATE dbo.chuong_trinh_dao_tao SET nganh_quoc_gia_id=? WHERE id=?",replacement,empty);
        assertThat(source.doc(f.base().source(),List.of(f.program(),empty)).phienThanhVien()).isEqualTo(before.phienThanhVien());
        assertThatThrownBy(()->service.doc(f.round(),updated.etag())).hasMessage("SCOPE_SOURCE_CHANGED");
    });}
}

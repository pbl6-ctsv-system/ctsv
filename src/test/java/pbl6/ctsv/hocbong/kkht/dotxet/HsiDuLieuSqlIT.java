package pbl6.ctsv.hocbong.kkht.dotxet;

import java.math.BigDecimal;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.core.env.MapPropertySource;
import pbl6.ctsv.foundation.api.HocVuHocBongTheoKySource;
import pbl6.ctsv.foundation.repository.HocVuHocBongTheoKyRepository;
import pbl6.ctsv.hocbong.api.QuyTacApDungAccess;
import pbl6.ctsv.hocbong.kkht.dotxet.config.ChuanBiNhomConfiguration;
import pbl6.ctsv.hocbong.kkht.dotxet.dto.DotXetNhomDtos;
import pbl6.ctsv.hocbong.kkht.dotxet.repository.DotXetRepository;
import pbl6.ctsv.hocbong.kkht.dotxet.service.ChuanBiNhomService;
import pbl6.ctsv.hocbong.kkht.dotxet.validation.DauVaoNhomValidator;
import pbl6.ctsv.hocbong.kkht.hocvu.service.DuLieuTheoKyService;
import pbl6.ctsv.hocbong.kkht.snapshot.repository.SnapshotHocVuRepository;
import pbl6.ctsv.hocbong.kkht.snapshot.service.SnapshotHocVuService;
import static org.assertj.core.api.Assertions.*;

/** Real JPA/source/wiring/TX, synthetic rollback. No upstream HTTP or engine claims. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class HsiDuLieuSqlIT {
    final NhomPhamViSqlIT groups=new NhomPhamViSqlIT();AnnotationConfigApplicationContext wiring;
    DuLieuTheoKyService service;ChuanBiNhomService context;
    ChuanBiDotXetSqlIT db(){return groups.db;}
    @BeforeAll void setup()throws Exception{
        groups.setup();wiring=new AnnotationConfigApplicationContext();wiring.setParent(groups.child);
        wiring.getEnvironment().getPropertySources().addFirst(new MapPropertySource("hsi",Map.of("ctsv.foundation.enabled","true")));
        wiring.registerBean(HocVuHocBongTheoKySource.class,()->new HocVuHocBongTheoKyRepository(db().jdbc,db().json));
        wiring.register(ChuanBiNhomConfiguration.class);wiring.refresh();service=wiring.getBean(DuLieuTheoKyService.class);context=wiring.getBean(ChuanBiNhomService.class);
    }
    @AfterAll void close(){if(wiring!=null)wiring.close();groups.close();}
    record Fixture(ChuanBiDotXetSqlIT.Fixture base,NhomPhamViSqlIT.Group group,long a,long b,long external,long academicB,long round,String tag){}
    void fixture(java.util.function.Consumer<Fixture> work){db().fixture(f->work.accept(seed(f)));}
    Fixture seed(ChuanBiDotXetSqlIT.Fixture f){
        var g=groups.group(f);db().jdbc.update("UPDATE dbo.chuong_trinh_dao_tao SET nganh_quoc_gia_id=NULL WHERE id=?",g.b());
        long a=db().jdbc.queryForObject("SELECT id FROM dbo.sinh_vien WHERE chuong_trinh_hien_tai_id=?",Long.class,g.a());
        db().jdbc.update("UPDATE dbo.sinh_vien SET chuong_trinh_hien_tai_id=? WHERE id=?",g.b(),a);
        long b=db().insert("INSERT dbo.sinh_vien(mssv,ho_ten,chuong_trinh_hien_tai_id) OUTPUT INSERTED.id VALUES(?,N'SYN HSI NULL',?)","SYN-HSI56-"+UUID.randomUUID(),g.b());
        long source=db().insert("INSERT dbo.he_thong_ngoai(ma) OUTPUT INSERTED.id VALUES(?)","SYN-HSI56-"+UUID.randomUUID());
        db().jdbc.update("INSERT dbo.du_lieu_hoc_vu_dong_bo(sinh_vien_id,hoc_ky_id,chuong_trinh_dao_tao_id,diem_tb_hoc_bong,diem_ren_luyen_nguon,du_dieu_kien_tot_nghiep) VALUES(?,?,?,9.1234567890,N'90',1)",a,f.source(),g.a());
        long academicB=db().insert("INSERT dbo.du_lieu_hoc_vu_dong_bo(sinh_vien_id,hoc_ky_id,chuong_trinh_dao_tao_id) OUTPUT INSERTED.id VALUES(?,?,?)",b,f.source(),g.b());
        fee(source,a,f.source(),"123.1234567890");fee(source,b,f.source(),"200.3");
        long course=db().insert("INSERT dbo.hoc_phan(he_thong_nguon_id,ma_dinh_danh_ben_ngoai,ma_hoc_phan_nguon) OUTPUT INSERTED.id VALUES(?,?,N'SYN-HSI-COURSE')",source,"SYN-"+UUID.randomUUID());
        for(String score:List.of("4.5","8.5"))db().jdbc.update("INSERT dbo.diem_ky_hoc(he_thong_nguon_id,ma_dinh_danh_ben_ngoai,hoc_ky_id,sinh_vien_id,hoc_phan_id,diem_nguon,co_hoc_lai_nguon) VALUES(?,?,?,?,?,?,N'1')",source,"SYN-"+UUID.randomUUID(),f.source(),a,course,new BigDecimal(score));
        var cmd=groups.command(f,g);cmd=new DauVaoNhomValidator.Tao(cmd.semesterId(),cmd.catalogRevision(),cmd.scope(),cmd.ruleVersionId(),true,cmd.programTypeFilter());
        var made=groups.writer.tao(cmd,f.key(),f.actor()).view();return new Fixture(f,g,a,b,source,academicB,Long.parseLong(made.body().id()),made.etag());
    }
    void fee(long source,long student,long term,String value){db().jdbc.update("""
        INSERT dbo.hoc_phi_sinh_vien_ky(sinh_vien_id,hoc_ky_id,hoc_phi_da_nop,hoc_ky_ma_goc_nguon,ma_ho_so_goc_nguon,he_thong_nguon_id,
         ma_dinh_danh_ben_ngoai,thoi_diem_tao,thoi_diem_cap_nhat,sha256_ban_ghi_nguon,phien_ban_anh_xa,trang_thai_chuan_hoa)
        VALUES(?,?,?,N'8810',N'SYN',?,?,SYSUTCDATETIME(),SYSUTCDATETIME(),REPLICATE('a',64),N'SYN-v1',N'VALID')
        """,student,term,new BigDecimal(value),source,"SYN-"+UUID.randomUUID());}
    Map<String,Long> counts(){var result=new TreeMap<String,Long>();for(String t:List.of("kkht_ho_so_ky","hb_lan_dong_bo","kkht_snapshot_sinh_vien","kkht_snapshot_hoc_phan","kkht_hoc_phi_sinh_vien_ky","hb_nhat_ky"))result.put(t,db().jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo."+t,Long.class));return result;}
    @Test void groupedContextAndRepeatedChecksReadLiveFactsWithoutWritingOrTouchingRound(){fixture(f->{
        var before=counts();var root=groups.writer.doc(f.round());var ctx=context.doc(f.round());assertThat(ctx.body().roundEtag()).isEqualTo(root.etag());assertThat(ctx.etag()).isNotEqualTo(root.etag());
        var first=service.doc(f.round(),f.tag(),new int[]{0,20},null);assertThat(service.doc(f.round(),f.tag(),new int[]{0,20},null)).isEqualTo(first);
        assertThat(first.canUseData()).isTrue();assertThat(first.studentCount()).isEqualTo(2);assertThat(first.notAssessedCount()).isEqualTo(1);assertThat(first.tuitionTotal()).isEqualTo("323.423456789");assertThat(first.courseCount()).isEqualTo(2);
        assertThat(first.students()).anySatisfy(s->{assertThat(s.studentId()).isEqualTo(""+f.a());assertThat(s.programmeId()).isEqualTo(""+f.group().a());assertThat(s.academicAverage()).isEqualTo("9.123456789");});
        assertThat(first.students()).anySatisfy(s->{assertThat(s.studentId()).isEqualTo(""+f.b());assertThat(s.notAssessedReason()).isEqualTo(DuLieuTheoKyService.KHONG_XET);assertThat(s.academicAverage()).isNull();});
        assertThat(counts()).isEqualTo(before);assertThat(groups.writer.doc(f.round())).isEqualTo(root);
    });}
    @Test void missingTuitionBlocksEvenForNullAverageAndNeverReturnsPartialTotal(){fixture(f->{db().jdbc.update("UPDATE dbo.hoc_phi_sinh_vien_ky SET dang_hien_dien_nguon=0 WHERE sinh_vien_id=? AND hoc_ky_id=?",f.b(),f.base().source());
        var result=service.doc(f.round(),f.tag(),new int[]{0,20},null);assertThat(result.canUseData()).isFalse();assertThat(result.tuitionTotal()).isNull();assertThat(result.errors()).anySatisfy(e->{assertThat(e.studentId()).isEqualTo(""+f.b());assertThat(e.code()).isEqualTo("MISSING_TUITION");});});}
    @Test void graduationMissingIsConditionalAndStaleRoundIsRejected(){fixture(f->{db().jdbc.update("UPDATE dbo.du_lieu_hoc_vu_dong_bo SET du_dieu_kien_tot_nghiep=NULL WHERE sinh_vien_id=? AND hoc_ky_id=?",f.a(),f.base().source());
        assertThat(service.doc(f.round(),f.tag(),new int[]{0,20},null).errors()).anyMatch(e->e.field().equals("graduationEligible"));
        var c=groups.command(f.base(),f.group());var view=groups.writer.capNhat(f.round(),groups.update(c),f.tag(),f.base().actor());
        assertThatThrownBy(()->service.doc(f.round(),f.tag(),new int[]{0,20},null)).hasMessage("VERSION_CONFLICT");assertThat(service.doc(f.round(),view.etag(),new int[]{0,20},null).canUseData()).isTrue();
    });}
    @Test void progressOnlyStudentIsOutsideTheAcademicPeriodScope(){fixture(f->{
        db().jdbc.update("DELETE dbo.du_lieu_hoc_vu_dong_bo WHERE id=?",f.academicB());
        db().jdbc.update("INSERT dbo.tien_do_sinh_vien(he_thong_nguon_id,ma_dinh_danh_ben_ngoai,hoc_ky_id,sinh_vien_id,chuong_trinh_dao_tao_id) VALUES(?,?,?,?,?)",f.external(),"SYN-"+UUID.randomUUID(),f.base().source(),f.b(),f.group().b());
        // Owner12/12: an independent progress row no longer adds a student to HB scope.
        var value=service.doc(f.round(),f.tag(),new int[]{0,20},null);
        assertThat(value.canUseData()).isTrue();assertThat(value.studentCount()).isEqualTo(1);
        assertThat(value.tuitionTotal()).isEqualTo("123.123456789");assertThat(value.errors()).isEmpty();
        assertThat(value.students()).noneMatch(s->s.studentId().equals(""+f.b()));
    });}
    @Test void progressChangesNeitherPeriodRevisionNorFundTuition(){fixture(f->{
        var before=service.doc(f.round(),f.tag(),new int[]{0,20},null);
        db().jdbc.update("INSERT dbo.tien_do_sinh_vien(he_thong_nguon_id,ma_dinh_danh_ben_ngoai,hoc_ky_id,sinh_vien_id,chuong_trinh_dao_tao_id) VALUES(?,?,?,?,?)",f.external(),"SYN-"+UUID.randomUUID(),f.base().source(),f.b(),f.group().b());
        var after=service.doc(f.round(),f.tag(),new int[]{0,20},null);
        assertThat(after.sourceRevision()).isEqualTo(before.sourceRevision());
        assertThat(after.studentCount()).isEqualTo(2);assertThat(after.notAssessedCount()).isEqualTo(1);
        assertThat(after.tuitionTotal()).isEqualTo(before.tuitionTotal());
        assertThat(after.students()).isEqualTo(before.students());
    });}
    @Test void nullAveragePaginationKeepsGlobalTuitionAndCounts(){fixture(f->{var value=service.doc(f.round(),f.tag(),new int[]{0,1},true);assertThat(value.students()).singleElement().satisfies(s->assertThat(s.studentId()).isEqualTo(""+f.b()));assertThat(value.totalElements()).isEqualTo(1);assertThat(value.studentCount()).isEqualTo(2);assertThat(value.tuitionTotal()).isEqualTo("323.423456789");});}
    @Test void sourceRevisionIsReadOnlyAndNotAStoredInputPointer(){fixture(f->{var before=counts();var first=service.doc(f.round(),f.tag(),new int[]{0,20},null);
        db().jdbc.update("UPDATE dbo.hoc_phi_sinh_vien_ky SET hoc_phi_da_nop=300 WHERE sinh_vien_id=? AND hoc_ky_id=?",f.b(),f.base().source());
        var next=service.doc(f.round(),f.tag(),new int[]{0,20},null);assertThat(next.sourceRevision()).isNotEqualTo(first.sourceRevision());assertThat(next.tuitionTotal()).isEqualTo("423.123456789");assertThat(counts()).isEqualTo(before);
        assertThat(db().jdbc.queryForObject("SELECT bo_du_lieu_hien_tai_id FROM dbo.kkht_dot_xet WHERE id=?",Long.class,f.round())).isNull();
    });}
    @Test void directProductionSnapshotWriterRejectsFreshIntentWithoutAnyInputRows(){fixture(f->{var before=counts();var retired=new SnapshotHocVuService(new SnapshotHocVuRepository(db().em,db().jdbc),db().context.getBean(DotXetRepository.class),db().context.getBean(QuyTacApDungAccess.class));
        assertThatThrownBy(()->retired.chup(f.round(),f.tag(),UUID.randomUUID(),f.base().actor())).hasMessage("INPUT_PREPARATION_RETIRED");assertThat(counts()).isEqualTo(before);
    });}
}

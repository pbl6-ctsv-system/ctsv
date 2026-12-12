package pbl6.ctsv.hocbong.kkht.dotxet;

import java.math.BigDecimal;
import java.sql.Connection;
import java.time.Clock;
import java.util.*;
import org.junit.jupiter.api.*;
import org.springframework.jdbc.datasource.DataSourceUtils;
import pbl6.ctsv.foundation.api.*;
import pbl6.ctsv.foundation.repository.*;
import pbl6.ctsv.foundation.sync.HocPhiNguonAdapter;
import pbl6.ctsv.hocbong.api.*;
import pbl6.ctsv.hocbong.kkht.dotxet.dto.DotXetFoundationDtos;
import pbl6.ctsv.hocbong.kkht.dotxet.validation.DauVaoDotXetValidator.*;
import pbl6.ctsv.hocbong.kkht.hocky.repository.HocKyRepository;
import pbl6.ctsv.hocbong.kkht.hocky.service.*;
import pbl6.ctsv.hocbong.kkht.phamvi.repository.PhamViRepository;
import pbl6.ctsv.hocbong.kkht.phamvi.validation.PhamViValidator;
import pbl6.ctsv.hocbong.nhatky.NhatKyHocBongWriter;
import static org.assertj.core.api.Assertions.*;

/** HSI real SQL/JPA/source/target. Every fixture is synthetic and rolled back. No upstream HTTP claim. */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class FoundationInputHsiSqlIT {
    final HocBongSqlFixture db=HocBongSqlFixture.periodSourceFixture();
    @BeforeAll void setup()throws Exception{db.setup();}
    @AfterAll void close(){db.close();}








    @Test void tuitionResolvesRawRecordCodeInsteadOfCoincidentNormalizedIdAndKeepsExactAmount(){db.fixture(f->{
        var fixture=tuitionFixture(f);var raw=db.json.createObjectNode().put("ID","901").put("MaHS","101").put("IDCode","8810").put("SoTien","12345678.1234567890");
        Connection connection=DataSourceUtils.getConnection(db.ds);
        try{long id=HocPhiNguonAdapter.dichDongBo().apply(connection,fixture[0],HocPhiNguonAdapter.chuanHoa(raw));
            var row=db.jdbc.queryForMap("SELECT sinh_vien_id,hoc_ky_id,hoc_phi_da_nop FROM dbo.hoc_phi_sinh_vien_ky WHERE id=?",id);
            assertThat(row.get("sinh_vien_id")).isEqualTo(fixture[1]);assertThat(row.get("hoc_ky_id")).isEqualTo(f.source());assertThat((BigDecimal)row.get("hoc_phi_da_nop")).isEqualByComparingTo("12345678.1234567890");
            assertThat(HocPhiNguonAdapter.dichDongBo().apply(connection,fixture[0],HocPhiNguonAdapter.chuanHoa(raw))).isEqualTo(id);
            db.jdbc.update("UPDATE dbo.sinh_vien SET ma_ho_so_nguon=N'00101' WHERE id=?",fixture[1]);raw.put("MaHS","00101");
            assertThat(HocPhiNguonAdapter.dichDongBo().apply(connection,fixture[0],HocPhiNguonAdapter.chuanHoa(raw))).isEqualTo(id);
            assertThat(db.jdbc.queryForObject("SELECT ma_ho_so_goc_nguon FROM dbo.hoc_phi_sinh_vien_ky WHERE id=?",String.class,id)).isEqualTo("00101");
            long duplicate=db.insert("INSERT dbo.sinh_vien(he_thong_nguon_id,ma_dinh_danh_ben_ngoai,ma_ho_so_nguon,mssv) OUTPUT INSERTED.id VALUES(?,N'303',N'00101',?)",fixture[0],"SYN-HSI-"+UUID.randomUUID());
            assertThatThrownBy(()->HocPhiNguonAdapter.dichDongBo().apply(connection,fixture[0],HocPhiNguonAdapter.chuanHoa(raw))).hasMessage("AMBIGUOUS_SOURCE_MAPPING");
            db.jdbc.update("UPDATE dbo.sinh_vien SET ma_ho_so_nguon=N'SYN-other' WHERE id=?",duplicate);
            raw.put("ID","902");assertThatThrownBy(()->HocPhiNguonAdapter.dichDongBo().apply(connection,fixture[0],HocPhiNguonAdapter.chuanHoa(raw))).isInstanceOf(java.sql.SQLException.class);
        }catch(java.sql.SQLException e){throw new IllegalStateException(e);}finally{DataSourceUtils.releaseConnection(connection,db.ds);}
    });}
    @Test void historicalCtdtDoesNotFollowCurrentStudentProgram(){db.fixture(f->{
        long a=db.jdbc.queryForObject("SELECT id FROM dbo.chuong_trinh_dao_tao WHERE hoc_ky_bat_dau_id=?",Long.class,f.source());
        long s=db.jdbc.queryForObject("SELECT id FROM dbo.sinh_vien WHERE chuong_trinh_hien_tai_id=?",Long.class,a);
        long b=db.insert("INSERT dbo.chuong_trinh_dao_tao(ma) OUTPUT INSERTED.id VALUES(?)","SYN-HSI-B-"+UUID.randomUUID());db.jdbc.update("UPDATE dbo.sinh_vien SET chuong_trinh_hien_tai_id=? WHERE id=?",b,s);
        db.jdbc.update("INSERT dbo.du_lieu_hoc_vu_dong_bo(sinh_vien_id,hoc_ky_id,chuong_trinh_dao_tao_id,diem_tb_hoc_bong,du_dieu_kien_tot_nghiep) VALUES(?,?,?,NULL,NULL)",s,f.source(),a);
        var source=new HocVuHocBongTheoKyRepository(db.jdbc,db.json);var data=source.doc(f.source(),List.of(a));
        assertThat(data.sinhVien()).extracting(HocVuHocBongTheoKySource.SinhVien::id).containsExactly(s);assertThat(data.hocVu().getFirst().hocVu().chuongTrinhId()).isEqualTo(a);assertThat(data.hocVu().getFirst().duDieuKienTotNghiep()).isNull();
        assertThat(source.doc(f.source(),List.of(b)).sinhVien()).isEmpty();
        db.jdbc.update("UPDATE dbo.du_lieu_hoc_vu_dong_bo SET du_dieu_kien_tot_nghiep=1 WHERE sinh_vien_id=? AND hoc_ky_id=?",s,f.source());
        assertThat(source.doc(f.source(),List.of(a)).hocVu().getFirst().duDieuKienTotNghiep()).isTrue();
        db.jdbc.update("UPDATE dbo.du_lieu_hoc_vu_dong_bo SET du_dieu_kien_tot_nghiep=0 WHERE sinh_vien_id=? AND hoc_ky_id=?",s,f.source());
        assertThat(source.doc(f.source(),List.of(a)).hocVu().getFirst().duDieuKienTotNghiep()).isFalse();
    });}
    long[] tuitionFixture(HocBongSqlFixture.Fixture f){
        String marker="SYN-HSI-"+UUID.randomUUID();long external=db.insert("INSERT dbo.he_thong_ngoai(ma) OUTPUT INSERTED.id VALUES(?)",marker);
        db.jdbc.update("UPDATE dbo.hoc_ky SET he_thong_nguon_id=?,ma_dinh_danh_ben_ngoai=N'777' WHERE id=?",external,f.source());
        long student=db.insert("INSERT dbo.sinh_vien(he_thong_nguon_id,ma_dinh_danh_ben_ngoai,ma_ho_so_nguon,mssv) OUTPUT INSERTED.id VALUES(?,N'202',N'101',?)",external,marker+"-right");
        db.insert("INSERT dbo.sinh_vien(he_thong_nguon_id,ma_dinh_danh_ben_ngoai,ma_ho_so_nguon,mssv) OUTPUT INSERTED.id VALUES(?,N'101',N'999',?)",external,marker+"-wrong");
        UUID epoch=UUID.randomUUID(),owner=UUID.randomUUID();for(String r:List.of("students","plans","tuition-payments"))db.jdbc.update("INSERT dbo.dong_bo_trang_thai(he_thong_nguon_id,tai_nguyen,the_he,chu_so_huu,source_epoch,ct_version) VALUES(?,?,1,?,?,1)",external,r,owner,epoch);
        db.jdbc.update("INSERT dbo.dong_bo_luot(id,he_thong_nguon_id,tai_nguyen,the_he,chu_so_huu,export_id,source_epoch,che_do,den_version,as_of,trang_thai) VALUES(?,?,N'tuition-payments',1,?,?,?,N'full',1,SYSUTCDATETIME(),N'RUNNING')",UUID.randomUUID(),external,owner,UUID.randomUUID(),epoch);
        return new long[]{external,student};
    }
    @Test void semesterMembershipNeedsAnAcademicProgramButRetainsAllRowsForSelectedStudents(){db.fixture(f->{
        long a=db.jdbc.queryForObject("SELECT id FROM dbo.chuong_trinh_dao_tao WHERE hoc_ky_bat_dau_id=?",Long.class,f.source());
        long s=db.jdbc.queryForObject("SELECT id FROM dbo.sinh_vien WHERE chuong_trinh_hien_tai_id=?",Long.class,a);
        db.jdbc.update("INSERT dbo.du_lieu_hoc_vu_dong_bo(sinh_vien_id,hoc_ky_id,chuong_trinh_dao_tao_id) VALUES(?,?,NULL)",s,f.source());
        var source=new HocVuHocBongTheoKyRepository(db.jdbc,db.json);
        assertThat(source.doc(f.source(),List.of(a)).sinhVien()).isEmpty();
        db.jdbc.update("INSERT dbo.du_lieu_hoc_vu_dong_bo(sinh_vien_id,hoc_ky_id,chuong_trinh_dao_tao_id) VALUES(?,?,?)",s,f.source(),a);
        var data=source.doc(f.source(),List.of(a));
        assertThat(data.sinhVien()).extracting(HocVuHocBongTheoKySource.SinhVien::id).containsExactly(s);
        assertThat(data.hocVu()).extracting(h->h.hocVu().chuongTrinhId()).containsExactlyInAnyOrder(null,a);
        assertThat(data.thanhVien()).extracting(HocVuHocBongTheoKySource.ThanhVien::chuongTrinhId).containsExactly(a);
        var first=source.docTrang(f.source(),List.of(a),0,1);
        assertThat(first.duLieu().sinhVien()).isEqualTo(data.sinhVien());
        assertThat(first.duLieu().hocVu()).isEqualTo(data.hocVu());
        assertThat(first.duLieu().thanhVien()).isEqualTo(data.thanhVien());
        assertThat(first.duLieu().phienDuLieu()).isNotEqualTo(data.phienDuLieu());
        assertThat(source.docTrang(f.source(),List.of(a),0,1).duLieu().phienDuLieu()).isEqualTo(first.duLieu().phienDuLieu());
        assertThat(source.doc(f.source(),List.of(a)).phienDuLieu()).isEqualTo(data.phienDuLieu());
        assertThat(source.docTrang(f.source(),List.of(a),s,1).duLieu().sinhVien()).isEmpty();
    });}
    @Test void missingStudentKeyIsReportedInsteadOfBecomingAnEmptySource(){db.fixture(f->{
        long a=db.jdbc.queryForObject("SELECT id FROM dbo.chuong_trinh_dao_tao WHERE hoc_ky_bat_dau_id=?",Long.class,f.source());
        db.jdbc.update("INSERT dbo.du_lieu_hoc_vu_dong_bo(hoc_ky_id,chuong_trinh_dao_tao_id) VALUES(?,?)",f.source(),a);
        assertThatThrownBy(()->new HocVuHocBongTheoKyRepository(db.jdbc,db.json).doc(f.source(),List.of(a))).hasMessage("SCOPE_SOURCE_UNAVAILABLE");
    });}
    @Test void historicalSourceSupportsTheApprovedTwoThousandProgramLimitWithoutSqlParameterOverflow(){db.fixture(f->{
        var ids=java.util.stream.LongStream.range(0,2000).map(i->Long.MAX_VALUE-i).boxed().toList();
        var result=new HocVuHocBongTheoKyRepository(db.jdbc,db.json).doc(f.source(),ids);
        assertThat(result.sinhVien()).isEmpty();
    });}

    long count(String table){return db.jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo."+table,Long.class);}
    @Test void duplicateAcademicRowsDoNotMultiplyCandidateStudents(){db.fixture(f->{
        long a=db.jdbc.queryForObject("SELECT id FROM dbo.chuong_trinh_dao_tao WHERE hoc_ky_bat_dau_id=?",Long.class,f.source());
        long s=db.jdbc.queryForObject("SELECT id FROM dbo.sinh_vien WHERE chuong_trinh_hien_tai_id=?",Long.class,a);
        for(int i=0;i<2;i++)db.jdbc.update("INSERT dbo.du_lieu_hoc_vu_dong_bo(sinh_vien_id,hoc_ky_id,chuong_trinh_dao_tao_id) VALUES(?,?,?)",s,f.source(),a);
        var source=new HocVuHocBongTheoKyRepository(db.jdbc,db.json);
        var data=source.doc(f.source(),List.of(a));
        assertThat(data.sinhVien()).extracting(HocVuHocBongTheoKySource.SinhVien::id).containsExactly(s);
        assertThat(data.hocVu()).hasSize(2);
        assertThat(new pbl6.ctsv.hocbong.kkht.hocvu.validation.DuLieuTheoKyValidator().kiemTra(data,false,false,"KHONG_LOC").loi())
            .contains(new pbl6.ctsv.hocbong.kkht.hocvu.validation.DuLieuTheoKyValidator.Loi(s,"academic","AMBIGUOUS_ACADEMIC"));
        var page=source.docTrang(f.source(),List.of(a),0,200);
        assertThat(page.sinhVienIds()).containsExactly(s);assertThat(page.duLieu().hocVu()).hasSize(2);
    });}
}

package pbl6.ctsv.foundation.api;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

/** Read-only Foundation projection. Authorized module caller owns the local transaction.
 * Does not evaluate eligibility, finalize data, or read future HB-owned enrichment tables.
 */
public interface HocVuHocBongSource {
    record NguonBanGhi(String bang,long id,Long heThongId,String khoaNguon,String hash,
            String phienAnhXa,OffsetDateTime capNhatNguon,OffsetDateTime dongBo,
            String trangThaiChuanHoa,String loiChuanHoa) {}
    record SinhVien(long id,String mssv,String hoTen,long chuongTrinhId,Long nganhQuocGiaId,
            String loaiChuongTrinh,NguonBanGhi nguon) {}
    record ChuongTrinh(long id,Long nganhQuocGiaId,String loaiChuongTrinh) {}
    record HocVu(long id,long sinhVienId,Long chuongTrinhId,BigDecimal diemTrungBinhHocBong,
            String diemRenLuyenNguon,Long dotDongBoId,NguonBanGhi nguon) {}
    record DiemHocPhan(long id,long sinhVienId,long hocPhanId,Long hocPhanTuongDuongId,
            String maHocPhan,String tenHocPhan,BigDecimal diemNguon,String hocLaiNguon,NguonBanGhi nguon) {}
    record DuLieu(long hocKyNguonId,String phienThanhVien,String phienDuLieu,
            List<ChuongTrinh> chuongTrinh,List<SinhVien> sinhVien,List<HocVu> hocVu,List<DiemHocPhan> diemHocPhan) {
        public DuLieu {chuongTrinh=List.copyOf(chuongTrinh);sinhVien=List.copyOf(sinhVien);hocVu=List.copyOf(hocVu);diemHocPhan=List.copyOf(diemHocPhan);}
    }
    DuLieu doc(long hocKyNguonId,List<Long> chuongTrinhIds);
}

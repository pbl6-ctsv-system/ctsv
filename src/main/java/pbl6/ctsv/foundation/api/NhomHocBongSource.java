package pbl6.ctsv.foundation.api;

import java.util.List;

/** Local metadata only. Caller owns the transaction; no students, grades, tuition or network. */
public interface NhomHocBongSource {
    record KhoaHoc(long id,String ma,String namTuyenSinh) {}
    record Nganh(long id,String ma,String ten,Long quocGiaId,String quocGiaMa,String quocGiaTen,
            Long khoaId,String khoaMa,String khoaTen,boolean duongDanHienDien) {}
    record ChuongTrinh(long id,Long nganhId,String ma,String ten,String loai,String namBatDau,
            Long kyBatDauId,String kyBatDauMa,boolean kyHienDien) {}
    record DanhMuc(String revision,String maHocKy,List<KhoaHoc> khoaHoc,List<Nganh> nganh,List<ChuongTrinh> chuongTrinh) {
        public DanhMuc {khoaHoc=List.copyOf(khoaHoc);nganh=List.copyOf(nganh);chuongTrinh=List.copyOf(chuongTrinh);}
    }
    DanhMuc doc(long hocKyId);
}

package pbl6.ctsv.foundation.api;

import java.math.BigDecimal;
import java.util.List;

/** Historical period source. Authorized caller owns the local transaction; no network or HB writes.
 * Missing/ambiguous facts are preserved for validation, never resolved using current enrolment. */
public interface HocVuHocBongTheoKySource {
    record ThanhVien(long id,long sinhVienId,long chuongTrinhId,HocVuHocBongSource.NguonBanGhi nguon){}
    record SinhVien(long id,String mssv,String hoTen,boolean hienDien,HocVuHocBongSource.NguonBanGhi nguon){}
    record HocVu(HocVuHocBongSource.HocVu hocVu,Boolean duDieuKienTotNghiep){}
    record HocPhi(long id,long sinhVienId,BigDecimal hocPhiDaNop,HocVuHocBongSource.NguonBanGhi nguon){}
    /** Facts already available in Foundation. Period membership comes only from academic CTDT.
     * The thanhVien slot is retained empty for compatibility; HB does not read progress records.
     * Upstream transport and completeness attestations are not part of this consumer contract. */
    record DuLieu(long hocKyId,String phienDuLieu,List<ThanhVien> thanhVien,List<SinhVien> sinhVien,
            List<HocVuHocBongSource.ChuongTrinh> chuongTrinh,List<HocVu> hocVu,List<HocPhi> hocPhi,
            List<HocVuHocBongSource.DiemHocPhan> diemHocPhan){
        public DuLieu{thanhVien=List.copyOf(thanhVien);sinhVien=List.copyOf(sinhVien);chuongTrinh=List.copyOf(chuongTrinh);
            hocVu=List.copyOf(hocVu);hocPhi=List.copyOf(hocPhi);diemHocPhan=List.copyOf(diemHocPhan);}
    }
    DuLieu doc(long hocKyId,List<Long> chuongTrinhIds);
    /** Bounded keyset read for accepted HB runs, in the caller transaction. No unbounded fallback.
     * Cursor is selected student ID, not an upstream ID or a current-enrolment record.
     * Page revision has its own namespace; the existing doc() revision remains unchanged.
     */
    record Trang(DuLieu duLieu,List<Long> sinhVienIds,Long nextAfterStudentId){
        public Trang{sinhVienIds=List.copyOf(sinhVienIds);}
    }
    default Trang docTrang(long hocKyId,List<Long> chuongTrinhIds,long afterStudentId,int limit){
        throw new UnsupportedOperationException("Bounded period source paging is unavailable");
    }
}

package pbl6.ctsv.foundation.api;

import java.math.BigDecimal;
import java.util.List;

/** Historical period source. Authorized caller owns the local transaction; no network or HB writes.
 * The legacy doc/page1/page2 methods use present academic records to establish period membership.
 * They do not infer membership from current enrolment. For selected students,
 * all current period facts are retained for validation, including ambiguous or missing values. */
public interface HocVuHocBongTheoKySource {
    record ThanhVien(long id,long sinhVienId,long chuongTrinhId,HocVuHocBongSource.NguonBanGhi nguon){}
    record SinhVien(long id,String mssv,String hoTen,boolean hienDien,HocVuHocBongSource.NguonBanGhi nguon){}
    record HocVu(HocVuHocBongSource.HocVu hocVu,Boolean duDieuKienTotNghiep){}
    record HocPhi(long id,long sinhVienId,BigDecimal hocPhiDaNop,HocVuHocBongSource.NguonBanGhi nguon,
                  @com.fasterxml.jackson.annotation.JsonIgnore BigDecimal hocPhi){
        /** Legacy callers do not supply or infer tuition due. */
        public HocPhi(long id,long student,BigDecimal paid,HocVuHocBongSource.NguonBanGhi source){this(id,student,paid,source,null);}
    }
    /** Facts already available in Foundation. Upstream transport and completeness attestations
     * are not part of the scholarship consumer contract. */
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
    /** HPTS page2: revision binds both tuition amounts; never falls back to page1. */
    default Trang docTrangHocPhiTach(long hocKyId,List<Long> chuongTrinhIds,long afterStudentId,int limit){
        throw new UnsupportedOperationException("Split tuition paging is unavailable");
    }
    /** Assessment page3: includes current-programme fallback for missing/invalid academic membership.
     * thanhVien contains one explicit routing programme per candidate, not a repaired academic value.
     * Legacy period/fund readers and their revisions remain unchanged. */
    default Trang docTrangCanhBao(long hocKyId,List<Long> chuongTrinhIds,long afterStudentId,int limit){
        throw new UnsupportedOperationException("Academic-warning paging is unavailable");
    }
}

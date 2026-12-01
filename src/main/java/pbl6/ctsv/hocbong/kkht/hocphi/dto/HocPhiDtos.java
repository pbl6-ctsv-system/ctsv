package pbl6.ctsv.hocbong.kkht.hocphi.dto;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

/** Internal canonical projections, independent of any spreadsheet or finance HTTP schema. */
public final class HocPhiDtos {
    private HocPhiDtos() {}
    public record SinhVien(long id,String mssv,long chuongTrinhId) {}
    public record NguCanh(long dotXetId,String roundEtag,long inputRevision,long hocKyHocBongId,
            long hocKyNguonId,String phienThanhVien,List<SinhVien> sinhVien) {
        public NguCanh {sinhVien=List.copyOf(sinhVien);}
    }
    public record YeuCau(long hocKyNguonId,List<SinhVien> sinhVien) {
        public YeuCau {sinhVien=List.copyOf(sinhVien);}
    }
    public record DongNguon(int dong,String maSinhVien,String maHocKy,BigDecimal hocPhiDaNop,String khoaNguon) {}
    public record LoNguon(String maNguon,String maProfile,String phienNguon,OffsetDateTime mocDuLieu,List<DongNguon> dong) {
        public LoNguon {dong=List.copyOf(dong);}
    }
    public enum LoiDoiChieu {
        MA_SINH_VIEN_TRONG, KHONG_NHAN_DIEN_SINH_VIEN, SINH_VIEN_NGOAI_PHAM_VI,
        MA_HOC_KY_TRONG, KHONG_NHAN_DIEN_HOC_KY, HOC_KY_KHAC_NGU_CANH, TRUNG_SINH_VIEN_HOC_KY
    }
    public record DongDoiChieu(DongNguon nguon,Long sinhVienId,Long hocKyNguonId,List<LoiDoiChieu> loi) {
        public DongDoiChieu {loi=List.copyOf(loi);}
    }
    /** Coverage/identity comparison only; never a declaration of readiness or monetary validity. */
    public record DoiChieu(NguCanh nguCanh,LoNguon loNguon,List<DongDoiChieu> dong,
            List<Long> sinhVienThieuHocPhi,String phienDoiChieu) {
        public DoiChieu {dong=List.copyOf(dong);sinhVienThieuHocPhi=List.copyOf(sinhVienThieuHocPhi);}
    }
}

package pbl6.ctsv.hocbong.kkht.snapshot.mapper;

import java.math.BigDecimal;
import pbl6.ctsv.hocbong.kkht.snapshot.dto.SnapshotHocVuDtos;
import pbl6.ctsv.hocbong.kkht.snapshot.entity.*;

public final class SnapshotHocVuMapper {
    private SnapshotHocVuMapper(){}
    public static SnapshotHocVuDtos.Header header(LanDongBoHocBong b){return new SnapshotHocVuDtos.Header(
        s(b.getId()),s(b.getDotXetId()),s(b.getHocKyId()),s(b.getHocKyNguonId()),s(b.getPhamViId()),s(b.getQuyTacId()),b.getInputRevision(),
        b.getPhienThanhVien(),b.getPhienNguon(),b.getPhienChuanBi(),b.getTrangThai(),b.getSoSinhVien(),b.getSoHocPhan(),b.getSoKhongXet(),b.getTaoLuc().toString(),b.getRoundEtag());}
    public static SnapshotHocVuDtos.SinhVien sinhVien(SnapshotSinhVien v){return new SnapshotHocVuDtos.SinhVien(s(v.getSinhVienId()),v.getMssv(),v.getHoTen(),s(v.getChuongTrinhId()),s(v.getNganhQuocGiaId()),d(v.getDiemTbHb()),d(v.getDrl()),v.getDuDieuKienTotNghiep(),v.getLoaiCtdt(),v.getLyDoKhongXet());}
    public static SnapshotHocVuDtos.HocPhan hocPhan(SnapshotHocPhan h){return new SnapshotHocVuDtos.HocPhan(s(h.getDiemNguonId()),s(h.getHocPhanId()),s(h.getHocPhanTuongDuongId()),h.getMaHp(),h.getTenHp(),d(h.getDiem()),h.getHocLaiNguon());}
    private static String s(Long value){return value==null?null:value.toString();}
    private static String d(BigDecimal value){return value==null?null:value.stripTrailingZeros().toPlainString();}
}

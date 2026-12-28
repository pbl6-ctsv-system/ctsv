package pbl6.ctsv.shcn.dotsinhhoat.dto;

import java.util.List;

public final class MauDtos {
    private MauDtos() {
    }

    public record Truong(String maTruong, String nhan, String kieuDuLieu, boolean batBuoc, String nguonDien,
            String maNguonHeThong) {
    }

    public record Muc(String maMuc, String tieuDe, int thuTuHienThi, String loaiMuc, boolean batBuoc,
            List<Truong> cauHinhTruong, boolean laMucHeThong) {
        public Muc {
            cauHinhTruong = List.copyOf(cauHinhTruong);
        }

        public Muc order(int value) {
            return new Muc(maMuc, tieuDe, value, loaiMuc, batBuoc, cauHinhTruong, laMucHeThong);
        }
    }

    public record Nguon(String ma, String nhan, String kieuDuLieu) {
    }

    public record DanhMuc(List<String> kieuDuLieu, List<Nguon> nguonHeThong, List<Muc> mucHeThong) {
        public DanhMuc {
            kieuDuLieu = List.copyOf(kieuDuLieu);
            nguonHeThong = List.copyOf(nguonHeThong);
            mucHeThong = List.copyOf(mucHeThong);
        }
    }

    public record HanhChinh(String maBieuMau, String tieuDe, String lanSinhHoat, String kinhGui,
            String canCuThongBao) {
        public HanhChinh forClassTemplate() {
            return new HanhChinh("BM_CNL_01", tieuDe, lanSinhHoat, kinhGui, canCuThongBao);
        }

        /** Administrative defaults from the supplied BM_CNL_01.docx; semester/class facts remain system fields. */
        public static HanhChinh defaults() {
            return new HanhChinh("BM_CNL_01", "BÁO CÁO TÌNH HÌNH SINH HOẠT LỚP SINH VIÊN", "",
                    "Ban Chủ nhiệm khoa; Phòng Công tác Sinh viên.", "");
        }
    }

    public record HanhChinhPatch(byte[] expectedVersion, String canCuThongBao) {
        public HanhChinhPatch {
            expectedVersion = expectedVersion.clone();
        }

        @Override
        public byte[] expectedVersion() {
            return expectedVersion.clone();
        }
    }

    public record Draft(String tenMau, List<Muc> muc,
            @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL) HanhChinh cauHinhHanhChinh) {
        public Draft {
            muc = List.copyOf(muc);
        }

        public Draft(String name, List<Muc> rows) {
            this(name, rows, null);
        }
    }

    public record Input(byte[] expectedVersion, String tenMau, List<Muc> muc,
            @com.fasterxml.jackson.annotation.JsonInclude(com.fasterxml.jackson.annotation.JsonInclude.Include.NON_NULL) HanhChinh cauHinhHanhChinh) {
        public Input {
            expectedVersion = expectedVersion.clone();
            muc = List.copyOf(muc);
        }

        public Input(byte[] version, String name, List<Muc> rows) {
            this(version, name, rows, null);
        }

        @Override
        public byte[] expectedVersion() {
            return expectedVersion.clone();
        }
    }

    public record MauDTO(String id, String dotId, String dotVersion, boolean daCoMau, boolean duocSua,
            String tenMau, String trangThai, List<Muc> muc, DanhMuc danhMuc, HanhChinh cauHinhHanhChinh) {
        public MauDTO {
            muc = List.copyOf(muc);
        }
    }
}

package pbl6.ctsv.shcn.bienbanlop.dto;

import com.fasterxml.jackson.databind.node.ObjectNode;
import java.time.LocalDate;
import java.util.*;
import pbl6.ctsv.shcn.dotsinhhoat.dto.MauDtos.*;
import pbl6.ctsv.shcn.shared.access.ShcnParticipantRolePort.StudentClassIdentity;
import pbl6.ctsv.shcn.xemlich.dto.XemLichDtos.Mode;

public final class BienBanLopDtos {
    private BienBanLopDtos() {
    }

    public static final String READ = "shcn.bienBanLop.read", PREPARE = "shcn.bienBanLop.prepare";

    public record Query(Long dotId, String maKhoa, String trangThai, Mode cheDo, int page, int size) {
        public int offset() {
            return Math.toIntExact((long) page * size);
        }
    }

    public record KienNghiInput(Long id, String noiDung) {
    }

    public record KienNghiDTO(String id, String noiDung) {
    }

    public record Input(byte[] version, Integer tongSoSv, Integer soSvCoMat, Integer soSvVangMat,
            ObjectNode noiDung, List<KienNghiInput> kienNghiSinhVien, List<KienNghiInput> kienNghiGvcn) {
        public Input {
            version = version == null ? null : version.clone();
            noiDung = noiDung.deepCopy();
            kienNghiSinhVien = List.copyOf(kienNghiSinhVien);
            kienNghiGvcn = List.copyOf(kienNghiGvcn);
        }

        @Override
        public byte[] version() {
            return version == null ? null : version.clone();
        }

        @Override
        public ObjectNode noiDung() {
            return noiDung.deepCopy();
        }
    }

    public record Template(String id, String tenMau, List<Muc> muc, HanhChinh cauHinhHanhChinh) {
        public Template {
            muc = List.copyOf(muc);
        }
    }

    /** Internal source projection, never returned directly. */
    public record Context(long lichHopId, long dotId, String trangThaiDot, String maHocKy, String maLop,
            String maKhoa, String maGiaoVien, ObjectNode facts) {
    }

    /** Visibility is a union of independently verified role scopes. */
    public record Scope(boolean school, Set<String> faculties, String teacher, Set<String> activeClasses,
            Map<String, StudentClassIdentity> presidents, boolean prepare) {
        public Scope {
            faculties = Set.copyOf(faculties);
            activeClasses = Set.copyOf(activeClasses);
            presidents = Map.copyOf(presidents);
        }

        public String kind(Context c) {
            if (teacher == null)
                return null;
            if (teacher.equals(c.maGiaoVien()))
                return activeClasses.contains(c.maLop()) ? "DANG_PHU_TRACH" : "LICH_SU_DA_PHU_TRACH";
            return activeClasses.contains(c.maLop()) ? "HO_SO_BAN_GIAO" : null;
        }

        public boolean president(Context c) {
            var s = presidents.get(c.maHocKy());
            return s != null && s.laLopTruong() && s.maLop().equals(c.maLop());
        }

        public boolean visible(Context c, Mode mode) {
            if (!"DA_PHAT_HANH".equals(c.trangThaiDot()))
                return false;
            String kind = kind(c);
            return mode == Mode.TAT_CA
                    ? school || faculties.contains(c.maKhoa()) || president(c) || kind != null
                    : mode.name().equals(kind);
        }
    }

    public record Item(String id, String lichHopId, String dotId, String trangThai, String version,
            String tenDot, String maLop, String tenLop, String maKhoa, String tenKhoa, String maGiaoVien,
            String tenGiaoVien,
            @com.fasterxml.jackson.annotation.JsonFormat(shape = com.fasterxml.jackson.annotation.JsonFormat.Shape.STRING) LocalDate ngayHop,
            boolean duocSua, String loaiHienThiGvcn, boolean cheDoBanGiao) {
    }

    public record Page(List<Item> items, int page, int size, long totalElements) {
        public Page {
            items = List.copyOf(items);
        }
    }

    public record DataPage(List<Long> ids, long total) {
        public DataPage {
            ids = List.copyOf(ids);
        }
    }

    public record Detail(String id, String lichHopId, String dotId, String maKhoa, String trangThai,
            String version, ObjectNode thongTinChot, Template mauBienBan, Integer tongSoSv, Integer soSvCoMat,
            Integer soSvVangMat, ObjectNode noiDung, List<KienNghiDTO> kienNghiSinhVien,
            List<KienNghiDTO> kienNghiGvcn, boolean duocSua, String loaiHienThiGvcn, boolean cheDoBanGiao) {
        public Detail {
            kienNghiSinhVien = List.copyOf(kienNghiSinhVien);
            kienNghiGvcn = List.copyOf(kienNghiGvcn);
        }
    }
}

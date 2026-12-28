package pbl6.ctsv.shcn.xemlich.dto;

import java.time.LocalDate;
import java.util.*;
import pbl6.ctsv.shcn.shared.access.ShcnParticipantRolePort.StudentClassIdentity;

public final class XemLichDtos {
    private XemLichDtos() {
    }

    public static final String READ_OWN = "shcn.lichHop.readOwn", MINUTES = "shcn.bienBanLop.read",
            SIGN = "shcn.bienBanLop.signGvcn", REPORTS = "shcn.baoCaoKhoa.read";

    public enum Mode {
        TAT_CA, DANG_PHU_TRACH, LICH_SU_DA_PHU_TRACH, HO_SO_BAN_GIAO
    }

    public record Query(String maHocKy, Long dotId, Mode cheDo, int page, int size) {
        public int offset() {
            return Math.toIntExact((long) page * size);
        }
    }

    public record Grants(Set<String> global, Set<String> faculty, boolean president, boolean managerMinutes,
            boolean lecturerRead, boolean lecturerSign, boolean presidentManage, boolean studentRead) {
        public Grants(Set<String> global, Set<String> faculty, boolean president, boolean managerMinutes) {
            this(global, faculty, president, managerMinutes,
                    (global.contains(MINUTES) || faculty.contains(MINUTES))
                            && (global.contains(READ_OWN) || faculty.contains(READ_OWN)),
                    global.contains(SIGN) || faculty.contains(SIGN),
                    president && global.contains("shcn.bienBanLop.prepare"), global.contains(READ_OWN));
        }

        public Grants {
            global = Set.copyOf(global);
            faculty = Set.copyOf(faculty);
        }

        public boolean has(String code) {
            return global.contains(code) || faculty.contains(code);
        }
    }

    public record Quyen(boolean xemLich, boolean bienBanLop, boolean baoCaoKhoa, boolean kienNghi,
            boolean dotSinhHoat, String vaiTro, boolean phanCongKhoa, boolean phanCongTongHop,
            boolean kyBaoCaoKhoa, boolean vaiTroDongSanSang) {
        public Quyen(boolean xemLich, boolean bienBanLop, boolean baoCaoKhoa, boolean kienNghi,
                boolean dotSinhHoat, String vaiTro, boolean phanCongKhoa, boolean phanCongTongHop,
                boolean kyBaoCaoKhoa) {
            this(xemLich, bienBanLop, baoCaoKhoa, kienNghi, dotSinhHoat, vaiTro, phanCongKhoa, phanCongTongHop,
                    kyBaoCaoKhoa, true);
        }

        public Quyen(boolean xemLich, boolean bienBanLop, boolean baoCaoKhoa, boolean kienNghi,
                boolean dotSinhHoat, String vaiTro) {
            this(xemLich, bienBanLop, baoCaoKhoa, kienNghi, dotSinhHoat, vaiTro, false, false, false);
        }
    }

    public record Item(String lichHopId, String dotId, String tenDot, String maHocKy, String tenHocKy,
            String namHoc, String trangThaiDot, String maLop, String tenLop, String maKhoa, String tenKhoa,
            String maGiaoVien, String tenGiaoVien, String hinhThuc,
            @com.fasterxml.jackson.annotation.JsonFormat(shape = com.fasterxml.jackson.annotation.JsonFormat.Shape.STRING) LocalDate ngayHop,
            Integer tietDau, Integer tietCuoi, String maPhong, String phongHienThi, String tenMauBienBan,
            boolean laLopTruong, String loaiHienThiGvcn, boolean cheDoBanGiao, boolean duocKyBienBan,
            String bienBanId, String trangThaiBienBan) {
    }

    public record Page(List<Item> items, int page, int size, long totalElements, String thongBao) {
        public Page {
            items = List.copyOf(items);
        }
    }

    /** Internal authorization evidence; never serialized to the client. */
    public record Scope(boolean student, String teacher, Set<String> activeClasses,
            Map<String, StudentClassIdentity> students, boolean canSign) {
        public Scope {
            activeClasses = Set.copyOf(activeClasses);
            students = Map.copyOf(students);
        }

        public String kind(String classroom, String pinned) {
            if (student)
                return null;
            if (Objects.equals(teacher, pinned))
                return activeClasses.contains(classroom) ? Mode.DANG_PHU_TRACH.name()
                        : Mode.LICH_SU_DA_PHU_TRACH.name();
            return activeClasses.contains(classroom) ? Mode.HO_SO_BAN_GIAO.name() : null;
        }

        public boolean visible(Stored row, Mode mode) {
            if (!"DA_PHAT_HANH".equals(row.state()))
                return false;
            if (student) {
                var s = students.get(row.semester());
                return mode == Mode.TAT_CA && s != null && s.maLop().equals(row.classroom());
            }
            String kind = kind(row.classroom(), row.teacher());
            return kind != null && (mode == Mode.TAT_CA || mode.name().equals(kind));
        }
    }

    public record Stored(long id, long dotId, String state, String title, String semester, String semesterName,
            String year, String template, Long minutesId, String minutesState, String signer, String classroom,
            String teacher) {
    }

    public record DataPage(List<Stored> rows, long total) {
        public DataPage {
            rows = List.copyOf(rows);
        }
    }
}

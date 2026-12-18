package pbl6.ctsv.drl.sync;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** Synthetic SIS data for DrlSourceTraceIT. All IDs are local to this test scenario. */
final class DrlTraceFixtures {
    private static final List<Integer> COMBINED = List.of(61, 122, 123, 124, 210, 211, 227);

    private DrlTraceFixtures() {}

    static Path prepare(Path temp) throws IOException {
        Path dir = Files.createDirectory(temp.resolve("trace"));
        writeCatalogs(dir);
        writePeople(dir);
        writeLoads(dir);
        writeAssignments(dir);
        return dir;
    }

    private static void writeCatalogs(Path dir) throws IOException {
        Files.writeString(dir.resolve("DanToc.csv"), "DanTocID,MaDanToc,TenDanToc\n1,DT1,Test\n");
        Files.writeString(dir.resolve("DiaPhuong.csv"), "DiaPhuongID,MaDP,TenDP\n1,DP1,Test\n");
        Files.writeString(dir.resolve("QuocTich.csv"), "QuocTichID,MaQuocTich,TenQuocTich\n1,QT1,Test\n");
        Files.writeString(dir.resolve("KeHoach.csv"), """
                ID,MaKH,TenKH,NamHoc
                1,2510,Term 1,2025
                2,2520,Term 2,2025
                3,2610,Term 3,2026
                """);
        Files.writeString(dir.resolve("KhoaHoc.csv"), "ID,MaKH,NamTuyenSinh\n1,K20,2020\n");
        Files.writeString(dir.resolve("NganhQG.csv"), "ID,MaNganhQG,TenNganhQG\n1,TEST,Test\n");
        Files.writeString(dir.resolve("Nganh.csv"), """
                ID,MaNganh,TenNganh,NganhQGID,LoaiCTDT
                7,TEST7,Engineering,1,KS
                8,TEST8,Undeclared,1,
                """);
        var units = new StringBuilder("ID,MaDV,TenDV,MaBP,thoi_diem_cap_nhat,dang_hoat_dong\n");
        for (int id : List.of(1, 2, 13, 18, 21)) {
            units.append(id + ",U" + id + ",Unit " + id + ",199,2026-01-01T00:00:00Z,")
                    .append(id == 13 || id == 18 ? 0 : 1).append('\n');
        }
        Files.writeString(dir.resolve("DonVi.csv"), units);
        var classes = new StringBuilder("ID,MaLop,TenLop,NganhID,KhoaQLID,KhoaHocID,HinhThuc,LopGhep\n");
        for (int id = 1; id <= 228; id++) {
            classes.append(id + ",C" + id + ",Class " + id + ",7," + (id <= 61 ? 1 : 2) + ",1,HT1,")
                    .append(COMBINED.contains(id) ? "1" : "").append('\n');
        }
        Files.writeString(dir.resolve("Lop.csv"), classes);
    }

    private static void writePeople(Path dir) throws IOException {
        var staff = new StringBuilder("ID,MaHS,HoTen,DonViID,MaChucVu,HuuTri,MaBP\n");
        for (int id = 1; id <= 223; id++) {
            int unit = switch (id) {
                case 207 -> 13;
                case 210 -> 18;
                case 211 -> 21;
                case 212, 223 -> 1;
                default -> id <= 31 ? 1 : 2;
            };
            String role = switch (id) {
                case 10 -> "CV1209";
                case 22 -> "CV1210";
                default -> "";
            };
            staff.append(id + ",CB" + id + ",Staff " + id + "," + unit + "," + role + ",")
                    .append(id == 212 ? "1" : "0").append(',').append(id == 223 ? "990" : unit).append('\n');
        }
        Files.writeString(dir.resolve("HoSoCanBo.csv"), staff);
        var students = new StringBuilder("ID,MaSV,HoTen,LopID,KhoaHocID,NganhID,NoiSinhID,DanTocID,QuocTichID\n");
        for (int id = 1; id <= 7354; id++) {
            String training = switch (id) {
                case 4, 5, 10 -> "2";
                case 79 -> "11";
                case 1786 -> "67";
                case 7338, 7339 -> "";
                case 7353, 7354 -> "212";
                default -> Integer.toString(1 + id % 60);
            };
            students.append(id + ",SV" + id + ",Student " + id + "," + training + ",")
                    .append(id == 7340 ? "" : "1").append(',').append(id == 1226 ? 8 : 7).append(",1,1,1\n");
        }
        Files.writeString(dir.resolve("HoSoSV.csv"), students);
    }

    private static void writeLoads(Path dir) throws IOException {
        var loads = new StringBuilder("ID,HoSoSVID,KeHoachID,HPDangKy\n");
        int row = 0;
        for (int student = 1; student <= 7354; student++) {
            // First semester: one gap inside the populated range, one early null for the class leader.
            if (student <= 5859 && student != 1226) {
                loads.append(++row + "," + student + ",1," + (student == 10 || student > 5647 ? "" : "12") + "\n");
            }
            if (student <= 5854) {
                loads.append(++row + "," + student + ",2," + (student > 5493 ? "" : "12") + "\n");
            }
            if (student <= 6906) {
                loads.append(++row + "," + student + ",3," + (student > 1681 ? "" : "12") + "\n");
            }
        }
        loads.append(++row + ",7347,2,0\n").append(++row + ",7350,2,5\n").append(++row + ",7350,2,7\n");
        Files.writeString(dir.resolve("HocVu.csv"), loads);
    }

    private static void writeAssignments(Path dir) throws IOException {
        Files.writeString(dir.resolve("PhanCongLop.csv"), """
                ID,LopID,KeHoachID,HoSoSVID,MaChucVu
                1,2,1,10,LT
                2,122,1,1786,LT
                3,11,1,79,LP
                4,2,2,4,LT
                5,2,2,5,LT
                6,212,2,7353,BT
                """);
        Files.writeString(dir.resolve("CVHT_GV.csv"), """
                ID,LopID,KeHoachID,HoSoCanBoID,HoSoGVCNID
                1,26,1,4,207
                2,62,1,4,
                3,91,1,117,211
                128,156,1,129,117
                """);
        var placements = new StringBuilder("ID,KeHoachID,HoSoSVID,LopRenLuyenID\n");
        int row = 0;
        for (int term = 1; term <= 3; term++) {
            int count = switch (term) { case 1 -> 111; case 2 -> 75; default -> 65; };
            for (int i = 0; i < count; i++) {
                placements.append(++row + "," + term + "," + (100 + i) + "," + COMBINED.get(i % COMBINED.size()) + "\n");
            }
            if (term == 2) {
                placements.append(++row + ",2,79,61\n");
                for (int student : List.of(7353, 7354)) {
                    placements.append(++row + ",2," + student + ",61\n").append(++row + ",2," + student + ",122\n");
                }
            } else {
                placements.append(++row + "," + term + ",1786,122\n");
            }
        }
        Files.writeString(dir.resolve("PhanLopRenLuyen.csv"), placements);
    }
}

package pbl6.ctsv.drl.fixture;

import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;

/** Synthetic SQL metadata only; no real storage or CA call is made by these tests. */
public final class DrlDossierFixture {
    public static final String HASH = "a".repeat(64);

    public record ClassData(long round, long facultyRound, long root, long first, long second, long meeting,
                            long spareStudent, long criterion, long term) {}
    public record Original(long link, long version, long document, Long file) {}

    private DrlDossierFixture() {}

    public static ClassData create(JdbcTemplate jdbc) {
        return create(jdbc, standardForm(jdbc), -24, 0);
    }

    /** Use in transactions that persist the fixture, matching the initial revision of a new round. */
    public static ClassData createWithRevision(JdbcTemplate jdbc) {
        ClassData data = create(jdbc);
        jdbc.update("INSERT dbo.RLDotPhienBanKetQua (DotID) VALUES (?)", data.round());
        return data;
    }

    public static ClassData createWithSixRatings(JdbcTemplate jdbc) {
        long form = DrlFormFixture.call(jdbc, null, """
                {"formCode":"%s","title":"Synthetic six levels","maxScore":"100","groups":[
                  {"displayOrder":1,"name":"Test","maxScore":"100","criteria":[
                    {"criterionCode":"SCORE","kind":"SCORING","displayOrder":1,"content":"Test score","maxScore":"100"}
                  ]}],"ratingThresholds":[{"minScore":"0","label":"Kém"},{"minScore":"35","label":"Yếu"},
                    {"minScore":"50","label":"Trung bình"},{"minScore":"65","label":"Khá"},
                    {"minScore":"80","label":"Tốt"},{"minScore":"90","label":"Xuất sắc"}]}
                """.formatted(DrlFormFixture.newCode())).id();
        var data = create(jdbc, form, -24, 0);
        jdbc.update("INSERT dbo.RLDotPhienBanKetQua (DotID) VALUES (?)", data.round());
        return data;
    }

    public static ClassData createWithLegacyCeiling(JdbcTemplate jdbc, String maximum) {
        return create(jdbc, DrlFormFixture.legacyFormWithCeiling(jdbc, maximum), -24, 0);
    }

    public static ClassData createDuringSelfAssessment(JdbcTemplate jdbc) {
        return create(jdbc, standardForm(jdbc), 4, 8);
    }

    private static long standardForm(JdbcTemplate jdbc) {
        return DrlFormFixture.call(jdbc, null, """
                {"formCode":"%s","title":"Synthetic DRL-02.1","maxScore":"100","groups":[
                  {"displayOrder":1,"name":"Test","maxScore":"100","criteria":[
                    {"criterionCode":"SCORE","kind":"SCORING","displayOrder":1,"content":"Test score","maxScore":"100"}
                  ]}
                ],"ratingThresholds":[{"minScore":"0","label":"Test"}]}
                """.formatted(DrlFormFixture.newCode())).id();
    }

    private static ClassData create(JdbcTemplate jdbc, long form, int selfDeadlineHours, int classStartHours) {
        String code = "D02-" + UUID.randomUUID();
        long term = insert(jdbc, "INSERT dbo.hoc_ky (ma) VALUES (?)", code);
        long faculty = insert(jdbc, "INSERT dbo.don_vi (ma) VALUES (?)", code);
        long classroom = insert(jdbc, "INSERT dbo.lop_sinh_hoat (ma, khoa_quan_ly_id) VALUES (?, ?)", code, faculty);
        long criterion = DrlFormFixture.criterionId(jdbc, form, 1, "SCORE");
        long round = insert(jdbc, """
                INSERT dbo.RLDot (MaDot, TenDot, HocKyID, BieuMauID, BatDauSV, KetThucSV,
                    BatDauLop, KetThucLop, BatDauKhoa, KetThucKhoa)
                SELECT ?, N'Synthetic DRL-02.1', ?, ?, DATEADD(day,-2,t), DATEADD(hour,?,t),
                    DATEADD(hour,?,t), DATEADD(day,1,t), t, DATEADD(day,2,t)
                FROM (VALUES (SYSDATETIMEOFFSET())) AS schedule(t)
                """, code, term, form, selfDeadlineHours, classStartHours);
        long facultyRound = insert(jdbc, "INSERT dbo.RLKhoaDot (DotID, KhoaID) VALUES (?, ?)", round, faculty);
        long root = insert(jdbc, "INSERT dbo.RLLopDot (KhoaDotID, LopID) VALUES (?, ?)", facultyRound, classroom);
        long firstStudent = student(jdbc, classroom);
        long secondStudent = student(jdbc, classroom);
        long spareStudent = student(jdbc, classroom);
        String ballot = "INSERT dbo.RLPhieu (LopDotID, SinhVienID, HocKyID, ThamDuHop) VALUES (?, ?, ?, ?)";
        long first = insert(jdbc, ballot, root, firstStudent, term, 1);
        long second = insert(jdbc, ballot, root, secondStudent, term, 0);
        long meeting = insert(jdbc, "INSERT dbo.RLHopLop (LopDotID, NoiDung) VALUES (?, N'Before completion')", root);
        return new ClassData(round, facultyRound, root, first, second, meeting, spareStudent, criterion, term);
    }

    public static long anotherRoot(JdbcTemplate jdbc, ClassData data) {
        long classroom = insert(jdbc, """
                INSERT dbo.lop_sinh_hoat (ma, khoa_quan_ly_id)
                SELECT ?, KhoaID FROM dbo.RLKhoaDot WHERE ID = ?
                """, "D02-" + UUID.randomUUID(), data.facultyRound());
        return insert(jdbc, "INSERT dbo.RLLopDot (KhoaDotID, LopID) VALUES (?, ?)", data.facultyRound(), classroom);
    }

    private static long student(JdbcTemplate jdbc, long classroom) {
        return insert(jdbc, "INSERT dbo.sinh_vien (mssv, lop_hien_tai_id) VALUES (?, ?)", "D02-" + UUID.randomUUID(), classroom);
    }

    public static Original original(JdbcTemplate jdbc, long root, int type) {
        return original(jdbc, root, type, null, true, HASH, true, "available");
    }

    public static Original original(JdbcTemplate jdbc, long root, int type, Long document,
                             boolean closed, String snapshotHash, boolean hasFile, String storageStatus) {
        long owner = document == null ? insert(jdbc, "INSERT dbo.van_ban (ma_van_ban) VALUES (NEWID())") : document;
        Long file = hasFile ? insert(jdbc, """
                INSERT dbo.tep_dinh_kem (ten_tep, kieu_noi_dung, trang_thai_luu_tru, sha256)
                VALUES (N'synthetic-drl.pdf', N'application/pdf', ?, ?)
                """, storageStatus, HASH) : null;
        long version = insert(jdbc, """
                INSERT dbo.phien_ban_van_ban (van_ban_id, so_phien_ban, tep_goc_id, sha256_tap_du_lieu, thoi_diem_chot)
                VALUES (?, ?, ?, ?, CASE WHEN ? = 1 THEN SYSDATETIMEOFFSET() END)
                """, owner, type, file, snapshotHash, closed ? 1 : 0);
        long link = insert(jdbc, """
                INSERT dbo.RLVanBanKy (LopDotID, LoaiVanBan, PhienBanVanBanID, LayoutVersion)
                VALUES (?, ?, ?, N'drl-dossier-1')
                """, root, type, version);
        return new Original(link, version, owner, file);
    }

    public static void pair(JdbcTemplate jdbc, long root) {
        original(jdbc, root, 1);
        original(jdbc, root, 2);
    }

    public static void closeClass(JdbcTemplate jdbc, long root) {
        jdbc.update("""
                UPDATE p SET TongDiemLopChot = CASE WHEN p.XacNhanSV = 1 THEN totals.Score ELSE 0 END,
                    NguonDiemLopChot = CASE WHEN p.XacNhanSV = 1 THEN N'LT_CHAM' ELSE N'KHONG_TU_DANH_GIA' END
                FROM dbo.RLPhieu AS p
                OUTER APPLY (SELECT SUM(s.DiemLop) FROM dbo.RLPhieuDiemCT AS s WHERE s.PhieuID = p.ID) AS totals(Score)
                WHERE p.LopDotID = ?
                """, root);
        jdbc.update("""
                INSERT dbo.nhat_ky_thao_tac (su_kien_id, hanh_dong, loai_doi_tuong, doi_tuong_id)
                VALUES (NEWID(), N'RL_CHOT_LOP', N'RLLopDot', CONVERT(nvarchar(128), ?))
                """, root);
        jdbc.update("UPDATE dbo.RLLopDot SET NgayChotLop = SYSDATETIMEOFFSET() WHERE ID = ?", root);
    }

    public static void complete(JdbcTemplate jdbc, long root) {
        jdbc.update("UPDATE dbo.RLLopDot SET NgayLapHoSo = SYSDATETIMEOFFSET() WHERE ID = ?", root);
    }

    public static long insert(JdbcTemplate jdbc, String sql, Object... args) {
        return jdbc.queryForObject("SET NOCOUNT ON; " + sql + "; SELECT CONVERT(bigint, SCOPE_IDENTITY())", Long.class, args);
    }
}

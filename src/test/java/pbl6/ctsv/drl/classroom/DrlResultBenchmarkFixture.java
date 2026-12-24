package pbl6.ctsv.drl.classroom;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import pbl6.ctsv.drl.fixture.DrlDossierFixture;
import pbl6.ctsv.drl.repository.dossier.DrlDossierRepository;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.UserIdentity;

import static pbl6.ctsv.drl.fixture.DrlDossierFixture.insert;

/** Synthetic SQL metadata, never a CA acceptance fixture. Only the guarded benchmark may commit these rows. */
final class DrlResultBenchmarkFixture {
    record Reader(long root, long ballot, UserIdentity actor) {}
    record School(long round, long term, List<Long> roots, List<Reader> readers) {}

    private DrlResultBenchmarkFixture() {}

    static School school(JdbcTemplate jdbc) {
        return school(jdbc, 400, 9, 20);
    }

    static School school(JdbcTemplate jdbc, int classCount, int facultyCount, int readerCount) {
        var data = DrlDossierFixture.createWithSixRatings(jdbc);
        var roots = new ArrayList<Long>();
        var readers = new ArrayList<Reader>();
        long[] faculties = new long[facultyCount];
        faculties[0] = data.facultyRound();
        for (int i = 1; i < faculties.length; i++) {
            long unit = insert(jdbc, "INSERT dbo.don_vi(ma) VALUES (?)", UUID.randomUUID().toString());
            faculties[i] = insert(jdbc, "INSERT dbo.RLKhoaDot(DotID,KhoaID) VALUES (?,?)", data.round(), unit);
        }
        for (int index = 0; index < classCount; index++) {
            long root = index == 0 ? data.root() : classroom(jdbc, faculties[index % faculties.length]);
            roots.add(root);
            int count = index < readerCount ? 50 : 35;
            jdbc.update("""
                    WITH numbers AS (
                        SELECT TOP (?) ROW_NUMBER() OVER (ORDER BY object_id) AS n FROM sys.all_objects
                    )
                    INSERT dbo.sinh_vien(mssv,lop_hien_tai_id)
                    SELECT CONVERT(nvarchar(36),NEWID()),l.LopID FROM numbers CROSS JOIN dbo.RLLopDot l WHERE l.ID=?
                    """, index == 0 ? count - 2 : count, root);
            jdbc.update("""
                    INSERT dbo.RLPhieu(LopDotID,SinhVienID,HocKyID,ThamDuHop)
                    SELECT l.ID,s.id,?,1 FROM dbo.RLLopDot l JOIN dbo.sinh_vien s ON s.lop_hien_tai_id=l.LopID
                    WHERE l.ID=? AND NOT EXISTS (SELECT 1 FROM dbo.RLPhieu p WHERE p.LopDotID=l.ID AND p.SinhVienID=s.id)
                      AND s.id<>?
                    """, data.term(), root, data.spareStudent());
            if (index != 0) {
                jdbc.update("INSERT dbo.RLHopLop(LopDotID,NoiDung) VALUES (?,N'Synthetic benchmark')", root);
            }
            if (index < readerCount) {
                long actor = insert(jdbc, "INSERT dbo.nguoi_dung(ho_ten) VALUES (N'Synthetic reader')");
                var reader = jdbc.queryForObject("""
                        SELECT TOP (1) ID,SinhVienID FROM dbo.RLPhieu WHERE LopDotID=? ORDER BY ID
                        """, (rs, n) -> new Reader(root, rs.getLong(1), new UserIdentity(actor, rs.getLong(2), null)), root);
                jdbc.update("UPDATE dbo.RLLopDot SET LopTruongID=? WHERE ID=?", reader.actor().studentId(), root);
                readers.add(reader);
            }
        }
        jdbc.update("UPDATE dbo.RLDot SET TrangThai=1 WHERE ID=?", data.round());
        return new School(data.round(), data.term(), roots, readers);
    }

    private static long classroom(JdbcTemplate jdbc, long faculty) {
        long classroom = insert(jdbc, """
                INSERT dbo.lop_sinh_hoat(ma,khoa_quan_ly_id) SELECT ?,KhoaID FROM dbo.RLKhoaDot WHERE ID=?
                """, UUID.randomUUID().toString(), faculty);
        return insert(jdbc, "INSERT dbo.RLLopDot(KhoaDotID,LopID) VALUES (?,?)", faculty, classroom);
    }

    // Only the metadata consumed by ManagedDocuments.describe is simulated. No CA or file I/O is timed.
    private static void signedDocument(JdbcTemplate jdbc, long root, int kind, String type) {
        long document = insert(jdbc, """
                INSERT dbo.van_ban(ma_van_ban,ma_phan_he,loai_van_ban) VALUES(NEWID(),'DRL',?)
                """, type);
        var original = DrlDossierFixture.original(jdbc, root, kind, document, true,
                DrlDossierFixture.HASH, true, "available");
        long request = insert(jdbc, """
                INSERT dbo.yeu_cau_ky(ma_yeu_cau,phien_ban_van_ban_id,trang_thai,phien_ban_adapter)
                VALUES(NEWID(),?,'signed',?)
                """, original.version(), DrlDossierRepository.SIGNING_ADAPTER);
        jdbc.update("""
                INSERT dbo.buoc_ky(yeu_cau_ky_id,thu_tu_ky,vai_tro_nguoi_ky,trang_thai,
                    so_trang,toa_do_x,toa_do_y,chieu_rong,chieu_cao)
                SELECT ?,position,role_name,'signed',1,20+150*(position-1),50,120,60
                FROM (VALUES (1,'gvcn'),(2,'lop_truong'),(3,'khoa')) roles(position,role_name)
                WHERE position<=?
                """, request, kind == 1 ? 2 : 3);
    }

    static void preparePublication(JdbcTemplate jdbc, School school) {
        for (long root : school.roots()) {
            DrlDossierFixture.closeClass(jdbc, root);
            signedDocument(jdbc, root, 1, "BIEN_BAN");
            signedDocument(jdbc, root, 2, "BANG_TONG_HOP");
            DrlDossierFixture.complete(jdbc, root);
        }
        jdbc.update("""
                UPDATE l SET XacNhanGVCN=1,NgayXNGVCN=stamp.t,NgayGuiKhoa=stamp.t,NgayKhoaKy=stamp.t,
                    NgayXNCTSV=stamp.t,NguoiXNCTSVID=?
                FROM dbo.RLLopDot l JOIN dbo.RLKhoaDot k ON k.ID=l.KhoaDotID
                CROSS JOIN (VALUES(TODATETIMEOFFSET(SYSUTCDATETIME(), '+00:00'))) stamp(t) WHERE k.DotID=?
                """, school.readers().getFirst().actor().userId(), school.round());
        jdbc.update("UPDATE dbo.RLKhoaDot SET NgayGuiCTSV=TODATETIMEOFFSET(SYSUTCDATETIME(), '+00:00') WHERE DotID=?",
                school.round());
    }
}

package pbl6.ctsv.drl.roster;

import java.util.List;

import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.AUDIT;
import static pbl6.ctsv.drl.fixture.DrlManagementWebFixture.jdbc;

/** Shared SQL state assertions for roster API and concurrency integration tests. */
final class DrlRosterTestSupport {
    private DrlRosterTestSupport() {}

    record Counts(int faculties, int classes, int ballots, int receipts, int audits) {
        static final Counts EMPTY = new Counts(0, 0, 0, 0, 0);
    }

    static List<Long> ballotStudents(long round) {
        return jdbc.queryForList("""
                SELECT p.SinhVienID FROM dbo.RLPhieu p JOIN dbo.RLLopDot l ON l.ID=p.LopDotID
                JOIN dbo.RLKhoaDot k ON k.ID=l.KhoaDotID WHERE k.DotID=? ORDER BY p.ID
                """, Long.class, round);
    }

    static List<Long> ballotClasses(long round) {
        return jdbc.queryForList("""
                SELECT l.LopID FROM dbo.RLPhieu p JOIN dbo.RLLopDot l ON l.ID=p.LopDotID
                JOIN dbo.RLKhoaDot k ON k.ID=l.KhoaDotID WHERE k.DotID=? ORDER BY p.ID
                """, Long.class, round);
    }

    static Counts counts(long round) {
        return jdbc.queryForObject("""
                SELECT (SELECT COUNT(*) FROM dbo.RLKhoaDot WHERE DotID=?),
                       (SELECT COUNT(*) FROM dbo.RLLopDot l JOIN dbo.RLKhoaDot k ON k.ID=l.KhoaDotID WHERE k.DotID=?),
                       (SELECT COUNT(*) FROM dbo.RLPhieu p JOIN dbo.RLLopDot l ON l.ID=p.LopDotID
                        JOIN dbo.RLKhoaDot k ON k.ID=l.KhoaDotID WHERE k.DotID=?),
                       (SELECT COUNT(*) FROM dbo.RLDanhSachXetBienNhan WHERE DotID=?),
                       (SELECT COUNT(*) FROM dbo.nhat_ky_thao_tac WHERE hanh_dong=? AND doi_tuong_id=?)
                """, (row, ordinal) -> new Counts(row.getInt(1), row.getInt(2), row.getInt(3), row.getInt(4), row.getInt(5)),
                round, round, round, round, AUDIT, Long.toString(round));
    }
}

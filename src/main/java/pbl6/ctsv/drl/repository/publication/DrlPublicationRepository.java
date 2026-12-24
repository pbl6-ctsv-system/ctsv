package pbl6.ctsv.drl.repository.publication;

import java.util.Map;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import pbl6.ctsv.drl.exception.DrlProblem;
import pbl6.ctsv.shared.audit.AuditWriter;

public final class DrlPublicationRepository {
    public record State(boolean published, Long revision, long classes, long sent, long signed, long confirmed,
                        long faculties, long completed, long ballots, long valid) {
        public boolean ready() {
            return !published && revision != null && classes > 0 && faculties > 0 && ballots > 0
                    && sent == classes && signed == classes && confirmed == classes
                    && completed == faculties && valid == ballots;
        }
    }

    private final JdbcTemplate jdbc;
    private final AuditWriter audit = new AuditWriter();

    public DrlPublicationRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public void lock(long round) {
        if (jdbc.queryForList("SELECT ID FROM dbo.RLDot WITH(XLOCK,HOLDLOCK,INDEX(PK_RLDot)) WHERE ID=?",
                Long.class, round).isEmpty()) {
            throw DrlProblem.notFound();
        }
    }

    public State state(long round) {
        return jdbc.query("""
                SELECT d.TrangThai,v.PhienBanKetQua,c.*,f.*,p.*
                FROM dbo.RLDot d
                LEFT JOIN dbo.RLDotPhienBanKetQua v ON v.DotID=d.ID
                CROSS APPLY (
                    SELECT COUNT_BIG(*) AS Classes,COUNT_BIG(l.NgayGuiKhoa) AS Sent,
                        COUNT_BIG(l.NgayKhoaKy) AS SignedCount,COUNT_BIG(l.NgayXNCTSV) AS Confirmed
                    FROM dbo.RLLopDot l JOIN dbo.RLKhoaDot k ON k.ID=l.KhoaDotID WHERE k.DotID=d.ID
                ) c
                CROSS APPLY (
                    SELECT COUNT_BIG(*) AS Faculties,COUNT_BIG(k.NgayGuiCTSV) AS Completed
                    FROM dbo.RLKhoaDot k WHERE k.DotID=d.ID
                ) f
                CROSS APPLY (
                    SELECT COUNT_BIG(*) AS Ballots,COUNT_BIG(CASE WHEN r.TongDiemLopChot IS NOT NULL
                        AND r.DiemCuoi IS NOT NULL AND r.XepLoai IS NOT NULL THEN 1 END) AS ValidResults
                    FROM dbo.RLKetQuaSV r WHERE r.DotID=d.ID
                ) p
                WHERE d.ID=? AND d.TrangThai IN (1,2)
                """, (rs, i) -> new State(rs.getInt("TrangThai") == 2, rs.getObject("PhienBanKetQua", Long.class),
                rs.getLong("Classes"), rs.getLong("Sent"), rs.getLong("SignedCount"), rs.getLong("Confirmed"),
                rs.getLong("Faculties"), rs.getLong("Completed"), rs.getLong("Ballots"), rs.getLong("ValidResults")),
                round).stream().findFirst().orElseThrow(DrlProblem::notFound);
    }

    public void publish(long round, long actor, long revision) {
        int changed = jdbc.update("""
                UPDATE dbo.RLDot SET TrangThai=2,PhienBanKetQuaCongBo=? WHERE ID=? AND TrangThai=1
                """, revision, round);
        if (changed != 1) {
            throw DrlProblem.conflict("DRL_ROUND_CHANGE_FORBIDDEN", "Đợt không còn mở.");
        }
        jdbc.execute((ConnectionCallback<Void>) connection -> {
            audit.append(connection, actor, null, null, "RL_CONG_BO", "RLDot", Long.toString(round),
                    "Published round results", Map.of("resultRevision", Long.toString(revision)));
            return null;
        });
    }
}

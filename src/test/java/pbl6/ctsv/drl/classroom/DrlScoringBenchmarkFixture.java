package pbl6.ctsv.drl.classroom;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.drl.fixture.DrlDossierFixture;
import pbl6.ctsv.drl.fixture.DrlFormFixture;
import pbl6.ctsv.drl.service.scoring.DrlScoring.CellInput;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.UserIdentity;

/** Self-contained committed rows for the opt-in scoring benchmark. Restored by its wrapper. */
final class DrlScoringBenchmarkFixture {
    record Ballot(long id, long student, long actor, long classRound, UserIdentity leader) {
        UserIdentity owner() {
            return new UserIdentity(actor, student, null);
        }
    }

    record Data(long round, List<Long> criteria, List<Ballot> drafts, List<Ballot> direct,
                List<Ballot> duplicateConfirmations, List<Ballot> unconfirmed,
                List<Ballot> classLeaders) {
        List<Ballot> scored() {
            var result = new ArrayList<>(drafts);
            result.addAll(direct);
            result.addAll(duplicateConfirmations);
            return List.copyOf(result);
        }

        List<CellInput> scores(String value) {
            return criteria.stream().map(id -> new CellInput(Long.toString(id), value)).toList();
        }
    }

    private DrlScoringBenchmarkFixture() {}

    static long form(JdbcTemplate jdbc) {
        String code = "B109-F-" + UUID.randomUUID();
        StringBuilder groups = new StringBuilder();
        int number = 0;
        int[] lengths = {4, 4, 3, 3, 2};
        for (int group = 0; group < lengths.length; group++) {
            if (group > 0) {
                groups.append(',');
            }
            groups.append("{\"displayOrder\":").append(group + 1)
                    .append(",\"name\":\"Synthetic scoring group\",\"maxScore\":\"20\",\"criteria\":[");
            for (int criterion = 0; criterion < lengths[group]; criterion++) {
                if (criterion > 0) {
                    groups.append(',');
                }
                groups.append("{\"criterionCode\":\"S").append(++number)
                        .append("\",\"kind\":\"SCORING\",\"displayOrder\":").append(criterion + 1)
                        .append(",\"content\":\"Synthetic benchmark criterion\",\"maxScore\":\"5\"}");
            }
            groups.append("]}");
        }
        return DrlFormFixture.call(jdbc, null, """
                {"formCode":"%s","title":"Synthetic DRL-109 scoring benchmark","maxScore":"100",
                 "groups":[%s],"ratingThresholds":[{"minScore":"0","label":"Synthetic"}]}
                """.formatted(code, groups)).id();
    }

    static Data create(JdbcTemplate jdbc, TransactionTemplate transaction, long form, int samples,
                       boolean sameClass) {
        return transaction.execute(status -> {
            String code = "B109-" + UUID.randomUUID();
            long term = insert(jdbc, "INSERT dbo.hoc_ky(ma) VALUES (?)", code);
            long faculty = insert(jdbc, "INSERT dbo.don_vi(ma) VALUES (?)", code);
            long round = insert(jdbc, """
                    INSERT dbo.RLDot(MaDot,TenDot,HocKyID,BieuMauID,BatDauSV,KetThucSV,BatDauLop,KetThucLop)
                    SELECT ?,N'Synthetic DRL-109 benchmark',?,?,DATEADD(day,-1,t),DATEADD(hour,2,t),
                           DATEADD(hour,3,t),DATEADD(day,1,t)
                    FROM (VALUES(SYSDATETIMEOFFSET())) schedule(t)
                    """, code, term, form);
            long facultyRound = insert(jdbc, "INSERT dbo.RLKhoaDot(DotID,KhoaID) VALUES (?,?)", round, faculty);
            var drafts = new ArrayList<Ballot>();
            var direct = new ArrayList<Ballot>();
            var duplicates = new ArrayList<Ballot>();
            var unconfirmed = new ArrayList<Ballot>();
            var leaders = new ArrayList<Ballot>();
            int classCount = sameClass ? 1 : samples;
            for (int index = 0; index < classCount; index++) {
                long classroom = insert(jdbc, "INSERT dbo.lop_sinh_hoat(ma,khoa_quan_ly_id) VALUES (?,?)",
                        code + "-" + index, faculty);
                long root = insert(jdbc, "INSERT dbo.RLLopDot(KhoaDotID,LopID) VALUES (?,?)", facultyRound, classroom);
                int perClass = sameClass ? samples : 1;
                UserIdentity leader = null;
                for (int studentIndex = 0; studentIndex < perClass; studentIndex++) {
                    Ballot draft = ballot(jdbc, code, classroom, root, term, leader);
                    if (leader == null) {
                        leader = draft.owner();
                        jdbc.update("UPDATE dbo.RLLopDot SET LopTruongID=? WHERE ID=?", leader.studentId(), root);
                        draft = new Ballot(draft.id(), draft.student(), draft.actor(), root, leader);
                        leaders.add(draft);
                    }
                    drafts.add(draft);
                    direct.add(ballot(jdbc, code, classroom, root, term, leader));
                    duplicates.add(ballot(jdbc, code, classroom, root, term, leader));
                }
                unconfirmed.add(ballot(jdbc, code, classroom, root, term, leader));
            }
            jdbc.update("UPDATE dbo.RLDot SET TrangThai=1 WHERE ID=?", round);
            var criteria = jdbc.queryForList("""
                    SELECT c.ID FROM dbo.RLBieuMauCT c JOIN dbo.RLNhomTieuChi n ON n.ID=c.NhomTieuChiID
                    WHERE n.BieuMauID=? AND c.LoaiDong=0 ORDER BY n.ThuTu,c.ThuTu
                    """, Long.class, form);
            return new Data(round, List.copyOf(criteria), List.copyOf(drafts), List.copyOf(direct),
                    List.copyOf(duplicates), List.copyOf(unconfirmed), List.copyOf(leaders));
        });
    }

    static void enterClassWindow(JdbcTemplate jdbc, long round) {
        jdbc.update("""
                UPDATE dbo.RLDot SET KetThucSV=DATEADD(hour,-2,SYSDATETIMEOFFSET()),
                       BatDauLop=DATEADD(hour,-1,SYSDATETIMEOFFSET()) WHERE ID=?
                """, round);
    }

    private static Ballot ballot(JdbcTemplate jdbc, String prefix, long classroom, long root, long term,
                                 UserIdentity leader) {
        String suffix = UUID.randomUUID().toString();
        long actor = insert(jdbc, "INSERT dbo.nguoi_dung(ho_ten) VALUES (?)", "Synthetic " + suffix);
        long student = insert(jdbc, "INSERT dbo.sinh_vien(mssv,lop_hien_tai_id) VALUES (?,?)", "B109-" + suffix, classroom);
        long ballot = insert(jdbc, "INSERT dbo.RLPhieu(LopDotID,SinhVienID,HocKyID) VALUES (?,?,?)", root, student, term);
        return new Ballot(ballot, student, actor, root, leader);
    }

    private static long insert(JdbcTemplate jdbc, String sql, Object... values) {
        return DrlDossierFixture.insert(jdbc, sql, values);
    }
}

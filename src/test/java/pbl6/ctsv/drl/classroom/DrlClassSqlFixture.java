package pbl6.ctsv.drl.classroom;

import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.drl.fixture.DrlFormFixture;
import pbl6.ctsv.drl.service.scoring.DrlScoring.CellInput;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.UserIdentity;

import static pbl6.ctsv.drl.fixture.DrlDossierFixture.insert;

/** Each test owns committed synthetic rows. Nothing is reset, deleted or shared with another case. */
final class DrlClassSqlFixture {
    record Data(long actor, long advisorActor, long leader, long student, long untouchedStudent, long advisor,
                long form, long round, long facultyRound, long classRound, long otherClassRound,
                long ballot, long studentBallot, long untouchedBallot, long otherBallot,
                long firstCriterion, long secondCriterion, long guidance) {
        UserIdentity leaderIdentity() {
            return new UserIdentity(actor, leader, null);
        }

        UserIdentity advisorIdentity() {
            return new UserIdentity(advisorActor, null, advisor);
        }

        UserIdentity bothIdentity() {
            return new UserIdentity(actor, leader, advisor);
        }

        UserIdentity studentIdentity() {
            return new UserIdentity(actor, student, null);
        }

        List<CellInput> scores(String first, String second) {
            return List.of(new CellInput(Long.toString(firstCriterion), first),
                    new CellInput(Long.toString(secondCriterion), second));
        }
    }

    private DrlClassSqlFixture() {}

    static Data create(JdbcTemplate jdbc, TransactionTemplate transaction, boolean classStarted) {
        return create(jdbc, transaction, classStarted, null);
    }

    static Data create(JdbcTemplate jdbc, TransactionTemplate transaction, boolean classStarted, Long existingForm) {
        return create(jdbc, transaction, classStarted, existingForm, false);
    }

    static Data create(JdbcTemplate jdbc, TransactionTemplate transaction, boolean classStarted, Long existingForm, boolean classExpired) {
        return create(jdbc, transaction, classStarted, existingForm, classExpired, true);
    }

    static Data createDraft(JdbcTemplate jdbc, TransactionTemplate transaction) {
        return create(jdbc, transaction, true, null, false, false);
    }

    private static Data create(JdbcTemplate jdbc, TransactionTemplate transaction, boolean classStarted,
                               Long existingForm, boolean classExpired, boolean openRound) {
        return transaction.execute(tx -> {
            String code = "D109-" + UUID.randomUUID();
            long form = existingForm == null ? DrlFormFixture.call(jdbc, null, """
                    {"formCode":"%s","title":"Synthetic DRL-109","maxScore":"100","groups":[
                      {"displayOrder":1,"name":"Nhóm chấm lớp","maxScore":"100","criteria":[
                        {"criterionCode":"A","kind":"SCORING","displayOrder":1,"content":"Tiêu chí A","maxScore":"100"},
                        {"criterionCode":"B","kind":"SCORING","displayOrder":2,"content":"Tiêu chí B","maxScore":"100"},
                        {"criterionCode":"NOTE","kind":"GUIDANCE","displayOrder":3,"content":"Hướng dẫn","maxScore":null,"parentCriterionCode":"A"}
                      ]}
                    ],"ratingThresholds":[{"minScore":"0","label":"Kiểm thử"}]}
                    """.formatted(code)).id() : existingForm;
            long term = insert(jdbc, "INSERT dbo.hoc_ky(ma) VALUES (?)", code);
            long faculty = insert(jdbc, "INSERT dbo.don_vi(ma) VALUES (?)", code);
            long classroom = insert(jdbc, "INSERT dbo.lop_sinh_hoat(ma,khoa_quan_ly_id) VALUES (?,?)", code + "-A", faculty);
            long otherClassroom = insert(jdbc, "INSERT dbo.lop_sinh_hoat(ma,khoa_quan_ly_id) VALUES (?,?)", code + "-B", faculty);
            long leader = insert(jdbc, "INSERT dbo.sinh_vien(mssv,lop_hien_tai_id) VALUES (?,?)", "001-" + code, classroom);
            long student = insert(jdbc, "INSERT dbo.sinh_vien(mssv,lop_hien_tai_id) VALUES (?,?)", "002-" + code, classroom);
            long untouchedStudent = insert(jdbc, "INSERT dbo.sinh_vien(mssv,lop_hien_tai_id) VALUES (?,?)", "003-" + code, classroom);
            long otherStudent = insert(jdbc, "INSERT dbo.sinh_vien(mssv,lop_hien_tai_id) VALUES (?,?)", "004-" + code, otherClassroom);
            long actor = insert(jdbc, "INSERT dbo.nguoi_dung(ho_ten) VALUES (?)", code + "-leader");
            long advisorActor = insert(jdbc, "INSERT dbo.nguoi_dung(ho_ten) VALUES (?)", code + "-advisor");
            long advisor = insert(jdbc, "INSERT dbo.can_bo(ma_cb) VALUES (?)", code);
            long round = insert(jdbc, """
                    INSERT dbo.RLDot(MaDot,TenDot,HocKyID,BieuMauID,BatDauSV,KetThucSV,BatDauLop,KetThucLop)
                    SELECT ?,N'Synthetic DRL-109',?,?,DATEADD(day,-2,t),DATEADD(hour,?,t),DATEADD(hour,?,t),DATEADD(second,?,t)
                    FROM (VALUES(SYSDATETIMEOFFSET())) AS schedule(t)
                    """, code, term, form, classStarted ? -2 : 2, classStarted ? -1 : 3, classExpired ? -1 : 86400);
            long facultyRound = insert(jdbc, "INSERT dbo.RLKhoaDot(DotID,KhoaID) VALUES (?,?)", round, faculty);
            long classRound = insert(jdbc, "INSERT dbo.RLLopDot(KhoaDotID,LopID,LopTruongID,GVCNID) VALUES (?,?,?,?)",
                    facultyRound, classroom, leader, advisor);
            long otherClassRound = insert(jdbc, "INSERT dbo.RLLopDot(KhoaDotID,LopID,LopTruongID) VALUES (?,?,?)",
                    facultyRound, otherClassroom, otherStudent);
            long ballot = insert(jdbc, "INSERT dbo.RLPhieu(LopDotID,SinhVienID,HocKyID) VALUES (?,?,?)", classRound, leader, term);
            long studentBallot = insert(jdbc, "INSERT dbo.RLPhieu(LopDotID,SinhVienID,HocKyID) VALUES (?,?,?)", classRound, student, term);
            long untouchedBallot = insert(jdbc, "INSERT dbo.RLPhieu(LopDotID,SinhVienID,HocKyID) VALUES (?,?,?)", classRound, untouchedStudent, term);
            long otherBallot = insert(jdbc, "INSERT dbo.RLPhieu(LopDotID,SinhVienID,HocKyID) VALUES (?,?,?)", otherClassRound, otherStudent, term);
            if (openRound) jdbc.update("UPDATE dbo.RLDot SET TrangThai=1 WHERE ID=?", round);
            var criteria = jdbc.queryForList("""
                    SELECT c.ID FROM dbo.RLBieuMauCT c JOIN dbo.RLNhomTieuChi n ON n.ID=c.NhomTieuChiID
                    WHERE n.BieuMauID=? AND c.LoaiDong=0 ORDER BY n.ThuTu,c.ThuTu
                    """, Long.class, form);
            Long guidance = jdbc.queryForList("""
                    SELECT c.ID FROM dbo.RLBieuMauCT c JOIN dbo.RLNhomTieuChi n ON n.ID=c.NhomTieuChiID
                    WHERE n.BieuMauID=? AND c.LoaiDong<>0 ORDER BY n.ThuTu,c.ThuTu
                    """, Long.class, form).stream().findFirst().orElse(0L);
            return new Data(actor, advisorActor, leader, student, untouchedStudent, advisor, form, round, facultyRound,
                    classRound, otherClassRound, ballot, studentBallot, untouchedBallot, otherBallot,
                    criteria.getFirst(), criteria.size() > 1 ? criteria.get(1) : 0, guidance);
        });
    }

    static void draft(JdbcTemplate jdbc, Data data, long ballot, String first, String second) {
        jdbc.update("INSERT dbo.RLPhieuDiemCT(PhieuID,BieuMauCTID,DiemCN) VALUES (?,?,CONVERT(decimal(5,2),?))",
                ballot, data.firstCriterion(), first);
        if (data.secondCriterion() != 0) {
            jdbc.update("INSERT dbo.RLPhieuDiemCT(PhieuID,BieuMauCTID,DiemCN) VALUES (?,?,CONVERT(decimal(5,2),?))",
                    ballot, data.secondCriterion(), second);
        }
    }

    static void confirm(JdbcTemplate jdbc, Data data, long ballot, String first, String second) {
        draft(jdbc, data, ballot, first, second);
        jdbc.update("UPDATE dbo.RLPhieu SET XacNhanSV=1,NgayXNSV=SYSDATETIMEOFFSET() WHERE ID=?", ballot);
    }
}

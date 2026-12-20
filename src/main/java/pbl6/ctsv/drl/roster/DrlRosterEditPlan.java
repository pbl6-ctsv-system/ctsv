package pbl6.ctsv.drl.roster;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.HexFormat;
import java.util.List;
import java.util.TreeMap;
import java.util.TreeSet;
import org.springframework.jdbc.core.JdbcTemplate;
import pbl6.ctsv.drl.roster.DrlRosterCommands.Edit;
import pbl6.ctsv.drl.roster.DrlRosterWrites.Enrollment;
import pbl6.ctsv.drl.roster.DrlRosterWrites.ExistingScopes;
import pbl6.ctsv.drl.support.DrlProblem;
import pbl6.ctsv.drl.support.DrlView;
import pbl6.ctsv.foundation.api.StudentReferenceSource;

import static pbl6.ctsv.drl.roster.DrlSavedRosterReader.className;
import static pbl6.ctsv.drl.roster.DrlSavedRosterReader.unitName;
import static pbl6.ctsv.drl.support.DrlWire.id;

/** Resolve the exact effects of a delta without persisting a second copy of the roster. */
record DrlRosterEditPlan(DrlView view, byte[] version, boolean emptiesRound, String reason,
                         List<RemovedBallot> removed, List<RemovedClass> classes, List<RemovedFaculty> faculties) {
    record RemovedBallot(long ballotId, long studentId, long evaluationClassId, long facultyId) {}
    record RemovedClass(long id, long classRoundId, Long leaderId, Long advisorId, String version) {}
    record RemovedFaculty(long id, long facultyRoundId, Long representativeId, String version) {}
    @JsonInclude(JsonInclude.Include.ALWAYS)
    private record Scope(String id, String name) {}
    private record Preview(int addedCount, int removedCount, int studentCount, int classCount, int facultyCount,
                           List<Scope> removedClasses, List<Scope> removedFaculties, String changeToken) {}

    static DrlRosterEditPlan prepare(JdbcTemplate jdbc, ObjectMapper json, StudentReferenceSource identities,
                                     long roundId, Edit edit, List<Enrollment> additions, ExistingScopes existing) {
        var pending = new HashSet<>(edit.removeBallotIds());
        var removed = new ArrayList<RemovedBallot>(pending.size());
        var classes = new TreeSet<Long>();
        var faculties = new TreeSet<Long>();
        var emptiedClasses = new TreeSet<Long>();
        var emptiedFaculties = new TreeSet<Long>();
        // Read only attached identifiers and guards. A saved ballot no longer eligible at source
        // is still a member unless the editor explicitly chose its ballot ID for removal.
        int remaining = jdbc.query("""
                SELECT p.ID, p.SinhVienID, l.LopID, k.KhoaID,
                       CASE WHEN p.XacNhanSV=1 OR p.XacNhanLop=1 OR p.ThamDuHop IS NOT NULL OR p.KhongDanhGia=1
                              OR p.HanGiaHanSV IS NOT NULL OR p.TongDiemLopChot IS NOT NULL
                              OR EXISTS (SELECT 1 FROM dbo.RLPhieuDiemCT ct WHERE ct.PhieuID=p.ID)
                            THEN 1 ELSE 0 END
                """ + DrlSavedRosterReader.BALLOT_SCOPE + " WHERE k.DotID=? ORDER BY p.ID", rows -> {
            int kept = 0;
            while (rows.next()) {
                long ballot = rows.getLong(1);
                long classroom = rows.getLong(3);
                long faculty = rows.getLong(4);
                if (pending.remove(ballot)) {
                    var stored = existing.classes().get(classroom);
                    if (stored == null || stored.facultyId() != faculty) {
                        throw DrlProblem.staleIfMatch();
                    }
                    if (stored.locked() || rows.getBoolean(5)) {
                        throw DrlProblem.conflict("DRL_CLASS_RESULT_LOCKED",
                                "Không thể gỡ sinh viên vì phiếu hoặc lớp đã phát sinh nghiệp vụ.");
                    }
                    removed.add(new RemovedBallot(ballot, rows.getLong(2), classroom, faculty));
                    emptiedClasses.add(classroom);
                    emptiedFaculties.add(faculty);
                } else {
                    kept++;
                    classes.add(classroom);
                    faculties.add(faculty);
                }
            }
            return kept;
        }, roundId);
        if (!pending.isEmpty()) {
            throw DrlProblem.conflict("DRL_ROSTER_SCOPE_CHANGED",
                    "Có sinh viên không còn trong danh sách đã lưu. Hãy kiểm tra lại.");
        }
        for (var student : additions) {
            classes.add(student.evaluationClassId());
            faculties.add(student.facultyId());
        }
        emptiedClasses.removeAll(classes);
        emptiedFaculties.removeAll(faculties);
        var lostClasses = new TreeMap<Long, RemovedClass>();
        var lostFaculties = new TreeMap<Long, RemovedFaculty>();
        if (!emptiedClasses.isEmpty()) {
            jdbc.query("""
                    SELECT l.LopID, l.ID, l.LopTruongID, l.GVCNID, CONVERT(varchar(16), lv.PhienBan, 2),
                           k.KhoaID, k.ID, k.DaiDienKhoaID, CONVERT(varchar(16), kv.PhienBan, 2)
                    FROM dbo.RLKhoaDot k JOIN dbo.RLLopDot l ON l.KhoaDotID=k.ID
                    JOIN dbo.RLKhoaDotPhienBan kv ON kv.KhoaDotID=k.ID
                    JOIN dbo.RLLopDotPhienBan lv ON lv.LopDotID=l.ID
                    WHERE k.DotID=?
                    """, row -> {
                long classroom = row.getLong(1);
                long faculty = row.getLong(6);
                if (emptiedClasses.contains(classroom)) {
                    lostClasses.put(classroom, new RemovedClass(classroom, row.getLong(2), row.getObject(3, Long.class),
                            row.getObject(4, Long.class), row.getString(5)));
                }
                if (emptiedFaculties.contains(faculty)) {
                    lostFaculties.put(faculty, new RemovedFaculty(faculty, row.getLong(7), row.getObject(8, Long.class),
                            row.getString(9)));
                }
            }, roundId);
        }
        if (!lostClasses.keySet().equals(emptiedClasses) || !lostFaculties.keySet().equals(emptiedFaculties)) {
            throw DrlProblem.staleIfMatch();
        }
        var classNames = identities.classIdentities(emptiedClasses);
        var facultyNames = identities.unitIdentities(emptiedFaculties);
        var classRows = List.copyOf(lostClasses.values());
        var facultyRows = List.copyOf(lostFaculties.values());
        var total = remaining + additions.size();
        var preview = new Preview(additions.size(), removed.size(), total, classes.size(), faculties.size(),
                emptiedClasses.stream().map(key -> new Scope(id(key), className(classNames.get(key)))).toList(),
                emptiedFaculties.stream().map(key -> new Scope(id(key), unitName(facultyNames.get(key)))).toList(),
                changeToken(json, additions, removed, classRows, facultyRows));
        var version = jdbc.queryForObject("SELECT PhienBan FROM dbo.RLDotPhienBan WHERE DotID=?", byte[].class, roundId);
        return new DrlRosterEditPlan(DrlView.render(json, preview, "roster-edit", roundId, version, true),
                version, total == 0, edit.reason(), removed, classRows, facultyRows);
    }

    // Counts alone cannot distinguish two edits of equal size or a reassigned scope being removed.
    // The reason can be supplied after preview and belongs only to the idempotency fingerprint.
    private static String changeToken(ObjectMapper json, List<Enrollment> additions, List<RemovedBallot> removed,
                                      List<RemovedClass> classes, List<RemovedFaculty> faculties) {
        var ordered = additions.stream().sorted(Comparator.comparingLong(Enrollment::studentId)).toList();
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest(json.writeValueAsBytes(List.of(ordered, removed, classes, faculties)));
            return HexFormat.of().formatHex(digest);
        } catch (JsonProcessingException | NoSuchAlgorithmException failure) {
            throw new IllegalStateException("Could not identify roster edit", failure);
        }
    }
}

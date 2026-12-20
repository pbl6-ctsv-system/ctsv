package pbl6.ctsv.drl.roster;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.drl.roster.DrlRosterAccess.Round;
import pbl6.ctsv.drl.roster.DrlRosterModels.ClassType;
import pbl6.ctsv.drl.roster.DrlRosterModels.Collection;
import pbl6.ctsv.drl.roster.DrlRosterModels.Filter;
import pbl6.ctsv.drl.support.DrlView;
import pbl6.ctsv.foundation.api.StudentReferenceSource;
import pbl6.ctsv.foundation.api.StudentReferenceSource.ManagingUnit;
import pbl6.ctsv.foundation.api.StudentReferenceSource.StudentIdentity;
import pbl6.ctsv.foundation.api.StudentReferenceSource.TrainingClass;

import static pbl6.ctsv.drl.roster.DrlRosterModels.collection;
import static pbl6.ctsv.drl.support.DrlWire.fold;
import static pbl6.ctsv.drl.support.DrlWire.id;

/** Read Path 2 (historical/offline-safe) for ballots already saved inside a round. */
public final class DrlSavedRosterReader {
    static final String BALLOT_SCOPE = """
            FROM dbo.RLPhieu AS p
            JOIN dbo.RLLopDot AS l ON l.ID = p.LopDotID
            JOIN dbo.RLKhoaDot AS k ON k.ID = l.KhoaDotID
            """;
    private static final List<String> NO_ACTIONS = List.of();

    @JsonInclude(JsonInclude.Include.ALWAYS)
    public record Ballot(String ballotId, String studentId, String studentCode, String studentName,
                         String classRoundId, String evaluationClassId, String evaluationClassName,
                         String facultyId, String facultyName, String trainingClassName, ClassType classType,
                         String cohortCode, String curriculumType,
                         @JsonInclude(JsonInclude.Include.NON_NULL) Boolean confirmed, List<String> allowedActions) {}

    private record BallotRow(long ballotId, long studentId, long classRoundId, long classId, long facultyId,
                             Long trainingClassId, Boolean combined, String cohortCode, String curriculumType,
                             boolean confirmed) {}

    private record PageRows(List<BallotRow> rows, long total) {}
    private record IndexedRoster(DrlRosterIndex index, byte[] version) {}

    private final JdbcTemplate jdbc;
    private final TransactionTemplate reads;
    private final DrlRosterAccess access;
    private final StudentReferenceSource students;
    private final ObjectMapper json;

    DrlSavedRosterReader(JdbcTemplate jdbc, PlatformTransactionManager transactions,
                         DrlRosterAccess access, StudentReferenceSource students, ObjectMapper json) {
        this.jdbc = jdbc;
        this.reads = new TransactionTemplate(transactions);
        this.access = access;
        this.students = students;
        this.json = json;
    }

    private <T> T withRound(long actor, long roundId, Function<Round, T> query) {
        access.requireManage(actor);
        return reads.execute(transaction -> {
            var round = access.round(roundId, false);
            access.requireManage(actor);
            T result = query.apply(round);
            // Identity reads can wait on a source update. Recheck even for empty pages and indexes.
            access.requireManage(actor);
            return result;
        });
    }

    public DrlView summary(long actor, long roundId) {
        var saved = withRound(actor, roundId, round -> {
            var index = new DrlRosterIndex.Builder();
            // Stable order makes this representation suitable for the draft edit precondition.
            jdbc.query("""
                    SELECT p.ID, p.SinhVienID, l.LopID, k.KhoaID, p.LoaiLopGhep, p.KhoaHocID, p.MaKhoaHoc, p.HeDaoTao
                    """ + BALLOT_SCOPE + " WHERE k.DotID = ? ORDER BY p.ID", row -> {
                index.add(row.getLong(2), row.getLong(1), row.getLong(3), row.getLong(4),
                        row.getObject(5, Boolean.class), row.getObject(6, Long.class), row.getString(7), row.getString(8));
            }, roundId);
            byte[] version = round.state() == 0 ? jdbc.queryForObject(
                    "SELECT PhienBan FROM dbo.RLDotPhienBan WHERE DotID = ?", byte[].class, roundId) : null;
            return new IndexedRoster(index.build(roundId, students), version);
        });
        return DrlView.render(json, saved.index(), "roster", roundId, saved.version(), saved.version() != null);
    }

    public Collection<Ballot> list(long actor, long roundId, Filter filter, String keyword, boolean studentOnly,
                                   int page, int size) {
        return withRound(actor, roundId, round -> {
            String scope = BALLOT_SCOPE + " WHERE k.DotID = ?";
            var parameters = new ArrayList<Object>();
            parameters.add(roundId);
            if (filter.facultyId() != null) {
                scope += " AND k.KhoaID = ?";
                parameters.add(filter.facultyId());
            }
            if (filter.evaluationClassId() != null) {
                scope += " AND l.LopID = ?";
                parameters.add(filter.evaluationClassId());
            }
            String search = fold(keyword);
            long offset = (long) page * size;
            List<BallotRow> rows;
            long total;
            if (search.isEmpty()) {
                var paged = readPage(scope, parameters, offset, size);
                rows = paged.rows();
                total = paged.total();
            } else {
                String query = """
                        SELECT p.ID, p.SinhVienID, l.ID, l.LopID, k.KhoaID,
                               p.LopDaoTaoID, p.LoaiLopGhep, p.MaKhoaHoc, p.HeDaoTao, p.XacNhanSV
                        """ + scope + " ORDER BY p.ID";
                rows = jdbc.query(query, DrlSavedRosterReader::ballotRow, parameters.toArray());
                total = 0;
            }
            if (rows.isEmpty()) {
                return collection(roundId, List.of(), page, size, total, NO_ACTIONS, null);
            }
            var identities = students.studentIdentities(rows.stream().map(BallotRow::studentId)
                    .collect(Collectors.toSet()));
            // Only legacy searches include the class name. The student lookup needs labels for one page.
            boolean searchClasses = !search.isEmpty() && !studentOnly;
            var classes = searchClasses ? classLabels(rows) : Map.<Long, TrainingClass>of();
            if (!search.isEmpty()) {
                var matches = keywordPage(rows, identities, classes, search, offset, size);
                rows = matches.rows();
                total = matches.total();
                if (rows.isEmpty()) {
                    return collection(roundId, List.of(), page, size, total, NO_ACTIONS, null);
                }
            }
            var labels = searchClasses ? classes : classLabels(rows);
            return collection(roundId, ballots(rows, identities, labels, round.state() == 1), page, size, total,
                    NO_ACTIONS, null);
        });
    }

    private static PageRows keywordPage(List<BallotRow> rows, Map<Long, StudentIdentity> identities,
                                        Map<Long, TrainingClass> classes, String search, long offset, int size) {
        var matchingClasses = classes.values().stream().filter(item -> fold(item.name()).contains(search))
                .map(TrainingClass::id).collect(Collectors.toSet());
        var matches = new ArrayList<BallotRow>(size);
        long total = 0;
        for (var row : rows) {
            if (!matchingClasses.contains(row.classId()) && !matchesStudent(identities.get(row.studentId()), search)) {
                continue;
            }
            if (total >= offset && matches.size() < size) {
                matches.add(row);
            }
            total++;
        }
        return new PageRows(matches, total);
    }

    private Map<Long, TrainingClass> classLabels(List<BallotRow> rows) {
        var ids = new HashSet<Long>();
        for (var row : rows) {
            ids.add(row.classId());
            if (row.trainingClassId() != null) {
                ids.add(row.trainingClassId());
            }
        }
        return students.classIdentities(ids);
    }

    // Use one result set so a concurrent append cannot split the count from the page.
    // Beyond the last page only row 1 carries the total; it is never mapped as an item.
    private PageRows readPage(String scope, List<Object> scopeParameters, long offset, int size) {
        var parameters = new ArrayList<Object>(scopeParameters.size() + 3);
        parameters.addAll(scopeParameters);
        parameters.add(offset + 1);
        parameters.add(offset + size);
        parameters.add(offset);
        String sql = """
                WITH ranked AS (
                    SELECT p.ID, p.SinhVienID, l.ID AS ClassRoundID, l.LopID, k.KhoaID,
                           p.LopDaoTaoID, p.LoaiLopGhep, p.MaKhoaHoc, p.HeDaoTao, p.XacNhanSV,
                           ROW_NUMBER() OVER (ORDER BY p.ID) AS rn, COUNT_BIG(*) OVER () AS total
                    %s
                )
                SELECT ID, SinhVienID, ClassRoundID, LopID, KhoaID,
                       LopDaoTaoID, LoaiLopGhep, MaKhoaHoc, HeDaoTao, XacNhanSV, total
                FROM ranked
                WHERE rn BETWEEN ? AND ? OR (rn = 1 AND total <= ?)
                ORDER BY rn
                """.formatted(scope);
        return jdbc.query(sql, rs -> {
            var rows = new ArrayList<BallotRow>();
            long total = 0;
            while (rs.next()) {
                total = rs.getLong("total");
                if (total > offset) {
                    rows.add(ballotRow(rs, rows.size()));
                }
            }
            return new PageRows(rows, total);
        }, parameters.toArray());
    }

    private static BallotRow ballotRow(ResultSet row, int index) throws SQLException {
        return new BallotRow(row.getLong(1), row.getLong(2), row.getLong(3), row.getLong(4), row.getLong(5),
                row.getObject(6, Long.class), row.getObject(7, Boolean.class),
                row.getString(8), row.getString(9), row.getBoolean(10));
    }

    private List<Ballot> ballots(List<BallotRow> rows, Map<Long, StudentIdentity> identities,
                                 Map<Long, TrainingClass> classes, boolean open) {
        var faculties = students.unitIdentities(rows.stream().map(BallotRow::facultyId).collect(Collectors.toSet()));
        return rows.stream().map(row -> {
            var student = identities.get(row.studentId());
            return new Ballot(id(row.ballotId()), id(row.studentId()), student == null ? null : student.mssv(),
                    student == null ? null : student.fullName(), id(row.classRoundId()), id(row.classId()),
                    className(classes.get(row.classId())), id(row.facultyId()), unitName(faculties.get(row.facultyId())),
                    row.trainingClassId() == null ? null : className(classes.get(row.trainingClassId())),
                    DrlRosterIndex.classType(row.combined()), row.cohortCode(), DrlRosterIndex.curriculum(row.curriculumType()),
                    open ? row.confirmed() : null, NO_ACTIONS);
        }).toList();
    }

    static boolean matchesStudent(StudentIdentity student, String foldedNeedle) {
        return student != null && (fold(student.mssv()).contains(foldedNeedle)
                || fold(student.fullName()).contains(foldedNeedle));
    }

    static String className(TrainingClass value) {
        return value == null ? null : value.name();
    }

    static String unitName(ManagingUnit value) {
        return value == null ? null : value.name();
    }
}

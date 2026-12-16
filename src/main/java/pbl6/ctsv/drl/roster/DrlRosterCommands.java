package pbl6.ctsv.drl.roster;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.IOException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.TreeMap;
import java.util.UUID;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.drl.authz.DrlContextualRoleContributor;
import pbl6.ctsv.drl.roster.DrlAssignmentValidator.ClassPeople;
import pbl6.ctsv.drl.roster.DrlAssignmentValidator.FacultyPerson;
import pbl6.ctsv.drl.roster.DrlRosterModels.Command;
import pbl6.ctsv.drl.roster.DrlRosterWrites.Enrollment;
import pbl6.ctsv.drl.roster.DrlRosterWrites.NewClass;
import pbl6.ctsv.drl.roster.DrlRosterWrites.NewFaculty;
import pbl6.ctsv.drl.web.DrlProblemAdvice;
import pbl6.ctsv.foundation.api.FoundationSyncReadPort.VerifiedSourceContext;
import pbl6.ctsv.shared.audit.AuditWriter;

/** Transaction boundary for adding ballots and replaying the committed result. */
public final class DrlRosterCommands {
    private static final String OPERATION = "ADD_STUDENTS";
    private static final String COMMAND_PATH = "POST /api/ctsv/drl/quan-ly/dot/{roundId}/danh-sach-xet";

    public record Saved(String body, boolean replayed) {}

    private record Receipt(String roundId, String committedAt, long consideredCount, int addedCount,
                           long skippedCount, Map<String, Long> skippedByReason) {}

    private record StoredReceipt(String body, byte[] fingerprint) {}

    private record ScopePlan(List<NewFaculty> faculties, List<NewClass> classes) {}

    private final JdbcTemplate jdbc;
    private final TransactionTemplate transaction;
    private final DrlRosterAccess access;
    private final DrlRosterQueries queries;
    private final DrlRosterWrites writes;
    private final DrlAssignmentValidator validator;
    private final ObjectMapper json;
    private final ObjectProvider<DrlContextualRoleContributor> contextualRoles;
    private final AuditWriter audit = new AuditWriter();

    DrlRosterCommands(JdbcTemplate jdbc, PlatformTransactionManager transactions, DrlRosterAccess access,
                      DrlRosterQueries queries, DrlRosterWrites writes, DrlAssignmentValidator validator,
                      ObjectMapper json, ObjectProvider<DrlContextualRoleContributor> contextualRoles) {
        this.jdbc = jdbc;
        this.transaction = new TransactionTemplate(transactions);
        this.transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.access = access;
        this.queries = queries;
        this.writes = writes;
        this.validator = validator;
        this.json = json;
        this.contextualRoles = contextualRoles;
    }

    public Saved add(long actor, long roundId, UUID key, Command command) {
        access.requireManage(actor);
        byte[] digest = fingerprint(roundId, command);
        try {
            var original = transaction.execute(status -> {
                lockCommand(actor, roundId, key);
                access.round(roundId, true);
                access.requireManage(actor);
                return replay(actor, roundId, key, digest);
            });
            if (original.isPresent()) {
                return original.get();
            }
            return transaction.execute(status -> {
                // The short replay transaction above releases its locks before the gate.
                VerifiedSourceContext source = access.source();
                lockCommand(actor, roundId, key);
                var round = access.round(roundId, true);
                access.requireManage(actor);
                return replay(actor, roundId, key, digest)
                        .orElseGet(() -> append(actor, round, key, command, digest, source));
            });
        } catch (DataAccessException | TransactionException failure) {
            throw DrlProblemAdvice.rejectedWrite(failure);
        }
    }

    public String receipt(long actor, long roundId, UUID key) {
        access.requireManage(actor);
        return transaction.execute(status -> {
            access.round(roundId, false);
            access.requireManage(actor);
            return findReceipt(actor, roundId, key).map(StoredReceipt::body)
                    .orElseThrow(DrlProblemAdvice::notFound);
        });
    }

    private Saved append(long actor, DrlRosterAccess.Round round, UUID key, Command command, byte[] digest,
                         VerifiedSourceContext source) {
        access.requireOpen(round);
        access.requireSemester(source, round);
        var resolved = queries.resolve(source, round, command.selection());
        var scopes = planScopes(round.id(), resolved.eligible(), command);
        validator.requireValid(source, round.semesterId(), round.state() == 1,
                scopes.classes().stream().map(scope -> new ClassPeople(scope.evaluationClassId(), scope.facultyId(),
                        scope.leaderStudentId(), scope.advisorStaffId())).toList(),
                scopes.faculties().stream().map(scope -> new FacultyPerson(scope.facultyId(),
                        scope.representativeStaffId())).toList());
        int added = writes.append(round.id(), resolved.eligible(), scopes.faculties(), scopes.classes(),
                () -> requireCurrentAccess(actor, round));
        if (added == 0) {
            requireCurrentAccess(actor, round);
        }
        String body = saveReceipt(actor, round.id(), key, digest, resolved, added);
        if (containsAssignments(scopes)) {
            contextualRoles.ifAvailable(DrlContextualRoleContributor::invalidateAfterCommit);
        }
        return new Saved(body, false);
    }

    private void requireCurrentAccess(long actor, DrlRosterAccess.Round round) {
        access.requireManage(actor);
        access.requireOpen(new DrlRosterAccess.Round(round.id(), round.semesterId(), round.state(),
                round.selfStart(), round.commonDeadline(), access.serverTime()));
    }

    private ScopePlan planScopes(long roundId, List<Enrollment> students, Command input) {
        if (students.isEmpty()) {
            return new ScopePlan(List.of(), List.of());
        }
        var existing = writes.existingScopes(roundId);
        var classFaculties = new TreeMap<Long, Long>();
        for (Enrollment student : students) {
            Long prior = classFaculties.putIfAbsent(student.evaluationClassId(), student.facultyId());
            if (prior != null && prior.longValue() != student.facultyId()) {
                throw scopeChanged();
            }
        }
        var newFaculties = new ArrayList<NewFaculty>();
        for (long facultyId : classFaculties.values().stream().distinct().sorted().toList()) {
            var requested = input.facultyAssignments().get(facultyId);
            Long representative = requested == null ? null : requested.representativeStaffId();
            var current = existing.faculties().get(facultyId);
            if (current == null) {
                newFaculties.add(new NewFaculty(facultyId, representative));
            } else if (differs(representative, current.representativeStaffId())) {
                throw scopeChanged();
            }
        }
        var newClasses = new ArrayList<NewClass>();
        for (var entry : classFaculties.entrySet()) {
            long classId = entry.getKey();
            long facultyId = entry.getValue();
            var requested = input.classAssignments().get(classId);
            Long leader = requested == null ? null : requested.leaderStudentId();
            Long advisor = requested == null ? null : requested.advisorStaffId();
            var current = existing.classes().get(classId);
            if (current == null) {
                newClasses.add(new NewClass(classId, facultyId, leader, advisor));
            } else {
                requireSameClass(current, facultyId, leader, advisor);
            }
        }
        return new ScopePlan(newFaculties, newClasses);
    }

    private static void requireSameClass(DrlRosterWrites.StoredClass current, long facultyId, Long leader, Long advisor) {
        if (current.facultyId() != facultyId || differs(leader, current.leaderStudentId())
                || differs(advisor, current.advisorStaffId())) {
            throw scopeChanged();
        }
        if (current.locked()) {
            throw DrlProblemAdvice.roundConflict("DRL_CLASS_RESULT_LOCKED", "Danh sách xét của lớp đã được khóa.");
        }
    }

    private static boolean differs(Long requested, Long stored) {
        return requested != null && !Objects.equals(requested, stored);
    }

    private static DrlProblemAdvice.Problem scopeChanged() {
        return DrlProblemAdvice.roundConflict("DRL_ROSTER_SCOPE_CHANGED",
                "Phạm vi lớp, Khoa hoặc phân công đã thay đổi. Hãy kiểm tra lại danh sách.");
    }

    private static boolean containsAssignments(ScopePlan plan) {
        return plan.classes().stream().anyMatch(scope -> scope.leaderStudentId() != null || scope.advisorStaffId() != null)
                || plan.faculties().stream().anyMatch(scope -> scope.representativeStaffId() != null);
    }

    private void lockCommand(long actor, long roundId, UUID key) {
        String resource = "drl:roster:add:" + actor + ":" + roundId + ":" + key;
        // JDBC starts an implicit SQL Server transaction at the first table read.
        int result = jdbc.queryForObject("""
                DECLARE @result int;
                IF @@TRANCOUNT = 0 SELECT @result = COUNT(*) FROM dbo.RLDanhSachXetBienNhan WHERE NguoiDungID = 0;
                EXEC @result = sys.sp_getapplock @Resource = ?, @LockMode = 'Exclusive',
                    @LockOwner = 'Transaction', @LockTimeout = 0;
                SELECT @result;
                """, Integer.class, resource);
        if (result == -1) {
            throw DrlProblemAdvice.commandInProgress();
        }
        if (result < 0) {
            throw new DataAccessResourceFailureException("Could not lock the DRL roster command");
        }
    }

    private Optional<Saved> replay(long actor, long roundId, UUID key, byte[] digest) {
        return findReceipt(actor, roundId, key).map(receipt -> {
            if (!MessageDigest.isEqual(digest, receipt.fingerprint())) {
                throw DrlProblemAdvice.keyReused();
            }
            return new Saved(receipt.body(), true);
        });
    }

    private Optional<StoredReceipt> findReceipt(long actor, long roundId, UUID key) {
        return jdbc.query("""
                SELECT PhanHoi, MaBamYeuCau FROM dbo.RLDanhSachXetBienNhan
                WHERE NguoiDungID = ? AND DotID = ? AND ThaoTac = ?
                  AND MaChongTrung = CONVERT(uniqueidentifier, ?)
                """, (row, index) -> new StoredReceipt(row.getString(1), row.getBytes(2)),
                actor, roundId, OPERATION, key.toString()).stream().findFirst();
    }

    private String saveReceipt(long actor, long roundId, UUID key, byte[] digest,
                               DrlRosterQueries.Resolved resolved, int added) {
        var committedAt = access.serverTime();
        String id = Long.toString(roundId);
        String body = serialize(new Receipt(id, committedAt.toString(), resolved.consideredCount(),
                added, resolved.skippedCount(), new TreeMap<>(resolved.skippedByReason())));
        var details = Map.of("consideredCount", Long.toString(resolved.consideredCount()),
                "addedCount", Integer.toString(added), "skippedCount", Long.toString(resolved.skippedCount()));
        jdbc.execute((ConnectionCallback<Long>) connection -> audit.append(connection, actor, null, key,
                "RL_THEM_DANH_SACH_XET", "RLDot", id, null, details));
        jdbc.update("""
                INSERT dbo.RLDanhSachXetBienNhan
                    (NguoiDungID, DotID, ThaoTac, MaChongTrung, MaBamYeuCau, PhanHoi, SinhVienDaXacDinh, ThoiDiemTao)
                VALUES (?, ?, ?, CONVERT(uniqueidentifier, ?), ?, ?, ?, CONVERT(datetimeoffset(7), ?))
                """, actor, roundId, OPERATION, key.toString(), digest, body,
                serialize(resolved.resolvedStudentIds().stream().map(String::valueOf).toList()), committedAt.toString());
        return body;
    }

    private String serialize(Object value) {
        try {
            return json.writeValueAsString(value);
        } catch (JsonProcessingException failure) {
            throw new IllegalStateException("Could not serialize the DRL roster receipt", failure);
        }
    }

    private static byte[] fingerprint(long roundId, Command command) {
        var selection = command.selection();
        var bytes = new ByteArrayOutputStream();
        try (var canonical = new DataOutputStream(bytes)) {
            canonical.writeUTF(COMMAND_PATH);
            canonical.writeLong(roundId);
            canonical.writeUTF(selection.mode().name());
            var filter = selection.filter();
            canonical.writeLong(optionalId(filter == null ? null : filter.facultyId()));
            canonical.writeLong(optionalId(filter == null ? null : filter.evaluationClassId()));
            canonical.writeLong(optionalId(filter == null ? null : filter.cohortId()));
            canonical.writeUTF(filter == null ? "" : Objects.toString(filter.curriculumType(), ""));
            writeIds(canonical, selection.evaluationClassIds());
            writeIds(canonical, selection.studentIds());
            canonical.writeInt(command.classAssignments().size());
            for (var scope : new TreeMap<>(command.classAssignments()).entrySet()) {
                canonical.writeLong(scope.getKey());
                canonical.writeLong(optionalId(scope.getValue().leaderStudentId()));
                canonical.writeLong(optionalId(scope.getValue().advisorStaffId()));
            }
            canonical.writeInt(command.facultyAssignments().size());
            for (var scope : new TreeMap<>(command.facultyAssignments()).entrySet()) {
                canonical.writeLong(scope.getKey());
                canonical.writeLong(optionalId(scope.getValue().representativeStaffId()));
            }
            return MessageDigest.getInstance("SHA-256").digest(bytes.toByteArray());
        } catch (IOException | NoSuchAlgorithmException failure) {
            throw new IllegalStateException("Could not encode the DRL roster fingerprint", failure);
        }
    }

    private static long optionalId(Long id) {
        return id == null ? 0 : id;
    }

    private static void writeIds(DataOutputStream canonical, List<Long> ids) throws IOException {
        canonical.writeInt(ids.size());
        for (long id : ids) {
            canonical.writeLong(id);
        }
    }
}

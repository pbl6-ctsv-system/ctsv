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
import java.util.function.BiFunction;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.ConnectionCallback;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.drl.reference.DrlReferenceData;
import pbl6.ctsv.drl.reference.DrlReferenceData.AssignmentStaff;
import pbl6.ctsv.drl.reference.DrlReferenceData.EvaluationClass;
import pbl6.ctsv.drl.roster.DrlAssignmentValidator.ClassPeople;
import pbl6.ctsv.drl.roster.DrlAssignmentValidator.FacultyPerson;
import pbl6.ctsv.drl.roster.DrlRosterModels.Command;
import pbl6.ctsv.drl.roster.DrlRosterModels.Mode;
import pbl6.ctsv.drl.roster.DrlRosterModels.Selection;
import pbl6.ctsv.drl.roster.DrlRosterWrites.Enrollment;
import pbl6.ctsv.drl.roster.DrlRosterWrites.ExistingScopes;
import pbl6.ctsv.drl.roster.DrlRosterWrites.NewClass;
import pbl6.ctsv.drl.roster.DrlRosterWrites.NewFaculty;
import pbl6.ctsv.drl.support.DrlProblem;
import pbl6.ctsv.drl.support.DrlSqlSupport;
import pbl6.ctsv.drl.support.DrlView;
import pbl6.ctsv.drl.support.DrlWire;
import pbl6.ctsv.foundation.api.FoundationSyncReadPort.VerifiedSourceContext;
import pbl6.ctsv.shared.audit.AuditWriter;

/** Transaction boundary for adjusting ballots and replaying the committed result. */
public final class DrlRosterCommands {
    public enum Operation { ADD_STUDENTS, EDIT_DRAFT }

    public record Edit(List<Long> addStudentIds, List<Long> removeBallotIds, String reason) {
        public Edit {
            addStudentIds = addStudentIds.stream().distinct().sorted().toList();
            removeBallotIds = removeBallotIds.stream().distinct().sorted().toList();
        }
    }

    private static final String COMMAND_PATH = "POST /api/ctsv/drl/quan-ly/dot/{roundId}/danh-sach-xet";

    public record Saved(String body, boolean replayed) {}

    private record Receipt(String roundId, String committedAt, long consideredCount, int addedCount,
                           long skippedCount, Map<String, Long> skippedByReason, boolean firstSave, int removedCount) {}

    private record StoredReceipt(String body, byte[] fingerprint) {}

    private record ScopePlan(List<NewFaculty> faculties, List<NewClass> classes) {}

    private record PreparedEdit(DrlRosterSelection.Resolved additions, ScopePlan scopes, DrlRosterEditPlan plan) {}

    private record Probe(Optional<Saved> replay, boolean firstInsert) {}

    private final JdbcTemplate jdbc;
    private final TransactionTemplate transaction;
    private final DrlRosterAccess access;
    private final DrlRosterSelection selectionPolicy;
    private final DrlRosterWrites writes;
    private final DrlAssignmentValidator validator;
    private final DrlReferenceData references;
    private final DrlSavedRosterReader savedRoster;
    private final ObjectMapper json;
    private final AuditWriter audit = new AuditWriter();

    DrlRosterCommands(JdbcTemplate jdbc, PlatformTransactionManager transactions, DrlRosterAccess access,
                      DrlRosterSelection selectionPolicy, DrlRosterWrites writes, DrlAssignmentValidator validator,
                      DrlReferenceData references, ObjectMapper json, DrlSavedRosterReader savedRoster) {
        this.jdbc = jdbc;
        this.transaction = new TransactionTemplate(transactions);
        this.transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.access = access;
        this.selectionPolicy = selectionPolicy;
        this.writes = writes;
        this.validator = validator;
        this.references = references;
        this.json = json;
        this.savedRoster = savedRoster;
    }

    public Saved add(long actor, long roundId, UUID key, Command command) {
        var digest = fingerprint(roundId, command);
        return commit(actor, roundId, key, Operation.ADD_STUDENTS, digest,
                (source, round) -> append(actor, round, key, command, digest, source));
    }

    public DrlView previewEdit(long actor, long roundId, String baseTag, Edit edit) {
        access.requireManage(actor);
        return transaction.execute(status -> {
            var source = access.source();
            // Keep an append from slipping between the base ETag check and the computed preview.
            var round = access.round(roundId, true);
            access.requireManage(actor);
            requireDraft(round);
            DrlView.requireCurrentTag(baseTag, savedRoster.summary(actor, roundId).etag());
            var prepared = prepareEdit(source, round, edit);
            access.requireManage(actor);
            return prepared.plan().view();
        });
    }

    public Saved edit(long actor, long roundId, UUID key, String previewTag, Edit edit) {
        byte[] digest = fingerprint(roundId, edit);
        return commit(actor, roundId, key, Operation.EDIT_DRAFT, digest, (source, round) -> {
            requireDraft(round);
            var prepared = prepareEdit(source, round, edit);
            var plan = prepared.plan();
            DrlView.requireCurrentTag(previewTag, plan.view().etag());
            if (plan.emptiesRound() && edit.reason() == null) {
                throw DrlProblem.invalidField("reason", "Nhập lý do làm trống danh sách xét.");
            }
            DrlSqlSupport.requireCas(jdbc.update("""
                    UPDATE dbo.RLDotPhienBan SET LanGhi=LanGhi+1 WHERE DotID=? AND PhienBan=?
                    """, roundId, plan.version()));
            return writeRoster(actor, round, key, digest, source, prepared.additions(), prepared.scopes(), plan);
        });
    }

    private static void requireDraft(DrlRosterAccess.Round round) {
        if (round.state() != 0) {
            throw DrlProblem.conflict("DRL_ROUND_CHANGE_FORBIDDEN",
                    "Chỉ được điều chỉnh danh sách xét khi đợt chưa mở.");
        }
    }

    private PreparedEdit prepareEdit(VerifiedSourceContext source, DrlRosterAccess.Round round, Edit edit) {
        access.requireSemester(source, round);
        var selection = new Selection(Mode.STUDENTS, null, List.of(), edit.addStudentIds());
        var resolved = edit.addStudentIds().isEmpty() ? new DrlRosterSelection.Resolved(List.of(), List.of(), Map.of())
                : selectionPolicy.resolve(source, round, selection);
        if (resolved.skippedCount() != 0 || !resolved.resolvedStudentIds().equals(edit.addStudentIds())) {
            throw scopeChanged();
        }
        // Evaluate both sides of a change against the same class guards before issuing or checking its ETag.
        var existing = writes.existingScopes(round.id());
        var scopes = planScopes(existing, resolved.eligible(), new Command(selection, Map.of(), Map.of()));
        var plan = DrlRosterEditPlan.prepare(jdbc, json, access.identities(), round.id(), edit,
                resolved.eligible(), existing);
        return new PreparedEdit(resolved, scopes, plan);
    }

    private Saved commit(long actor, long roundId, UUID key, Operation operation, byte[] digest,
                         BiFunction<VerifiedSourceContext, DrlRosterAccess.Round, Saved> apply) {
        access.requireManage(actor);
        try {
            var probe = transaction.execute(status -> {
                lockCommand(actor, roundId, key, operation);
                access.requireManage(actor);
                var previous = replay(actor, roundId, key, operation, digest);
                // Receipts survive deletion of an unused draft (an earlier command may have added zero).
                boolean firstInsert = previous.isEmpty() && !access.round(roundId, false).hadStudents();
                return new Probe(previous, firstInsert);
            });
            if (probe.replay().isPresent()) {
                return probe.replay().get();
            }
            return transaction.execute(status -> {
                var source = access.source();
                lockCommand(actor, roundId, key, operation);
                access.requireManage(actor);
                var previous = replay(actor, roundId, key, operation, digest);
                if (previous.isPresent()) {
                    return previous.get();
                }
                // The first ballot updates the durable round marker. Avoid an S/U-to-X conversion
                // while another reader holds S on the round and waits on a child scope.
                var round = operation == Operation.EDIT_DRAFT || probe.firstInsert()
                        ? access.exclusiveRound(roundId) : access.round(roundId, true);
                access.requireManage(actor);
                return apply.apply(source, round);
            });
        } catch (DataAccessException | TransactionException failure) {
            throw DrlProblem.rejectedWrite(failure);
        }
    }

    public String receipt(long actor, long roundId, UUID key) {
        return receipt(actor, roundId, key, Operation.ADD_STUDENTS);
    }

    public String receipt(long actor, long roundId, UUID key, Operation operation) {
        access.requireManage(actor);
        return transaction.execute(status -> {
            var found = findReceipt(actor, roundId, key, operation);
            access.requireManage(actor);
            return found.map(StoredReceipt::body).orElseThrow(DrlProblem::notFound);
        });
    }

    private Saved append(long actor, DrlRosterAccess.Round round, UUID key, Command command, byte[] digest,
                         VerifiedSourceContext source) {
        access.requireOpen(round);
        access.requireSemester(source, round);
        var resolved = selectionPolicy.resolve(source, round, command.selection());
        var scopes = resolved.eligible().isEmpty() ? new ScopePlan(List.of(), List.of())
                : planScopes(writes.existingScopes(round.id()), resolved.eligible(), command);
        return writeRoster(actor, round, key, digest, source, resolved, scopes, null);
    }

    private Saved writeRoster(long actor, DrlRosterAccess.Round round, UUID key, byte[] digest,
                              VerifiedSourceContext source, DrlRosterSelection.Resolved resolved,
                              ScopePlan scopes, DrlRosterEditPlan plan) {
        AssignmentStaff preloadedStaff = null;
        Map<Long, EvaluationClass> preloadedLeaders = null;
        if (round.state() == 0) {
            var filled = DrlRosterDefaults.resolve(references, source, round.semesterId(), scopes.faculties(), scopes.classes());
            scopes = new ScopePlan(filled.faculties(), filled.classes());
            preloadedStaff = filled.serving();
            preloadedLeaders = filled.leaders();
        }
        validator.requireValid(source, round.semesterId(), round.state() == 1,
                scopes.classes().stream().map(scope -> new ClassPeople(scope.evaluationClassId(),
                        scope.leaderStudentId(), scope.advisorStaffId())).toList(),
                scopes.faculties().stream().map(scope -> new FacultyPerson(scope.facultyId(),
                        scope.representativeStaffId())).toList(),
                preloadedStaff, preloadedLeaders);
        var metadata = selectionPolicy.metadata(source, round.semesterId(), resolved.eligible());
        writes.apply(round.id(), resolved.eligible(), metadata, scopes.faculties(), scopes.classes(), plan,
                () -> requireCurrentAccess(actor, round));
        requireCurrentAccess(actor, round);
        String body = saveReceipt(actor, round, key, digest, resolved, plan);
        return new Saved(body, false);
    }

    private void requireCurrentAccess(long actor, DrlRosterAccess.Round round) {
        access.requireManage(actor);
        access.requireOpen(new DrlRosterAccess.Round(round.id(), round.semesterId(), round.state(),
                round.commonDeadline(), access.serverTime()));
    }

    private static ScopePlan planScopes(ExistingScopes existing, List<Enrollment> students, Command input) {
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
            throw DrlProblem.conflict("DRL_CLASS_RESULT_LOCKED", "Danh sách xét của lớp đã được khóa.");
        }
    }

    private static boolean differs(Long requested, Long stored) {
        return requested != null && !Objects.equals(requested, stored);
    }

    private static DrlProblem scopeChanged() {
        return DrlProblem.conflict("DRL_ROSTER_SCOPE_CHANGED",
                "Phạm vi lớp, Khoa hoặc phân công đã thay đổi. Hãy kiểm tra lại danh sách.");
    }

    private void lockCommand(long actor, long roundId, UUID key, Operation operation) {
        String prefix = operation == Operation.ADD_STUDENTS ? "drl:roster:add:" : "drl:roster:edit:";
        String resource = prefix + actor + ":" + roundId + ":" + key;
        DrlSqlSupport.acquireCommandLock(jdbc, DrlSqlSupport.LockProbe.ROSTER_RECEIPT, resource,
                "Could not lock the DRL roster command");
    }

    private Optional<Saved> replay(long actor, long roundId, UUID key, Operation operation, byte[] digest) {
        return findReceipt(actor, roundId, key, operation).map(receipt -> {
            if (!MessageDigest.isEqual(digest, receipt.fingerprint())) {
                throw DrlProblem.keyReused();
            }
            return new Saved(receipt.body(), true);
        });
    }

    private Optional<StoredReceipt> findReceipt(long actor, long roundId, UUID key, Operation operation) {
        return jdbc.query("""
                SELECT PhanHoi, MaBamYeuCau FROM dbo.RLDanhSachXetBienNhan
                WHERE NguoiDungID = ? AND DotID = ? AND ThaoTac = ?
                  AND MaChongTrung = CONVERT(uniqueidentifier, ?)
                """, (row, index) -> new StoredReceipt(row.getString(1), row.getBytes(2)),
                actor, roundId, operation.name(), key.toString()).stream().findFirst();
    }

    private String saveReceipt(long actor, DrlRosterAccess.Round round, UUID key, byte[] digest,
                               DrlRosterSelection.Resolved resolved, DrlRosterEditPlan plan) {
        String committedAt = DrlWire.wire(access.serverTime());
        String id = Long.toString(round.id());
        int added = resolved.eligible().size();
        int removed = plan == null ? 0 : plan.removed().size();
        long considered = resolved.consideredCount() + removed;
        String body = serialize(new Receipt(id, committedAt, considered, added, resolved.skippedCount(),
                new TreeMap<>(resolved.skippedByReason()), added > 0 && !round.hadStudents(), removed));
        var details = new TreeMap<>(Map.of("consideredCount", Long.toString(considered),
                "addedCount", Integer.toString(added), "skippedCount", Long.toString(resolved.skippedCount())));
        Operation operation = plan == null ? Operation.ADD_STUDENTS : Operation.EDIT_DRAFT;
        if (plan != null) {
            details.put("removedCount", Integer.toString(removed));
            details.put("additions", serialize(resolved.eligible()));
            details.put("removedBallots", serialize(plan.removed()));
            details.put("removedClasses", serialize(plan.classes()));
            details.put("removedFaculties", serialize(plan.faculties()));
        }
        jdbc.execute((ConnectionCallback<Long>) connection -> audit.append(connection, actor, null, key,
                plan == null ? "RL_THEM_DANH_SACH_XET" : "RL_SUA_DANH_SACH_XET",
                "RLDot", id, plan == null ? null : plan.reason(), details));
        jdbc.update("""
                INSERT dbo.RLDanhSachXetBienNhan
                    (NguoiDungID, DotID, ThaoTac, MaChongTrung, MaBamYeuCau, PhanHoi, SinhVienDaXacDinh, ThoiDiemTao)
                VALUES (?, ?, ?, CONVERT(uniqueidentifier, ?), ?, ?, ?, CONVERT(datetimeoffset(7), ?))
                """, actor, round.id(), operation.name(), key.toString(), digest, body,
                serialize(resolved.resolvedStudentIds().stream().map(String::valueOf).toList()), committedAt);
        return body;
    }

    private static byte[] fingerprint(long roundId, Edit edit) {
        var bytes = new ByteArrayOutputStream();
        try (var canonical = new DataOutputStream(bytes)) {
            canonical.writeUTF("PATCH /api/ctsv/drl/quan-ly/dot/{roundId}/danh-sach-xet");
            canonical.writeLong(roundId);
            writeIds(canonical, edit.addStudentIds());
            writeIds(canonical, edit.removeBallotIds());
            canonical.writeUTF(Objects.toString(edit.reason(), ""));
            return MessageDigest.getInstance("SHA-256").digest(bytes.toByteArray());
        } catch (IOException | NoSuchAlgorithmException failure) {
            throw new IllegalStateException("Could not encode the DRL edit fingerprint", failure);
        }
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
            // Preserve existing receipt fingerprints when no class type was supplied.
            if (filter != null && filter.classType() != null) {
                canonical.writeUTF(filter.classType().name());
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

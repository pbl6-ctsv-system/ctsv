package pbl6.ctsv.drl.service.roster;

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
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.drl.dto.DrlWire.RoundStatus;
import pbl6.ctsv.drl.dto.DrlWire;
import pbl6.ctsv.drl.dto.roster.DrlRosterRequest.Command;
import pbl6.ctsv.drl.dto.roster.DrlRosterRequest.Edit;
import pbl6.ctsv.drl.dto.roster.DrlRosterRequest.Mode;
import pbl6.ctsv.drl.dto.roster.DrlRosterRequest.Operation;
import pbl6.ctsv.drl.dto.roster.DrlRosterRequest.Selection;
import pbl6.ctsv.drl.dto.roster.DrlRosterResponse.EditCheck;
import pbl6.ctsv.drl.dto.roster.DrlRosterResponse.Saved;
import pbl6.ctsv.drl.exception.DrlProblem;
import pbl6.ctsv.drl.reference.DrlReferenceData.AssignmentStaff;
import pbl6.ctsv.drl.reference.DrlReferenceData.EvaluationClass;
import pbl6.ctsv.drl.reference.DrlReferenceData;
import pbl6.ctsv.drl.repository.roster.DrlRosterReadRepository.ExistingScopes;
import pbl6.ctsv.drl.repository.roster.DrlRosterReadRepository.RoundLock;
import pbl6.ctsv.drl.repository.roster.DrlRosterReadRepository.StoredClass;
import pbl6.ctsv.drl.repository.roster.DrlRosterReadRepository;
import pbl6.ctsv.drl.repository.roster.DrlRosterWrites.Enrollment;
import pbl6.ctsv.drl.repository.roster.DrlRosterWrites.NewClass;
import pbl6.ctsv.drl.repository.roster.DrlRosterWrites.NewFaculty;
import pbl6.ctsv.drl.repository.roster.DrlRosterWrites.StoredReceipt;
import pbl6.ctsv.drl.repository.roster.DrlRosterWrites;
import pbl6.ctsv.drl.service.roster.DrlAssignmentValidator.ClassPeople;
import pbl6.ctsv.drl.service.roster.DrlAssignmentValidator.FacultyPerson;
import pbl6.ctsv.foundation.api.FoundationSyncReadPort.VerifiedSourceContext;

/** Transaction boundary for adjusting ballots and replaying the committed result. */
public final class DrlRosterCommands {
    private static final String COMMAND_PATH = "POST /api/ctsv/drl/quan-ly/dot/{roundId}/danh-sach-xet";

    private record Receipt(String roundId, String committedAt, long consideredCount, int addedCount,
                           long skippedCount, Map<String, Long> skippedByReason, boolean firstSave, int removedCount) {}

    private record ScopePlan(List<NewFaculty> faculties, List<NewClass> classes) {}

    private record PreparedEdit(DrlRosterSelection.Resolved additions, ScopePlan scopes, DrlRosterEditPlan plan) {}

    private final DrlRosterReadRepository reads;
    private final TransactionTemplate transaction;
    private final DrlRosterAccess access;
    private final DrlRosterSelection selectionPolicy;
    private final DrlRosterWrites writes;
    private final DrlAssignmentValidator validator;
    private final DrlReferenceData references;
    private final ObjectMapper json;

    public DrlRosterCommands(DrlRosterReadRepository reads, PlatformTransactionManager transactions, DrlRosterAccess access,
                      DrlRosterSelection selectionPolicy, DrlRosterWrites writes, DrlAssignmentValidator validator,
                      DrlReferenceData references, ObjectMapper json) {
        this.reads = reads;
        this.transaction = new TransactionTemplate(transactions);
        this.transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.access = access;
        this.selectionPolicy = selectionPolicy;
        this.writes = writes;
        this.validator = validator;
        this.references = references;
        this.json = json;
    }

    public Saved add(long actor, long roundId, UUID key, Command command) {
        var digest = fingerprint(roundId, command);
        return commit(actor, roundId, key, Operation.ADD_STUDENTS, digest,
                (source, round) -> append(actor, round, key, command, digest, source));
    }

    public EditCheck previewEdit(long actor, long roundId, Edit edit) {
        access.requireManage(actor);
        return transaction.execute(status -> {
            var source = access.source();
            // A shared lock would let an append change the reviewed scope between reads.
            var round = access.round(roundId, RoundLock.WRITE);
            access.requireManage(actor);
            requireDraft(round);
            var preview = prepareEdit(source, round, edit).plan().preview(access.identities());
            access.requireManage(actor);
            return preview;
        });
    }

    public Saved edit(long actor, long roundId, UUID key, String changeToken, Edit edit) {
        byte[] digest = fingerprint(roundId, edit);
        return commit(actor, roundId, key, Operation.EDIT_DRAFT, digest, (source, round) -> {
            requireDraft(round);
            var prepared = prepareEdit(source, round, edit);
            var plan = prepared.plan();
            if (!plan.changeToken().equals(changeToken)) {
                throw scopeChanged();
            }
            return writeRoster(actor, round, key, digest, source, prepared.additions(), prepared.scopes(), plan);
        });
    }

    private static void requireDraft(DrlRosterAccess.Round round) {
        if (round.state() != RoundStatus.DRAFT) {
            throw DrlProblem.conflict("DRL_ROUND_CHANGE_FORBIDDEN",
                    "Chỉ được điều chỉnh danh sách xét khi đợt chưa mở.");
        }
    }

    private PreparedEdit prepareEdit(VerifiedSourceContext source, DrlRosterAccess.Round round, Edit edit) {
        access.requireSemester(source, round);
        var selection = new Selection(Mode.STUDENTS, null, List.of(), edit.addStudentIds());
        var resolved = edit.addStudentIds().isEmpty() ? new DrlRosterSelection.Resolved(List.of(), List.of(), Map.of(), false)
                : selectionPolicy.resolve(source, round, selection);
        if (resolved.skippedByReason().containsKey(DrlRosterSelection.Reason.UNAVAILABLE_FOR_ROUND.name())
                || !resolved.resolvedStudentIds().equals(edit.addStudentIds())) {
            throw scopeChanged();
        }
        // Evaluate additions and removals against the same snapshot.
        var existing = reads.existingScopes(round.id());
        var scopes = planScopes(existing, resolved.eligible(), new Command(selection, Map.of(), Map.of()));
        var plan = DrlRosterEditPlan.prepare(reads, json, round.id(), edit, resolved.eligible(), existing);
        return new PreparedEdit(resolved, scopes, plan);
    }

    private Saved commit(long actor, long roundId, UUID key, Operation operation, byte[] digest,
                         BiFunction<VerifiedSourceContext, DrlRosterAccess.Round, Saved> apply) {
        access.requireManage(actor);
        try {
            var probe = transaction.execute(status -> lockAndReplay(actor, roundId, key, operation, digest));
            if (probe.isPresent()) {
                return probe.get();
            }
            return transaction.execute(status -> {
                var source = access.source();
                var previous = lockAndReplay(actor, roundId, key, operation, digest);
                if (previous.isPresent()) {
                    return previous.get();
                }
                // A removal may also delete assignments. Keep them stable while checking the reviewed impact.
                var lock = operation == Operation.EDIT_DRAFT ? RoundLock.EXCLUSIVE : RoundLock.WRITE;
                var round = access.round(roundId, lock);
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
            var found = writes.findReceipt(actor, roundId, key, operation);
            access.requireManage(actor);
            return found.map(StoredReceipt::body).orElseThrow(DrlProblem::notFound);
        });
    }

    private Saved append(long actor, DrlRosterAccess.Round round, UUID key, Command command, byte[] digest,
                         VerifiedSourceContext source) {
        access.requireOpen(round);
        access.requireSemester(source, round);
        var resolved = selectionPolicy.resolve(source, round, command.selection());
        var scopes = new ScopePlan(List.of(), List.of());
        if (!resolved.eligible().isEmpty()) {
            var existing = reads.existingScopes(round.id());
            scopes = planScopes(existing, resolved.eligible(), command);
            if (round.state() == RoundStatus.OPEN) {
                var classes = resolved.eligible().stream().map(Enrollment::evaluationClassId).distinct()
                        .map(existing.classes()::get).filter(Objects::nonNull).map(StoredClass::classRoundId).toList();
                if (!classes.isEmpty()) {
                    boolean available = writes.lockOpenClasses(classes);
                    requireCurrentAccess(actor, round);
                    requireUnlocked(available);
                }
            }
        }
        return writeRoster(actor, round, key, digest, source, resolved, scopes, null);
    }

    private Saved writeRoster(long actor, DrlRosterAccess.Round round, UUID key, byte[] digest,
                              VerifiedSourceContext source, DrlRosterSelection.Resolved resolved,
                              ScopePlan scopes, DrlRosterEditPlan plan) {
        AssignmentStaff preloadedStaff = null;
        Map<Long, EvaluationClass> preloadedLeaders = null;
        if (round.state() == RoundStatus.DRAFT) {
            var filled = DrlRosterDefaults.resolve(references, source, round.semesterId(), scopes.faculties(), scopes.classes());
            scopes = new ScopePlan(filled.faculties(), filled.classes());
            preloadedStaff = filled.serving();
            preloadedLeaders = filled.leaders();
        }
        validator.requireValid(source, round.semesterId(), round.state() == RoundStatus.OPEN,
                scopes.classes().stream().map(scope -> new ClassPeople(scope.evaluationClassId(),
                        scope.leaderStudentId(), scope.advisorStaffId())).toList(),
                scopes.faculties().stream().map(scope -> new FacultyPerson(scope.facultyId(),
                        scope.representativeStaffId())).toList(),
                preloadedStaff, preloadedLeaders);
        var metadata = selectionPolicy.metadata(source, round.semesterId(), resolved.eligible());
        writes.apply(round.id(), round.semesterId(), resolved.eligible(), metadata, scopes.faculties(), scopes.classes(),
                plan == null ? null : plan.removals(),
                () -> requireCurrentAccess(actor, round));
        requireCurrentAccess(actor, round);
        String body = saveReceipt(actor, round, key, digest, resolved, plan);
        return new Saved(body, false);
    }

    private void requireCurrentAccess(long actor, DrlRosterAccess.Round round) {
        access.requireManage(actor);
        access.requireOpen(round);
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

    private static void requireSameClass(StoredClass current, long facultyId, Long leader, Long advisor) {
        if (current.facultyId() != facultyId || differs(leader, current.leaderStudentId())
                || differs(advisor, current.advisorStaffId())) {
            throw scopeChanged();
        }
        requireUnlocked(!current.locked());
    }

    private static void requireUnlocked(boolean available) {
        if (!available) {
            throw DrlProblem.conflict("DRL_CLASS_RESULT_LOCKED", "Danh sách xét của lớp đã được khóa.");
        }
    }

    private static boolean differs(Long requested, Long stored) {
        return requested != null && !Objects.equals(requested, stored);
    }

    static DrlProblem scopeChanged() {
        return DrlProblem.conflict("DRL_ROSTER_SCOPE_CHANGED",
                "Phạm vi lớp, Khoa hoặc phân công đã thay đổi. Hãy kiểm tra lại danh sách.");
    }

    private Optional<Saved> lockAndReplay(long actor, long roundId, UUID key, Operation operation, byte[] digest) {
        writes.lockCommand(actor, roundId, key, operation);
        var original = writes.findReceipt(actor, roundId, key, operation);
        access.requireManage(actor);
        return original.map(receipt -> {
            if (!MessageDigest.isEqual(digest, receipt.fingerprint())) {
                throw DrlProblem.keyReused();
            }
            return new Saved(receipt.body(), true);
        });
    }

    private String saveReceipt(long actor, DrlRosterAccess.Round round, UUID key, byte[] digest,
                               DrlRosterSelection.Resolved resolved, DrlRosterEditPlan plan) {
        String committedAt = DrlWire.wire(access.serverTime());
        String id = Long.toString(round.id());
        int added = resolved.eligible().size();
        int removed = plan == null ? 0 : plan.removals().removed().size();
        long considered = resolved.consideredCount() + removed;
        String body = serialize(new Receipt(id, committedAt, considered, added, resolved.skippedCount(),
                new TreeMap<>(resolved.skippedByReason()), resolved.firstSave(), removed));
        var details = new TreeMap<>(Map.of("consideredCount", Long.toString(considered),
                "addedCount", Integer.toString(added), "skippedCount", Long.toString(resolved.skippedCount())));
        Operation operation = plan == null ? Operation.ADD_STUDENTS : Operation.EDIT_DRAFT;
        if (plan != null) {
            details.put("removedCount", Integer.toString(removed));
            details.put("additions", serialize(resolved.eligible()));
            details.put("removedBallots", serialize(plan.removals().removed()));
            details.put("removedClasses", serialize(plan.removals().classes()));
            details.put("removedFaculties", serialize(plan.removals().faculties()));
        }
        String studentIds = serialize(resolved.resolvedStudentIds().stream().map(String::valueOf).toList());
        writes.record(actor, round.id(), key, operation, digest, body, studentIds, committedAt,
                plan == null ? null : plan.reason(), details);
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

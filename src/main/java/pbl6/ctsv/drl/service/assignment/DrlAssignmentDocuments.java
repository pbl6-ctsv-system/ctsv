package pbl6.ctsv.drl.service.assignment;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.beans.factory.ObjectProvider;
import pbl6.ctsv.drl.dto.roster.DrlRosterFilter.Role;
import pbl6.ctsv.drl.exception.DrlProblem;
import pbl6.ctsv.drl.reference.DrlReferenceData;
import pbl6.ctsv.drl.repository.assignment.DrlAssignmentRepository;
import pbl6.ctsv.drl.repository.assignment.DrlAssignmentRepository.DocumentLink;
import pbl6.ctsv.drl.repository.assignment.DrlAssignmentRepository.Scope;
import pbl6.ctsv.drl.service.assignment.DrlAssignmentReader.Snapshot;
import pbl6.ctsv.foundation.api.StaffReferenceSource;
import pbl6.ctsv.shared.documents.ManagedDocuments;
import pbl6.ctsv.shared.documents.ManagedDocuments.Document;
import pbl6.ctsv.shared.documents.ManagedDocuments.Recipient;
import pbl6.ctsv.shared.documents.ManagedDocuments.Slot;

/** Proves prepared-only slots through Shared, then keeps recipients with the assignment transaction. */
public final class DrlAssignmentDocuments {
    record Prepared(Map<Long, Map<Role, List<Long>>> slots) {
        static final Prepared EMPTY = new Prepared(Map.of());

        boolean editable(Long classRoundId, Role role) {
            return !forRole(classRoundId, role).isEmpty();
        }

        List<Long> forRole(Long classRoundId, Role role) {
            if (classRoundId == null) {
                return List.of();
            }
            return slots.getOrDefault(classRoundId, Map.of()).getOrDefault(role, List.of());
        }
    }

    private final DrlAssignmentRepository store;
    private final ObjectProvider<ManagedDocuments> documents;
    private final DrlReferenceData references;
    private final StaffReferenceSource staff;

    public DrlAssignmentDocuments(DrlAssignmentRepository store, ObjectProvider<ManagedDocuments> documents,
                                  DrlReferenceData references, StaffReferenceSource staff) {
        this.store = store;
        this.documents = documents;
        this.references = references;
        this.staff = staff;
    }

    Prepared load(List<Scope> scopes) {
        var classes = scopes.stream().filter(Scope::hasDocuments).map(Scope::classRoundId)
                .filter(Objects::nonNull).distinct().toList();
        var shared = documents.getIfAvailable();
        if (classes.isEmpty() || shared == null) {
            return Prepared.EMPTY;
        }
        var links = store.documentLinks(classes);
        List<Document> originals;
        try {
            originals = shared.describe("DRL", links.stream().map(DocumentLink::versionId).toList());
        } catch (ManagedDocuments.Problem failure) {
            if (failure.status() == 404 || failure.status() == 409) {
                return Prepared.EMPTY;
            }
            throw DrlProblem.publicFailure(failure.status(), failure.code());
        }
        var versions = originals.stream().collect(Collectors.toMap(Document::versionId, item -> item));
        var slotIds = originals.stream().flatMap(item -> item.slots().stream()).map(Slot::id).toList();
        Set<Long> safe;
        try {
            safe = shared.reassignablePreparedSlots("DRL", slotIds);
        } catch (ManagedDocuments.Problem failure) {
            throw DrlProblem.publicFailure(failure.status(), failure.code());
        }
        Map<Long, Map<Role, List<Long>>> result = new HashMap<>();
        var byClass = links.stream().collect(Collectors.groupingBy(DocumentLink::classRoundId));
        for (var entry : byClass.entrySet()) {
            var pair = entry.getValue();
            if (pair.size() != 2) {
                continue;
            }
            var minutes = document(pair, 1, versions);
            var summary = document(pair, 2, versions);
            if (!shape(minutes, "BIEN_BAN", List.of("gvcn", "lop_truong"))
                    || !shape(summary, "BANG_TONG_HOP", List.of("khoa", "gvcn", "lop_truong"))
                    || minutes.documentId() == summary.documentId()) {
                continue;
            }
            Map<Role, List<Long>> roles = new HashMap<>();
            for (Role role : Role.values()) {
                var required = (role == Role.REPRESENTATIVE ? List.of(summary) : List.of(minutes, summary)).stream()
                        .flatMap(item -> item.slots().stream()).filter(slot -> roleCode(role).equals(slot.role()))
                        .map(Slot::id).toList();
                if (safe.containsAll(required)) {
                    roles.put(role, List.copyOf(required));
                }
            }
            result.put(entry.getKey(), Map.copyOf(roles));
        }
        return new Prepared(Map.copyOf(result));
    }

    private static Document document(List<DocumentLink> pair, int type, Map<Long, Document> versions) {
        var matches = pair.stream().filter(link -> link.type() == type).toList();
        return matches.size() == 1 ? versions.get(matches.getFirst().versionId()) : null;
    }

    private static boolean shape(Document document, String type, List<String> roles) {
        if (document == null || !type.equals(document.type()) || document.slots().size() != roles.size()) {
            return false;
        }
        for (int index = 0; index < roles.size(); index++) {
            final int position = index + 1;
            var matches = document.slots().stream().filter(slot -> slot.position() == position).toList();
            if (matches.size() != 1 || !roles.get(index).equals(matches.getFirst().role())
                    || !"prepared".equals(matches.getFirst().state())) {
                return false;
            }
        }
        return true;
    }

    void replaceClass(Snapshot snapshot, Scope before, Long leaderId, Long advisorId) {
        var recipients = new ArrayList<Recipient>();
        var prepared = snapshot.prepared();
        var leaderSlots = prepared.forRole(before.classRoundId(), Role.LEADER);
        if (!Objects.equals(before.leaderStudentId(), leaderId) && !leaderSlots.isEmpty()) {
            var identity = references.findEvaluationClasses(snapshot.source(), snapshot.round().semesterId(), List.of(leaderId))
                    .students().get(leaderId);
            if (identity == null) {
                throw DrlProblem.conflict("DRL_ROSTER_SCOPE_CHANGED", "Không còn đủ dữ kiện người được phân công.");
            }
            leaderSlots.forEach(id -> recipients.add(new Recipient(id, identity.userId(), null)));
        }
        var advisorSlots = prepared.forRole(before.classRoundId(), Role.ADVISOR);
        if (!Objects.equals(before.advisorStaffId(), advisorId) && !advisorSlots.isEmpty()) {
            var identity = staff.staffIdentities(Set.of(advisorId)).get(advisorId);
            if (identity == null) {
                throw DrlProblem.conflict("DRL_ROSTER_SCOPE_CHANGED", "Không còn đủ dữ kiện người được phân công.");
            }
            advisorSlots.forEach(id -> recipients.add(new Recipient(id, identity.userId(), advisorId)));
        }
        replace(recipients);
    }

    void replaceFaculty(Snapshot snapshot, Long representativeId) {
        var slots = snapshot.rows().stream()
                .flatMap(row -> snapshot.prepared().forRole(row.classRoundId(), Role.REPRESENTATIVE).stream())
                .distinct().toList();
        if (slots.isEmpty()) {
            return;
        }
        var identity = staff.staffIdentities(Set.of(representativeId)).get(representativeId);
        if (identity == null) {
            throw DrlProblem.conflict("DRL_ROSTER_SCOPE_CHANGED", "Không còn đủ dữ kiện người được phân công.");
        }
        replace(slots.stream().map(id -> new Recipient(id, identity.userId(), representativeId)).toList());
    }

    private void replace(List<Recipient> recipients) {
        if (recipients.isEmpty()) {
            return;
        }
        var shared = documents.getIfAvailable();
        if (shared == null) {
            throw DrlProblem.publicFailure(503, "DEPENDENCY_UNAVAILABLE");
        }
        try {
            shared.reassignPrepared("DRL", recipients);
        } catch (ManagedDocuments.Problem failure) {
            if (failure.status() == 404 || failure.status() == 409) {
                throw DrlProblem.reassignmentBlocked("request", "SIGNING_UNVERIFIED");
            }
            throw DrlProblem.publicFailure(failure.status(), failure.code());
        }
    }

    private static String roleCode(Role role) {
        return switch (role) {
            case LEADER -> "lop_truong";
            case ADVISOR -> "gvcn";
            case REPRESENTATIVE -> "khoa";
        };
    }
}

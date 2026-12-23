package pbl6.ctsv.drl.service.assignment;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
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
import pbl6.ctsv.drl.repository.signing.DrlSigningLedger;
import pbl6.ctsv.drl.service.assignment.DrlAssignmentReader.Snapshot;
import pbl6.ctsv.drl.service.signing.DrlSigner;
import pbl6.ctsv.drl.service.signing.DrlSigningEvidence;
import pbl6.ctsv.foundation.api.StaffReferenceSource;
import pbl6.ctsv.shared.documents.ManagedDocuments;
import pbl6.ctsv.shared.documents.ManagedDocuments.Document;
import pbl6.ctsv.shared.documents.ManagedDocuments.Slot;
import pbl6.ctsv.shared.documents.ManagedSigning.Replacement;

/** Matches each assigned role to its own ledger entries and Shared evidence under the business locks. */
public final class DrlAssignmentDocuments {
    private record Position(long classRoundId, Role role) {}

    private record Target(Slot slot, long requestId, int calls) {
        Replacement assign(Long userId, Long staffId) {
            return new Replacement(requestId, slot, userId, staffId, calls);
        }
    }

    record Prepared(Map<Position, List<Target>> slots, Set<Position> signed) {
        static final Prepared EMPTY = new Prepared(Map.of(), Set.of());

        boolean signed(Scope row, Role role) {
            return row.classRoundId() != null && signed.contains(new Position(row.classRoundId(), role));
        }

        boolean needsUser(List<Scope> rows, Role role) {
            return rows.stream().flatMap(row -> forRole(row.classRoundId(), role).stream())
                    .anyMatch(target -> target.slot().userId() != null);
        }

        boolean editable(Scope row, Role role, Long assignedUser) {
            var targets = forRole(row.classRoundId(), role);
            Long staffId = DrlAssignmentSources.assignedStaff(row, role);
            return !targets.isEmpty() && targets.stream()
                    .allMatch(target -> DrlSigner.matchesRecipient(target.slot(), staffId, assignedUser));
        }

        private List<Target> forRole(Long classRoundId, Role role) {
            return classRoundId == null ? List.of() : slots.getOrDefault(new Position(classRoundId, role), List.of());
        }
    }

    private final DrlAssignmentRepository store;
    private final DrlSigningLedger ledger;
    private final ObjectProvider<ManagedDocuments> documents;
    private final DrlReferenceData references;
    private final StaffReferenceSource staff;

    public DrlAssignmentDocuments(DrlAssignmentRepository store, DrlSigningLedger ledger,
                                  ObjectProvider<ManagedDocuments> documents,
                                  DrlReferenceData references, StaffReferenceSource staff) {
        this.store = store;
        this.ledger = ledger;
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
        var originals = shared.describeUnambiguous("DRL", links.stream().map(DocumentLink::versionId).toList());
        var versions = originals.stream().collect(Collectors.toMap(Document::versionId, item -> item));
        var requests = originals.stream().map(Document::requestId).filter(Objects::nonNull).toList();
        var evidence = new DrlSigningEvidence(ledger, requests);
        Map<Position, List<Target>> available = new HashMap<>();
        Set<Position> signed = new HashSet<>();
        var byClass = links.stream().collect(Collectors.groupingBy(DocumentLink::classRoundId));
        for (var entry : byClass.entrySet()) {
            var pair = entry.getValue();
            var minutes = document(pair, 1, versions);
            var summary = document(pair, 2, versions);
            if (!shape(summary, "BANG_TONG_HOP", List.of("khoa", "gvcn", "lop_truong"))
                    || (minutes != null && minutes.documentId() == summary.documentId())) {
                continue;
            }
            boolean validMinutes = shape(minutes, "BIEN_BAN", List.of("gvcn", "lop_truong"));
            for (Role role : Role.values()) {
                if (role != Role.REPRESENTATIVE && !validMinutes) {
                    continue;
                }
                var position = new Position(entry.getKey(), role);
                var required = role == Role.REPRESENTATIVE ? List.of(summary) : List.of(minutes, summary);
                var targets = new ArrayList<Target>();
                for (var doc : required) {
                    var slot = doc.slots().stream().filter(s -> roleCode(role).equals(s.role())).findFirst().orElseThrow();
                    if (doc.requestId() == null) {
                        continue;
                    }
                    var assessment = evidence.assess(doc.requestId(), slot);
                    if (assessment.signed()) {
                        signed.add(position);
                    }
                    assessment.unsignedCalls().ifPresent(count -> targets.add(new Target(slot, doc.requestId(), count)));
                }
                if (targets.size() == required.size()) {
                    available.put(position, List.copyOf(targets));
                }
            }
        }
        return new Prepared(Map.copyOf(available), Set.copyOf(signed));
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
            if (matches.size() != 1 || !roles.get(index).equals(matches.getFirst().role())) {
                return false;
            }
        }
        return true;
    }

    void replaceClass(Snapshot snapshot, Scope before, Long leaderId, Long advisorId) {
        var recipients = new ArrayList<Replacement>();
        var prepared = snapshot.prepared();
        var leaderSlots = prepared.forRole(before.classRoundId(), Role.LEADER);
        if (!Objects.equals(before.leaderStudentId(), leaderId) && !leaderSlots.isEmpty()) {
            var identity = references.findEvaluationClasses(snapshot.source(), snapshot.round().semesterId(), List.of(leaderId))
                    .students().get(leaderId);
            if (identity == null) {
                throw DrlProblem.conflict("DRL_ROSTER_SCOPE_CHANGED", "Không còn đủ dữ kiện người được phân công.");
            }
            leaderSlots.forEach(target -> recipients.add(target.assign(identity.userId(), null)));
        }
        var advisorSlots = prepared.forRole(before.classRoundId(), Role.ADVISOR);
        if (!Objects.equals(before.advisorStaffId(), advisorId) && !advisorSlots.isEmpty()) {
            var identity = staff.staffIdentities(Set.of(advisorId)).get(advisorId);
            if (identity == null) {
                throw DrlProblem.conflict("DRL_ROSTER_SCOPE_CHANGED", "Không còn đủ dữ kiện người được phân công.");
            }
            advisorSlots.forEach(target -> recipients.add(target.assign(identity.userId(), advisorId)));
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
        replace(slots.stream().map(target -> target.assign(identity.userId(), representativeId)).toList());
    }

    private void replace(List<Replacement> recipients) {
        if (recipients.isEmpty()) {
            return;
        }
        try {
            ledger.reassignUnsigned(recipients);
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

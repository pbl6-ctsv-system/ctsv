package pbl6.ctsv.drl.service.signing;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.OptionalInt;
import java.util.Set;
import java.util.stream.Collectors;
import pbl6.ctsv.drl.repository.signing.DrlSigningLedger;
import pbl6.ctsv.drl.repository.signing.DrlSigningLedger.SigningAttempt;
import pbl6.ctsv.drl.service.dossier.DrlDossierService;
import pbl6.ctsv.shared.ca.CaPdfPreflight;
import pbl6.ctsv.shared.documents.ManagedDocuments.Slot;
import pbl6.ctsv.shared.documents.ManagedSigning.SlotHistory;

/** One batch for the requested PDFs. A slot can be signed, safely unsigned, or unproven. */
public final class DrlSigningEvidence {
    private final Map<Long, List<SlotHistory>> history;
    private final Map<Long, List<SigningAttempt>> attempts;
    private final Set<Long> trackedRequests;

    public DrlSigningEvidence(DrlSigningLedger ledger, List<Long> requestIds) {
        history = ledger.slotHistory(requestIds).stream().collect(Collectors.groupingBy(SlotHistory::slotId));
        var commands = ledger.signingAttempts(history.keySet());
        attempts = commands.stream().collect(Collectors.groupingBy(SigningAttempt::slotId));
        trackedRequests = commands.stream().map(SigningAttempt::requestId).collect(Collectors.toSet());
    }

    boolean recipientChanged(Slot slot) {
        var calls = history.get(slot.id());
        return calls != null && calls.stream().anyMatch(call -> !call.sameRecipient(slot));
    }

    /** A count is available only for a proven unsigned slot. It guards the conditional update. */
    public record Assessment(boolean signed, OptionalInt unsignedCalls) {
        private static final Assessment SIGNED = new Assessment(true, OptionalInt.empty());
        private static final Assessment UNVERIFIED = new Assessment(false, OptionalInt.empty());
    }

    public Assessment assess(long request, Slot slot) {
        var calls = history.getOrDefault(slot.id(), List.of());
        if (calls.isEmpty() || calls.stream().anyMatch(call -> call.requestId() != request || !call.sameRecipient(slot))) {
            return Assessment.UNVERIFIED;
        }
        var commands = attempts.getOrDefault(slot.id(), List.of());
        if (!allClosed(request, commands, calls)) {
            return Assessment.UNVERIFIED;
        }
        if ("signed".equals(slot.state())) {
            for (var command : commands) {
                if (command.requestId() == request && "SIGNED".equals(command.state())
                        && Objects.equals(slot.userId(), command.userId())
                        && calls.stream().anyMatch(call -> matches(command, call))) {
                    return Assessment.SIGNED;
                }
            }
            return Assessment.UNVERIFIED;
        }
        var current = calls.getFirst();
        if (!current.unsigned() || (current.started() && !trackedRequests.contains(request))
                || commands.stream().anyMatch(command -> "SIGNED".equals(command.state()))) {
            return Assessment.UNVERIFIED;
        }
        return new Assessment(false, OptionalInt.of(current.callId() == null ? 0 : calls.size()));
    }

    private static boolean matches(SigningAttempt attempt, SlotHistory call) {
        var result = call.result();
        return result != null && !call.uncertain() && "SIGN".equals(call.operation())
                && call.requestId() == attempt.requestId() && Objects.equals(call.callId(), attempt.signId())
                && Objects.equals(result.receiptId(), attempt.receiptId()) && Objects.equals(result.resultId(), attempt.resultId())
                && Objects.equals(result.certificateCheckId(), attempt.certificateCheckId())
                && attempt.email().equals(result.email()) && DrlDossierService.FILE_SCOPE.equals(result.fileScope())
                && result.bytes() > 0 && result.bytes() <= CaPdfPreflight.MAX_BYTES
                && (("REAL".equals(result.mode()) && "cryptographic_verified".equals(result.signatureCheck()))
                    || ("STUB".equals(result.mode()) && "SIMULATED".equals(result.signatureCheck())));
    }

    private static boolean allClosed(long request, List<SigningAttempt> attempts, List<SlotHistory> calls) {
        // No call may be left unexplained, even if the slot still says 'prepared'.
        Map<Long, String> expected = new HashMap<>();
        for (var attempt : attempts) {
            if (attempt.requestId() != request || !("FAILED".equals(attempt.state())
                    || "UPLOAD_RESOLVED".equals(attempt.state()) || "SIGNED".equals(attempt.state()))) {
                return false;
            }
            if (attempt.uploadId() != null && expected.put(attempt.uploadId(), "UPLOAD") != null) {
                return false;
            }
            if (attempt.signId() != null && expected.put(attempt.signId(), "SIGN") != null) {
                return false;
            }
        }
        for (var call : calls) {
            if (call.callId() != null && (call.uncertain() || call.operation() == null
                    || !call.operation().equals(expected.remove(call.callId())))) {
                return false;
            }
        }
        return expected.isEmpty();
    }
}

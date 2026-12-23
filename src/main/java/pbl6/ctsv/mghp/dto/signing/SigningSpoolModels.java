package pbl6.ctsv.mghp.dto.signing;

import java.time.Instant;
import java.util.UUID;
import pbl6.ctsv.mghp.validator.signing.SigningFailurePolicy;
import pbl6.ctsv.shared.ca.CaProviderDtos.Receipt;

public final class SigningSpoolModels {

    private SigningSpoolModels() {
    }

    public record Context(UUID operation, long attempt, long request, long step, long actor, String role,
            String account, String title, String round, int version, String inputHash, String documentType,
            String semester, String accountId) {
        public Context(UUID operation, long attempt, long request, long step, long actor, String role, String account,
                String title, String round, int version, String inputHash) {
            this(operation, attempt, request, step, actor, role, account, title, round, version, inputHash, "unknown",
                    "", null);
        }
    }

    public record Entry(Context context, Receipt receipt, String fileName, long size, String sha256, boolean hadError,
            SigningFailurePolicy.Result error, UUID errorEvent, Instant errorAt, Instant receivedAt, Instant updatedAt,
            boolean completed, boolean deleted, boolean reported) {
    }

}

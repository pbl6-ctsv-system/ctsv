package pbl6.ctsv.foundation.api;

import java.util.Optional;
import java.util.UUID;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.UserIdentity;

/** Reads the authenticated signer's current identity inside the caller's transaction. */
@FunctionalInterface
public interface SigningIdentityPort {

    record SigningIdentity(UserIdentity user, UUID accountId, String fullName, String email) {
        @Override
        public String toString() {
            return "SigningIdentity[REDACTED]";
        }
    }

    /** Locks the account, verified binding and CTSV user until commit. Empty for an invalid signing identity. */
    Optional<SigningIdentity> lockForSigning(long userId, UUID accountId);

    /** Confirmation preview only. A write must recheck with lockForSigning. */
    default Optional<SigningIdentity> findForSigning(long userId, UUID accountId) {
        return Optional.empty();
    }
}

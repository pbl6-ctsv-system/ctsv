package pbl6.ctsv.foundation.api;

/** Subsystem check under the CTSV user lock, before changing a signer's name or email. */
@FunctionalInterface
public interface SigningIdentityMutationGuard {
    boolean hasOpenSigningAttempt(long userId);
}

package pbl6.ctsv.shared.files;
import pbl6.ctsv.foundation.api.FoundationAccess;

/** Module-owned object authorization, evaluated inside the authenticated caller's SQL transaction. */
public interface FileReadPolicy {
 /** Reserved module scope, or null for the established legacy grant-only policies.
  * A scoped file never falls back to its uploader when this policy denies or is absent. */
 default String scope(){return null;}
 /** Ownership fact only, used to prevent moving a legacy binding into a different module.
  * This does not grant read permission. Implementations query their own business links. */
 default boolean ownsLegacy(long fileId){return false;}
 /** A module may own a legacy binding without changing immutable file metadata.
  * Present false is authoritative: never fall back to uploader or another module's policy. */
 default java.util.Optional<Boolean> legacyDecision(long fileId,FoundationAccess.Identity identity){return java.util.Optional.empty();}
 boolean canRead(long fileId,FoundationAccess.Identity identity);
}

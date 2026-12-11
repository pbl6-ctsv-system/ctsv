package pbl6.ctsv.shared.files;
import pbl6.ctsv.foundation.api.FoundationAccess;

/** Module-owned object authorization, evaluated inside the authenticated caller's SQL transaction. */
public interface FileReadPolicy {
 /** Reserved module scope, or null for the established legacy grant-only policies.
  * A scoped file never falls back to its uploader when this policy denies or is absent. */
 default String scope(){return null;}
 boolean canRead(long fileId,FoundationAccess.Identity identity);
}

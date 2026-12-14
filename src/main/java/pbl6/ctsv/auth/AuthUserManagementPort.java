package pbl6.ctsv.auth;

import java.util.List;
import java.util.Set;
import java.util.UUID;
import pbl6.ctsv.auth.AuthIdentityReadPort.VerifiedProfileLink;

/** Narrow CTSV provisioning boundary. Database operations always join the caller's active transaction. */
public interface AuthUserManagementPort {
    interface PreparedPassword {
    }

    record Account(UUID id, String username, String canonical, boolean active, boolean ctsvAccess, boolean rootAdmin,
            long version, String rowVersion, List<VerifiedProfileLink> links) {}

    String username(String input);

    String canonical(String input);

    boolean trusts(String source);

    void validatePassword(String input);

    PreparedPassword prepare(String input);

    /** Ordered by canonical login and UUID for the request-local management index. */
    List<Account> directory();

    Account find(UUID id);

    Set<UUID> ordinaryAccountIds(Set<UUID> candidates);

    boolean usernameTaken(String username);

    boolean linkTaken(VerifiedProfileLink link);

    void create(UUID actor, UUID target, String username, PreparedPassword password, VerifiedProfileLink link,
            UUID correlation);

    void grantPortalAccess(UUID actor, UUID target, UUID correlation);

    void setActive(UUID actor, UUID target, boolean active, String reason, UUID correlation);

    void reset(UUID actor, UUID target, PreparedPassword password, String reason, UUID correlation);
}

package pbl6.ctsv.auth;

import java.util.UUID;

/** Initial synthetic administrator only. Failure must abort the caller's Auth transaction. */
public interface AuthDemoBootstrapHook {
    boolean isEmptyDemo();
    void bindAdministrator(UUID accountId, String issuer, UUID correlation);
}

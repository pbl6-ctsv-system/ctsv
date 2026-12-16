package pbl6.ctsv.foundation.authz.admin;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.Supplier;
import org.springframework.jdbc.core.JdbcTemplate;
import pbl6.ctsv.auth.AuthFailure;
import pbl6.ctsv.auth.AuthUserManagementPort.PreparedPassword;
import pbl6.ctsv.auth.AuthUserManagementPort;
import pbl6.ctsv.foundation.api.FoundationSyncReadPort.VerifiedSourceContext;
import pbl6.ctsv.foundation.authz.AdminProtectionGuard;
import pbl6.ctsv.foundation.authz.AuthzWebAdvice.AuthzException;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminDtos.ActorSession;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminDtos.AdminResult;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminDtos.HasNextPageResponse;
import pbl6.ctsv.foundation.authz.admin.UserAdminDtos.FilterOption;
import pbl6.ctsv.foundation.authz.admin.UserAdminDtos.FilterQuery;
import pbl6.ctsv.foundation.authz.admin.UserAdminDtos.Complete;
import pbl6.ctsv.foundation.authz.admin.UserAdminDtos.Create;
import pbl6.ctsv.foundation.authz.admin.UserAdminDtos.Page;
import pbl6.ctsv.foundation.authz.admin.UserAdminDtos.Query;
import pbl6.ctsv.foundation.authz.admin.UserAdminReadModel.Detail;
import pbl6.ctsv.foundation.authz.admin.UserAdminReadModel.Profile;

import static pbl6.ctsv.foundation.authz.admin.UserAdminDtos.conflict;
import static pbl6.ctsv.foundation.authz.admin.UserAdminDtos.invalid;

public final class UserAdminService {
    final AuthzAdminSupport support;
    final AuthzAdminHttp http;
    final UserAdminReadModel users;
    final AuthUserManagementPort auth;
    final JdbcTemplate db;
    private final AuthzIdentityAdminService identities;
    private final AdminProtectionGuard guard;

    public UserAdminService(JdbcTemplate db, AuthUserManagementPort auth, AuthzAdminSupport support,
            AdminProtectionGuard guard, AuthzIdentityAdminService identities) {
        this.db = db;
        this.auth = auth;
        this.support = support;
        this.http = support.http();
        this.users = new UserAdminReadModel(db, auth, support);
        this.guard = guard;
        this.identities = identities;
    }

    static Set<String> resources(String tab, boolean directory) {
        return switch (tab) {
        case "student" -> directory ? Set.of("students", "classes", "units", "cohorts") : Set.of("students");
        case "staff" -> directory ? Set.of("staff", "units") : Set.of("staff");
        case "system" -> Set.of();
        case "accounts" -> Set.of("students", "staff");
        default -> throw invalid("tab");
        };
    }

    HasNextPageResponse<FilterOption> filters(ActorSession actor, FilterQuery q) {
        return support.executeInReadTx(() -> {
            var context = support.source(q.facultyId() == null ? Set.of(q.kind()) : Set.of("classes", "units"));
            support.requireLiveUsersManage(actor);
            return users.filters(q, context.sourceId());
        });
    }

    Page list(ActorSession actor, Query q) {
        return support.executeInReadTx(() -> {
            var context = support.source("system".equals(q.profileType()) ? Set.of() : resources(q.tab(), true));
            support.requireLiveUsersManage(actor);
            return users.list(q, context, actor.userId());
        });
    }

    AdminResult<Map<String, Object>> detail(ActorSession actor, UUID id) {
        return support.executeUserRead(actor, () -> detailInAuthorizedReadTx(actor, id));
    }

    AdminResult<Map<String, Object>> detailInAuthorizedReadTx(ActorSession actor, UUID id) {
        var detail = users.detail(id, actor.userId());
        return AdminResult.ok(detail.body(), detail.account().rootAdmin() ? null : detail.etag());
    }

    static <T> T authCall(Supplier<T> command) {
        try {
            return command.get();
        } catch (AuthFailure failure) {
            throw switch (failure.code()) {
            case "SELF_LOCKOUT_FORBIDDEN" -> AuthzException.selfLockout();
            case "LAST_ADMIN_PROTECTED" -> AuthzException.lastAdminProtected();
            case "PASSWORD_INVALID" -> invalid("password");
            case "INVALID_REQUEST" -> invalid("username");
            case "FORBIDDEN" -> new AuthzException(403, "PERMISSION_DENIED", "NONE", "Tài khoản được bảo vệ",
                    "Tài khoản quản trị Auth gốc được quản lý riêng.");
            case "VERSION_CONFLICT" -> AuthzAdminHttp.etagMismatch();
            case "NOT_FOUND" -> AuthzAdminHttp.notFound("Không tìm thấy tài khoản.");
            default -> failure.status() == 409 ? conflict() : AuthzException.unavailable();
            };
        }
    }

    void startWrite(ActorSession actor) {
        guard.acquireAdminGuardLock();
        db.queryForObject("""
                SELECT catalog_version FROM dbo.authz_catalog_meta WITH (UPDLOCK,HOLDLOCK) WHERE id=1
                """, Long.class);
        support.requireLiveUsersManage(actor);
    }

    private Detail lock(ActorSession actor, UUID id, String etag, boolean changesIdentity) {
        startWrite(actor);
        var current = lockTarget(actor, id, changesIdentity);
        http.verifyIfMatch(etag, current.etag());
        return current;
    }

    private Detail lockTarget(ActorSession actor, UUID id, boolean changesIdentity) {
        var discovered = users.owner(id);
        var ids = discovered == null ? List.of(id) : support.managementAccounts(discovered.id());
        var lockIds = new ArrayList<>(ids);
        lockIds.add(id);
        lockIds.add(actor.accountId());
        var userIds = discovered == null ? List.of(actor.userId()) : List.of(actor.userId(), discovered.id());
        support.lockAccountsAndBindings(lockIds, userIds);
        guard.lockUsersAscending(userIds);
        support.requireLiveUsersManage(actor);
        support.requireOrdinaryAccounts(changesIdentity ? ids : List.of(id));
        var current = users.detail(id, actor.userId());
        if (!Objects.equals(discovered, current.identity()) || !ids.equals(current.accounts())) {
            throw conflict();
        }
        return current;
    }

    AdminResult<Map<String, Object>> create(ActorSession actor, UUID key, Create command) {
        String reason = http.requireReason(command.reason());
        String email = http.requireNormalizedEmail(command.email());
        boolean system = command.tab().equals("system");
        String username = system ? authCall(() -> auth.username(command.username())) : null;
        String name = system ? http.requireFullName(command.fullName()) : null;
        String fingerprint = http.computeRequestFingerprint("POST", AuthzAdminHttp.ACCOUNTS_PATH, Map.of(), Map.of(),
                Arrays.asList(command.tab(), command.profileId(), username, name, email, reason));
        var password = authCall(() -> auth.prepare(command.initialPassword()));
        return support.executeInTx(() -> {
            var context = support.source(resources(command.tab(), false));
            startWrite(actor);
            var replay = support.lookupReceipt(actor.userId(), "POST", AuthzAdminHttp.ACCOUNTS_PATH, key, fingerprint,
                    CreatedAccount.class);
            if (replay.isPresent()) {
                var saved = replay.get();
                UUID target = UUID.fromString((String) saved.body().detail().get("accountId"));
                lockReplay(actor, target);
                return AdminResult.replayed(saved.status(), saved.body().detail(), saved.etag(), saved.location());
            }
            UUID id = UUID.randomUUID();
            lockCreation(actor, id);
            Profile p = system ? null : users.find(command.tab(), command.profileId(), true);
            if (!system && p == null) {
                throw AuthzAdminHttp.notFound("Không tìm thấy hồ sơ.");
            }
            if (p != null && !UserAdminReadModel.manualAllowed(users.creationIssues(p, context))) {
                throw conflict();
            }
            String login = p == null ? username : authCall(() -> auth.username(p.code()));
            if (users.emailExists(email)) {
                throw conflict();
            }
            support.requireLiveUsersManage(actor);
            var result = provision(actor, id, p, login, name, email, password, reason, key);
            String location = AuthzAdminHttp.ACCOUNTS_PATH + "/" + id;
            support.storeCompletedReceipt(actor.userId(), "POST", AuthzAdminHttp.ACCOUNTS_PATH, key, fingerprint, 201,
                    result.etag(), location, new CreatedAccount(result.body()));
            return AdminResult.created(result.body(), result.etag(), location, null);
        });
    }

    private record CreatedAccount(Map<String, Object> detail) {}

    Detail lockReplay(ActorSession actor, UUID id) {
        return lockTarget(actor, id, true);
    }

    void lockCreationOnly(ActorSession actor, UUID target) {
        support.lockAccountsAndBindings(List.of(actor.accountId(), target), List.of(actor.userId()));
        guard.lockUsersAscending(List.of(actor.userId()));
    }

    void lockCreation(ActorSession actor, UUID target) {
        lockCreationOnly(actor, target);
        support.requireLiveUsersManage(actor);
    }

    /** Persists Auth account + L1A identity + audit after caller has locked, authorized, and validated uniqueness. */
    Detail provision(ActorSession actor, UUID id, Profile profile, String login, String name, String email,
            PreparedPassword password, String reason, UUID correlation) {
        String fullName = http.requireFullName(profile == null ? name : profile.name());
        authCall(() -> {
            auth.create(actor.accountId(), id, login, password, profile == null ? null : profile.link(), correlation);
            return null;
        });
        long user = identities.insertIdentity(id, fullName, email,
                profile != null && !profile.student() ? profile.id() : null,
                profile != null && profile.student() ? profile.id() : null);
        var result = users.detail(id, actor.userId());
        if (!"ACTIVE".equals(result.status())) {
            throw conflict();
        }
        audit(actor, user, "IDENTITY_CREATE", null, result, reason, correlation);
        return result;
    }

    AdminResult<Map<String, Object>> complete(ActorSession actor, UUID id, String etag, Complete command) {
        var required = new HashSet<String>();
        var desired = new TreeMap<String, Long>();
        for (var p : command.profiles()) {
            if (!Set.of("staff", "student").contains(p.profileType())
                    || desired.put(p.profileType(), p.profileId()) != null) {
                throw invalid("profiles");
            }
            required.addAll(resources(p.profileType(), false));
        }
        String reason = http.requireReason(command.reason());
        String email = http.requireNormalizedEmail(command.email());
        return support.executeInTx(() -> {
            var context = support.source(required);
            var before = lock(actor, id, etag, true);
            if (!"INCOMPLETE".equals(before.status())) {
                throw conflict();
            }
            String suggested = verifyCompletion(before, desired, context);
            UUID correlation = UUID.randomUUID();
            support.requireLiveUsersManage(actor);
            authCall(() -> {
                auth.grantPortalAccess(actor.accountId(), id, correlation);
                return null;
            });
            long user = completeIdentity(before, id, desired, command.fullName(), suggested, email);
            var after = users.detail(id, actor.userId());
            if (!"ACTIVE".equals(after.status())) {
                throw conflict();
            }
            String action = before.identity() == null ? "IDENTITY_CREATE" : "IDENTITY_UPDATE";
            audit(actor, user, action, before, after, reason, correlation);
            return AdminResult.ok(after.body(), after.etag(),
                    user == actor.userId() ? after.identity().revision() : null);
        });
    }

    private String verifyCompletion(Detail before, Map<String, Long> desired, VerifiedSourceContext context) {
        var missing = new TreeMap<String, Long>();
        var verified = new HashSet<String>();
        String suggested = null;
        for (Profile p : before.profiles()) {
            if (!auth.trusts(p.system()) || !before.account().links().contains(p.link())) {
                if (before.accounts().size() > 1 && p.owner() != null) {
                    continue;
                }
                throw conflict();
            }
            if (!verified.add(p.tab())) {
                throw conflict();
            }
            if (p.owner() == null) {
                missing.put(p.tab(), p.id());
                if (p.name() != null && !p.name().isBlank()) {
                    suggested = p.name();
                }
            } else if (before.identity() == null || p.owner() != before.identity().id()) {
                throw conflict();
            }
        }
        if (verified.size() != before.account().links().size() || !missing.equals(desired)) {
            throw conflict();
        }
        for (var entry : desired.entrySet()) {
            var p = users.find(entry.getKey(), entry.getValue(), true);
            if (p == null || !p.present() || !Objects.equals(p.source(), context.sourceId()) || p.owner() != null
                    || !before.account().links().contains(p.link())) {
                throw conflict();
            }
        }
        return suggested;
    }

    private long completeIdentity(Detail before, UUID id, Map<String, Long> desired, String fullName, String suggested,
            String email) {
        if (before.identity() == null) {
            String name = http.requireFullName(fullName == null ? suggested : fullName);
            if (users.emailExists(email)) {
                throw conflict();
            }
            return identities.insertIdentity(id, name, email, desired.get("staff"), desired.get("student"));
        }
        if (fullName != null || email != null) {
            throw invalid("profiles");
        }
        long user = before.identity().id();
        if (!desired.isEmpty()) {
            identities.attachProfiles(user, desired.get("staff"), desired.get("student"));
            if (db.update("""
                    UPDATE dbo.nguoi_dung SET authz_version=authz_version+1,thoi_diem_cap_nhat=SYSUTCDATETIME()
                    WHERE id=? AND authz_version=? AND thoi_diem_xoa IS NULL
                    """, user, before.identity().revision()) != 1) {
                throw AuthzAdminHttp.etagMismatch();
            }
        }
        return user;
    }

    AdminResult<Map<String, Object>> setActive(ActorSession actor, UUID id, String etag, boolean active,
            String reason) {
        String validated = http.requireReason(reason);
        return support.executeInTx(() -> {
            var before = lock(actor, id, etag, false);
            if (!active && (actor.accountId().equals(id)
                    || before.identity() != null && before.identity().id() == actor.userId())) {
                throw AuthzException.selfLockout();
            }
            var admins = active ? null : guard.captureAdminCtsvSnapshotBeforeAuthMutation();
            UUID correlation = UUID.randomUUID();
            authCall(() -> {
                auth.setActive(actor.accountId(), id, active, validated, correlation);
                return null;
            });
            if (before.identity() != null && !active) {
                guard.verifyAdminCtsvInvariant(actor.userId(), Set.of(before.identity().id()), admins);
            }
            var after = users.detail(id, actor.userId());
            audit(actor, null, "ACCOUNT_STATUS_CHANGED", before, after, validated, correlation);
            return AdminResult.ok(after.body(), after.etag());
        });
    }

    void reset(ActorSession actor, UUID id, String etag, String password, String reason) {
        String validated = http.requireReason(reason);
        var prepared = authCall(() -> auth.prepare(password));
        support.executeInTx(() -> {
            var before = lock(actor, id, etag, false);
            var correlation = UUID.randomUUID();
            authCall(() -> {
                auth.reset(actor.accountId(), id, prepared, validated, correlation);
                return null;
            });
            audit(actor, null, "PASSWORD_RESET", before, users.detail(id, actor.userId()), validated, correlation);
            return null;
        });
    }

    private void audit(ActorSession actor, Long user, String action, Detail before, Detail after, String reason,
            UUID correlation) {
        support.insertAudit(actor.userId(), user == null ? "ACCOUNT" : "IDENTITY",
                user == null ? after.account().id().toString() : user.toString(), action,
                before == null ? null : snapshot(before, user), snapshot(after, user), reason, correlation);
    }

    private Map<String, Object> snapshot(Detail detail, Long user) {
        if (user != null) {
            var u = detail.identity();
            if (u == null) {
                return Map.of("active", false);
            }
            return AuthzIdentityAdminReadModel
                    .identityAuditSnapshot(new AuthzIdentityAdminReadModel.IdentityRow(u.id(), u.name(), u.email(),
                            u.active(), u.revision(), linkedId(detail, "staff"), linkedId(detail, "student")));
        }
        return Map.of("accountId", detail.account().id().toString(), "status", detail.status(), "authActive",
                detail.account().active(), "ctsvAccess", detail.account().ctsvAccess());
    }

    private static Long linkedId(Detail detail, String tab) {
        return detail.profiles().stream()
                .filter(p -> tab.equals(p.tab()) && Objects.equals(p.owner(), detail.identity().id())).map(Profile::id)
                .findFirst().orElse(null);
    }
}

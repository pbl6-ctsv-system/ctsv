package pbl6.ctsv.foundation.authz.admin;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HexFormat;
import java.util.Map;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataAccessException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.TransactionException;
import org.springframework.transaction.support.TransactionTemplate;
import pbl6.ctsv.auth.AuthIdentityReadPort;
import pbl6.ctsv.foundation.api.FoundationSyncReadPort;
import pbl6.ctsv.foundation.api.FoundationSyncReadPort.VerifiedSourceContext;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;
import pbl6.ctsv.foundation.authz.AdminProtectionGuard;
import pbl6.ctsv.foundation.authz.AuthzWebAdvice.AuthzException;
import pbl6.ctsv.foundation.authz.AuthzWebAdvice.FieldError;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminDtos.ActorSession;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminDtos.AdminResult;

/**
 * Shared DB/TX coordinator for all 20 AUTHZ admin APIs and platform-admin endpoints:
 * 3-layer live actor guard (L0 Auth + L1A nguoi_dung + L1B platform permission),
 * unified TX execution & SQL error translation, verified login lookup,
 * 1-TX COMPLETED idempotency receipt, and atomic audit writer.
 */
public final class AuthzAdminSupport {

    public static final String USERS_MANAGE_PERMISSION = "ctsv.users.manage";
    public static final String ROLES_MANAGE_PERMISSION = "ctsv.roles.manage";
    public static final String SYNC_MANAGE_PERMISSION = "ctsv.sync.manage";

    private static final Logger LOG = LoggerFactory.getLogger(AuthzAdminSupport.class);

    private record StoredReceipt(String etag, String location, JsonNode body) {}

    private record ReceiptRow(String payloadHash, String status, Integer responseStatus, String responseBody) {}

    private record L1Status(boolean active, boolean deleted) {}

    private final JdbcTemplate jdbc;
    private final AuthIdentityReadPort authReadPort;
    private final FoundationAuthzPort authzPort;
    private final AuthzAdminHttp http;
    private final TransactionTemplate writeTx;
    private final TransactionTemplate readTx;
    private final String trustedIssuer;

    private final FoundationSyncReadPort gate;

    VerifiedSourceContext source(Set<String> resources) {
        if (resources.isEmpty()) {
            return null;
        }
        if (gate == null) {
            throw new AuthzException(503, "SYNC_BASELINE_REQUIRED", "NONE",
                    "Nguồn chưa sẵn sàng", "Cần dữ liệu đã đồng bộ để thực hiện thao tác này.");
        }
        try {
            return gate.acquireVerifiedSnapshotGate(resources);
        } catch (FoundationSyncReadPort.ReadUnavailable failure) {
            throw new AuthzException(503, failure.errorCode(), "NONE", "Nguồn chưa sẵn sàng", failure.getMessage());
        }
    }

    boolean hasActiveCtsvAccount(UUID accountId) {
        return authReadPort.findAccountStateInCurrentTx(accountId, false)
                .filter(account -> account.active() && account.ctsvAccess()).isPresent();
    }

    // Hold both unique subject keys (including missing ones) and each affected user's binding range.
    Map<UUID, AuthIdentityReadPort.AccountAuthState> lockAccountsAndBindings(
            List<UUID> accounts, List<Long> users) {
        var locked = authReadPort.lockAndReadAccountsInCurrentTx(accounts);
        for (var account : accounts.stream().distinct().sorted().toList()) {
            jdbc.query("""
                    SELECT id FROM dbo.dinh_danh_dang_nhap WITH (UPDLOCK,HOLDLOCK)
                    WHERE ma_nha_cung_cap=? AND ma_chu_the_dang_nhap=?
                    """, (rs,n) -> rs.getLong(1), trustedIssuer, account.toString());
        }
        for (var user : users.stream().distinct().sorted().toList()) {
            jdbc.query("""
                    SELECT id FROM dbo.dinh_danh_dang_nhap WITH (UPDLOCK,HOLDLOCK)
                    WHERE nguoi_dung_id=? ORDER BY id
                    """, (rs,n) -> rs.getLong(1), user);
        }
        return locked;
    }

    public AuthzAdminSupport(
            JdbcTemplate jdbc,
            AuthIdentityReadPort authReadPort,
            FoundationAuthzPort authzPort,
            AuthzAdminHttp http,
            PlatformTransactionManager txManager,
            String trustedIssuer) {
        this(jdbc,authReadPort,authzPort,http,txManager,trustedIssuer,null);
    }

    public AuthzAdminSupport(JdbcTemplate jdbc, AuthIdentityReadPort authReadPort, FoundationAuthzPort authzPort,
            AuthzAdminHttp http, PlatformTransactionManager txManager, String trustedIssuer, FoundationSyncReadPort gate) {
        this.gate = gate;
        this.jdbc = jdbc;
        this.authReadPort = authReadPort;
        this.authzPort = authzPort;
        this.http = http;
        this.writeTx = new TransactionTemplate(txManager);
        this.readTx = new TransactionTemplate(txManager);
        this.readTx.setReadOnly(true);
        this.readTx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRED);
        this.trustedIssuer = trustedIssuer == null ? "" : trustedIssuer;
    }

    public AuthzAdminHttp http() {
        return http;
    }

    public String trustedIssuer() {
        return trustedIssuer;
    }

    public <T> T executeInTx(Supplier<T> action) {
        try {
            return writeTx.execute(status -> action.get());
        } catch (AuthzException ex) {
            throw ex;
        } catch (DataAccessException | TransactionException ex) {
            throw translateSqlFailure(ex);
        }
    }

    public <T> T executeInReadTx(Supplier<T> action) {
        try {
            return readTx.execute(status -> action.get());
        } catch (AuthzException ex) {
            throw ex;
        } catch (DataAccessException | TransactionException ex) {
            throw translateSqlFailure(ex);
        }
    }

    /** Executes a read-only admin operation in a single read TX after verifying live authorization. */
    public <T> T executeAuthorizedRead(ActorSession actor, Supplier<T> action) {
        return executeInReadTx(() -> {
            requireLiveRolesManageForRead(actor);
            return action.get();
        });
    }

    /** Pre-checks live 3-layer actor authorization for a CTSV platform permission in a short read TX. */
    public void precheckLivePlatformPermission(ActorSession actor, String permissionCode) {
        try {
            readTx.executeWithoutResult(status -> requireLivePlatformPermission(actor, permissionCode));
        } catch (AuthzException ex) {
            throw ex;
        } catch (DataAccessException | TransactionException ex) {
            throw translateSqlFailure(ex);
        }
    }

    /** Pre-checks live 3-layer actor authorization for {@code ctsv.roles.manage} in a short read TX. */
    public void precheckLiveRolesManage(ActorSession actor) {
        precheckLivePlatformPermission(actor, ROLES_MANAGE_PERMISSION);
    }

    /**
     * Enforces all 3 live authorization layers inside the caller's active transaction:
     * L0 Auth (active, tokenVersion match, ctsv.access), L1A (active, not deleted), and L1B platform permission.
     */
    public void requireLivePlatformPermission(ActorSession actor, String permissionCode) {
        if (permissionCode == null || permissionCode.isBlank()) {
            throw new IllegalArgumentException("permissionCode is required");
        }
        if (actor == null || actor.accountId() == null) {
            throw new AuthzException(
                    401, "UNAUTHENTICATED", "RELOGIN", "Xác thực không hợp lệ", "Thiếu ngữ cảnh xác thực hợp lệ.");
        }
        var authState = authReadPort.findAccountStateInCurrentTx(actor.accountId(), false).orElse(null);
        if (authState == null || !authState.active() || authState.tokenVersion() != actor.tokenVersion()) {
            throw new AuthzException(
                    401,
                    "TOKEN_REVOKED",
                    "RELOGIN",
                    "Phiên đăng nhập đã bị thu hồi",
                    "Phiên làm việc hiện tại không còn hiệu lực. Vui lòng đăng nhập lại.");
        }
        if (!authState.ctsvAccess()) {
            throw new AuthzException(
                    403,
                    "CTSV_ACCESS_DENIED",
                    "NONE",
                    "Chưa có quyền truy cập CTSV",
                    "Tài khoản chưa được cấp quyền cổng truy cập hệ thống CTSV.");
        }
        var l1Rows = jdbc.query(
                """
                SELECT dang_hoat_dong, thoi_diem_xoa FROM dbo.nguoi_dung WHERE id = ?
                  AND EXISTS (SELECT 1 FROM dbo.dinh_danh_dang_nhap b
                              WHERE b.nguoi_dung_id = dbo.nguoi_dung.id AND b.thoi_diem_xac_minh IS NOT NULL
                                AND b.ma_nha_cung_cap = ?
                                AND b.ma_chu_the_dang_nhap = ?
                                AND b.ma_nha_cung_cap COLLATE Latin1_General_100_BIN2 = ?
                                AND b.ma_chu_the_dang_nhap COLLATE Latin1_General_100_BIN2 = ?)
                """,
                (rs, n) -> new L1Status(rs.getBoolean(1), rs.getObject(2) != null),
                actor.userId(),
                trustedIssuer,
                actor.accountId().toString(),
                trustedIssuer,
                actor.accountId().toString());
        if (l1Rows.isEmpty() || l1Rows.getFirst().deleted()) {
            throw new AuthzException(
                    403,
                    "PERMISSION_DENIED",
                    "NONE",
                    "Không có quyền truy cập",
                    "Tài khoản chưa có hồ sơ định danh CTSV hợp lệ.");
        }
        if (!l1Rows.getFirst().active()) {
            throw new AuthzException(
                    403,
                    "ACCOUNT_DISABLED",
                    "RELOGIN",
                    "Tài khoản đã bị khóa",
                    "Tài khoản CTSV của bạn hiện đang bị vô hiệu hóa.");
        }
        var decision = authzPort.checkPlatformPermission(actor.userId(), permissionCode);
        if (!decision.allowed()) {
            throw AuthzException.fromDecision(decision);
        }
    }

    /** Enforces all 3 live authorization layers for {@code ctsv.roles.manage} inside the caller's active transaction. */
    public void requireLiveRolesManage(ActorSession actor) {
        requireLivePlatformPermission(actor, ROLES_MANAGE_PERMISSION);
    }

    /**
     * Enforces live authorization for read-only admin queries inside the active read transaction.
     * Requests that already passed {@code AuthzEntryFilter} (L0 active/tokenVersion/ctsv.access + L1A active/not deleted)
     * check only live L1B {@code ctsv.roles.manage}; direct service callers run the full 3-layer check.
     */
    public void requireLiveRolesManageForRead(ActorSession actor) {
        requireLivePlatformPermissionForRead(actor, ROLES_MANAGE_PERMISSION);
    }

    public <T> T executeUserRead(ActorSession actor, Supplier<T> action) {
        return executeInReadTx(() -> {
            requireLiveUsersManageForRead(actor);
            return action.get();
        });
    }

    public void requireLiveUsersManageForRead(ActorSession actor) {
        requireLivePlatformPermissionForRead(actor, USERS_MANAGE_PERMISSION);
    }

    private void requireLivePlatformPermissionForRead(ActorSession actor, String permissionCode) {
        if (actor == null || actor.accountId() == null) {
            throw new AuthzException(
                    401, "UNAUTHENTICATED", "RELOGIN", "Xác thực không hợp lệ", "Thiếu ngữ cảnh xác thực hợp lệ.");
        }
        if (!actor.entryVerified()) {
            requireLivePlatformPermission(actor, permissionCode);
            return;
        }
        var decision = authzPort.checkPlatformPermission(actor.userId(), permissionCode);
        if (!decision.allowed()) {
            throw AuthzException.fromDecision(decision);
        }
    }

    public void requireLiveUsersManage(ActorSession actor) {
        requireLivePlatformPermission(actor, USERS_MANAGE_PERMISSION);
    }

    boolean hasUsersManage(ActorSession actor) {
        return authzPort.checkPlatformPermission(actor.userId(), USERS_MANAGE_PERMISSION).allowed();
    }

    record IdentityVisibility(boolean expanded, Set<Long> protectedUsers) {
        static final IdentityVisibility MINIMAL = new IdentityVisibility(false, Set.of());

        boolean allows(long userId) {
            return expanded && !protectedUsers.contains(userId);
        }

        String searchable(List<Object> args) {
            if (!expanded) {
                return "1=0";
            }
            if (protectedUsers.isEmpty()) {
                return "1=1";
            }
            args.add(protectedUsers.toString());
            return "u.id NOT IN (SELECT CONVERT(bigint, value) FROM OPENJSON(?))";
        }
    }

    IdentityVisibility visibility(ActorSession actor) {
        if (!hasUsersManage(actor)) {
            return IdentityVisibility.MINIMAL;
        }
        return new IdentityVisibility(true, loadProtectedUsers());
    }

    Set<Long> loadProtectedUsers() {
        var roots = authReadPort.rootAccountsInCurrentTx();
        String subjects = roots.stream().map(id -> "\"" + id + "\"")
                .collect(Collectors.joining(",", "[", "]"));
        var protectedUsers = jdbc.query("""
                SELECT DISTINCT nguoi_dung_id FROM dbo.dinh_danh_dang_nhap
                WHERE ma_nha_cung_cap = ?
                  AND ma_nha_cung_cap COLLATE Latin1_General_100_BIN2 = ?
                  AND thoi_diem_xac_minh IS NOT NULL
                  AND (DATALENGTH(ma_chu_the_dang_nhap) <> 72
                    OR TRY_CONVERT(uniqueidentifier,ma_chu_the_dang_nhap) IS NULL
                    OR ma_chu_the_dang_nhap COLLATE Latin1_General_100_BIN2 <>
                       LOWER(CONVERT(nvarchar(36),TRY_CONVERT(uniqueidentifier,ma_chu_the_dang_nhap)))
                    OR ma_chu_the_dang_nhap COLLATE Latin1_General_100_BIN2 IN (SELECT value FROM OPENJSON(?)))
                """, (r, n) -> r.getLong(1), trustedIssuer, trustedIssuer, subjects);
        return Set.copyOf(protectedUsers);
    }

    Set<UUID> rootAccounts() {
        return authReadPort.rootAccountsInCurrentTx();
    }

    void requireOrdinaryAccounts(Collection<UUID> accounts) {
        if (!Collections.disjoint(authReadPort.rootAccountsInCurrentTx(), accounts)) {
            throw new AuthzException(403, "PERMISSION_DENIED", "NONE", "Tài khoản được bảo vệ",
                    "Tài khoản quản trị Auth gốc được quản lý riêng.");
        }
    }

    public List<String> findVerifiedAccountSubjects(long userId) {
        return jdbc.query(
                """
                SELECT ma_chu_the_dang_nhap
                FROM dbo.dinh_danh_dang_nhap
                WHERE nguoi_dung_id = ?
                  AND ma_nha_cung_cap = ?
                  AND ma_nha_cung_cap COLLATE Latin1_General_100_BIN2 = ?
                  AND thoi_diem_xac_minh IS NOT NULL
                ORDER BY ma_chu_the_dang_nhap
                """,
                (rs, n) -> rs.getString(1),
                userId,
                trustedIssuer,
                trustedIssuer);
    }

    List<UUID> managementAccounts(long userId) {
        var subjects = findVerifiedAccountSubjects(userId);
        var ids = parseVerifiedSubjects(subjects);
        if (ids.size() != subjects.size() || ids.stream().anyMatch(id ->
                authReadPort.findAccountStateInCurrentTx(id, false).isEmpty())) {
            throw UserAdminDtos.conflict();
        }
        return ids;
    }

    public List<UUID> findVerifiedAccountUuids(long userId) {
        return parseVerifiedSubjects(findVerifiedAccountSubjects(userId));
    }

    private static List<UUID> parseVerifiedSubjects(List<String> subjects) {
        var ids = new ArrayList<UUID>(subjects.size());
        for (String subject : subjects) {
            var parsed = AdminProtectionGuard.parseCanonicalUuidOrNull(subject);
            if (parsed != null) {
                ids.add(parsed);
            }
        }
        return ids;
    }

    /** Looks up an existing 1-TX COMPLETED receipt; verifies payload hash and returns replay result if matched. */
    public <T> Optional<AdminResult<T>> lookupReceipt(
            long actorUserId,
            String httpMethod,
            String pathTemplate,
            UUID idempotencyKey,
            String payloadHash,
            Class<T> bodyType) {
        var rows = jdbc.query(
                """
                SELECT payload_hash, status, response_status, response_body
                FROM dbo.authz_idempotency_receipt
                WHERE actor_user_id = ?
                  AND http_method = ?
                  AND path_template = ?
                  AND idempotency_key = ?
                """,
                (rs, n) -> new ReceiptRow(
                        rs.getString("payload_hash"),
                        rs.getString("status"),
                        rs.getObject("response_status") == null ? null : rs.getInt("response_status"),
                        rs.getString("response_body")),
                actorUserId,
                httpMethod,
                pathTemplate,
                idempotencyKey.toString());
        if (rows.isEmpty()) {
            return Optional.empty();
        }
        var existing = rows.getFirst();
        if (!Objects.equals(existing.payloadHash(), payloadHash)) {
            throw AuthzException.conflict(
                    "IDEMPOTENCY_KEY_REUSED",
                    "Khóa idempotency đã được dùng cho dữ liệu khác",
                    "Idempotency-Key này đã gắn với một yêu cầu có nội dung khác.");
        }
        if (!"COMPLETED".equals(existing.status()) || existing.responseStatus() == null || existing.responseBody() == null) {
            throw AuthzException.conflict(
                    "IDEMPOTENCY_IN_PROGRESS",
                    "Yêu cầu trùng đang được xử lý",
                    "Yêu cầu với Idempotency-Key này hiện đang được xử lý.");
        }
        try {
            var stored = http.readStrictValue(existing.responseBody(), StoredReceipt.class);
            T body = stored.body() == null ? null : http.treeToStrictValue(stored.body(), bodyType);
            return Optional.of(AdminResult.replayed(existing.responseStatus(), body, stored.etag(), stored.location()));
        } catch (JsonProcessingException ex) {
            LOG.warn("AUTHZ receipt deserialization failed key={} cause={}", idempotencyKey, ex.getClass().getSimpleName());
            throw AuthzException.unavailable();
        }
    }

    <T> Map<UUID,T> recorded(long actor, String path, List<UUID> keys, Class<T> type) {
        Map<UUID,T> result = new HashMap<>();
        jdbc.query("""
                SELECT idempotency_key,response_body FROM dbo.authz_idempotency_receipt
                WHERE actor_user_id=? AND http_method='POST' AND path_template=?
                  AND idempotency_key IN (SELECT value FROM OPENJSON(?))
                  AND status='COMPLETED' AND expires_at > SYSUTCDATETIME()
                """, rs -> {
            try {
                var stored = http.readStrictValue(rs.getString(2), StoredReceipt.class);
                result.put(UUID.fromString(rs.getString(1)), http.treeToStrictValue(stored.body(), type));
            } catch (JsonProcessingException ex) {
                throw AuthzException.unavailable();
            }
        }, actor, path, http.toCanonicalJson(keys));
        return result;
    }

    /** Stores a COMPLETED receipt in the active transaction with >= 24h retention and allowlist {etag, location, body}. */
    public void storeCompletedReceipt(
            long actorUserId,
            String httpMethod,
            String pathTemplate,
            UUID idempotencyKey,
            String payloadHash,
            int responseStatus,
            String etag,
            String location,
            Object body) {
        if (responseStatus < 200 || responseStatus > 499) {
            return;
        }
        String envelopeJson = http.toCanonicalJson(new StoredReceipt(etag, location, http.valueToCanonicalTree(body)));
        try {
            jdbc.update(
                    """
                    DECLARE @now datetimeoffset(7) = TODATETIMEOFFSET(SYSUTCDATETIME(), '+00:00');
                    INSERT dbo.authz_idempotency_receipt(
                        actor_user_id, http_method, path_template, idempotency_key,
                        payload_hash, status, response_status, response_body, created_at, expires_at)
                    VALUES (?, ?, ?, ?, ?, N'COMPLETED', ?, ?, @now, DATEADD(hour, 24, @now))
                    """,
                    actorUserId,
                    httpMethod,
                    pathTemplate,
                    idempotencyKey.toString(),
                    payloadHash,
                    responseStatus,
                    envelopeJson);
        } catch (DataAccessException ex) {
            int code = sqlErrorCode(ex);
            if (code == 2601 || code == 2627) {
                throw AuthzException.conflict(
                        "IDEMPOTENCY_IN_PROGRESS",
                        "Yêu cầu trùng đang được xử lý",
                        "Yêu cầu với Idempotency-Key này đã được tiếp nhận bởi lượt gọi đồng thời.");
            }
            throw translateSqlFailure(ex);
        }
    }

    /** Appends an immutable audit record inside the caller's active transaction (allowlisted fields only). */
    public void insertAudit(
            long actorUserId,
            String targetType,
            String targetId,
            String action,
            Object beforeSnapshot,
            Object afterSnapshot,
            String reason,
            UUID correlationId) {
        String beforeJson = beforeSnapshot == null ? null : http.toCanonicalJson(beforeSnapshot);
        String afterJson = afterSnapshot == null ? null : http.toCanonicalJson(afterSnapshot);
        jdbc.update(
                """
                INSERT dbo.nhat_ky_phan_quyen(
                    actor_user_id, target_type, target_id, action,
                    before_snapshot, after_snapshot, reason, correlation_id, created_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, TODATETIMEOFFSET(SYSUTCDATETIME(), '+00:00'))
                """,
                actorUserId,
                targetType,
                targetId,
                action,
                beforeJson,
                afterJson,
                reason,
                (correlationId == null ? UUID.randomUUID() : correlationId).toString());
    }

    public OffsetDateTime dbUtcNow() {
        return jdbc.queryForObject(
                "SELECT TODATETIMEOFFSET(SYSUTCDATETIME(), '+00:00')",
                OffsetDateTime.class);
    }

    public static OffsetDateTime toUtcOffset(Instant instant) {
        return instant == null ? null : instant.atOffset(ZoneOffset.UTC);
    }

    public static String encodeRowVersion(byte[] rowversion) {
        return rowversion == null ? "" : HexFormat.of().formatHex(rowversion);
    }

    public static int sqlErrorCode(Throwable ex) {
        for (Throwable cur = ex; cur != null; cur = cur.getCause()) {
            if (cur instanceof SQLException sqlEx && sqlEx.getErrorCode() != 0) {
                return sqlEx.getErrorCode();
            }
        }
        return -1;
    }

    /** Translates known SQL Server constraint/trigger and DB/transaction errors without leaking raw SQL text. */
    public AuthzException translateSqlFailure(RuntimeException ex) {
        if (ex instanceof AuthzException ae) {
            return ae;
        }
        if (!(ex instanceof DataAccessException) && !(ex instanceof TransactionException)) {
            throw ex;
        }
        int code = sqlErrorCode(ex);
        return switch (code) {
            case 56062 -> AuthzException.unprocessable(
                    "SCOPE_CEILING_VIOLATION",
                    "Vai trò và phân hệ không hợp lệ",
                    "Cặp vai trò và phân hệ không thuộc danh mục hợp lệ.",
                    List.of());
            case 56063 -> AuthzException.unprocessable(
                    "STAFF_IDENTITY_REQUIRED",
                    "Thiếu hồ sơ cán bộ",
                    "Vai trò nghiệp vụ trực tiếp yêu cầu người dùng đã gắn hồ sơ cán bộ.",
                    List.of(new FieldError("userId", "Người dùng chưa có hồ sơ cán bộ.", "STAFF_IDENTITY_REQUIRED")));
            case 56064 -> AuthzException.conflict(
                    "GRANT_TIME_OVERLAP",
                    "Trùng khoảng hiệu lực",
                    "Đã tồn tại bản cấp hiệu lực chồng khoảng cho cùng người dùng, vai trò và phân hệ.");
            case 56065 -> AuthzException.conflict(
                    "PROTECTED_ROLE_LOCKED",
                    "Vai trò được bảo vệ",
                    "Không thể tắt vai trò quản trị được bảo vệ.");
            case 56066, 56068 -> AuthzException.conflict(
                    "PROTECTED_PERMISSION_LOCKED",
                    "Quyền được bảo vệ",
                    "Không thể tắt, gỡ hoặc chặn quyền được bảo vệ.");
            case 56069 -> AuthzException.unprocessable(
                    "SCOPE_CEILING_VIOLATION",
                    "Quyền ngoại lệ không hợp lệ",
                    "Quyền ngoại lệ phải thuộc trần vai trò trên phân hệ này và không phải quyền được bảo vệ.",
                    List.of());
            case 2601, 2627 -> AuthzException.conflict(
                    "BUSINESS_STATE_CONFLICT",
                    "Xung đột dữ liệu đồng thời",
                    "Dữ liệu bị trùng hoặc đã được cập nhật bởi thao tác đồng thời khác.");
            default -> {
                LOG.warn("AUTHZ admin DB error sqlCode={} cause={}", code, ex.getClass().getSimpleName());
                yield AuthzException.unavailable();
            }
        };
    }
}

package pbl6.ctsv.foundation.authz.admin;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.SubsystemCode;
import pbl6.ctsv.foundation.authz.AuthzWebAdvice.AuthzException;
import pbl6.ctsv.foundation.authz.AuthzWebAdvice.FieldError;
import pbl6.ctsv.foundation.authz.PermissionCatalogCache;
import pbl6.ctsv.foundation.authz.PermissionResolver;
import pbl6.ctsv.foundation.authz.PermissionResolver.GrantModuleCode;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminDtos.ActorSession;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminDtos.AdminResult;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminDtos.AuditEntryResponse;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminDtos.AuditQuery;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminDtos.PageResponse;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminDtos.PermissionSummaryResponse;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminDtos.RoleCeilingPermissionResponse;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminDtos.RoleSummaryResponse;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminDtos.RoleTemplateResponse;

/** Group 3B (role templates) and 3C (permissions, kill-switches, audit log) application service. */
public final class AuthzCatalogAdminService {

    private static final List<String> SUBSYSTEM_MODULE_CODES =
            Arrays.stream(SubsystemCode.values()).map(Enum::name).toList();
    private static final Set<String> VALID_REQUIRED_SCOPES =
            Set.of("TOAN_TRUONG", "DON_VI", "LOP", "CA_NHAN");
    private static final Set<String> VALID_AUDIT_TARGET_TYPES =
            Set.of("GRANT", "ROLE_TEMPLATE", "ROLE", "PERMISSION", "IDENTITY", "ACCOUNT");
    private static final Set<String> VALID_AUDIT_ACTIONS = Set.of(
            "GRANT_CREATE", "GRANT_UPDATE", "GRANT_REVOKE", "GRANT_CANCEL", "GRANT_DENY_UPDATE",
            "ROLE_TEMPLATE_UPDATE", "ROLE_STATUS_UPDATE", "PERMISSION_STATUS_UPDATE",
            "IDENTITY_CREATE", "IDENTITY_UPDATE", "ACCOUNT_STATUS_CHANGED", "PASSWORD_RESET");

    private record RoleRow(
            long id,
            String roleCode,
            String name,
            String assignmentType,
            String defaultScope,
            boolean active,
            boolean protectedRole,
            byte[] rowversion,
            int permissionCount) {}

    private record PermissionRow(
            long id,
            String permissionCode,
            String ownerModuleCode,
            boolean readOnly,
            boolean protectedPermission,
            boolean active,
            byte[] rowversion) {}

    private record TemplateKey(long roleId, String moduleCode) {}

    private record CeilingRow(
            long permissionId,
            String permissionCode,
            String requiredScope,
            boolean readOnly,
            boolean mandatory,
            boolean permissionActive,
            boolean granted) {}

    private final JdbcTemplate jdbc;
    private final PermissionCatalogCache catalogCache;
    private final AuthzAdminSupport support;
    private final AuthzAdminHttp http;

    public AuthzCatalogAdminService(
            JdbcTemplate jdbc, PermissionCatalogCache catalogCache, AuthzAdminSupport support) {
        this.jdbc = jdbc;
        this.catalogCache = catalogCache;
        this.support = support;
        this.http = support.http();
    }

    public List<RoleSummaryResponse> listRoles(ActorSession actor) {
        return support.executeAuthorizedRead(actor, () -> listRolesInAuthorizedReadTx(false));
    }

    List<RoleSummaryResponse> listRolesInAuthorizedReadTx(boolean includeTemplates) {
        var rows = jdbc.query(
                """
                SELECT r.id, r.ma, r.ten, r.cach_gan, r.pham_vi_mac_dinh,
                       r.dang_hoat_dong, r.la_vai_tro_bao_ve, r.rowversion,
                       (SELECT COUNT(*) FROM dbo.vai_tro_quyen t WHERE t.vai_tro_id = r.id) AS perm_count
                FROM dbo.vai_tro r
                WHERE r.cach_gan IS NOT NULL
                ORDER BY r.id
                """,
                (rs, n) -> mapRoleRow(rs));
        var entries = includeTemplates ? readAllCeilingAndTemplateEntries() : null;
        return rows.stream().map(row -> toRoleSummary(row, entries)).toList();
    }

    public AdminResult<RoleTemplateResponse> getRoleTemplate(
            ActorSession actor, String roleCode, String moduleCodeRaw) {
        return support.executeAuthorizedRead(
                actor, () -> getRoleTemplateInAuthorizedReadTx(roleCode, moduleCodeRaw));
    }

    AdminResult<RoleTemplateResponse> getRoleTemplateInAuthorizedReadTx(String roleCode, String moduleCodeRaw) {
        var moduleCode = http.requireGrantModule(moduleCodeRaw, true);
        var role = findRole(roleCode)
                .orElseThrow(() -> AuthzAdminHttp.notFound("Không tìm thấy vai trò."));
        validateRoleModulePair(role.roleCode(), moduleCode);
        var response = buildRoleTemplateResponse(role, moduleCode);
        return AdminResult.ok(response, response.etag());
    }

    public AdminResult<RoleTemplateResponse> updateRoleTemplate(
            ActorSession actor,
            String roleCode,
            String moduleCodeRaw,
            String ifMatch,
            List<String> permissionCodes,
            String rawReason) {
        http.requireStrongIfMatch(ifMatch);
        String reason = http.requireReason(rawReason);
        var moduleCode = http.requireGrantModule(moduleCodeRaw, true);
        var desired = Collections.unmodifiableSet(new TreeSet<>(http.normalizePermissionCodes(permissionCodes, "permissionCodes")));

        return support.executeInTx(() -> {
            // Check live 3-layer permission BEFORE acquiring global catalog lock to avoid unauthorized lock contention
            support.requireLiveRolesManage(actor);
            // DB §4.3 lock order: authz_catalog_meta(id=1) FIRST
            lockCatalogMeta();
            support.requireLiveRolesManage(actor);

            var role = findRole(roleCode)
                    .orElseThrow(() -> AuthzAdminHttp.notFound("Không tìm thấy vai trò."));
            validateRoleModulePair(role.roleCode(), moduleCode);

            var beforeEntries = readCeilingAndTemplateEntries(role.id(), moduleCode);
            http.verifyIfMatch(ifMatch, computeRoleTemplateEtag(role, moduleCode, beforeEntries));

            var ceilingByCode = new LinkedHashMap<String, CeilingRow>();
            var beforeGranted = new TreeSet<String>();
            for (var entry : beforeEntries) {
                ceilingByCode.put(entry.permissionCode(), entry);
                if (entry.granted()) {
                    beforeGranted.add(entry.permissionCode());
                }
            }

            // Validate every requested permission belongs to this exact (roleCode, moduleCode) ceiling
            for (String code : desired) {
                if (!ceilingByCode.containsKey(code)) {
                    throw AuthzException.unprocessable(
                            "SCOPE_CEILING_VIOLATION",
                            "Quyền nằm ngoài trần vai trò",
                            "Quyền '" + code + "' không thuộc trần cho phép của cặp vai trò/phân hệ này.",
                            List.of(new FieldError("permissionCodes", "Quyền không thuộc trần vai trò.", "SCOPE_CEILING_VIOLATION")));
                }
            }
            // Enforce mandatory ceiling bindings (e.g. admin_ctsv + ctsv.roles.manage on CTSV)
            for (var entry : beforeEntries) {
                if (entry.mandatory() && !desired.contains(entry.permissionCode())) {
                    throw AuthzException.conflict(
                            "PROTECTED_PERMISSION_LOCKED",
                            "Quyền bắt buộc được bảo vệ",
                            "Không thể gỡ quyền bắt buộc '" + entry.permissionCode() + "' khỏi mẫu vai trò.");
                }
            }

            // CAS bump parent vai_tro.rowversion
            int bumped = jdbc.update(
                    "UPDATE dbo.vai_tro SET dang_hoat_dong = dang_hoat_dong WHERE id = ? AND rowversion = ?",
                    role.id(),
                    role.rowversion());
            if (bumped != 1) {
                throw AuthzAdminHttp.etagMismatch();
            }

            // Replace ONLY rows of this exact (vai_tro_id, ma_phan_he_ap_dung); preserve other modules & per-grant DENYs
            for (String code : beforeGranted) {
                if (!desired.contains(code)) {
                    var entry = ceilingByCode.get(code);
                    jdbc.update(
                            """
                            DELETE FROM dbo.vai_tro_quyen
                            WHERE vai_tro_id = ? AND quyen_id = ? AND ma_phan_he_ap_dung = ?
                            """,
                            role.id(),
                            entry.permissionId(),
                            moduleCode.name());
                }
            }
            for (String code : desired) {
                if (!beforeGranted.contains(code)) {
                    var entry = ceilingByCode.get(code);
                    jdbc.update(
                            """
                            INSERT dbo.vai_tro_quyen(vai_tro_id, quyen_id, ma_phan_he_ap_dung, pham_vi_yeu_cau)
                            VALUES (?, ?, ?, ?)
                            """,
                            role.id(),
                            entry.permissionId(),
                            moduleCode.name(),
                            entry.requiredScope());
                }
            }

            bumpCatalogVersion();
            support.insertAudit(
                    actor.userId(),
                    "ROLE_TEMPLATE",
                    role.roleCode() + ":" + moduleCode.name(),
                    "ROLE_TEMPLATE_UPDATE",
                    Map.of("roleCode", role.roleCode(), "moduleCode", moduleCode.name(), "permissionCodes", beforeGranted),
                    Map.of("roleCode", role.roleCode(), "moduleCode", moduleCode.name(), "permissionCodes", desired),
                    reason,
                    UUID.randomUUID());
            catalogCache.scheduleReloadAfterCommit();

            var updatedRole = findRole(role.roleCode()).orElseThrow(AuthzException::unavailable);
            var response = buildRoleTemplateResponse(updatedRole, moduleCode);
            return AdminResult.ok(response, response.etag());
        });
    }

    List<PermissionSummaryResponse> listPermissionsInAuthorizedReadTx(
            String moduleCode,
            String applicableModuleCode,
            String requiredScope,
            Boolean active) {
        GrantModuleCode parsedOwner = http.parseOptionalModule(moduleCode, "moduleCode");
        GrantModuleCode parsedApplicable = http.parseOptionalModule(applicableModuleCode, "applicableModuleCode");
        String parsedScope = parseOptionalRequiredScope(requiredScope);

        var where = new StringBuilder(" WHERE 1 = 1");
        var args = new ArrayList<Object>();
        if (parsedOwner != null) {
            where.append(" AND q.ma_phan_he = ?");
            args.add(parsedOwner.name());
        }
        if (active != null) {
            where.append(" AND q.dang_hoat_dong = ?");
            args.add(active ? 1 : 0);
        }
        if (parsedApplicable != null || parsedScope != null) {
            where.append(" AND EXISTS (SELECT 1 FROM dbo.vai_tro_tran_quyen c WHERE c.quyen_id = q.id");
            if (parsedApplicable != null) {
                where.append(" AND c.ma_phan_he_ap_dung = ?");
                args.add(parsedApplicable.name());
            }
            if (parsedScope != null) {
                where.append(" AND c.pham_vi_yeu_cau = ?");
                args.add(parsedScope);
            }
            where.append(")");
        }

        var rows = jdbc.query(
                """
                SELECT q.id, q.ma, q.ma_phan_he, q.chi_doc, q.la_quyen_bao_ve, q.dang_hoat_dong, q.rowversion
                FROM dbo.quyen q
                """ + where + " ORDER BY q.id",
                (rs, n) -> mapPermissionRow(rs),
                args.toArray());

        var scopesByPermId = readSupportedScopesByPermission();
        return rows.stream()
                .map(row -> toPermissionSummary(row, scopesByPermId.getOrDefault(row.id(), List.of())))
                .toList();
    }

    public AdminResult<RoleSummaryResponse> updateRoleStatus(
            ActorSession actor, String roleCode, String ifMatch, Boolean active, String rawReason) {
        http.requireStrongIfMatch(ifMatch);
        if (active == null) {
            throw AuthzException.validation(
                    "Trường active là bắt buộc.",
                    List.of(new FieldError("active", "Vui lòng cung cấp trạng thái active (true/false).", "VALIDATION_ERROR")));
        }
        String reason = http.requireReason(rawReason);

        return support.executeInTx(() -> {
            support.requireLiveRolesManage(actor);
            lockCatalogMeta();
            support.requireLiveRolesManage(actor);

            var role = findRole(roleCode)
                    .orElseThrow(() -> AuthzAdminHttp.notFound("Không tìm thấy vai trò."));
            http.verifyIfMatch(ifMatch, computeRoleEtag(role));

            if (!active && role.protectedRole()) {
                throw AuthzException.conflict(
                        "PROTECTED_ROLE_LOCKED",
                        "Vai trò được bảo vệ",
                        "Không thể tắt vai trò quản trị được bảo vệ.");
            }

            int updated = jdbc.update(
                    "UPDATE dbo.vai_tro SET dang_hoat_dong = ? WHERE id = ? AND rowversion = ?",
                    active ? 1 : 0,
                    role.id(),
                    role.rowversion());
            if (updated != 1) {
                throw AuthzAdminHttp.etagMismatch();
            }

            bumpCatalogVersion();
            support.insertAudit(
                    actor.userId(),
                    "ROLE",
                    role.roleCode(),
                    "ROLE_STATUS_UPDATE",
                    Map.of("roleCode", role.roleCode(), "active", role.active()),
                    Map.of("roleCode", role.roleCode(), "active", active),
                    reason,
                    UUID.randomUUID());
            catalogCache.scheduleReloadAfterCommit();

            var refreshed = findRole(role.roleCode()).orElseThrow(AuthzException::unavailable);
            var summary = toRoleSummary(refreshed, null);
            return AdminResult.ok(summary, summary.etag());
        });
    }

    public AdminResult<PermissionSummaryResponse> updatePermissionStatus(
            ActorSession actor, String permissionCode, String ifMatch, Boolean active, String rawReason) {
        http.requireStrongIfMatch(ifMatch);
        if (active == null) {
            throw AuthzException.validation(
                    "Trường active là bắt buộc.",
                    List.of(new FieldError("active", "Vui lòng cung cấp trạng thái active (true/false).", "VALIDATION_ERROR")));
        }
        String reason = http.requireReason(rawReason);

        return support.executeInTx(() -> {
            support.requireLiveRolesManage(actor);
            lockCatalogMeta();
            support.requireLiveRolesManage(actor);

            var perm = findPermission(permissionCode)
                    .orElseThrow(() -> AuthzAdminHttp.notFound("Không tìm thấy mã quyền."));
            http.verifyIfMatch(ifMatch, computePermissionEtag(perm));

            if (!active && perm.protectedPermission()) {
                throw AuthzException.conflict(
                        "PROTECTED_PERMISSION_LOCKED",
                        "Quyền được bảo vệ",
                        "Không thể tắt quyền quản trị được bảo vệ.");
            }

            int updated = jdbc.update(
                    "UPDATE dbo.quyen SET dang_hoat_dong = ? WHERE id = ? AND rowversion = ?",
                    active ? 1 : 0,
                    perm.id(),
                    perm.rowversion());
            if (updated != 1) {
                throw AuthzAdminHttp.etagMismatch();
            }

            bumpCatalogVersion();
            support.insertAudit(
                    actor.userId(),
                    "PERMISSION",
                    perm.permissionCode(),
                    "PERMISSION_STATUS_UPDATE",
                    Map.of("permissionCode", perm.permissionCode(), "active", perm.active()),
                    Map.of("permissionCode", perm.permissionCode(), "active", active),
                    reason,
                    UUID.randomUUID());
            catalogCache.scheduleReloadAfterCommit();

            var refreshed = findPermission(perm.permissionCode()).orElseThrow(AuthzException::unavailable);
            var scopes = readSupportedScopesForPermission(refreshed.id());
            var summary = toPermissionSummary(refreshed, scopes);
            return AdminResult.ok(summary, summary.etag());
        });
    }

    PageResponse<AuditEntryResponse> listAuditLogsInAuthorizedReadTx(ActorSession actor, AuditQuery query) {
        int pageNum = http.parsePage(query.page());
        int pageSize = http.parseSize(query.size());
        String parsedTargetType = parseOptionalTargetType(query.targetType());
        String action = query.action() == null || query.action().isBlank() ? null : query.action().trim();
        if (action != null && !VALID_AUDIT_ACTIONS.contains(action)) {
            throw AuthzException.validation("Thao tác nhật ký không hợp lệ.",
                    List.of(new FieldError("action", "Chọn một thao tác trong danh sách.", "VALIDATION_ERROR")));
        }
        if (query.keyword() != null && query.keyword().length() > 512) {
            throw AuthzException.validation("Từ khóa tìm nhật ký quá dài.",
                    List.of(new FieldError("keyword", "Từ khóa có tối đa 512 ký tự.", "VALIDATION_ERROR")));
        }
        String keyword = http.escapeLikePrefix(query.keyword());

        Instant now = support.dbUtcNow().toInstant();
        var window = http.resolveAuditWindow(query.from(), query.to(), now);

        var where = new StringBuilder(" FROM dbo.nhat_ky_phan_quyen log WHERE created_at >= ? AND created_at <= ?");
        var args = new ArrayList<Object>();
        args.add(AuthzAdminSupport.toUtcOffset(window.from()));
        args.add(AuthzAdminSupport.toUtcOffset(window.to()));
        // Account UUIDs and snapshots are restricted even when searching by target ID or counting results.
        if (!support.hasUsersManage(actor)) {
            where.append(" AND target_type <> N'ACCOUNT'");
        } else {
            var roots = support.rootAccounts();
            if (!roots.isEmpty()) {
                where.append(" AND (target_type <> N'ACCOUNT' OR target_id NOT IN (SELECT value FROM OPENJSON(?)))");
                args.add(http.toCanonicalJson(roots.stream().map(UUID::toString).toList()));
            }
        }
        if (query.actorUserId() != null) {
            where.append(" AND actor_user_id = ?");
            args.add(query.actorUserId());
        }
        if (parsedTargetType != null) {
            where.append(" AND target_type = ?");
            args.add(parsedTargetType);
        }
        if (query.targetId() != null && !query.targetId().isBlank()) {
            where.append(" AND target_id = ?");
            args.add(query.targetId().trim());
        }
        if (action != null) {
            where.append(" AND action = ?");
            args.add(action);
        }
        // Only projected fields are searchable. Never match unredacted historical snapshots.
        if (keyword != null) {
            where.append("""
                     AND (reason LIKE ? ESCAPE '~' OR target_id LIKE ? ESCAPE '~' OR action LIKE ? ESCAPE '~'
                          OR EXISTS (SELECT 1 FROM dbo.nguoi_dung actor WHERE actor.id = log.actor_user_id
                                     AND actor.thoi_diem_xoa IS NULL AND actor.ho_ten LIKE ? ESCAPE '~'))
                    """);
            args.addAll(Collections.nCopies(4, "%" + keyword));
        }

        Long totalObj = jdbc.queryForObject("SELECT COUNT_BIG(*)" + where, Long.class, args.toArray());
        long total = totalObj == null ? 0L : totalObj;
        if (total == 0) {
            return new PageResponse<>(List.of(), http.toOffsetPage(pageNum, pageSize, 0));
        }

        var pageArgs = new ArrayList<Object>(args);
        pageArgs.add((long) pageNum * pageSize);
        pageArgs.add(pageSize);

        var items = jdbc.query(
                """
                SELECT a.*, u.ho_ten AS actor_display_name
                FROM (
                    SELECT id, actor_user_id, target_type, target_id, action,
                           before_snapshot, after_snapshot, reason, correlation_id, created_at
                """ + where + """
                    ORDER BY created_at DESC, id DESC OFFSET ? ROWS FETCH NEXT ? ROWS ONLY
                ) a
                LEFT JOIN dbo.nguoi_dung u ON u.id = a.actor_user_id AND u.thoi_diem_xoa IS NULL
                ORDER BY a.created_at DESC, a.id DESC
                """,
                (rs, n) -> new AuditEntryResponse(
                        Long.toString(rs.getLong("id")),
                        Long.toString(rs.getLong("actor_user_id")),
                        rs.getString("actor_display_name"),
                        rs.getString("target_type"),
                        rs.getString("target_id"),
                        rs.getString("action"),
                        auditSnapshot(rs, "before_snapshot"),
                        auditSnapshot(rs, "after_snapshot"),
                        rs.getString("reason"),
                        rs.getString("correlation_id"),
                        rs.getObject("created_at", OffsetDateTime.class).toInstant()),
                pageArgs.toArray());
        return new PageResponse<>(items, http.toOffsetPage(pageNum, pageSize, total));
    }

    // Old IDENTITY rows are append-only and may contain raw contact and account data.
    private String auditSnapshot(ResultSet rs, String column) throws SQLException {
        String raw = rs.getString(column);
        if (raw == null || !"IDENTITY".equals(rs.getString("target_type"))) {
            return raw;
        }
        try {
            var snapshot = http.readStrictValue(raw, ObjectNode.class);
            if (snapshot == null) {
                return null;
            }
            snapshot.retain("userId", "active", "authzVersion", "staffLinked", "studentLinked");
            snapshot.put("fullName", "<REDACTED>").put("email", "<REDACTED>");
            return http.toCanonicalJson(snapshot);
        } catch (JsonProcessingException ex) {
            return "\"<REDACTED>\"";
        }
    }

    private void lockCatalogMeta() {
        jdbc.query(
                "SELECT catalog_version FROM dbo.authz_catalog_meta WITH (UPDLOCK, HOLDLOCK) WHERE id = 1",
                (rs, n) -> rs.getLong(1));
    }

    private void bumpCatalogVersion() {
        jdbc.update("""
                UPDATE dbo.authz_catalog_meta
                SET catalog_version = catalog_version + 1,
                    updated_at = TODATETIMEOFFSET(SYSUTCDATETIME(), '+00:00')
                WHERE id = 1
                """);
    }

    private RoleTemplateResponse buildRoleTemplateResponse(RoleRow role, GrantModuleCode moduleCode) {
        return buildRoleTemplateResponse(role, moduleCode, readCeilingAndTemplateEntries(role.id(), moduleCode));
    }

    private RoleTemplateResponse buildRoleTemplateResponse(
            RoleRow role, GrantModuleCode moduleCode, List<CeilingRow> entries) {
        String etag = computeRoleTemplateEtag(role, moduleCode, entries);
        var dtos = entries.stream()
                .map(e -> new RoleCeilingPermissionResponse(
                        e.permissionCode(),
                        e.requiredScope(),
                        e.readOnly(),
                        e.granted(),
                        e.mandatory(),
                        e.permissionActive()))
                .toList();
        return new RoleTemplateResponse(role.roleCode(), moduleCode.name(), etag, dtos);
    }

    private static final String CEILING_AND_TEMPLATE_SQL = """
            SELECT c.vai_tro_id, c.ma_phan_he_ap_dung, q.id AS perm_id, q.ma AS perm_code,
                   c.pham_vi_yeu_cau, q.chi_doc, c.la_bat_buoc, q.dang_hoat_dong AS perm_active,
                   CASE WHEN t.quyen_id IS NOT NULL THEN 1 ELSE 0 END AS granted
            FROM dbo.vai_tro_tran_quyen c
            JOIN dbo.quyen q ON q.id = c.quyen_id
            LEFT JOIN dbo.vai_tro_quyen t
              ON t.vai_tro_id = c.vai_tro_id
             AND t.quyen_id = c.quyen_id
             AND t.ma_phan_he_ap_dung = c.ma_phan_he_ap_dung
            """;

    private List<CeilingRow> readCeilingAndTemplateEntries(long roleId, GrantModuleCode moduleCode) {
        return jdbc.query(CEILING_AND_TEMPLATE_SQL + """
                WHERE c.vai_tro_id = ?
                  AND c.ma_phan_he_ap_dung = ?
                ORDER BY q.ma
                """, (rs, n) -> mapCeilingRow(rs), roleId, moduleCode.name());
    }

    private Map<TemplateKey, List<CeilingRow>> readAllCeilingAndTemplateEntries() {
        var entries = new LinkedHashMap<TemplateKey, List<CeilingRow>>();
        jdbc.query(CEILING_AND_TEMPLATE_SQL + " ORDER BY c.vai_tro_id, c.ma_phan_he_ap_dung, q.ma", rs -> {
            var key = new TemplateKey(rs.getLong("vai_tro_id"), rs.getString("ma_phan_he_ap_dung"));
            entries.computeIfAbsent(key, ignored -> new ArrayList<>()).add(mapCeilingRow(rs));
        });
        return entries;
    }

    private CeilingRow mapCeilingRow(ResultSet rs) throws SQLException {
        return new CeilingRow(rs.getLong("perm_id"), rs.getString("perm_code"), rs.getString("pham_vi_yeu_cau"),
                rs.getBoolean("chi_doc"), rs.getBoolean("la_bat_buoc"), rs.getBoolean("perm_active"),
                rs.getInt("granted") == 1);
    }

    private Optional<RoleRow> findRole(String roleCode) {
        if (roleCode == null || roleCode.isBlank()) {
            return Optional.empty();
        }
        var rows = jdbc.query(
                """
                SELECT r.id, r.ma, r.ten, r.cach_gan, r.pham_vi_mac_dinh,
                       r.dang_hoat_dong, r.la_vai_tro_bao_ve, r.rowversion,
                       (SELECT COUNT(*) FROM dbo.vai_tro_quyen t WHERE t.vai_tro_id = r.id) AS perm_count
                FROM dbo.vai_tro r
                WHERE r.ma = ? AND r.cach_gan IS NOT NULL
                """,
                (rs, n) -> mapRoleRow(rs),
                roleCode.trim());
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.getFirst());
    }

    private Optional<PermissionRow> findPermission(String permissionCode) {
        if (permissionCode == null || permissionCode.isBlank()) {
            return Optional.empty();
        }
        var rows = jdbc.query(
                """
                SELECT q.id, q.ma, q.ma_phan_he, q.chi_doc, q.la_quyen_bao_ve, q.dang_hoat_dong, q.rowversion
                FROM dbo.quyen q
                WHERE q.ma = ?
                """,
                (rs, n) -> mapPermissionRow(rs),
                permissionCode.trim());
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.getFirst());
    }

    private Map<Long, List<String>> readSupportedScopesByPermission() {
        var map = new LinkedHashMap<Long, Set<String>>();
        jdbc.query(
                "SELECT DISTINCT quyen_id, pham_vi_yeu_cau FROM dbo.vai_tro_tran_quyen ORDER BY quyen_id, pham_vi_yeu_cau",
                rs -> {
                    map.computeIfAbsent(rs.getLong(1), ignored -> new TreeSet<>()).add(rs.getString(2));
                });
        var result = new LinkedHashMap<Long, List<String>>();
        map.forEach((k, v) -> result.put(k, List.copyOf(v)));
        return result;
    }

    private List<String> readSupportedScopesForPermission(long permissionId) {
        return jdbc.query(
                "SELECT DISTINCT pham_vi_yeu_cau FROM dbo.vai_tro_tran_quyen WHERE quyen_id = ? ORDER BY pham_vi_yeu_cau",
                (rs, n) -> rs.getString(1),
                permissionId);
    }

    private RoleSummaryResponse toRoleSummary(RoleRow row, Map<TemplateKey, List<CeilingRow>> entries) {
        var supportedModules = PermissionResolver.ADMIN_ROLE_CODE.equals(row.roleCode())
                ? List.of("CTSV")
                : SUBSYSTEM_MODULE_CODES;
        var templates = entries == null ? null : supportedModules.stream()
                .map(module -> buildRoleTemplateResponse(row, GrantModuleCode.valueOf(module),
                        entries.getOrDefault(new TemplateKey(row.id(), module), List.of())))
                .toList();
        return new RoleSummaryResponse(
                row.roleCode(),
                row.name(),
                row.assignmentType(),
                row.defaultScope(),
                row.active(),
                row.protectedRole(),
                supportedModules,
                row.permissionCount(),
                computeRoleEtag(row),
                templates);
    }

    private PermissionSummaryResponse toPermissionSummary(PermissionRow row, List<String> supportedScopes) {
        return new PermissionSummaryResponse(
                row.permissionCode(),
                row.ownerModuleCode(),
                row.readOnly(),
                row.active(),
                row.protectedPermission(),
                supportedScopes,
                computePermissionEtag(row));
    }

    private String computeRoleEtag(RoleRow role) {
        return http.computeStrongEtag(
                "role:" + role.roleCode(),
                Map.of(
                        "roleCode", role.roleCode(),
                        "active", role.active(),
                        "rv", AuthzAdminSupport.encodeRowVersion(role.rowversion())));
    }

    /** Composite ETag hashing full returned representation (including permissionActive) + vai_tro.rowversion. */
    private String computeRoleTemplateEtag(RoleRow role, GrantModuleCode moduleCode, List<CeilingRow> entries) {
        var payload = new LinkedHashMap<String, Object>();
        payload.put("roleCode", role.roleCode());
        payload.put("moduleCode", moduleCode.name());
        payload.put("rv", AuthzAdminSupport.encodeRowVersion(role.rowversion()));
        var items = entries.stream()
                .map(e -> Map.of(
                        "permissionCode", e.permissionCode(),
                        "requiredScope", e.requiredScope(),
                        "readOnly", e.readOnly(),
                        "granted", e.granted(),
                        "locked", e.mandatory(),
                        "permissionActive", e.permissionActive()))
                .toList();
        payload.put("permissions", items);
        return http.computeStrongEtag("role-template:" + role.roleCode() + ":" + moduleCode.name(), payload);
    }

    private String computePermissionEtag(PermissionRow perm) {
        return http.computeStrongEtag(
                "permission:" + perm.permissionCode(),
                Map.of(
                        "permissionCode", perm.permissionCode(),
                        "active", perm.active(),
                        "rv", AuthzAdminSupport.encodeRowVersion(perm.rowversion())));
    }

    private static void validateRoleModulePair(String roleCode, GrantModuleCode moduleCode) {
        boolean valid = PermissionResolver.ADMIN_ROLE_CODE.equals(roleCode)
                ? moduleCode == GrantModuleCode.CTSV
                : moduleCode != GrantModuleCode.CTSV;
        if (!valid) {
            throw AuthzException.unprocessable(
                    "SCOPE_CEILING_VIOLATION",
                    "Cặp vai trò và phân hệ không hợp lệ",
                    "Vai trò '" + roleCode + "' không áp dụng trên phân hệ '" + moduleCode.name() + "'.",
                    List.of(new FieldError("moduleCode", "Cặp vai trò và phân hệ không hợp lệ.", "SCOPE_CEILING_VIOLATION")));
        }
    }

    private static String parseOptionalRequiredScope(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String trimmed = raw.trim();
        if (!VALID_REQUIRED_SCOPES.contains(trimmed)) {
            throw AuthzException.validation(
                    "Phạm vi lọc requiredScope không hợp lệ.",
                    List.of(new FieldError("requiredScope", "requiredScope phải thuộc {TOAN_TRUONG, DON_VI, LOP, CA_NHAN}.", "VALIDATION_ERROR")));
        }
        return trimmed;
    }

    private static String parseOptionalTargetType(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String trimmed = raw.trim();
        if (!VALID_AUDIT_TARGET_TYPES.contains(trimmed)) {
            throw AuthzException.validation(
                    "Loại đối tượng nhật ký không hợp lệ.",
                    List.of(new FieldError("targetType", "targetType không nằm trong danh mục cho phép.", "VALIDATION_ERROR")));
        }
        return trimmed;
    }

    private static RoleRow mapRoleRow(ResultSet rs) throws SQLException {
        return new RoleRow(
                rs.getLong("id"),
                rs.getString("ma"),
                rs.getString("ten"),
                rs.getString("cach_gan"),
                rs.getString("pham_vi_mac_dinh"),
                rs.getBoolean("dang_hoat_dong"),
                rs.getBoolean("la_vai_tro_bao_ve"),
                rs.getBytes("rowversion"),
                rs.getInt("perm_count"));
    }

    private static PermissionRow mapPermissionRow(ResultSet rs) throws SQLException {
        return new PermissionRow(
                rs.getLong("id"),
                rs.getString("ma"),
                rs.getString("ma_phan_he"),
                rs.getBoolean("chi_doc"),
                rs.getBoolean("la_quyen_bao_ve"),
                rs.getBoolean("dang_hoat_dong"),
                rs.getBytes("rowversion"));
    }
}

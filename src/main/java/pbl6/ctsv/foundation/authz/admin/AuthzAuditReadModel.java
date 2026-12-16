package pbl6.ctsv.foundation.authz.admin;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.node.ObjectNode;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import pbl6.ctsv.foundation.authz.AuthzWebAdvice.AuthzException;
import pbl6.ctsv.foundation.authz.AuthzWebAdvice.FieldError;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminDtos.ActorSession;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminDtos.AuditEntryResponse;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminDtos.AuditQuery;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminDtos.PageResponse;

/** Audit queries and redacted projections within the caller's authorized read transaction. */
final class AuthzAuditReadModel {

    private static final Set<String> VALID_AUDIT_TARGET_TYPES =
            Set.of("GRANT", "ROLE_TEMPLATE", "ROLE", "PERMISSION", "IDENTITY", "ACCOUNT");
    private static final Set<String> VALID_AUDIT_ACTIONS = Set.of(
            "GRANT_CREATE", "GRANT_UPDATE", "GRANT_REVOKE", "GRANT_CANCEL", "GRANT_DENY_UPDATE",
            "ROLE_TEMPLATE_UPDATE", "ROLE_STATUS_UPDATE", "PERMISSION_STATUS_UPDATE",
            "IDENTITY_CREATE", "IDENTITY_UPDATE", "ACCOUNT_STATUS_CHANGED", "PASSWORD_RESET");

    private final JdbcTemplate jdbc;
    private final AuthzAdminSupport support;
    private final AuthzAdminHttp http;

    AuthzAuditReadModel(JdbcTemplate jdbc, AuthzAdminSupport support) {
        this.jdbc = jdbc;
        this.support = support;
        this.http = support.http();
    }

    PageResponse<AuditEntryResponse> queryPage(ActorSession actor, AuditQuery query) {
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
}

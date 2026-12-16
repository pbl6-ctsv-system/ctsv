package pbl6.ctsv.foundation.authz.admin;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import org.springframework.jdbc.core.JdbcTemplate;
import pbl6.ctsv.foundation.authz.AuthzWebAdvice.AuthzException;
import pbl6.ctsv.foundation.authz.AuthzWebAdvice.FieldError;
import pbl6.ctsv.foundation.authz.PermissionResolver.GrantModuleCode;
import pbl6.ctsv.foundation.authz.PermissionResolver.PermissionCatalog;
import pbl6.ctsv.foundation.authz.PermissionResolver.RoleModuleKey;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminDtos.EffectiveBreakdownResponse;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminDtos.GrantDetailResponse;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminDtos.GrantSummaryResponse;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminDtos.PageResponse;

/** Package-private SQL read model, batch DENY loader, breakdown builder, and ETag projector for Group 3A grants. */
final class AuthzGrantAdminReadModel {

    private static final Set<String> VALID_GRANT_STATUSES = Set.of("ACTIVE", "SCHEDULED", "ENDED");

    record GrantRow(
            long grantId,
            long userId,
            String fullName,
            String email,
            long roleId,
            String roleCode,
            String roleName,
            GrantModuleCode moduleCode,
            Instant effectiveFrom,
            Instant effectiveTo,
            byte[] rowversion) {
        GrantRow visibleTo(AuthzAdminSupport.IdentityVisibility visibility) {
            if (email == null || visibility.allows(userId)) {
                return this;
            }
            return new GrantRow(grantId,userId,fullName,null,roleId,roleCode,roleName,moduleCode,effectiveFrom,effectiveTo,rowversion);
        }
    }

    record TargetUserRow(
            long userId,
            String fullName,
            String email,
            boolean active,
            Long staffId,
            Long studentId) {}

    private final JdbcTemplate jdbc;
    private final AuthzAdminHttp http;

    AuthzGrantAdminReadModel(JdbcTemplate jdbc, AuthzAdminHttp http) {
        this.jdbc = jdbc;
        this.http = http;
    }

    PageResponse<GrantSummaryResponse> queryGrantsPage(
            Long userId,
            String roleCode,
            GrantModuleCode parsedModule,
            String parsedStatus,
            String keywordPattern,
            String parsedProfileType,
            int pageNum,
            int pageSize,
            Instant now,
            PermissionCatalog catalog, AuthzAdminSupport.IdentityVisibility visibility) {
        OffsetDateTime nowOffset = AuthzAdminSupport.toUtcOffset(now);
        var where = new StringBuilder("""
                FROM dbo.phan_quyen_nguoi_dung p
                JOIN dbo.vai_tro r ON r.id = p.vai_tro_id
                JOIN dbo.nguoi_dung u ON u.id = p.nguoi_dung_id
                WHERE p.la_grant_chuan = 1
                  AND p.don_vi_id IS NULL
                  AND r.cach_gan = N'GAN_TRUC_TIEP'
                """);
        var args = new ArrayList<Object>();
        if (userId != null) {
            where.append(" AND p.nguoi_dung_id = ?");
            args.add(userId);
        }
        if (AuthzIdentityAdminReadModel.PROFILE_STAFF.equals(parsedProfileType)) {
            where.append(" AND EXISTS (SELECT 1 FROM dbo.can_bo cb WHERE cb.nguoi_dung_id = u.id)");
        } else if (AuthzIdentityAdminReadModel.PROFILE_STUDENT.equals(parsedProfileType)) {
            where.append(" AND EXISTS (SELECT 1 FROM dbo.sinh_vien sv WHERE sv.nguoi_dung_id = u.id AND sv.thoi_diem_xoa IS NULL)");
        }
        if (roleCode != null && !roleCode.isBlank()) {
            where.append(" AND r.ma = ?");
            args.add(roleCode.trim());
        }
        if (parsedModule != null) {
            where.append(" AND p.ma_phan_he = ?");
            args.add(parsedModule.name());
        }
        if (parsedStatus != null) {
            switch (parsedStatus) {
                case "ACTIVE" -> {
                    where.append(" AND p.hieu_luc_tu <= ? AND (p.hieu_luc_den IS NULL OR p.hieu_luc_den > ?)");
                    args.add(nowOffset);
                    args.add(nowOffset);
                }
                case "SCHEDULED" -> {
                    where.append(" AND p.hieu_luc_tu > ? AND (p.hieu_luc_den IS NULL OR p.hieu_luc_den > p.hieu_luc_tu)");
                    args.add(nowOffset);
                }
                case "ENDED" -> {
                    where.append(" AND p.hieu_luc_den IS NOT NULL AND (p.hieu_luc_den <= ? OR p.hieu_luc_den <= p.hieu_luc_tu)");
                    args.add(nowOffset);
                }
                default -> throw new IllegalStateException("Unexpected status: " + parsedStatus);
            }
        }
        if (keywordPattern != null) {
            where.append(" AND (u.ho_ten LIKE ? ESCAPE '~' OR r.ma LIKE ? ESCAPE '~' OR p.ma_phan_he LIKE ? ESCAPE '~'");
            args.add(keywordPattern);
            args.add(keywordPattern);
            args.add(keywordPattern);
            if (visibility.expanded()) {
                where.append(" OR (").append(visibility.searchable(args)).append(" AND u.dia_chi_email LIKE ? ESCAPE '~')");
                args.add(keywordPattern);
            }
            where.append(")");
        }

        Long totalObj = jdbc.queryForObject("SELECT COUNT_BIG(*) " + where, Long.class, args.toArray());
        long total = totalObj == null ? 0L : totalObj;
        if (total == 0) {
            return new PageResponse<>(List.of(), http.toOffsetPage(pageNum, pageSize, 0));
        }

        var pageArgs = new ArrayList<Object>(args);
        pageArgs.add((long) pageNum * pageSize);
        pageArgs.add(pageSize);

        var rows = jdbc.query(
                """
                SELECT p.id, p.nguoi_dung_id, u.ho_ten, u.dia_chi_email,
                       p.vai_tro_id, r.ma AS role_code, r.ten AS role_name,
                       p.ma_phan_he, p.hieu_luc_tu, p.hieu_luc_den, p.rowversion
                """ + where + " ORDER BY p.id DESC OFFSET ? ROWS FETCH NEXT ? ROWS ONLY",
                (rs, n) -> mapGrantRow(rs),
                pageArgs.toArray());

        var deniedByGrantId = batchReadDeniedPermissionCodes(rows.stream().map(GrantRow::grantId).toList());
        var items = new ArrayList<GrantSummaryResponse>(rows.size());
        for (var row : rows) {
            var denied = deniedByGrantId.getOrDefault(row.grantId(), List.of());
            var detail = toDetail(catalog, row.visibleTo(visibility), denied, now, null);
            items.add(new GrantSummaryResponse(
                    Long.toString(row.grantId()),
                    Long.toString(row.userId()),
                    row.fullName(),
                    detail.email(),
                    row.roleCode(),
                    row.roleName(),
                    row.moduleCode().name(),
                    detail.effectiveBreakdown().grantStatus(),
                    row.effectiveFrom(),
                    row.effectiveTo(),
                    denied.size(),
                    detail.etag()));
        }
        return new PageResponse<>(items, http.toOffsetPage(pageNum, pageSize, total));
    }

    Map<String, Long> grantCounts(long userId) {
        return jdbc.queryForObject("""
                DECLARE @now datetimeoffset(7) = TODATETIMEOFFSET(SYSUTCDATETIME(), '+00:00');
                SELECT COUNT_BIG(CASE WHEN p.hieu_luc_tu <= @now
                                 AND (p.hieu_luc_den IS NULL OR p.hieu_luc_den > @now) THEN 1 END) AS active_count,
                       COUNT_BIG(CASE WHEN p.hieu_luc_tu > @now
                                 AND (p.hieu_luc_den IS NULL OR p.hieu_luc_den > p.hieu_luc_tu) THEN 1 END) AS scheduled_count,
                       COUNT_BIG(CASE WHEN p.hieu_luc_den <= @now OR p.hieu_luc_den <= p.hieu_luc_tu THEN 1 END) AS ended_count
                FROM dbo.phan_quyen_nguoi_dung p
                JOIN dbo.vai_tro r ON r.id = p.vai_tro_id
                WHERE p.nguoi_dung_id = ? AND p.la_grant_chuan = 1 AND p.don_vi_id IS NULL
                  AND r.cach_gan = N'GAN_TRUC_TIEP'
                """, (rs, n) -> Map.of("ACTIVE", rs.getLong("active_count"),
                        "SCHEDULED", rs.getLong("scheduled_count"), "ENDED", rs.getLong("ended_count")), userId);
    }

    Optional<GrantRow> findGrantRow(long grantId) {
        var rows = jdbc.query(
                """
                SELECT p.id, p.nguoi_dung_id, u.ho_ten, u.dia_chi_email,
                       p.vai_tro_id, r.ma AS role_code, r.ten AS role_name,
                       p.ma_phan_he, p.hieu_luc_tu, p.hieu_luc_den, p.rowversion
                FROM dbo.phan_quyen_nguoi_dung p
                JOIN dbo.vai_tro r ON r.id = p.vai_tro_id
                JOIN dbo.nguoi_dung u ON u.id = p.nguoi_dung_id
                WHERE p.id = ?
                  AND p.la_grant_chuan = 1
                  AND p.don_vi_id IS NULL
                  AND r.cach_gan = N'GAN_TRUC_TIEP'
                """,
                (rs, n) -> mapGrantRow(rs),
                grantId);
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.getFirst());
    }

    Optional<GrantRow> findExactActiveOrScheduledGrant(
            long userId, long roleId, GrantModuleCode moduleCode, Instant effectiveFrom, Instant effectiveTo, Instant now) {
        var rows = jdbc.query(
                """
                SELECT p.id, p.nguoi_dung_id, u.ho_ten, u.dia_chi_email,
                       p.vai_tro_id, r.ma AS role_code, r.ten AS role_name,
                       p.ma_phan_he, p.hieu_luc_tu, p.hieu_luc_den, p.rowversion
                FROM dbo.phan_quyen_nguoi_dung p
                JOIN dbo.vai_tro r ON r.id = p.vai_tro_id
                JOIN dbo.nguoi_dung u ON u.id = p.nguoi_dung_id
                WHERE p.nguoi_dung_id = ?
                  AND p.vai_tro_id = ?
                  AND p.ma_phan_he = ?
                  AND p.la_grant_chuan = 1
                  AND p.don_vi_id IS NULL
                ORDER BY p.id DESC
                """,
                (rs, n) -> mapGrantRow(rs),
                userId,
                roleId,
                moduleCode.name());
        for (var row : rows) {
            if ("ENDED".equals(computeGrantStatus(row.effectiveFrom(), row.effectiveTo(), now))) {
                continue;
            }
            if (Objects.equals(row.effectiveFrom(), effectiveFrom) && Objects.equals(row.effectiveTo(), effectiveTo)) {
                return Optional.of(row);
            }
        }
        return Optional.empty();
    }

    List<String> readDeniedPermissionCodes(long grantId) {
        return jdbc.query(
                """
                SELECT q.ma
                FROM dbo.phan_quyen_nguoi_dung_tu_choi d
                JOIN dbo.quyen q ON q.id = d.quyen_id
                WHERE d.grant_id = ?
                ORDER BY q.ma
                """,
                (rs, n) -> rs.getString(1),
                grantId);
    }

    Optional<TargetUserRow> findTargetUser(long userId) {
        var rows = jdbc.query(
                """
                SELECT u.id, u.ho_ten, u.dia_chi_email, u.dang_hoat_dong,
                       (SELECT MIN(cb.id) FROM dbo.can_bo cb WHERE cb.nguoi_dung_id = u.id) AS staff_id,
                       (SELECT MIN(sv.id) FROM dbo.sinh_vien sv WHERE sv.nguoi_dung_id = u.id AND sv.thoi_diem_xoa IS NULL) AS student_id
                FROM dbo.nguoi_dung u
                WHERE u.id = ? AND u.thoi_diem_xoa IS NULL
                """,
                (rs, n) -> new TargetUserRow(
                        rs.getLong("id"),
                        rs.getString("ho_ten"),
                        rs.getString("dia_chi_email"),
                        rs.getBoolean("dang_hoat_dong"),
                        rs.getObject("staff_id") == null ? null : rs.getLong("staff_id"),
                        rs.getObject("student_id") == null ? null : rs.getLong("student_id")),
                userId);
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.getFirst());
    }

    GrantDetailResponse toDetail(
            PermissionCatalog catalog, GrantRow row, List<String> deniedList, Instant now, Boolean reused) {
        String grantStatus = computeGrantStatus(row.effectiveFrom(), row.effectiveTo(), now);
        var key = new RoleModuleKey(row.roleCode(), row.moduleCode());
        var role = catalog.roles().get(row.roleCode());
        boolean roleActive = role != null && role.active();
        var ceiling = catalog.ceilings().getOrDefault(key, Map.of());
        var templateRaw = catalog.templates().getOrDefault(key, Set.of());

        var templatePermissions = new TreeSet<String>();
        for (String permCode : templateRaw) {
            if (ceiling.containsKey(permCode)) {
                templatePermissions.add(permCode);
            }
        }
        var deniedSet = new TreeSet<>(deniedList);
        var activeDenied = new TreeSet<String>();
        var inactiveDenied = new TreeSet<String>();
        for (String permCode : deniedSet) {
            if (templatePermissions.contains(permCode)) {
                activeDenied.add(permCode);
            } else {
                inactiveDenied.add(permCode);
            }
        }
        var killSwitched = new TreeSet<String>();
        var projected = new TreeSet<String>();
        for (String permCode : templatePermissions) {
            var meta = catalog.permissions().get(permCode);
            boolean active = roleActive && meta != null && meta.active();
            if (!active) {
                killSwitched.add(permCode);
                continue;
            }
            if (meta.protectedPermission() || !deniedSet.contains(permCode)) {
                projected.add(permCode);
            }
        }
        Set<String> effective = "ACTIVE".equals(grantStatus) ? Collections.unmodifiableSet(projected) : Set.of();

        var breakdown = new EffectiveBreakdownResponse(
                grantStatus,
                Collections.unmodifiableSet(templatePermissions),
                Collections.unmodifiableSet(activeDenied),
                Collections.unmodifiableSet(inactiveDenied),
                Collections.unmodifiableSet(killSwitched),
                Collections.unmodifiableSet(projected),
                effective);
        String etag = computeGrantEtag(row, breakdown);
        return new GrantDetailResponse(
                Long.toString(row.grantId()),
                Long.toString(row.userId()),
                row.fullName(),
                row.email(),
                row.roleCode(),
                row.roleName(),
                row.moduleCode().name(),
                row.effectiveFrom(),
                row.effectiveTo(),
                etag,
                reused,
                breakdown);
    }

    private String computeGrantEtag(GrantRow row, EffectiveBreakdownResponse breakdown) {
        var snapshot = new LinkedHashMap<String, Object>();
        snapshot.put("grantId", row.grantId());
        snapshot.put("userId", row.userId());
        snapshot.put("roleCode", row.roleCode());
        snapshot.put("moduleCode", row.moduleCode().name());
        snapshot.put("effectiveFrom", row.effectiveFrom());
        snapshot.put("effectiveTo", row.effectiveTo());
        snapshot.put("fullName", row.fullName());
        snapshot.put("email", row.email());
        snapshot.put("roleName", row.roleName());
        snapshot.put("effectiveBreakdown", breakdown);
        snapshot.put("rv", AuthzAdminSupport.encodeRowVersion(row.rowversion()));
        return http.computeStrongEtag("grant:" + row.grantId(), snapshot);
    }

    static Map<String, Object> grantAuditSnapshot(GrantRow row, List<String> deniedList) {
        var map = new LinkedHashMap<String, Object>();
        map.put("grantId", Long.toString(row.grantId()));
        map.put("userId", Long.toString(row.userId()));
        map.put("roleCode", row.roleCode());
        map.put("moduleCode", row.moduleCode().name());
        map.put("effectiveFrom", row.effectiveFrom());
        map.put("effectiveTo", row.effectiveTo());
        map.put("deniedPermissionCodes", new TreeSet<>(deniedList));
        return map;
    }

    static String computeGrantStatus(Instant from, Instant to, Instant now) {
        if (to != null && (!to.isAfter(now) || (from != null && !to.isAfter(from)))) {
            return "ENDED";
        }
        if (from != null && from.isAfter(now)) {
            return "SCHEDULED";
        }
        return "ACTIVE";
    }

    static String parseOptionalStatus(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        String trimmed = raw.trim();
        if (!VALID_GRANT_STATUSES.contains(trimmed)) {
            throw AuthzException.validation(
                    "Trạng thái lọc không hợp lệ.",
                    List.of(new FieldError("status", "status phải thuộc {ACTIVE, SCHEDULED, ENDED}.", "VALIDATION_ERROR")));
        }
        return trimmed;
    }

    private Map<Long, List<String>> batchReadDeniedPermissionCodes(List<Long> grantIds) {
        if (grantIds.isEmpty()) {
            return Map.of();
        }
        String placeholders = String.join(",", Collections.nCopies(grantIds.size(), "?"));
        var grouped = new LinkedHashMap<Long, List<String>>();
        jdbc.query(
                "SELECT d.grant_id, q.ma FROM dbo.phan_quyen_nguoi_dung_tu_choi d "
                        + "JOIN dbo.quyen q ON q.id = d.quyen_id "
                        + "WHERE d.grant_id IN (" + placeholders + ") ORDER BY d.grant_id, q.ma",
                rs -> {
                    grouped.computeIfAbsent(rs.getLong(1), ignored -> new ArrayList<>()).add(rs.getString(2));
                },
                grantIds.toArray());
        return grouped;
    }

    private static GrantRow mapGrantRow(ResultSet rs) throws SQLException {
        var from = rs.getObject("hieu_luc_tu", OffsetDateTime.class);
        var to = rs.getObject("hieu_luc_den", OffsetDateTime.class);
        var moduleCode = GrantModuleCode.fromCode(rs.getString("ma_phan_he"));
        return new GrantRow(
                rs.getLong("id"),
                rs.getLong("nguoi_dung_id"),
                rs.getString("ho_ten"),
                rs.getString("dia_chi_email"),
                rs.getLong("vai_tro_id"),
                rs.getString("role_code"),
                rs.getString("role_name"),
                moduleCode,
                from == null ? null : from.toInstant(),
                to == null ? null : to.toInstant(),
                rs.getBytes("rowversion"));
    }
}

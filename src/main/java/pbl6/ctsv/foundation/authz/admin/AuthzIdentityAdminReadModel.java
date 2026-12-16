package pbl6.ctsv.foundation.authz.admin;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.IntStream;
import org.springframework.jdbc.core.JdbcTemplate;
import pbl6.ctsv.auth.AuthIdentityReadPort;
import pbl6.ctsv.foundation.authz.AuthzWebAdvice.AuthzException;
import pbl6.ctsv.foundation.authz.AuthzWebAdvice.FieldError;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminDtos.ActiveGrantFilter;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminDtos.ActiveGrantSummary;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminDtos.HasNextPage;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminDtos.HasNextPageResponse;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminDtos.IdentityDetailResponse;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminDtos.IdentitySummaryResponse;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminDtos.PageResponse;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminDtos.UnactivatedAccountResponse;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminDtos.UnboundProfileResponse;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminDtos.VerifiedProfileLinkResponse;
import pbl6.ctsv.foundation.authz.admin.GrantRecipientRule.PickerScope;

/** Package-private SQL read model, batch login-binding loader, and bounded picker queries for Group L1A (§5.4). */
final class AuthzIdentityAdminReadModel {

    static final String PROFILE_STAFF = "staff";
    static final String PROFILE_STUDENT = "student";
    private static final int AUTH_BATCH_SIZE = 200;
    private static final int MAX_UNACTIVATED_SCAN_ROWS = 20_000;
    private static final String ACTIVE_GRANT_FROM = """
            FROM dbo.phan_quyen_nguoi_dung p
            JOIN dbo.vai_tro r ON r.id = p.vai_tro_id
            WHERE p.la_grant_chuan = 1 AND p.don_vi_id IS NULL AND r.cach_gan = N'GAN_TRUC_TIEP'
              AND p.hieu_luc_tu <= ? AND (p.hieu_luc_den IS NULL OR p.hieu_luc_den > ?)
            """;
    private static final Pattern UUID_PATTERN =
            Pattern.compile("(?i)[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}");

    record IdentityRow(
            long userId,
            String fullName,
            String email,
            boolean active,
            long authzVersion,
            Long staffId,
            Long studentId) {}

    private record PickerRow(IdentityRow identity, Boolean employmentConfirmationRequired) {}

    private final JdbcTemplate jdbc;
    private final AuthIdentityReadPort authReadPort;
    private final AuthzAdminSupport support;
    private final AuthzAdminHttp http;

    AuthzIdentityAdminReadModel(
            JdbcTemplate jdbc, AuthIdentityReadPort authReadPort, AuthzAdminSupport support) {
        this.jdbc = jdbc;
        this.authReadPort = authReadPort;
        this.support = support;
        this.http = support.http();
    }

    PageResponse<IdentitySummaryResponse> queryIdentitiesPage(
            AuthzAdminSupport.IdentityVisibility visibility, String keywordPattern, Boolean active, String parsedProfileType,
            int pageNum, int pageSize, PickerScope scope, ActiveGrantFilter grants) {
        var args = new ArrayList<Object>();
        var where = new StringBuilder(scope == null
                ? " FROM dbo.nguoi_dung u WHERE u.thoi_diem_xoa IS NULL"
                : scope.rule().eligibleIdentitiesFrom());
        if (scope != null) {
            args.add(scope.sourceId());
            if (scope.userId() != null) {
                where.append(" AND u.id = ?");
                args.add(scope.userId());
            }
        }
        // Use one database instant for filtering, paging and displaying all grants for each matching person.
        var now = scope == null ? support.dbUtcNow() : null;
        if (grants != null) {
            appendGrantFilter(where, args, grants, now);
        }
        if (active != null) {
            where.append(active
                    ? " AND u.dang_hoat_dong = 1"
                    : " AND (u.dang_hoat_dong = 0 OR u.dang_hoat_dong IS NULL)");
        }
        if (PROFILE_STAFF.equals(parsedProfileType)) {
            where.append(" AND EXISTS (SELECT 1 FROM dbo.can_bo cb WHERE cb.nguoi_dung_id = u.id)");
        } else if (PROFILE_STUDENT.equals(parsedProfileType)) {
            where.append(" AND EXISTS (SELECT 1 FROM dbo.sinh_vien sv WHERE sv.nguoi_dung_id = u.id AND sv.thoi_diem_xoa IS NULL)");
        }
        if (keywordPattern != null) {
            where.append(" AND (u.ho_ten LIKE ? ESCAPE '~'");
            args.add(keywordPattern);
            if (visibility.expanded()) {
                where.append(" OR (").append(visibility.searchable(args)).append("""
                         AND (u.dia_chi_email LIKE ? ESCAPE '~'
                         OR EXISTS (SELECT 1 FROM dbo.can_bo cb WHERE cb.nguoi_dung_id = u.id AND cb.ma_cb LIKE ? ESCAPE '~')
                         OR EXISTS (SELECT 1 FROM dbo.sinh_vien sv WHERE sv.nguoi_dung_id = u.id AND sv.thoi_diem_xoa IS NULL AND sv.mssv LIKE ? ESCAPE '~')))
                        """);
                args.addAll(Collections.nCopies(3, keywordPattern));
            }
            where.append(")");
        }

        Long totalObj = jdbc.queryForObject("SELECT COUNT_BIG(*)" + where, Long.class, args.toArray());
        long total = totalObj == null ? 0L : totalObj;
        if (total == 0) {
            return new PageResponse<>(List.of(), http.toOffsetPage(pageNum, pageSize, 0));
        }

        var pageArgs = new ArrayList<Object>(args);
        pageArgs.add((long) pageNum * pageSize);
        pageArgs.add(pageSize);

        String confirmationColumn = scope == null ? "" : ", " + scope.rule().confirmationRequiredColumn()
                + " AS employment_confirmation_required";
        var rows = jdbc.query(
                """
                SELECT u.id, u.ho_ten, u.dia_chi_email, u.dang_hoat_dong, u.authz_version,
                       (SELECT MIN(cb.id) FROM dbo.can_bo cb WHERE cb.nguoi_dung_id = u.id) AS staff_id,
                       (SELECT MIN(sv.id) FROM dbo.sinh_vien sv WHERE sv.nguoi_dung_id = u.id AND sv.thoi_diem_xoa IS NULL) AS student_id
                """ + confirmationColumn + where + " ORDER BY u.ho_ten, u.id OFFSET ? ROWS FETCH NEXT ? ROWS ONLY",
                (rs, n) -> new PickerRow(mapIdentityRow(rs), scope == null ? null
                        : rs.getBoolean("employment_confirmation_required")),
                pageArgs.toArray());

        var userIds = rows.stream().map(PickerRow::identity).map(IdentityRow::userId).toList();
        var accountsByUserId = batchReadVerifiedAccountSubjects(userIds.stream().filter(visibility::allows).toList());
        var activeGrants = scope == null ? batchReadActiveGrants(userIds, now) : null;
        var items = new ArrayList<IdentitySummaryResponse>(rows.size());
        for (var entry : rows) {
            var row = entry.identity();
            boolean expanded = visibility.allows(row.userId());
            var accountIds = accountsByUserId.getOrDefault(row.userId(), List.of());
            items.add(new IdentitySummaryResponse(
                    Long.toString(row.userId()),
                    row.fullName(),
                    expanded ? row.email() : null,
                    row.active(),
                    row.staffId() == null ? null : Long.toString(row.staffId()),
                    row.studentId() == null ? null : Long.toString(row.studentId()),
                    expanded ? accountIds : null,
                    expanded ? computeIdentityEtag(row, accountIds) : null,
                    entry.employmentConfirmationRequired(),
                    activeGrants == null ? null : activeGrants.getOrDefault(row.userId(), List.of())));
        }
        return new PageResponse<>(items, http.toOffsetPage(pageNum, pageSize, total));
    }

    private void appendGrantFilter(StringBuilder where, List<Object> args, ActiveGrantFilter filter, OffsetDateTime now) {
        where.append(filter.required() ? " AND EXISTS (" : " AND NOT EXISTS (")
                .append("SELECT 1 ").append(ACTIVE_GRANT_FROM).append(" AND p.nguoi_dung_id = u.id");
        args.add(now);
        args.add(now);
        if (filter.roleCode() != null) {
            where.append(" AND r.ma = ?");
            args.add(filter.roleCode());
        }
        if (filter.moduleCode() != null) {
            where.append(" AND p.ma_phan_he = ?");
            args.add(filter.moduleCode().name());
        }
        where.append(")");
    }

    private Map<Long, List<ActiveGrantSummary>> batchReadActiveGrants(List<Long> userIds, OffsetDateTime now) {
        if (userIds.isEmpty()) {
            return Map.of();
        }
        String placeholders = String.join(",", Collections.nCopies(userIds.size(), "?"));
        var args = new ArrayList<Object>(userIds.size() + 2);
        args.add(now);
        args.add(now);
        args.addAll(userIds);
        var grouped = new LinkedHashMap<Long, List<ActiveGrantSummary>>();
        jdbc.query("SELECT p.nguoi_dung_id, r.ma, r.ten, p.ma_phan_he " + ACTIVE_GRANT_FROM
                + " AND p.nguoi_dung_id IN (" + placeholders + ") ORDER BY p.nguoi_dung_id, r.ma, p.ma_phan_he",
                rs -> {
                    var summary = new ActiveGrantSummary(rs.getString(2), rs.getString(3), rs.getString(4));
                    grouped.computeIfAbsent(rs.getLong(1), ignored -> new ArrayList<>()).add(summary);
                }, args.toArray());
        return grouped;
    }

    HasNextPageResponse<UnactivatedAccountResponse> queryUnactivatedAccounts(
            String keyword, int pageNum, int pageSize) {
        if (pageNum > AuthzAdminHttp.MAX_UNACTIVATED_PAGE) {
            throw AuthzException.validation(
                    "Chỉ số trang vượt quá giới hạn cho phép.",
                    List.of(new FieldError("page", "page không được vượt quá " + AuthzAdminHttp.MAX_UNACTIVATED_PAGE + ".", "VALIDATION_ERROR")));
        }
        var roots = authReadPort.rootAccountsInCurrentTx();
        // Auth hands off a UUID. Resolve it directly, independent of the username scan limit.
        if (keyword != null && UUID_PATTERN.matcher(keyword).matches()) {
            UUID id = UUID.fromString(keyword);
            var account = authReadPort.findAccountStateInCurrentTx(id, false);
            if (account.isPresent()) {
                var page = new HasNextPage(pageNum, pageSize, false);
                if (pageNum != 0 || roots.contains(id) || hasExistingBinding(id)) {
                    return new HasNextPageResponse<>(List.of(), page);
                }
                var state = account.get();
                var links = authReadPort.findVerifiedProfileLinksInCurrentTx(id).stream()
                        .map(l -> new VerifiedProfileLinkResponse(l.sourceSystem(), l.profileType(), l.sourceId()))
                        .toList();
                var item = new UnactivatedAccountResponse(
                        id.toString(), state.username(), state.active(), state.ctsvAccess(), links);
                return new HasNextPageResponse<>(List.of(item), page);
            }
        }
        long skipTarget = (long) pageNum * pageSize;
        if (skipTarget >= MAX_UNACTIVATED_SCAN_ROWS) {
            return new HasNextPageResponse<>(List.of(), new HasNextPage(pageNum, pageSize, false));
        }
        long skipped = 0L;
        var pageWindow = new ArrayList<UnactivatedAccountResponse>(pageSize + 1);
        int authOffset = 0;

        while (pageWindow.size() <= pageSize && authOffset < MAX_UNACTIVATED_SCAN_ROWS) {
            int fetchLimit = Math.min(AUTH_BATCH_SIZE, MAX_UNACTIVATED_SCAN_ROWS - authOffset);
            var batch = authReadPort.searchAccountsForActivationInCurrentTx(keyword, authOffset, fetchLimit);
            if (batch.isEmpty()) {
                break;
            }
            authOffset += batch.size();
            var boundSubjects = findAlreadyBoundSubjects(
                    batch.stream().map(a -> a.accountId().toString()).toList());
            for (var account : batch) {
                if (roots.contains(account.accountId()) || boundSubjects.contains(account.accountId().toString())) {
                    continue;
                }
                if (skipped < skipTarget) {
                    skipped++;
                    continue;
                }
                var links = account.verifiedProfileLinks().stream()
                        .map(l -> new VerifiedProfileLinkResponse(l.sourceSystem(), l.profileType(), l.sourceId()))
                        .toList();
                pageWindow.add(new UnactivatedAccountResponse(
                        account.accountId().toString(),
                        account.username(),
                        account.active(),
                        account.ctsvAccess(),
                        links));
                if (pageWindow.size() > pageSize) {
                    break;
                }
            }
            if (batch.size() < fetchLimit) {
                break;
            }
        }

        boolean hasNext = pageWindow.size() > pageSize;
        var items = hasNext ? List.copyOf(pageWindow.subList(0, pageSize)) : List.copyOf(pageWindow);
        return new HasNextPageResponse<>(items, new HasNextPage(pageNum, pageSize, hasNext));
    }

    PageResponse<UnboundProfileResponse> queryUnboundProfiles(
            UUID accountId, String validType, String keywordPattern, int pageNum, int pageSize, long sourceId) {
        support.requireOrdinaryAccounts(List.of(accountId));
        if (authReadPort.findAccountStateInCurrentTx(accountId, false).isEmpty()) {
            throw AuthzAdminHttp.notFound("Không tìm thấy tài khoản Auth.");
        }
        var links = authReadPort.findVerifiedProfileLinksInCurrentTx(accountId).stream()
                .filter(l -> validType.equals(l.profileType()))
                .toList();
        if (links.isEmpty()) {
            return new PageResponse<>(List.of(), http.toOffsetPage(pageNum, pageSize, 0));
        }

        boolean isStudent = PROFILE_STUDENT.equals(validType);
        String table = isStudent ? "dbo.sinh_vien" : "dbo.can_bo";
        String codeCol = isStudent ? "mssv" : "ma_cb";
        String extExpr = "p.ma_dinh_danh_ben_ngoai";

        var where = new StringBuilder();
        where.append(" FROM ").append(table).append(" p JOIN dbo.he_thong_ngoai h ON h.id = p.he_thong_nguon_id");
        where.append(" WHERE p.nguoi_dung_id IS NULL AND p.dang_hien_dien_nguon = 1");
        where.append(" AND ").append(extExpr).append(" IS NOT NULL AND ").append(extExpr).append(" <> N''");
        if (isStudent) {
            where.append(" AND p.thoi_diem_xoa IS NULL");
        }

        var args = new ArrayList<Object>();
        where.append(" AND p.he_thong_nguon_id = ?");
        args.add(sourceId);
        where.append(" AND (");
        for (int i = 0; i < links.size(); i++) {
            if (i > 0) {
                where.append(" OR ");
            }
            where.append("(h.ma = ? AND ")
                    .append(extExpr)
                    .append(" = ? AND h.ma COLLATE Latin1_General_100_BIN2 = ? AND (")
                    .append(extExpr)
                    .append(") COLLATE Latin1_General_100_BIN2 = ?)");
            args.add(links.get(i).sourceSystem());
            args.add(links.get(i).sourceId());
            args.add(links.get(i).sourceSystem());
            args.add(links.get(i).sourceId());
        }
        where.append(")");

        if (keywordPattern != null) {
            where.append(" AND (p.").append(codeCol).append(" LIKE ? ESCAPE '~' OR p.ho_ten LIKE ? ESCAPE '~')");
            args.add(keywordPattern);
            args.add(keywordPattern);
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
                "SELECT p.id, h.ma AS source_system, " + extExpr + " AS source_id, p." + codeCol
                        + " AS code, p.ho_ten" + where
                        + " ORDER BY p." + codeCol + ", p.id OFFSET ? ROWS FETCH NEXT ? ROWS ONLY",
                (rs, n) -> new UnboundProfileResponse(
                        Long.toString(rs.getLong("id")),
                        validType,
                        rs.getString("source_system"),
                        rs.getString("source_id"),
                        rs.getString("code"),
                        rs.getString("ho_ten")),
                pageArgs.toArray());
        return new PageResponse<>(items, http.toOffsetPage(pageNum, pageSize, total));
    }

    Optional<IdentityRow> findIdentityRow(long userId) {
        var rows = jdbc.query(
                """
                SELECT u.id, u.ho_ten, u.dia_chi_email, u.dang_hoat_dong, u.authz_version,
                       (SELECT MIN(cb.id) FROM dbo.can_bo cb WHERE cb.nguoi_dung_id = u.id) AS staff_id,
                       (SELECT MIN(sv.id) FROM dbo.sinh_vien sv WHERE sv.nguoi_dung_id = u.id AND sv.thoi_diem_xoa IS NULL) AS student_id
                FROM dbo.nguoi_dung u
                WHERE u.id = ? AND u.thoi_diem_xoa IS NULL
                """,
                (rs, n) -> mapIdentityRow(rs),
                userId);
        return rows.isEmpty() ? Optional.empty() : Optional.of(rows.getFirst());
    }

    boolean hasExistingBinding(UUID accountId) {
        String subject = accountId.toString();
        Integer count = jdbc.queryForObject(
                """
                SELECT COUNT(*)
                FROM dbo.dinh_danh_dang_nhap
                WHERE ma_nha_cung_cap = ?
                  AND ma_chu_the_dang_nhap = ?
                  AND ma_nha_cung_cap COLLATE Latin1_General_100_BIN2 = ?
                  AND ma_chu_the_dang_nhap COLLATE Latin1_General_100_BIN2 = ?
                """,
                Integer.class,
                support.trustedIssuer(),
                subject,
                support.trustedIssuer(),
                subject);
        return count != null && count > 0;
    }

    // Match String.trim() on legacy addresses. SQL Server TRIM alone only removes U+0020.
    static final String EMAIL_TRIM_CHARS = new String(IntStream.rangeClosed(0, 32).toArray(), 0, 33);
    static final String NORMALIZED_EMAIL_SQL =
            "LOWER(TRIM(CAST(? AS nvarchar(33)) FROM dia_chi_email COLLATE Latin1_General_100_BIN2)) COLLATE DATABASE_DEFAULT";

    boolean emailExists(String email, Long excludeUserId) {
        return emailExists(jdbc, email, excludeUserId);
    }

    static boolean emailExists(JdbcTemplate jdbc, String email, Long excludeUserId) {
        if (email == null) {
            return false;
        }
        Integer count = jdbc.queryForObject("SELECT COUNT(*) FROM dbo.nguoi_dung WHERE " + NORMALIZED_EMAIL_SQL
                        + " = ? AND id <> ?", Integer.class, EMAIL_TRIM_CHARS, email,
                excludeUserId == null ? 0L : excludeUserId);
        return count != null && count > 0;
    }

    IdentityDetailResponse toDetail(IdentityRow row, List<String> accountIds) {
        String etag = computeIdentityEtag(row, accountIds);
        return new IdentityDetailResponse(
                Long.toString(row.userId()),
                row.fullName(),
                row.email(),
                row.active(),
                row.staffId() == null ? null : Long.toString(row.staffId()),
                row.studentId() == null ? null : Long.toString(row.studentId()),
                accountIds,
                row.authzVersion(),
                etag);
    }

    String computeIdentityEtag(IdentityRow row, List<String> accountIds) {
        var snapshot = new LinkedHashMap<String, Object>();
        snapshot.put("userId", row.userId());
        snapshot.put("fullName", row.fullName());
        snapshot.put("email", row.email());
        snapshot.put("active", row.active());
        snapshot.put("staffId", row.staffId());
        snapshot.put("studentId", row.studentId());
        snapshot.put("accountIds", new TreeSet<>(accountIds));
        snapshot.put("authzVersion", row.authzVersion());
        return http.computeStrongEtag("identity:" + row.userId(), snapshot);
    }

    static Map<String, Object> identityAuditSnapshot(IdentityRow row) {
        var map = new LinkedHashMap<String, Object>();
        map.put("userId", Long.toString(row.userId()));
        map.put("fullName", "<REDACTED>");
        map.put("email", "<REDACTED>");
        map.put("active", row.active());
        map.put("staffLinked", row.staffId() != null);
        map.put("studentLinked", row.studentId() != null);
        map.put("authzVersion", row.authzVersion());
        return map;
    }

    static String requireProfileType(String raw) {
        String trimmed = raw == null ? "" : raw.trim();
        if (!PROFILE_STAFF.equals(trimmed) && !PROFILE_STUDENT.equals(trimmed)) {
            throw AuthzException.validation(
                    "Loại hồ sơ profileType không hợp lệ.",
                    List.of(new FieldError("profileType", "profileType phải là 'staff' hoặc 'student'.", "VALIDATION_ERROR")));
        }
        return trimmed;
    }

    static String parseOptionalProfileType(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        return requireProfileType(raw);
    }

    private Set<String> findAlreadyBoundSubjects(List<String> subjects) {
        if (subjects.isEmpty()) {
            return Set.of();
        }
        String placeholders = String.join(",", Collections.nCopies(subjects.size(), "?"));
        var args = new ArrayList<Object>(subjects.size() * 2 + 2);
        args.add(support.trustedIssuer());
        args.add(support.trustedIssuer());
        args.addAll(subjects);
        args.addAll(subjects);
        var bound = jdbc.query(
                "SELECT ma_chu_the_dang_nhap FROM dbo.dinh_danh_dang_nhap "
                        + "WHERE ma_nha_cung_cap = ? "
                        + "AND ma_nha_cung_cap COLLATE Latin1_General_100_BIN2 = ? "
                        + "AND ma_chu_the_dang_nhap IN (" + placeholders + ") "
                        + "AND ma_chu_the_dang_nhap COLLATE Latin1_General_100_BIN2 IN (" + placeholders + ")",
                (rs, n) -> rs.getString(1),
                args.toArray());
        return new LinkedHashSet<>(bound);
    }

    private Map<Long, List<String>> batchReadVerifiedAccountSubjects(List<Long> userIds) {
        if (userIds.isEmpty()) {
            return Map.of();
        }
        String placeholders = String.join(",", Collections.nCopies(userIds.size(), "?"));
        var args = new ArrayList<Object>(userIds.size() + 2);
        args.add(support.trustedIssuer());
        args.add(support.trustedIssuer());
        args.addAll(userIds);
        var grouped = new LinkedHashMap<Long, List<String>>();
        jdbc.query(
                "SELECT nguoi_dung_id, ma_chu_the_dang_nhap FROM dbo.dinh_danh_dang_nhap "
                        + "WHERE ma_nha_cung_cap = ? "
                        + "AND ma_nha_cung_cap COLLATE Latin1_General_100_BIN2 = ? "
                        + "AND thoi_diem_xac_minh IS NOT NULL "
                        + "AND nguoi_dung_id IN (" + placeholders + ") "
                        + "ORDER BY nguoi_dung_id, ma_chu_the_dang_nhap",
                rs -> {
                    grouped.computeIfAbsent(rs.getLong(1), ignored -> new ArrayList<>()).add(rs.getString(2));
                },
                args.toArray());
        return grouped;
    }

    private static IdentityRow mapIdentityRow(ResultSet rs) throws SQLException {
        return new IdentityRow(
                rs.getLong("id"),
                rs.getString("ho_ten"),
                rs.getString("dia_chi_email"),
                rs.getBoolean("dang_hoat_dong"),
                rs.getLong("authz_version"),
                rs.getObject("staff_id") == null ? null : rs.getLong("staff_id"),
                rs.getObject("student_id") == null ? null : rs.getLong("student_id"));
    }
}

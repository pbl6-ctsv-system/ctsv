package pbl6.ctsv.foundation.authz.admin;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Consumer;
import org.springframework.jdbc.core.JdbcTemplate;
import pbl6.ctsv.auth.AuthFailure;
import pbl6.ctsv.auth.AuthIdentityReadPort.VerifiedProfileLink;
import pbl6.ctsv.auth.AuthUserManagementPort.Account;
import pbl6.ctsv.auth.AuthUserManagementPort;
import pbl6.ctsv.foundation.api.FoundationSyncReadPort.VerifiedSourceContext;
import pbl6.ctsv.foundation.authz.AdminProtectionGuard;
import pbl6.ctsv.foundation.authz.AuthzWebAdvice.AuthzException;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminDtos.HasNextPage;
import pbl6.ctsv.foundation.authz.admin.AuthzAdminDtos.HasNextPageResponse;
import pbl6.ctsv.foundation.authz.admin.UserAdminDtos.FilterOption;
import pbl6.ctsv.foundation.authz.admin.UserAdminDtos.FilterQuery;
import pbl6.ctsv.foundation.authz.admin.UserAdminDtos.Page;
import pbl6.ctsv.foundation.authz.admin.UserAdminDtos.Query;

import static pbl6.ctsv.foundation.authz.admin.UserAdminDtos.STATUSES;
import static pbl6.ctsv.foundation.authz.admin.UserAdminDtos.conflict;
import static pbl6.ctsv.foundation.authz.admin.UserAdminDtos.invalid;

/** Foundation owns the profile keys and bindings. Auth alone resolves login names, roles and links. */
final class UserAdminReadModel {
    private final JdbcTemplate db;
    private final AuthUserManagementPort auth;
    private final AuthzAdminSupport support;
    private final AuthzAdminHttp http;

    UserAdminReadModel(JdbcTemplate db, AuthUserManagementPort auth, AuthzAdminSupport support) {
        this.db = db;
        this.auth = auth;
        this.support = support;
        this.http = support.http();
    }

    private interface LinkedProfile {
        String tab();
        Long owner();
        String system();
        boolean present();
        VerifiedProfileLink link();
    }

    private record ProfileSummary(String tab, Long owner, String system, boolean present, VerifiedProfileLink link,
            String code, String name) implements LinkedProfile {}

    private record BoundProfileReference(long owner, VerifiedProfileLink link) {}

    record Profile(String tab, long id, Long owner, String code, String name, String email, Long source, String system,
            String external, boolean present, String state, Long classId, Long facultyId, Long cohortId, Long unitId,
            String className, String facultyName, String cohortName, String unitName) implements LinkedProfile {
        public VerifiedProfileLink link() {
            return new VerifiedProfileLink(system, tab, external);
        }

        boolean student() {
            return "student".equals(tab);
        }
    }

    record Identity(long id, String name, String email, boolean active, boolean deleted, long revision) {}

    record Detail(Account account, Identity identity, List<Profile> profiles, List<UUID> accounts,
            boolean protectedIdentity, String status, Map<String, Object> body, String etag) {}

    record Candidate(Profile profile, Account account, List<String> issues, String status, boolean protectedTarget,
            boolean canCreate, boolean eligible) {}

    private static final String STUDENTS = """
            SELECT p.id,p.nguoi_dung_id,p.mssv code,p.ho_ten,p.dia_chi_email,p.he_thong_nguon_id,h.ma source_code,
                   p.ma_dinh_danh_ben_ngoai,p.dang_hien_dien_nguon,p.thoi_diem_xoa,p.trang_thai_hoc_tap_nguon,
                   p.lop_hien_tai_id,p.khoa_quan_ly_hien_tai_id,p.khoa_hoc_hien_tai_id,
                   l.ten class_name,d.ten faculty_name,k.ma cohort_name
            FROM dbo.sinh_vien p %s
            LEFT JOIN dbo.he_thong_ngoai h ON h.id=p.he_thong_nguon_id
            LEFT JOIN dbo.lop_sinh_hoat l ON l.id=p.lop_hien_tai_id AND l.he_thong_nguon_id=p.he_thong_nguon_id
            LEFT JOIN dbo.don_vi d ON d.id=p.khoa_quan_ly_hien_tai_id AND d.he_thong_nguon_id=p.he_thong_nguon_id
            LEFT JOIN dbo.khoa_hoc k ON k.id=p.khoa_hoc_hien_tai_id AND k.he_thong_nguon_id=p.he_thong_nguon_id
            """;
    private static final String STAFF = """
            SELECT p.id,p.nguoi_dung_id,p.ma_cb code,p.ho_ten,p.dia_chi_email,p.he_thong_nguon_id,h.ma source_code,
                   p.ma_dinh_danh_ben_ngoai,p.dang_hien_dien_nguon,p.huu_tri_nguon,p.het_hieu_luc_nguon,
                   p.ma_bo_phan_nguon,p.don_vi_nguon_id,d.ten unit_name
            FROM dbo.can_bo p %s
            LEFT JOIN dbo.he_thong_ngoai h ON h.id=p.he_thong_nguon_id
            LEFT JOIN dbo.don_vi d ON d.id=p.don_vi_nguon_id AND d.he_thong_nguon_id=p.he_thong_nguon_id
            """;

    HasNextPageResponse<FilterOption> filters(FilterQuery q, long sourceId) {
        String sql = switch (q.kind()) {
        case "classes" -> "SELECT id,ma,ten FROM dbo.lop_sinh_hoat l";
        case "units" -> "SELECT id,ma,ten FROM dbo.don_vi";
        case "cohorts" -> "SELECT id,ma,NULL AS ten FROM dbo.khoa_hoc";
        default -> throw invalid("kind");
        };
        sql += " WHERE he_thong_nguon_id=? AND dang_hien_dien_nguon=1";
        var args = new ArrayList<Object>();
        args.add(sourceId);
        if (q.facultyId() != null) {
            sql += """
                     AND l.khoa_quan_ly_id=? AND EXISTS (
                         SELECT 1 FROM dbo.don_vi d WHERE d.id=l.khoa_quan_ly_id
                         AND d.he_thong_nguon_id=? AND d.dang_hien_dien_nguon=1)
                    """;
            args.add(q.facultyId());
            args.add(sourceId);
        }
        String pattern = http.escapeLikePrefix(q.keyword());
        if (q.id() != null) {
            sql += " AND id=?";
            args.add(q.id());
        } else if (pattern != null) {
            sql += " AND (ma LIKE ? ESCAPE '~'";
            args.add(pattern);
            if (!"cohorts".equals(q.kind())) {
                sql += " OR ten LIKE ? ESCAPE '~'";
                args.add(pattern);
            }
            sql += ")";
        }
        args.add((long) q.page() * q.size());
        args.add(q.size() + 1);
        var rows = db.query(sql + " ORDER BY ma,id OFFSET ? ROWS FETCH NEXT ? ROWS ONLY",
                (r, n) -> new FilterOption(r.getString(1), r.getString(2), r.getString(3)), args.toArray());
        boolean more = rows.size() > q.size();
        if (more) {
            rows.removeLast();
        }
        return new HasNextPageResponse<>(rows, new HasNextPage(q.page(), q.size(), more));
    }

    private static String clean(String value) {
        return value == null ? "" : value.strip();
    }

    static String employment(String retired, String expired, String unit) {
        if ("1".equals(clean(retired)) || "1".equals(clean(expired)) || "990".equals(clean(unit))) {
            return "EXCLUDED";
        }
        if ("0".equals(clean(retired)) && Set.of("", "0").contains(clean(expired))) {
            return "WORKING";
        }
        return "UNKNOWN";
    }

    private static String profileState(boolean student, ResultSet r) throws SQLException {
        return student
                ? ("DANG_HOC".equals(clean(r.getString("trang_thai_hoc_tap_nguon"))) ? "STUDYING" : "UNKNOWN")
                : employment(r.getString("huu_tri_nguon"), r.getString("het_hieu_luc_nguon"),
                        r.getString("ma_bo_phan_nguon"));
    }

    private Profile profile(String tab, ResultSet r) throws SQLException {
        boolean student = tab.equals("student");
        String state = profileState(student, r);
        return new Profile(tab, r.getLong("id"), r.getObject("nguoi_dung_id", Long.class), r.getString("code"),
                r.getString("ho_ten"), r.getString("dia_chi_email"), r.getObject("he_thong_nguon_id", Long.class),
                r.getString("source_code"), r.getString("ma_dinh_danh_ben_ngoai"),
                r.getBoolean("dang_hien_dien_nguon") && (!student || r.getObject("thoi_diem_xoa") == null), state,
                student ? r.getObject("lop_hien_tai_id", Long.class) : null,
                student ? r.getObject("khoa_quan_ly_hien_tai_id", Long.class) : null,
                student ? r.getObject("khoa_hoc_hien_tai_id", Long.class) : null,
                student ? null : r.getObject("don_vi_nguon_id", Long.class), student ? r.getString("class_name") : null,
                student ? r.getString("faculty_name") : null, student ? r.getString("cohort_name") : null,
                student ? null : r.getString("unit_name"));
    }

    private List<Profile> profiles(String tab, boolean lock, String where, Object... args) {
        String sql = ("student".equals(tab) ? STUDENTS : STAFF).formatted(lock ? "WITH (UPDLOCK,HOLDLOCK)" : "");
        return db.query(sql + where, (r, n) -> profile(tab, r), args);
    }

    Profile find(String tab, long id, boolean lock) {
        var rows = profiles(tab, lock, " WHERE p.id=?", id);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    private static final String BINDINGS = """
            SELECT b.ma_chu_the_dang_nhap subject,u.id,u.ho_ten,u.dia_chi_email,u.dang_hoat_dong,u.thoi_diem_xoa,u.authz_version
            FROM dbo.dinh_danh_dang_nhap b JOIN dbo.nguoi_dung u ON u.id=b.nguoi_dung_id
            WHERE b.ma_nha_cung_cap=? AND b.ma_nha_cung_cap COLLATE Latin1_General_100_BIN2=? AND b.thoi_diem_xac_minh IS NOT NULL
            """;

    private static Identity identity(ResultSet r) throws SQLException {
        return new Identity(r.getLong("id"), r.getString("ho_ten"), r.getString("dia_chi_email"),
                r.getBoolean("dang_hoat_dong"), r.getObject("thoi_diem_xoa") != null, r.getLong("authz_version"));
    }

    Identity owner(UUID account) {
        String subject = account.toString();
        var rows = db.query(BINDINGS + " AND b.ma_chu_the_dang_nhap=? AND b.ma_chu_the_dang_nhap COLLATE Latin1_General_100_BIN2=?",
                (r, n) -> identity(r), support.trustedIssuer(), support.trustedIssuer(), subject, subject);
        if (rows.size() > 1) {
            throw conflict();
        }
        return rows.isEmpty() ? null : rows.getFirst();
    }

    // A single unresolvable or protected sibling hides just this identity's receipts.
    Set<UUID> visibleReceiptAccounts(Set<UUID> accounts) {
        if (accounts.isEmpty()) {
            return Set.of();
        }
        Map<UUID, List<UUID>> siblings = new HashMap<>();
        var malformed = new HashSet<UUID>();
        var all = new HashSet<UUID>();
        String accountsJson = http.toCanonicalJson(accounts);
        db.query("""
                SELECT t.ma_chu_the_dang_nhap,b.ma_chu_the_dang_nhap
                FROM dbo.dinh_danh_dang_nhap t
                JOIN dbo.nguoi_dung u ON u.id=t.nguoi_dung_id AND u.thoi_diem_xoa IS NULL
                JOIN dbo.dinh_danh_dang_nhap b ON b.nguoi_dung_id=u.id
                WHERE t.ma_nha_cung_cap=? AND t.ma_nha_cung_cap COLLATE Latin1_General_100_BIN2=?
                  AND b.ma_nha_cung_cap=? AND b.ma_nha_cung_cap COLLATE Latin1_General_100_BIN2=?
                  AND t.thoi_diem_xac_minh IS NOT NULL AND b.thoi_diem_xac_minh IS NOT NULL
                  AND t.ma_chu_the_dang_nhap IN (SELECT value FROM OPENJSON(?))
                  AND t.ma_chu_the_dang_nhap COLLATE Latin1_General_100_BIN2 IN (SELECT value FROM OPENJSON(?))
                """, rs -> {
            String key = rs.getString(1);
            UUID target = UUID.fromString(key.stripTrailing());
            String subject = rs.getString(2);
            UUID sibling = AdminProtectionGuard.parseCanonicalUuidOrNull(subject);
            if (!key.equals(target.toString()) || sibling == null) {
                malformed.add(target);
                return;
            }
            siblings.computeIfAbsent(target, ignored -> new ArrayList<>()).add(sibling);
            all.add(sibling);
        }, support.trustedIssuer(), support.trustedIssuer(), support.trustedIssuer(), support.trustedIssuer(),
                accountsJson, accountsJson);
        var ordinary = auth.ordinaryAccountIds(all);
        var visible = new HashSet<UUID>();
        siblings.forEach((id, ids) -> {
            if (!malformed.contains(id) && ids.contains(id) && ordinary.containsAll(ids)) {
                visible.add(id);
            }
        });
        return visible;
    }

    private List<Profile> linkedProfiles(Account account, Identity owner) {
        var result = new ArrayList<Profile>();
        for (var tab : List.of("staff", "student")) {
            var clauses = new ArrayList<String>();
            var args = new ArrayList<Object>();
            if (owner != null) {
                clauses.add("p.nguoi_dung_id=?");
                args.add(owner.id());
            }
            for (var link : account.links()) {
                if (!tab.equals(link.profileType()) || !auth.trusts(link.sourceSystem())) {
                    continue;
                }
                clauses.add(
                        "(h.ma=? AND p.ma_dinh_danh_ben_ngoai=? AND h.ma COLLATE Latin1_General_100_BIN2=? AND p.ma_dinh_danh_ben_ngoai COLLATE Latin1_General_100_BIN2=?)");
                args.add(link.sourceSystem());
                args.add(link.sourceId());
                args.add(link.sourceSystem());
                args.add(link.sourceId());
            }
            if (!clauses.isEmpty()) {
                result.addAll(profiles(tab, false, " WHERE " + String.join(" OR ", clauses) + " ORDER BY p.id",
                        args.toArray()));
            }
        }
        return List.copyOf(result);
    }

    private static String status(Account a, Identity identity, boolean incomplete) {
        if (!a.active() || identity != null && (!identity.active() || identity.deleted())) {
            return "LOCKED";
        }
        return !a.ctsvAccess() || identity == null || incomplete ? "INCOMPLETE" : "ACTIVE";
    }

    private static Map<String, Object> basic(Account a, String status) {
        var row = new LinkedHashMap<String, Object>();
        row.put("accountId", a.id().toString());
        row.put("username", a.username());
        row.put("status", status);
        row.put("rootAdmin", a.rootAdmin());
        return row;
    }

    private static List<String> actions(Account a, Identity identity, String status, boolean sharedRoot,
            boolean conflict, long actorId) {
        if (a.rootAdmin()) {
            return List.of();
        }
        boolean self = identity != null && identity.id() == actorId;
        var result = new ArrayList<String>();
        if (!conflict && !sharedRoot && status.equals("INCOMPLETE")) {
            result.add("completeAccount");
        }
        if (identity != null && !identity.deleted() && !sharedRoot) {
            result.add("update");
            if (!self) {
                result.add(identity.active() ? "lockIdentity" : "unlockIdentity");
            }
        }
        if (!self || !a.active()) {
            result.add(a.active() ? "lockAccount" : "unlockAccount");
        }
        result.add("resetPassword");
        return List.copyOf(result);
    }

    private record LinkCheck(String status, boolean conflict, boolean blocked) {}

    private LinkCheck checkLinks(Account a, Identity u, List<? extends LinkedProfile> profiles, boolean singleLogin) {
        var verified = new HashSet<VerifiedProfileLink>();
        boolean incomplete = false;
        boolean unavailable = false;
        var types = new HashSet<String>();
        boolean conflict = u != null && u.deleted();
        for (var p : profiles) {
            boolean verifiedByAuth = auth.trusts(p.system()) && a.links().contains(p.link());
            boolean identityLinked = u != null && Objects.equals(p.owner(), u.id());
            if (verifiedByAuth) {
                if (!types.add(p.tab())) {
                    conflict = true;
                }
                verified.add(p.link());
                if (!identityLinked && !p.present()) {
                    unavailable = true;
                }
            }
            if (verifiedByAuth && !identityLinked) {
                incomplete = true;
            }
            if (!verifiedByAuth && !identityLinked || verifiedByAuth && p.owner() != null && !identityLinked) {
                conflict = true;
            }
            if (!verifiedByAuth && singleLogin) {
                conflict = true;
            }
        }
        conflict |= verified.size() != a.links().size();
        String status = status(a, u, incomplete || conflict);
        return new LinkCheck(status, conflict, conflict || unavailable);
    }

    Detail detail(UUID id, long actorId) {
        var a = auth.find(id);
        if (a == null) {
            throw AuthzAdminHttp.notFound("Không tìm thấy tài khoản.");
        }
        var u = owner(id);
        var ids = u == null ? List.of(id) : support.managementAccounts(u.id());
        var profiles = linkedProfiles(a, ids.size() > 1 ? null : u);
        boolean sharedRoot = a.rootAdmin() || ids.size() > 1 && ids.stream().anyMatch(support.rootAccounts()::contains);
        var check = checkLinks(a, u, profiles, ids.size() == 1);
        String status = check.status();
        var links = new ArrayList<Map<String, Object>>();
        for (var p : profiles) {
            boolean verifiedByAuth = auth.trusts(p.system()) && a.links().contains(p.link());
            boolean identityLinked = u != null && Objects.equals(p.owner(), u.id());
            Map<String, Object> item = new LinkedHashMap<>();
            item.put("profileType", p.tab());
            item.put("profileId", Long.toString(p.id()));
            item.put("code", p.code());
            item.put("sourcePresent", p.present());
            item.put("authVerified", verifiedByAuth);
            item.put("identityLinked", identityLinked);
            links.add(item);
        }
        var body = basic(a, status);
        body.put("allowedActions", actions(a, u, status, sharedRoot, check.blocked(), actorId));
        if (!a.rootAdmin()) {
            body.put("profiles", check.conflict() || sharedRoot ? List.of() : links);
            body.put("authActive", a.active());
            body.put("identityActive", u == null ? null : u.active() && !u.deleted());
            body.put("ctsvAccess", a.ctsvAccess());
            body.put("linkedAccountCount", u == null ? 0 : ids.size());
            body.put("issues", check.conflict() ? List.of("LINK_CONFLICT") : List.of());
            if (u != null && !sharedRoot) {
                body.put("userId", Long.toString(u.id()));
                body.put("fullName", u.name());
                body.put("email", u.email());
            }
        }
        var tag = http.computeStrongEtag("ctsv-account",
                Arrays.asList(a, u, ids, profiles, sharedRoot, body.get("allowedActions")));
        return new Detail(a, u, profiles, ids, sharedRoot, status, body, tag);
    }

    // Build one request-local index for the cross-module join. No query per directory row or picker scan cap.
    private static final class Directory {
        final Map<UUID, Account> accounts = new LinkedHashMap<>();
        final Map<UUID, Identity> owners = new HashMap<>();
        final Map<Long, List<Account>> bindings = new HashMap<>();
        final Map<VerifiedProfileLink, List<Account>> links = new HashMap<>();
        final Set<String> usernames = new HashSet<>();
        final Set<String> emails = new HashSet<>();
        final Set<Long> profiled = new HashSet<>();
        final Set<Long> unresolved = new HashSet<>();
        final Map<VerifiedProfileLink, Long> linked = new HashMap<>();
        final Set<VerifiedProfileLink> available = new HashSet<>();
        final Map<VerifiedProfileLink, Long> pendingProfiles = new HashMap<>();
        final List<BoundProfileReference> boundProfiles = new ArrayList<>();

        boolean canComplete(Account account) {
            var owner = owners.get(account.id());
            var types = new HashSet<String>();
            for (var link : account.links()) {
                if (!types.add(link.profileType())) {
                    return false;
                }
                Long bound = linked.get(link);
                if (bound == null ? !available.contains(link) : owner == null || bound != owner.id()) {
                    return false;
                }
            }
            return true;
        }

        String state(Account a) {
            var owner = owners.get(a.id());
            return status(a, owner, owner == null
                    || a.links().stream().anyMatch(link -> !Objects.equals(linked.get(link), owner.id())));
        }
    }

    private Directory directory(boolean system, Long sourceId) {
        var index = new Directory();
        indexAccounts(index);
        indexBindings(index);
        if (!system) {
            db.query("""
                    SELECT dia_chi_email FROM dbo.nguoi_dung WHERE dia_chi_email IS NOT NULL
                    """, row -> {
                index.emails.add(row.getString(1).trim().toLowerCase(Locale.ROOT));
            });
        }
        indexProfiles(index, sourceId);
        return index;
    }

    private void indexAccounts(Directory index) {
        for (var a : auth.directory()) {
            index.accounts.put(a.id(), a);
            index.usernames.add(a.canonical());
            for (var link : a.links()) {
                index.links.computeIfAbsent(link, ignored -> new ArrayList<>()).add(a);
            }
        }
    }

    private void indexBindings(Directory index) {
        db.query(BINDINGS, r -> {
            // A malformed verified binding must not silently enable identity edits.
            UUID id = AdminProtectionGuard.parseCanonicalUuidOrNull(r.getString("subject"));
            var account = id == null ? null : index.accounts.get(id);
            if (account == null) {
                index.unresolved.add(r.getLong("id"));
                return;
            }
            var identity = identity(r);
            index.owners.put(id, identity);
            index.bindings.computeIfAbsent(identity.id(), ignored -> new ArrayList<>()).add(account);
        }, support.trustedIssuer(), support.trustedIssuer());
    }

    private void indexProfiles(Directory index, Long sourceId) {
        db.query("""
                SELECT 'student',p.nguoi_dung_id,h.ma,p.ma_dinh_danh_ben_ngoai FROM dbo.sinh_vien p
                LEFT JOIN dbo.he_thong_ngoai h ON h.id=p.he_thong_nguon_id WHERE p.nguoi_dung_id IS NOT NULL
                UNION ALL SELECT 'staff',p.nguoi_dung_id,h.ma,p.ma_dinh_danh_ben_ngoai FROM dbo.can_bo p
                LEFT JOIN dbo.he_thong_ngoai h ON h.id=p.he_thong_nguon_id WHERE p.nguoi_dung_id IS NOT NULL
                """, r -> {
            long owner = r.getLong(2);
            var link = new VerifiedProfileLink(r.getString(3), r.getString(1), r.getString(4));
            index.profiled.add(owner);
            index.boundProfiles.add(new BoundProfileReference(owner, link));
            if (auth.trusts(link.sourceSystem())) {
                index.linked.put(link, owner);
            }
        });
        // An account may need both a student and a staff link. Check unbound links together
        // so the list never offers completion for an absent second profile.
        if (sourceId != null && !index.linked.keySet().containsAll(index.links.keySet())) {
            var pending = new HashSet<>(index.links.keySet());
            pending.removeAll(index.linked.keySet());
            db.query("""
                    SELECT p.id,p.profile_type,h.ma,p.source_id,p.external_id,p.present
                    FROM (
                        SELECT id,'student' profile_type,he_thong_nguon_id source_id,
                               ma_dinh_danh_ben_ngoai external_id,
                               IIF(dang_hien_dien_nguon=1 AND thoi_diem_xoa IS NULL,1,0) present
                        FROM dbo.sinh_vien WHERE nguoi_dung_id IS NULL
                        UNION ALL
                        SELECT id,'staff',he_thong_nguon_id,ma_dinh_danh_ben_ngoai,dang_hien_dien_nguon
                        FROM dbo.can_bo WHERE nguoi_dung_id IS NULL
                    ) p
                    JOIN dbo.he_thong_ngoai h ON h.id=p.source_id
                    JOIN OPENJSON(?) WITH (sourceSystem nvarchar(128) '$.sourceSystem',
                                           profileType varchar(16) '$.profileType',
                                           sourceId nvarchar(128) '$.sourceId') requested
                      ON requested.sourceSystem=h.ma AND requested.profileType=p.profile_type
                     AND requested.sourceId=p.external_id
                    """, r -> {
                var link = new VerifiedProfileLink(r.getString(3), r.getString(2), r.getString(5));
                // SQL collation can overmatch case or trailing spaces; claims require the exact typed key.
                if (pending.contains(link)) {
                    index.pendingProfiles.put(link, r.getLong(1));
                    if (auth.trusts(link.sourceSystem()) && r.getLong(4) == sourceId && r.getBoolean(6)) {
                        index.available.add(link);
                    }
                }
            }, http.toCanonicalJson(pending));
        }
    }

    private static boolean starts(String value, String keyword) {
        return keyword == null || value != null && value.regionMatches(true, 0, keyword, 0, keyword.length());
    }

    private List<String> issues(Profile p, VerifiedSourceContext source, Directory index, boolean unclaimed) {
        var issues = new ArrayList<String>();
        if (!p.present()) {
            issues.add("SOURCE_ABSENT");
        }
        if (p.source() == null || p.source() != source.sourceId() || !auth.trusts(p.system())) {
            issues.add("SOURCE_UNTRUSTED");
        }
        if (clean(p.external()).isEmpty() || p.external().contains("@")) {
            issues.add("MISSING_SOURCE_ID");
        }
        if (clean(p.name()).isEmpty()) {
            issues.add("MISSING_NAME");
        }
        if ("UNKNOWN".equals(p.state())) {
            issues.add("STATUS_UNKNOWN");
        }
        if ("EXCLUDED".equals(p.state())) {
            issues.add("STATUS_EXCLUDED");
        }
        if (p.code() == null || p.code().codePoints()
                .allMatch(c -> Character.isWhitespace(c) || Character.isSpaceChar(c) || c == 0x85)) {
            issues.add("MISSING_CODE");
        } else {
            try {
                String canonical = auth.canonical(p.code());
                if (unclaimed && (index == null ? auth.usernameTaken(p.code()) : index.usernames.contains(canonical))) {
                    issues.add("USERNAME_CONFLICT");
                }
            } catch (AuthFailure ex) {
                if (ex.status() != 400) {
                    throw ex;
                }
                issues.add("INVALID_CODE");
            }
        }
        if (unclaimed && !clean(p.email()).isEmpty()) {
            try {
                String mail = http.requireNormalizedEmail(p.email());
                if (index == null ? emailExists(mail) : index.emails.contains(mail)) {
                    issues.add("EMAIL_CONFLICT");
                }
            } catch (AuthzException ex) {
                if (ex.status() != 400) {
                    throw ex;
                }
                issues.add("EMAIL_INVALID");
            }
        }
        return issues;
    }

    boolean emailExists(String email) {
        return AuthzIdentityAdminReadModel.emailExists(db, email, null);
    }

    private static final Set<String> MANUAL_ISSUES = Set.of("EMAIL_CONFLICT", "EMAIL_INVALID", "STATUS_UNKNOWN",
            "STATUS_EXCLUDED");

    List<String> profileIssues(Profile p, VerifiedSourceContext context) {
        return issues(p, context, null, true);
    }

    List<String> creationIssues(Profile p, VerifiedSourceContext context) {
        var failures = profileIssues(p, context);
        if (p.owner() != null || auth.linkTaken(p.link())) {
            failures.add("LINK_CONFLICT");
        }
        return failures;
    }

    static boolean manualAllowed(List<String> issues) {
        return MANUAL_ISSUES.containsAll(issues);
    }

    private record Claim(Account account, List<Account> options, boolean conflict, boolean protectedTarget,
            String status) {
        boolean matches(Query q, String state, String code, String name) {
            if (protectedTarget && (q.classId() != null || q.facultyId() != null || q.cohortId() != null
                    || q.unitId() != null || q.studyStatus() != null || q.employmentStatus() != null)) {
                return false;
            }
            if (q.studyStatus() != null && !q.studyStatus().equals(state)
                    || q.employmentStatus() != null && !q.employmentStatus().equals(state)) {
                return false;
            }
            String keyword = q.keyword();
            if (keyword == null || account != null && !conflict && starts(account.username(), keyword)) {
                return true;
            }
            return !protectedTarget && (starts(code, keyword) || starts(name, keyword)
                    || options.size() > 1 && options.stream().anyMatch(a -> starts(a.username(), keyword)));
        }
    }

    private Claim claim(Long userId, VerifiedProfileLink link, Directory index) {
        var bound = userId == null ? List.<Account>of() : index.bindings.getOrDefault(userId, List.of());
        var verified = index.links.getOrDefault(link, List.of());
        Account account = verified.size() == 1 ? verified.getFirst() : null;
        boolean claimed = !verified.isEmpty() || userId != null;
        boolean conflict = claimed && (account == null || userId != null && !bound.contains(account)
                || !auth.trusts(link.sourceSystem()));
        var owner = account == null ? null : index.owners.get(account.id());
        var options = owner == null || conflict ? bound : index.bindings.getOrDefault(owner.id(), List.of());
        boolean protectedTarget = verified.stream().anyMatch(Account::rootAdmin)
                || conflict && bound.stream().anyMatch(Account::rootAdmin);
        String status = conflict ? "INCOMPLETE" : account == null ? "NO_ACCOUNT" : index.state(account);
        return new Claim(account, options, conflict, protectedTarget, status);
    }

    private Candidate candidate(Profile p, Claim claim, VerifiedSourceContext source, Directory index) {
        boolean unclaimed = "NO_ACCOUNT".equals(claim.status());
        var issues = issues(p, source, index, unclaimed);
        if (claim.conflict()) {
            issues.add("LINK_CONFLICT");
        }
        return new Candidate(p, claim.account(), issues, claim.status(), claim.protectedTarget(),
                unclaimed && manualAllowed(issues), unclaimed && issues.isEmpty());
    }

    private Map<String, Object> profileRow(Candidate candidate, Claim claim, Directory index, long actorId) {
        var p = candidate.profile();
        var account = candidate.account();
        var options = claim.options();
        var status = candidate.status();
        boolean conflict = claim.conflict();
        boolean protectedTarget = candidate.protectedTarget();
        var row = account != null && !conflict ? basic(account, status) : new LinkedHashMap<String, Object>();
        row.put("tab", p.tab());
        row.put("profileId", Long.toString(p.id()));
        row.put("status", status);
        row.put("rootAdmin", protectedTarget);
        row.put("allowedActions", List.of());
        if (!protectedTarget) {
            row.put("code", p.code());
            row.put("fullName", p.name());
            row.put("eligibleForBatch", candidate.eligible());
            row.put("sourcePresent", p.present());
            row.put("issues", candidate.issues());
            if (p.student()) {
                row.put("className", p.className());
                row.put("facultyName", p.facultyName());
                row.put("cohortName", p.cohortName());
                row.put("studyStatus", p.state());
            } else {
                row.put("unitName", p.unitName());
                row.put("employmentStatus", p.state());
            }
            if (candidate.canCreate()) {
                row.put("allowedActions", List.of("create"));
                if (!clean(p.email()).isEmpty()) {
                    row.put("suggestedEmail", p.email());
                }
            }
            if (account != null && !conflict) {
                var identity = index.owners.get(account.id());
                boolean sharedRoot = options.stream().anyMatch(Account::rootAdmin)
                        || identity != null && index.unresolved.contains(identity.id());
                if (identity != null && !sharedRoot) {
                    row.put("userId", Long.toString(identity.id()));
                }
                row.put("allowedActions", actions(account, identity, status, sharedRoot,
                        "INCOMPLETE".equals(status) && !index.canComplete(account), actorId));
            }
            if (options.size() > 1) {
                row.put("accountOptions", options.stream().map(a -> basic(a, index.state(a))).toList());
            }
        }
        return row;
    }

    // IDs are exact SQL filters. State and keyword matching stay in Java to preserve stripping,
    // prefix semantics, alternative logins and redaction of protected profiles.
    private record ProfileFilter(String where, Object[] args) {
        static ProfileFilter of(Query q, Set<Long> selected) {
            var clauses = new ArrayList<String>();
            var args = new ArrayList<Object>();
            if (!selected.isEmpty()) {
                clauses.add("p.id IN (SELECT CONVERT(bigint,value) FROM OPENJSON(?))");
                args.add(selected.toString());
            }
            if (q.classId() != null) {
                clauses.add("p.lop_hien_tai_id=?");
                args.add(q.classId());
            }
            if (q.facultyId() != null) {
                clauses.add("p.khoa_quan_ly_hien_tai_id=?");
                args.add(q.facultyId());
            }
            if (q.cohortId() != null) {
                clauses.add("p.khoa_hoc_hien_tai_id=?");
                args.add(q.cohortId());
            }
            if (q.unitId() != null) {
                clauses.add("p.don_vi_nguon_id=?");
                args.add(q.unitId());
            }
            return new ProfileFilter(clauses.isEmpty() ? "" : " WHERE " + String.join(" AND ", clauses), args.toArray());
        }
    }

    void forEachCandidate(Query q, VerifiedSourceContext source, Set<Long> selected, Consumer<Candidate> result) {
        var index = directory(false, null);
        var filter = ProfileFilter.of(q, selected);
        String sql = ("student".equals(q.tab()) ? STUDENTS : STAFF).formatted("");
        db.query(sql + filter.where() + " ORDER BY p.id", rs -> {
            var p = profile(q.tab(), rs);
            var claim = claim(p.owner(), p.link(), index);
            if (claim.matches(q, p.state(), p.code(), p.name())) {
                result.accept(candidate(p, claim, source, index));
            }
        }, filter.args());
    }

    private void countIndexedClaims(String tab, Directory index, PageCollector page) {
        for (var profile : index.boundProfiles) {
            if (tab.equals(profile.link().profileType())) {
                page.include(claim(profile.owner(), profile.link(), index).status());
            }
        }
        for (var link : index.pendingProfiles.keySet()) {
            if (tab.equals(link.profileType())) {
                page.include(claim(null, link, index).status());
            }
        }
    }

    private void profilePage(Query q, VerifiedSourceContext source, long actorId, PageCollector page) {
        var index = directory(false, source.sourceId());
        var filter = ProfileFilter.of(q, Set.of());
        boolean students = "student".equals(q.tab());
        boolean needState = q.studyStatus() != null || q.employmentStatus() != null;
        boolean reuseIndexedCounts = "NO_ACCOUNT".equals(q.status()) && q.keyword() == null
                && !needState && filter.where().isEmpty();
        String code = students ? "p.mssv" : "p.ma_cb";
        String columns = "SELECT p.id,p.nguoi_dung_id,h.ma,p.ma_dinh_danh_ben_ngoai";
        if (q.keyword() != null) {
            columns += "," + code + " code,p.ho_ten";
        }
        if (needState) {
            columns += students ? ",p.trang_thai_hoc_tap_nguon"
                    : ",p.huu_tri_nguon,p.het_hieu_luc_nguon,p.ma_bo_phan_nguon";
        }
        // Count across the filtered population, retaining only the current page for hydration.
        var selected = new LinkedHashMap<Long, Claim>();
        String population = students ? " FROM dbo.sinh_vien p" : " FROM dbo.can_bo p";
        String from = population + " LEFT JOIN dbo.he_thong_ngoai h ON h.id=p.he_thong_nguon_id";
        String scanWhere = filter.where();
        var scanArgs = new ArrayList<>(Arrays.asList(filter.args()));
        if (q.status() != null && q.keyword() == null && !needState) {
            var pending = new HashSet<Long>();
            index.pendingProfiles.forEach((key, id) -> {
                if (q.tab().equals(key.profileType())) {
                    pending.add(id);
                }
            });
            String exceptions = "p.id IN (SELECT CONVERT(bigint,value) FROM OPENJSON(?))";
            String scopedWhere = filter.where() + (filter.where().isEmpty() ? " WHERE " : " AND ");
            String unclaimedWhere = scopedWhere + "p.nguoi_dung_id IS NULL"
                    + (pending.isEmpty() ? "" : " AND NOT (" + exceptions + ")");
            if (!pending.isEmpty()) {
                scanArgs.add(pending.toString());
            }
            long unclaimed = db.queryForObject("SELECT COUNT_BIG(*)" + population + unclaimedWhere,
                    Long.class, scanArgs.toArray());
            page.counts.put("NO_ACCOUNT", unclaimed);
            scanWhere = scopedWhere + "(p.nguoi_dung_id IS NOT NULL"
                    + (pending.isEmpty() ? "" : " OR " + exceptions) + ")";
            if ("NO_ACCOUNT".equals(q.status())) {
                page.matched = unclaimed;
                if (unclaimed > 0) {
                    var pageArgs = new ArrayList<>(scanArgs);
                    pageArgs.add(page.offset);
                    pageArgs.add(q.size());
                    db.query(columns + from + unclaimedWhere + " ORDER BY " + code
                            + ",p.id OFFSET ? ROWS FETCH NEXT ? ROWS ONLY", rs -> {
                        var link = new VerifiedProfileLink(rs.getString(3), q.tab(), rs.getString(4));
                        selected.put(rs.getLong(1), claim(rs.getObject(2, Long.class), link, index));
                    }, pageArgs.toArray());
                }
            }
        }
        if (reuseIndexedCounts) {
            // This unscoped NO_ACCOUNT page only needs other states' counts, already indexed in this request.
            countIndexedClaims(q.tab(), index, page);
        } else {
            String sql = columns + from + scanWhere + " ORDER BY " + code + ",p.id";
            db.query(sql, rs -> {
                var link = new VerifiedProfileLink(rs.getString(3), q.tab(), rs.getString(4));
                var claim = claim(rs.getObject(2, Long.class), link, index);
                if (claim.matches(q, needState ? profileState(students, rs) : null,
                        q.keyword() == null ? null : rs.getString("code"),
                        q.keyword() == null ? null : rs.getString("ho_ten")) && page.include(claim.status())) {
                    selected.put(rs.getLong(1), claim);
                }
            }, scanArgs.toArray());
        }
        if (selected.isEmpty()) {
            return;
        }
        var details = ProfileFilter.of(q, selected.keySet());
        var rows = profiles(q.tab(), false, details.where() + " ORDER BY " + code + ",p.id", details.args());
        if (rows.size() != selected.size()) {
            throw conflict();
        }
        for (var p : rows) {
            var claim = claim(p.owner(), p.link(), index);
            if (!claim.equals(selected.get(p.id())) || !claim.matches(q, p.state(), p.code(), p.name())) {
                throw conflict();
            }
            page.items.add(profileRow(candidate(p, claim, source, index), claim, index, actorId));
        }
    }

    private void system(Query q, long actorId, Consumer<Map<String, Object>> result) {
        var index = directory(true, null);
        for (var a : index.accounts.values()) {
            var u = index.owners.get(a.id());
            if (!a.links().isEmpty()) {
                continue;
            }
            String type = a.rootAdmin() ? "AUTH_ADMIN" : "STANDARD";
            if (q.accountType() != null && !type.equals(q.accountType())) {
                continue;
            }
            var bound = u == null ? List.<Account>of() : index.bindings.getOrDefault(u.id(), List.of());
            boolean sharedRoot = bound.stream().anyMatch(Account::rootAdmin)
                    || u != null && index.unresolved.contains(u.id());
            boolean independentFilter = "accounts".equals(q.tab());
            if (independentFilter && (a.rootAdmin() || sharedRoot)) {
                continue;
            }
            // An unlinked secondary UUID shared with a protected account has no visible profile row.
            if (u != null && index.profiled.contains(u.id()) && !sharedRoot && (!independentFilter || bound.size() == 1)) {
                continue;
            }
            boolean showName = u != null && !a.rootAdmin() && !sharedRoot;
            if (!starts(a.username(), q.keyword()) && !(showName && starts(u.name(), q.keyword()))) {
                continue;
            }
            var state = index.state(a);
            var row = basic(a, state);
            row.put("tab", q.tab());
            if (independentFilter) {
                row.put("profileTypes", List.of());
            }
            row.put("allowedActions", actions(a, u, state, sharedRoot, false, actorId));
            if (!a.rootAdmin()) {
                row.put("accountType", type);
                row.put("eligibleForBatch", false);
                row.put("issues", List.of());
                if (showName) {
                    row.put("userId", Long.toString(u.id()));
                    row.put("fullName", u.name());
                }
                if (!independentFilter && bound.size() > 1) {
                    row.put("accountOptions", bound.stream().map(b -> basic(b, index.state(b))).toList());
                }
            }
            result.accept(row);
        }
    }

    // Read source codes once per request. Doing the same join per profile doubles the
    // work on the school directory. The exact (source, type, id) key is still authoritative.
    private Map<UUID, List<ProfileSummary>> accountProfiles(Directory index, boolean search) {
        var result = new HashMap<UUID, List<ProfileSummary>>();
        var sources = new HashMap<Long, String>();
        db.query("SELECT id,ma FROM dbo.he_thong_ngoai", r -> {
            sources.put(r.getLong(1), r.getString(2));
        });
        // A linked identity supplies its own name. Profile names and codes are searchable,
        // but only unbound profiles need to supply a display name when there is no keyword.
        db.query("""
                SELECT 'student', p.nguoi_dung_id, p.he_thong_nguon_id, p.ma_dinh_danh_ben_ngoai, %s,
                       IIF(p.dang_hien_dien_nguon=1 AND p.thoi_diem_xoa IS NULL,1,0)
                FROM dbo.sinh_vien p
                WHERE p.nguoi_dung_id IS NOT NULL OR (p.he_thong_nguon_id IS NOT NULL AND p.ma_dinh_danh_ben_ngoai IS NOT NULL)
                UNION ALL
                SELECT 'staff', p.nguoi_dung_id, p.he_thong_nguon_id, p.ma_dinh_danh_ben_ngoai, %s, p.dang_hien_dien_nguon
                FROM dbo.can_bo p
                WHERE p.nguoi_dung_id IS NOT NULL OR (p.he_thong_nguon_id IS NOT NULL AND p.ma_dinh_danh_ben_ngoai IS NOT NULL)
                """.formatted(search ? "p.mssv,p.ho_ten" : "NULL,IIF(p.nguoi_dung_id IS NULL,p.ho_ten,NULL)",
                        search ? "p.ma_cb,p.ho_ten" : "NULL,IIF(p.nguoi_dung_id IS NULL,p.ho_ten,NULL)"), r -> {
            var link = new VerifiedProfileLink(sources.get(r.getObject(3, Long.class)), r.getString(1), r.getString(4));
            var owner = r.getObject(2, Long.class);
            var bound = owner == null ? List.<Account>of() : index.bindings.getOrDefault(owner, List.of());
            var verified = auth.trusts(link.sourceSystem()) ? index.links.getOrDefault(link, List.of()) : List.<Account>of();
            if (verified.isEmpty() && bound.size() != 1) {
                return;
            }
            var p = new ProfileSummary(link.profileType(), owner, link.sourceSystem(), r.getBoolean(7), link,
                    r.getString(5), r.getString(6));
            for (var a : verified) {
                result.computeIfAbsent(a.id(), ignored -> new ArrayList<>()).add(p);
            }
            if (bound.size() == 1 && !verified.contains(bound.getFirst())) {
                result.computeIfAbsent(bound.getFirst().id(), ignored -> new ArrayList<>()).add(p);
            }
        });
        return result;
    }

    private void accounts(Query q, long actorId, PageCollector page) {
        var index = new Directory();
        indexAccounts(index);
        indexBindings(index);
        var byLogin = accountProfiles(index, q.keyword() != null);
        for (var a : index.accounts.values()) {
            var u = index.owners.get(a.id());
            var bound = u == null ? List.<Account>of() : index.bindings.getOrDefault(u.id(), List.of());
            boolean protectedIdentity = a.rootAdmin() || bound.stream().anyMatch(Account::rootAdmin)
                    || u != null && index.unresolved.contains(u.id());
            var profiles = byLogin.getOrDefault(a.id(), List.of());
            var check = checkLinks(a, u, profiles, bound.size() <= 1);
            var visible = protectedIdentity || check.conflict() ? List.<ProfileSummary>of() : profiles;
            if (q.profileType() != null && visible.stream().noneMatch(p -> q.profileType().equals(p.tab()))) {
                continue;
            }
            String name = protectedIdentity ? null : u != null ? u.name()
                    : visible.stream().map(ProfileSummary::name).filter(Objects::nonNull).findFirst().orElse(null);
            if (!starts(a.username(), q.keyword()) && !starts(name, q.keyword()) && visible.stream()
                    .noneMatch(p -> starts(p.code(), q.keyword()) || starts(p.name(), q.keyword()))) {
                continue;
            }
            if (!page.include(check.status())) {
                continue;
            }
            var row = basic(a, check.status());
            row.put("tab", "accounts");
            row.put("allowedActions", actions(a, u, check.status(), protectedIdentity, check.blocked(), actorId));
            if (!a.rootAdmin()) {
                if (name != null) {
                    row.put("fullName", name);
                }
                if (!protectedIdentity) {
                    row.put("profileTypes", visible.stream().map(ProfileSummary::tab).distinct().toList());
                }
                row.put("issues", check.conflict() ? List.of("LINK_CONFLICT") : List.of());
            }
            page.items.add(row);
        }
    }

    private static final class PageCollector implements Consumer<Map<String, Object>> {
        final Map<String, Long> counts = new LinkedHashMap<>();
        final List<Map<String, Object>> items = new ArrayList<>();
        final Query query;
        final long offset;
        long matched;

        PageCollector(Query query) {
            this.query = query;
            this.offset = (long) query.page() * query.size();
            STATUSES.forEach(s -> counts.put(s, 0L));
        }

        boolean include(String state) {
            counts.merge(state, 1L, Long::sum);
            if (query.status() != null && !query.status().equals(state)) {
                return false;
            }
            long position = matched++;
            return position >= offset && position < offset + query.size();
        }

        @Override
        public void accept(Map<String, Object> row) {
            if (include((String) row.get("status"))) {
                items.add(row);
            }
        }

        Page finish() {
            boolean hasNext = matched > offset + query.size();
            return new Page(items, new HasNextPage(query.page(), query.size(), hasNext), counts);
        }
    }

    Page list(Query q, VerifiedSourceContext source, long actorId) {
        var page = new PageCollector(q);
        if ("system".equals(q.tab()) || "system".equals(q.profileType())) {
            system(q, actorId, page);
        } else if ("accounts".equals(q.tab())) {
            accounts(q, actorId, page);
        } else {
            profilePage(q, source, actorId, page);
        }
        return page.finish();
    }
}

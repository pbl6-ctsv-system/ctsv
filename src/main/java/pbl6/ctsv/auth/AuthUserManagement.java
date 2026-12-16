package pbl6.ctsv.auth;

import java.util.ArrayList;
import java.util.Base64;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.auth.AuthIdentityReadPort.VerifiedProfileLink;
import pbl6.ctsv.auth.AuthRepository.Audit;

final class AuthUserManagement implements AuthUserManagementPort {
    private final AuthService auth;
    private final AuthAdministration admin;
    private final AuthRepository db;
    private final Set<String> trusted;

    AuthUserManagement(AuthService auth, AuthAdministration admin, Set<String> trusted) {
        this.auth = auth;
        this.admin = admin;
        this.db = auth.db;
        this.trusted = Set.copyOf(trusted);
    }

    private static final class Prepared implements PreparedPassword {
        private final String hash;

        private Prepared(String hash) {
            this.hash = hash;
        }
    }

    public String username(String input) {
        return AuthCredentials.username(input).display();
    }

    public String canonical(String input) {
        return AuthCredentials.username(input).canonical();
    }

    public boolean trusts(String source) {
        return source != null && trusted.contains(source);
    }

    public void validatePassword(String input) {
        AuthCredentials.validatePassword(input, true);
    }

    public PreparedPassword prepare(String input) {
        return new Prepared(auth.credentials.hash(input));
    }

    private static void requireTx() {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("CTSV account operations require a caller transaction");
        }
    }

    // MaVaiTro is unique. Even a disabled AUTH_ADMIN role protects its accounts. Portal
    // access, in contrast, requires both an active role and an active function.
    private static final String ACCOUNT_COLUMNS = """
            SELECT a.ID, a.TenDangNhap, a.TenDangNhapChuanHoa, a.TrangThai, a.PhienBanToken, a.PhienBan,
                   IIF(a.ID IN (SELECT t.TaiKhoanID FROM dbo.TaiKhoan_VaiTro t WHERE t.VaiTroID=(
                       SELECT ID FROM dbo.VaiTro WHERE MaVaiTro=N'AUTH_ADMIN')),1,0) root_admin,
                   IIF(a.ID IN (SELECT t.TaiKhoanID FROM dbo.TaiKhoan_VaiTro t WHERE t.VaiTroID IN (
                       SELECT r.ID FROM dbo.VaiTro r JOIN dbo.VaiTro_ChucNang rf ON rf.VaiTroID=r.ID
                       JOIN dbo.ChucNang f ON f.ID=rf.ChucNangID
                       WHERE r.TrangThai=1 AND f.TrangThai=1 AND f.MaChucNang=N'ctsv.access')),1,0) access_flag
            FROM dbo.TaiKhoan a
            """;

    private static final Comparator<VerifiedProfileLink> LINK_ORDER = Comparator
            .comparing(VerifiedProfileLink::profileType)
            .thenComparing(VerifiedProfileLink::sourceSystem)
            .thenComparing(VerifiedProfileLink::sourceId);

    public List<Account> directory() {
        return read(null);
    }

    public Account find(UUID id) {
        var rows = read(id);
        return rows.isEmpty() ? null : rows.getFirst();
    }

    public Set<UUID> ordinaryAccountIds(Set<UUID> candidates) {
        requireTx();
        var ids = new ArrayList<>(candidates);
        var ordinary = new HashSet<UUID>();
        for (int start = 0; start < ids.size(); start += 500) {
            var part = ids.subList(start, Math.min(start + 500, ids.size()));
            String marks = String.join(",", Collections.nCopies(part.size(), "?"));
            db.jdbc.query("""
                    SELECT a.ID FROM dbo.TaiKhoan a WHERE NOT EXISTS (
                        SELECT 1 FROM dbo.TaiKhoan_VaiTro t JOIN dbo.VaiTro r ON r.ID=t.VaiTroID
                        WHERE t.TaiKhoanID=a.ID AND r.MaVaiTro=N'AUTH_ADMIN')
                    AND a.ID IN (
                    """ + marks + ")", rs -> {
                ordinary.add(UUID.fromString(rs.getString(1)));
            }, part.stream().map(UUID::toString).toArray());
        }
        return ordinary;
    }

    private List<Account> read(UUID target) {
        requireTx();
        Map<UUID, List<VerifiedProfileLink>> links = new LinkedHashMap<>();
        String filter = target == null ? " ORDER BY a.TenDangNhapChuanHoa, a.ID" : " WHERE a.ID=?";
        Object[] params = target == null ? new Object[0] : new Object[] { target.toString() };
        var rows = db.jdbc.query(ACCOUNT_COLUMNS + filter, (rs, n) -> {
            var id = UUID.fromString(rs.getString("ID"));
            var associated = new ArrayList<VerifiedProfileLink>();
            links.put(id, associated);
            return new Account(id, rs.getString("TenDangNhap"), rs.getString("TenDangNhapChuanHoa"),
                    rs.getBoolean("TrangThai"), rs.getBoolean("access_flag"), rs.getBoolean("root_admin"),
                    rs.getLong("PhienBanToken"), Base64.getEncoder().encodeToString(rs.getBytes("PhienBan")),
                    Collections.unmodifiableList(associated));
        }, params);
        if (!rows.isEmpty()) {
            String linkFilter = target == null ? "" : " AND TaiKhoanID=?";
            db.jdbc.query("""
                    SELECT TaiKhoanID,HeThongNguon,LoaiHoSo,DinhDanhNguon FROM dbo.LienKetHoSo
                    WHERE KetThucLuc IS NULL AND XacMinhLuc IS NOT NULL
                    """ + linkFilter, rs -> {
                var associated = links.get(UUID.fromString(rs.getString(1)));
                if (associated != null) {
                    associated.add(new VerifiedProfileLink(rs.getString(2), rs.getString(3), rs.getString(4)));
                }
            }, params);
            // Only multi-profile accounts need ordering for a stable detail ETag.
            links.values().forEach(associated -> {
                if (associated.size() > 1) {
                    associated.sort(LINK_ORDER);
                }
            });
        }
        return rows;
    }

    public boolean usernameTaken(String input) {
        requireTx();
        return db.byUsername(canonical(input)) != null;
    }

    public boolean linkTaken(VerifiedProfileLink link) {
        requireTx();
        return db.jdbc.queryForObject("""
                SELECT COUNT(*) FROM dbo.LienKetHoSo WHERE KetThucLuc IS NULL
                AND HeThongNguon=? AND LoaiHoSo=? AND DinhDanhNguon=?
                """, Integer.class, link.sourceSystem(), link.profileType(), link.sourceId()) > 0;
    }

    public void create(UUID actor, UUID target, String username, PreparedPassword password, VerifiedProfileLink link,
            UUID correlation) {
        requireTx();
        if (usernameTaken(username)) {
            throw new AuthFailure(409, "USERNAME_CONFLICT");
        }
        var links = link == null ? List.<AuthViews.ProfileLink>of()
                : List.of(new AuthViews.ProfileLink(link.sourceSystem(), link.profileType(), link.sourceId()));
        admin.validateLinks(links);
        var now = auth.now();
        db.create(target, AuthCredentials.username(username), ((Prepared) password).hash, now);
        long event = db.audit(
                new Audit(actor, null, target, "ACCOUNT_CREATED", null, null, null, null, null, null, null), now,
                correlation);
        links.forEach(item -> admin.insertLink(target, item, now, event));
        grantPortalAccess(actor, target, correlation);
    }

    private AuthRepository.Account ordinary(UUID target) {
        requireTx();
        var account = db.account(target, true);
        if (account == null) {
            throw new AuthFailure(404, "NOT_FOUND");
        }
        if (auth.rootAccountsInCurrentTx().contains(target)) {
            throw new AuthFailure(403, "FORBIDDEN");
        }
        return account;
    }

    public void grantPortalAccess(UUID actor, UUID target, UUID correlation) {
        var account = ordinary(target);
        if (!account.active()) {
            throw new AuthFailure(409, "TARGET_ACCOUNT_DISABLED");
        }
        if (db.functions(target).stream().anyMatch(f -> "ctsv.access".equals(f.code()))) {
            return;
        }
        Long role = db.jdbc.queryForObject(
                "SELECT ID FROM dbo.VaiTro WITH (HOLDLOCK) WHERE MaVaiTro=N'CTSV_USER' AND TrangThai=1", Long.class);
        db.jdbc.update("INSERT dbo.TaiKhoan_VaiTro(TaiKhoanID,VaiTroID) VALUES(?,?)", target.toString(), role);
        var now = auth.now();
        long next = auth.revoke(account, actor, "Portal access granted", null, now, correlation);
        db.audit(new Audit(actor, null, target, "ACCOUNT_ROLE_GRANTED", null, role, null, account.version(), next, null,
                null), now, correlation);
    }

    public void setActive(UUID actor, UUID target, boolean active, String reason, UUID correlation) {
        var account = ordinary(target);
        if (!active && actor.equals(target)) {
            throw new AuthFailure(409, "SELF_LOCKOUT_FORBIDDEN");
        }
        if (account.active() == active) {
            throw new AuthFailure(409, "BUSINESS_STATE_CONFLICT");
        }
        admin.changeStatus(account, actor, active, reason, correlation);
    }

    public void reset(UUID actor, UUID target, PreparedPassword password, String reason, UUID correlation) {
        auth.replacePassword(ordinary(target), actor, ((Prepared) password).hash, reason, correlation);
    }
}

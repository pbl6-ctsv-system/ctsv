package pbl6.ctsv.auth;

import java.security.*;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.function.Supplier;
import org.springframework.transaction.*;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;
import static pbl6.ctsv.auth.AuthViews.*;

final class AuthService implements AuthAccess, AuthIdentityReadPort {
    private record Rotation(TokenIssue issued,boolean reused){}
    private final SecureRandom random = new SecureRandom();
    final AuthRepository db;
    final AuthCredentials credentials;
    final Clock clock;
    private final AuthJwt jwt;
    private final AuthLoginLimiter limiter;
    private final Set<String> trustedSources;
    private final TransactionTemplate tx;

    AuthService(AuthRepository db,AuthCredentials credentials,Clock clock,AuthJwt jwt,AuthLoginLimiter limiter,PlatformTransactionManager manager) {
        this(db, credentials, clock, jwt, limiter, Set.of(), manager);
    }

    AuthService(AuthRepository db,AuthCredentials credentials,Clock clock,AuthJwt jwt,AuthLoginLimiter limiter,Set<String> trustedSources,PlatformTransactionManager manager) {
        this.db=db;
        this.credentials=credentials;
        this.clock=clock;
        this.jwt=jwt;
        this.limiter=limiter;
        this.trustedSources=trustedSources==null?Set.of():Set.copyOf(trustedSources);
        this.tx=new TransactionTemplate(manager);
        tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        tx.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    <T> T transaction(Supplier<T> work){return tx.execute(s->work.get());}
    Instant now(){return clock.instant().truncatedTo(ChronoUnit.MICROS);}

    TokenIssue login(String username,String password,String ip) {
        var login=AuthCredentials.username(username);
        AuthCredentials.validatePassword(password,false);
        limiter.check(login.canonical(),ip,clock.instant());
        var candidate=db.byUsername(login.canonical());
        boolean matches=credentials.matches(password,candidate==null?null:candidate.hash());
        if(!matches || !candidate.active()) throw loginFailed();
        return transaction(()->{
            var locked=db.account(candidate.id(),true);
            if(locked==null || !locked.active() || locked.version()!=candidate.version() || !locked.hash().equals(candidate.hash()))
                throw loginFailed();
            var now=now();
            return issue(locked,now,now.plus(7,ChronoUnit.DAYS),"LOGIN_SUCCEEDED");
        });
    }

    void changePassword(Principal actor, String currentPassword, String newPassword) {
        var candidate = actor(actor, null, false);
        AuthCredentials.validatePassword(newPassword, true);
        try {
            AuthCredentials.validatePassword(currentPassword, false);
        } catch (AuthFailure invalid) {
            throw new AuthFailure(400, "CURRENT_PASSWORD_INVALID");
        }
        if (!credentials.matches(currentPassword, candidate.hash())) {
            throw new AuthFailure(400, "CURRENT_PASSWORD_INVALID");
        }
        String hash = credentials.hash(newPassword);
        transaction(() -> {
            var locked = db.account(actor.accountId(), true);
            if (locked == null || !locked.active() || locked.version() != candidate.version()
                    || !Arrays.equals(locked.rowVersion(), candidate.rowVersion())) {
                throw new AuthFailure(409, "VERSION_CONFLICT");
            }
            replacePassword(locked, actor.accountId(), hash, "Self password change", UUID.randomUUID());
            return null;
        });
    }

    void replacePassword(AuthRepository.Account account, UUID actorId, String hash, String reason, UUID correlation) {
        Instant now = now();
        long next = Math.addExact(account.version(), 1);
        AuthRepository.cas(db.jdbc.update("""
                UPDATE dbo.TaiKhoan SET MatKhauHash=?,PhienBanToken=?,ThoiDiemCapNhat=? WHERE ID=? AND PhienBan=?
                """, hash, next, AuthRepository.time(now), account.id().toString(), account.rowVersion()));
        recordRevocation(account, actorId, "Password reset", null, next, now, correlation);
        db.audit(new AuthRepository.Audit(actorId, null, account.id(), "PASSWORD_RESET", reason,
                null, null, account.version(), next, null, null), now, correlation);
    }

    TokenIssue refresh(String cookie){
        byte[] hash=hashCookie(cookie);
        UUID owner=hash==null?null:db.tokenOwner(hash);
        if(owner==null) throw invalidRefresh();
        var result=transaction(()->{
            var account=db.account(owner,true);
            var token=db.refresh(hash);
            Instant now=now();
            if(!validToken(account,token,now)) throw invalidRefresh();
            if(token.used()){
                revoke(account,null,"Refresh token reuse",token.id(),now,UUID.randomUUID());
                return new Rotation(null,true);
            }
            db.consume(token.id(),now);
            return new Rotation(issue(account,now,token.expiry(),"REFRESH_ROTATED"),false);
        });
        if(result.reused()) throw new AuthFailure(401,"REFRESH_REUSED");
        return result.issued();
    }

    boolean logout(String cookie){
        byte[] hash=hashCookie(cookie);
        UUID owner=hash==null?null:db.tokenOwner(hash);
        if(owner==null) return false;
        return transaction(()->{
            var account=db.account(owner,true);
            var token=db.refresh(hash);
            Instant now=now();
            if(!validToken(account,token,now)) return false;
            revoke(account,null,"Cookie logout",token.id(),now,UUID.randomUUID());
            return true;
        });
    }

    private boolean validToken(AuthRepository.Account account,AuthRepository.Refresh token,Instant now){
        return account!=null && account.active() && token!=null && token.account().equals(account.id())
            && token.version()==account.version() && !token.revoked() && now.isBefore(token.expiry());
    }

    private TokenIssue issue(AuthRepository.Account account,Instant now,Instant deadline,String action){
        byte[] secret=new byte[32];
        random.nextBytes(secret);
        String cookie=Base64.getUrlEncoder().withoutPadding().encodeToString(secret);
        byte[] hash=sha256(secret);
        Arrays.fill(secret,(byte)0);
        UUID token=UUID.randomUUID();
        db.insertRefresh(token,account,hash,now,deadline);
        db.audit(new AuthRepository.Audit(null,"auth",account.id(),action,null,null,token,null,null,null,null),now,UUID.randomUUID());
        return new TokenIssue(new TokenResponse(jwt.issue(account.id(),account.version(),now),"Bearer",900,deadline,account.id()),cookie);
    }

    long revoke(AuthRepository.Account account,UUID actor,String reason,UUID token,Instant now,UUID correlation){
        long version=db.bump(account,now);
        recordRevocation(account,actor,reason,token,version,now,correlation);
        return version;
    }

    void recordRevocation(AuthRepository.Account account,UUID actor,String reason,UUID token,long version,Instant now,UUID correlation){
        db.revoke(account.id(),now);
        db.audit(new AuthRepository.Audit(actor,actor==null?"auth":null,account.id(),"TOKENS_REVOKED",reason,null,token,
            account.version(),version,null,null),now,correlation);
    }

    @Override public Principal verifyAccessToken(String token){return jwt.verify(token);}

    AuthRepository.Account actor(Principal principal,String capability,boolean lock){
        var account=db.account(principal.accountId(),lock);
        if(account==null || !account.active() || account.version()!=principal.tokenVersion())
            throw new AuthFailure(401,"TOKEN_REVOKED");
        if(capability!=null && db.functions(account.id()).stream().noneMatch(f->f.code().equals(capability)))
            throw new AuthFailure(403,"FORBIDDEN");
        return account;
    }

    AccountSelf self(Principal principal){
        return transaction(()->{
            var a=actor(principal,null,true);
            return new AccountSelf(a.id(),a.username(),true,db.roles(a.id()),db.functions(a.id()));
        });
    }

    State state(UUID id){
        return transaction(()->{
            var a=db.account(id,true);
            if(a==null) throw new AuthFailure(404,"NOT_FOUND");
            return new State(id,a.active(),Long.toString(a.version()),a.active()&&db.functions(id).stream().anyMatch(f->f.code().equals("ctsv.access")));
        });
    }

    @Override public State requireCtsvAccess(Principal principal,UUID mappedAccountId){
        return requireAccountAccess(principal,mappedAccountId,true);
    }

    @Override public String accountLabel(Principal principal){
        return transaction(()->{var account=db.account(principal.accountId(),false);return account==null?principal.accountId().toString():account.username();});
    }

    @Override public State requireAcceptedWorkAccess(Principal accepted,UUID mappedAccountId){
        return requireAccountAccess(accepted,mappedAccountId,false);
    }

    @Override
    public Set<UUID> rootAccountsInCurrentTx() {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("Root account lookup requires an active transaction");
        }
        return Set.copyOf(db.jdbc.query("""
                SELECT v.TaiKhoanID FROM dbo.TaiKhoan_VaiTro v JOIN dbo.VaiTro r ON r.ID=v.VaiTroID
                WHERE r.MaVaiTro=N'AUTH_ADMIN'
                """, (rs, n) -> UUID.fromString(rs.getString(1))));
    }

    @Override
    public Optional<AccountAuthState> findAccountStateInCurrentTx(UUID accountId, boolean lock) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("AuthIdentityReadPort requires an active transaction");
        }
        if (accountId == null) {
            return Optional.empty();
        }
        var account = db.account(accountId, lock);
        if (account == null) {
            return Optional.empty();
        }
        var functions = account.active()
                ? db.functions(accountId).stream().map(AuthViews.Function::code).toList()
                : List.<String>of();
        boolean ctsvAccess = account.active() && functions.contains("ctsv.access");
        return Optional.of(new AccountAuthState(
                account.id(), account.username(), account.active(), account.version(), ctsvAccess, functions));
    }

    @Override
    public Map<UUID, AccountAuthState> lockAndReadAccountsInCurrentTx(Collection<UUID> accountIds) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("AuthIdentityReadPort requires an active transaction");
        }
        if (accountIds == null || accountIds.isEmpty()) {
            return Map.of();
        }
        var sorted = accountIds.stream().filter(Objects::nonNull).distinct().sorted(UUID::compareTo).toList();
        var states = new LinkedHashMap<UUID, AccountAuthState>(sorted.size());
        for (var id : sorted) {
            findAccountStateInCurrentTx(id, true).ifPresent(state -> states.put(id, state));
        }
        return Map.copyOf(states);
    }

    @Override
    public List<VerifiedProfileLink> findVerifiedProfileLinksInCurrentTx(UUID accountId) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("AuthIdentityReadPort requires an active transaction");
        }
        if (accountId == null || trustedSources.isEmpty()) {
            return List.of();
        }
        var links = db.jdbc.query(
                """
                SELECT HeThongNguon, LoaiHoSo, DinhDanhNguon
                FROM dbo.LienKetHoSo
                WHERE TaiKhoanID = ? AND KetThucLuc IS NULL AND XacMinhLuc IS NOT NULL
                ORDER BY HeThongNguon, LoaiHoSo, DinhDanhNguon
                """,
                (r, n) -> new VerifiedProfileLink(r.getString(1), r.getString(2), r.getString(3)),
                accountId.toString());
        return links.stream().filter(link -> trustedSources.contains(link.sourceSystem())).toList();
    }

    @Override
    public List<AccountActivationSummary> searchAccountsForActivationInCurrentTx(
            String keywordPrefix, int offset, int limit) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("AuthIdentityReadPort requires an active transaction");
        }
        if (offset < 0 || limit <= 0) {
            return List.of();
        }
        String trimmed = keywordPrefix == null ? null : keywordPrefix.trim();
        String pattern = (trimmed == null || trimmed.isEmpty())
                ? null
                : AuthRepository.escapeLikeLiteral(trimmed.toLowerCase(Locale.ROOT)) + "%";
        var accounts = db.jdbc.query(
                """
                SELECT a.ID,
                       a.TenDangNhap,
                       a.TrangThai,
                       CASE WHEN a.TrangThai = 1 AND EXISTS (
                           SELECT 1
                           FROM dbo.TaiKhoan_VaiTro tv
                           JOIN dbo.VaiTro r ON r.ID = tv.VaiTroID AND r.TrangThai = 1
                           JOIN dbo.VaiTro_ChucNang rf ON rf.VaiTroID = r.ID
                           JOIN dbo.ChucNang f ON f.ID = rf.ChucNangID AND f.TrangThai = 1
                           WHERE tv.TaiKhoanID = a.ID AND f.MaChucNang = N'ctsv.access'
                       ) THEN 1 ELSE 0 END AS ctsv_access
                FROM dbo.TaiKhoan a
                WHERE (? IS NULL OR a.TenDangNhapChuanHoa LIKE ? ESCAPE '~')
                ORDER BY a.TenDangNhapChuanHoa, a.ID
                OFFSET ? ROWS FETCH NEXT ? ROWS ONLY
                """,
                (r, n) -> new AccountRow(
                        UUID.fromString(r.getString(1)),
                        r.getString(2),
                        r.getBoolean(3),
                        r.getInt(4) == 1),
                pattern,
                pattern,
                offset,
                limit);
        if (accounts.isEmpty()) {
            return List.of();
        }
        var linksByAccount = batchReadVerifiedProfileLinks(accounts.stream().map(AccountRow::id).toList());
        var result = new ArrayList<AccountActivationSummary>(accounts.size());
        for (var account : accounts) {
            result.add(new AccountActivationSummary(
                    account.id(),
                    account.username(),
                    account.active(),
                    account.ctsvAccess(),
                    linksByAccount.getOrDefault(account.id(), List.of())));
        }
        return List.copyOf(result);
    }

    private Map<UUID, List<VerifiedProfileLink>> batchReadVerifiedProfileLinks(List<UUID> accountIds) {
        if (accountIds.isEmpty() || trustedSources.isEmpty()) {
            return Map.of();
        }
        String placeholders = String.join(",", Collections.nCopies(accountIds.size(), "?"));
        var args = accountIds.stream().map(UUID::toString).toArray();
        var grouped = new LinkedHashMap<UUID, List<VerifiedProfileLink>>();
        db.jdbc.query(
                "SELECT TaiKhoanID, HeThongNguon, LoaiHoSo, DinhDanhNguon FROM dbo.LienKetHoSo "
                        + "WHERE TaiKhoanID IN (" + placeholders + ") "
                        + "AND KetThucLuc IS NULL AND XacMinhLuc IS NOT NULL "
                        + "ORDER BY TaiKhoanID, HeThongNguon, LoaiHoSo, DinhDanhNguon",
                rs -> {
                    String sourceSystem = rs.getString(2);
                    if (trustedSources.contains(sourceSystem)) {
                        UUID accId = UUID.fromString(rs.getString(1));
                        grouped.computeIfAbsent(accId, ignored -> new ArrayList<>())
                                .add(new VerifiedProfileLink(sourceSystem, rs.getString(3), rs.getString(4)));
                    }
                },
                args);
        return grouped;
    }

    private record AccountRow(UUID id, String username, boolean active, boolean ctsvAccess) {}

    private State requireAccountAccess(Principal principal,UUID mappedAccountId,boolean requireSessionVersion){
        if(!principal.accountId().equals(mappedAccountId)) throw AuthFailure.unavailable();
        try {
            State state=state(mappedAccountId);
            if(!state.active() || requireSessionVersion&&!state.tokenVersion().equals(Long.toString(principal.tokenVersion())))
                throw new AuthFailure(401,"TOKEN_REVOKED");
            if(!state.ctsvAccess()) throw new AuthFailure(403,"FORBIDDEN");
            return state;
        } catch (AuthFailure e){
            if(e.status==404) throw new AuthFailure(401,"TOKEN_REVOKED");
            throw e;
        } catch(org.springframework.dao.DataAccessException | TransactionException e){throw AuthFailure.unavailable();}
    }

    private static byte[] hashCookie(String raw){
        if(raw==null || !raw.matches("[A-Za-z0-9_-]{43}")) return null;
        try {
            byte[] bytes=Base64.getUrlDecoder().decode(raw);
            if(!raw.equals(Base64.getUrlEncoder().withoutPadding().encodeToString(bytes))) return null;
            return sha256(bytes);
        } catch(IllegalArgumentException e){return null;}
    }
    private static byte[] sha256(byte[] bytes){
        try{return MessageDigest.getInstance("SHA-256").digest(bytes);}
        catch(NoSuchAlgorithmException e){throw new IllegalStateException(e);}
    }
    private static AuthFailure loginFailed(){return new AuthFailure(401,"AUTHENTICATION_FAILED");}
    private static AuthFailure invalidRefresh(){return new AuthFailure(401,"REFRESH_INVALID");}
}

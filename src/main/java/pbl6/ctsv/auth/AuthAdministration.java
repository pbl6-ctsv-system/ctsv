package pbl6.ctsv.auth;

import com.fasterxml.jackson.databind.ObjectMapper;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.*;
import java.util.function.Consumer;
import java.util.function.Supplier;
import org.springframework.dao.DataIntegrityViolationException;
import static pbl6.ctsv.auth.AuthViews.*;
import static pbl6.ctsv.auth.AuthRepository.*;

final class AuthAdministration implements AuthDirectoryAccess {
    private static final String MANAGE="auth.accounts.manage";
    private static final String ADMIN_GUARD_APPLOCK="ctsv:authz:admin-ctsv-guard";
    private final AuthService auth;
    private final AuthRepository db;
    private final Set<String> trustedSources;
    private final ObjectMapper json;
    private final Supplier<AuthAdminGuardHook> guardHookSupplier;
    AuthAdministration(AuthService auth, Set<String> trustedSources,ObjectMapper json){
        this(auth,trustedSources,json,()->null);
    }
    AuthAdministration(AuthService auth, Set<String> trustedSources,ObjectMapper json,Supplier<AuthAdminGuardHook> guardHookSupplier){
        this.auth=auth;
        this.db=auth.db;
        this.trustedSources=Set.copyOf(trustedSources);
        this.json=json;
        this.guardHookSupplier=guardHookSupplier==null?()->null:guardHookSupplier;
    }

    boolean bootstrap(String username,String password){
        return bootstrap(username,password,null);
    }

    boolean bootstrap(String username,String password,Consumer<UUID> onCreated){
        var login=AuthCredentials.username(username);
        String hash=auth.credentials.hash(password);
        return auth.transaction(()->{
            if(onCreated!=null) acquireAdminGuardLock();
            // SQL Server starts the JDBC transaction on the first table read.
            long role=db.jdbc.queryForObject("SELECT ID FROM dbo.VaiTro WHERE MaVaiTro=N'AUTH_ADMIN' AND TrangThai=1",Long.class);
            Integer result=db.jdbc.queryForObject("""
                SET NOCOUNT ON;
                DECLARE @result int;
                EXEC @result=sys.sp_getapplock @Resource=?,@LockMode='Exclusive',@LockOwner='Transaction',@LockTimeout=5000;
                SELECT @result;
                """,Integer.class,"ctsv.auth.bootstrap");
            if(result==null || result<0) throw AuthFailure.unavailable();
            if(db.jdbc.queryForObject("SELECT COUNT(*) FROM dbo.NhatKyAuth WHERE HanhDong='BOOTSTRAP_ADMIN'",Integer.class)>0) return false;
            if(db.jdbc.queryForObject("SELECT COUNT(*) FROM dbo.TaiKhoan_VaiTro WHERE VaiTroID=?",Integer.class,role)>0) return false;
            if(db.byUsername(login.canonical())!=null) throw new AuthFailure(409,"USERNAME_CONFLICT");
            UUID id=UUID.randomUUID();
            Instant now=auth.now();
            db.create(id,login,hash,now);
            db.jdbc.update("INSERT dbo.TaiKhoan_VaiTro(TaiKhoanID,VaiTroID) VALUES(?,?)",id.toString(),role);
            db.audit(new Audit(null,"bootstrap",id,"BOOTSTRAP_ADMIN",null,role,null,null,null,null,null),now,UUID.randomUUID());
            if(onCreated!=null) onCreated.accept(id);
            return true;
        });
    }

    AccountResult create(AuthAccess.Principal actor,String username,String password,List<ProfileLink> links){
        var login=AuthCredentials.username(username);
        validateLinks(links);
        auth.transaction(()->auth.actor(actor,MANAGE,true));
        String hash=auth.credentials.hash(password);
        return auth.transaction(()->{
            auth.actor(actor,MANAGE,true);
            if(db.byUsername(login.canonical())!=null) throw conflict("USERNAME_CONFLICT");
            UUID id=UUID.randomUUID();
            Instant now=auth.now();
            try{db.create(id,login,hash,now);}
            catch(DataIntegrityViolationException e){if(duplicate(e))throw conflict("USERNAME_CONFLICT");throw e;}
            long audit=db.audit(new Audit(actor.accountId(),null,id,"ACCOUNT_CREATED",null,null,null,null,null,null,null),now,UUID.randomUUID());
            links.forEach(link->insertLink(id,link,now,audit));
            return result(db.account(id,false));
        });
    }

    AccountResult read(AuthAccess.Principal actor,UUID target){
        return auth.transaction(()->result(lockForAdmin(actor,target)));
    }
    AccountPage search(AuthAccess.Principal actor, String q, Boolean active, Long roleId, int page, int size) {
        return auth.transaction(() -> {
            auth.actor(actor, MANAGE, true);
            boolean readRoles = db.functions(actor.accountId()).stream().anyMatch(f -> "auth.rbac.read".equals(f.code()));
            if (roleId != null && !readRoles) throw new AuthFailure(403, "FORBIDDEN");
            return db.search(q, active, roleId, readRoles, page, size);
        });
    }
    @Override public Set<String> profileSources(AuthAccess.Principal actor){
        return auth.transaction(()->{auth.actor(actor,MANAGE,true);return trustedSources;});
    }

    AccountResult updateLinks(AuthAccess.Principal actor,UUID target,String etag,List<ProfileLink> links){
        validateLinks(links);
        return mutate(actor,target,etag,a->{
            var old=new HashSet<>(links(target));
            var next=new HashSet<>(links);
            if(old.equals(next)) return;
            Instant now=auth.now();
            UUID correlation=UUID.randomUUID();
            long audit=db.audit(new Audit(actor.accountId(),null,target,"ACCOUNT_LINKS_CHANGED","Admin-verified profile link update",
                null,null,a.version(),Math.addExact(a.version(),1),null,null),now,correlation);
            for(var link:old) if(!next.contains(link)) db.jdbc.update("""
                UPDATE dbo.LienKetHoSo SET KetThucLuc=?,NhatKyKetThucID=? WHERE TaiKhoanID=? AND KetThucLuc IS NULL
                    AND HeThongNguon=? AND LoaiHoSo=? AND DinhDanhNguon=?
                """,time(now),audit,target.toString(),link.sourceSystem(),link.profileType(),link.sourceId());
            for(var link:links) if(!old.contains(link)) insertLink(target,link,now,audit);
            auth.revoke(a,actor.accountId(),"Profile links changed",null,now,correlation);
        });
    }

    RbacView rbac(AuthAccess.Principal actor,UUID target){
        return auth.transaction(()->{
            auth.actor(actor,"auth.rbac.read",true);
            if(target!=null && db.account(target,false)==null) throw notFound();
            var roles=db.jdbc.query("SELECT ID,MaVaiTro,TenVaiTro,TrangThai FROM dbo.VaiTro ORDER BY ID",AuthRepository::role);
            var functions=db.jdbc.query("SELECT ID,MaChucNang,TenChucNang,TrangThai FROM dbo.ChucNang ORDER BY ID",AuthRepository::function);
            var edges=db.jdbc.query("SELECT VaiTroID,ChucNangID FROM dbo.VaiTro_ChucNang ORDER BY VaiTroID,ChucNangID",
                (r,n)->new RoleFunction(r.getString(1),r.getString(2)));
            List<AccountRole> assigned=target==null?List.of():db.jdbc.query(
                "SELECT VaiTroID FROM dbo.TaiKhoan_VaiTro WHERE TaiKhoanID=? ORDER BY VaiTroID",
                (r,n)->new AccountRole(target,r.getString(1)),target.toString());
            return new RbacView(roles,functions,edges,assigned);
        });
    }

    AccountResult role(AuthAccess.Principal actor,UUID target,long role,String etag,boolean grant){
        return mutate(actor,target,etag,!grant,a->{
            if(grant && db.jdbc.queryForObject("SELECT COUNT(*) FROM dbo.VaiTro WITH(HOLDLOCK) WHERE ID=? AND TrangThai=1",Integer.class,role)==0)
                throw conflict("ROLE_UNAVAILABLE");
            int exists=db.jdbc.queryForObject("SELECT COUNT(*) FROM dbo.TaiKhoan_VaiTro WHERE TaiKhoanID=? AND VaiTroID=?",
                Integer.class,target.toString(),role);
            if(grant==(exists!=0)) return;
            boolean revokingAuthAdmin=!grant && isAuthAdminRole(role);
            if(revokingAuthAdmin && actor.accountId().equals(target)) throw conflict("SELF_LOCKOUT_FORBIDDEN");
            var beforeFoundation=!grant?captureFoundationAdminBefore():null;
            if(grant) db.jdbc.update("INSERT dbo.TaiKhoan_VaiTro(TaiKhoanID,VaiTroID) VALUES(?,?)",target.toString(),role);
            else db.jdbc.update("DELETE dbo.TaiKhoan_VaiTro WHERE TaiKhoanID=? AND VaiTroID=?",target.toString(),role);
            if(revokingAuthAdmin && countActiveAuthAdmins()<1) throw conflict("LAST_ADMIN_PROTECTED");
            Instant now=auth.now();
            UUID correlation=UUID.randomUUID();
            long next=auth.revoke(a,actor.accountId(),"General role changed",null,now,correlation);
            db.audit(new Audit(actor.accountId(),null,target,grant?"ACCOUNT_ROLE_GRANTED":"ACCOUNT_ROLE_REVOKED",
                null,role,null,a.version(),next,null,null),now,correlation);
            if(!grant) verifyFoundationAdminInvariant(actor.accountId(),target,beforeFoundation);
        });
    }

    AccountResult status(AuthAccess.Principal actor,UUID target,String etag,boolean active,String reason){
        return mutate(actor,target,etag,!active,a->{
            if(a.active()==active) return;
            if(!active && actor.accountId().equals(target)) throw conflict("SELF_LOCKOUT_FORBIDDEN");
            boolean targetWasActiveAuthAdmin=!active && hasActiveAuthAdminRole(target);
            var beforeFoundation=!active?captureFoundationAdminBefore():null;
            changeStatus(a,actor.accountId(),active,reason,UUID.randomUUID());
            if(targetWasActiveAuthAdmin && countActiveAuthAdmins()<1) throw conflict("LAST_ADMIN_PROTECTED");
            if(!active) verifyFoundationAdminInvariant(actor.accountId(),target,beforeFoundation);
        });
    }

    void changeStatus(Account account, UUID actor, boolean active, String reason, UUID correlation) {
        Instant now = auth.now();
        long next = active ? account.version() : Math.addExact(account.version(), 1);
        cas(db.jdbc.update("""
                UPDATE dbo.TaiKhoan SET TrangThai=?,PhienBanToken=?,ThoiDiemCapNhat=? WHERE ID=? AND PhienBan=?
                """, active, next, time(now), account.id().toString(), account.rowVersion()));
        if (!active) {
            auth.recordRevocation(account, actor, "Account locked", null, next, now, correlation);
        }
        db.audit(new Audit(actor, null, account.id(), "ACCOUNT_STATUS_CHANGED", reason, null, null,
                account.version(), next, account.active(), active), now, correlation);
    }

    AccountResult reset(AuthAccess.Principal actor,UUID target,String etag,String password,String reason){
        auth.transaction(()->auth.actor(actor,MANAGE,true));
        String hash=auth.credentials.hash(password);
        return mutate(actor,target,etag,false,
                a -> auth.replacePassword(a, actor.accountId(), hash, reason, UUID.randomUUID()));
    }

    private AccountResult mutate(AuthAccess.Principal actor,UUID target,String etag,Consumer<Account> operation){
        return mutate(actor,target,etag,false,operation);
    }

    private AccountResult mutate(AuthAccess.Principal actor,UUID target,String etag,boolean guardAdmin,Consumer<Account> operation){
        return auth.transaction(()->{
            if(guardAdmin){
                // Lock-free pre-check rejects unauthenticated/unauthorized/bad-etag callers before contending on global applock.
                auth.actor(actor,MANAGE,false);
                validateEtagSyntax(etag);
                acquireAdminGuardLock();
            }
            var a=lockForAdmin(actor,target);
            validateEtagSyntax(etag);
            if(!result(a).etag().equals(etag)) throw new AuthFailure(412,"VERSION_CONFLICT");
            operation.accept(a);
            return result(db.account(target,false));
        });
    }

    private static void validateEtagSyntax(String etag){
        if(etag==null) throw new AuthFailure(428,"PRECONDITION_REQUIRED");
        if(!etag.matches("\"[A-Za-z0-9_-]+\"")) throw AuthFailure.invalid();
    }

    private void acquireAdminGuardLock(){
        var hook=guardHookSupplier.get();
        if(hook!=null){
            if(!hook.tryAcquireAdminGuardLock()) throw AuthFailure.unavailable();
            return;
        }
        // Materialize the SQL Server physical transaction (@@TRANCOUNT > 0) before acquiring the Transaction applock.
        db.jdbc.query("SELECT TOP(1) ID FROM dbo.VaiTro", (r,n)->r.getLong(1));
        Integer tranCount=db.jdbc.queryForObject("SELECT @@TRANCOUNT",Integer.class);
        if(tranCount==null || tranCount<1) throw AuthFailure.unavailable();
        Integer result=db.jdbc.queryForObject("""
            SET NOCOUNT ON;
            DECLARE @result int;
            EXEC @result=sys.sp_getapplock @Resource=?,@LockMode='Exclusive',@LockOwner='Transaction',@LockTimeout=5000;
            SELECT @result;
            """,Integer.class,ADMIN_GUARD_APPLOCK);
        if(result==null || result<0) throw AuthFailure.unavailable();
    }

    private AuthAdminGuardHook.PreMutationSnapshot captureFoundationAdminBefore(){
        var hook=guardHookSupplier.get();
        return hook==null?null:hook.captureAdminCtsvSnapshotBeforeAuthMutation();
    }

    private void verifyFoundationAdminInvariant(UUID actorAccountId,UUID targetAccountId,AuthAdminGuardHook.PreMutationSnapshot before){
        var hook=guardHookSupplier.get();
        if(hook==null || before==null) return;
        var violation=hook.verifyAdminCtsvAfterAuthMutation(actorAccountId,List.of(targetAccountId),before);
        if(violation.isEmpty()) return;
        throw switch(violation.get()){
            case SELF_LOCKOUT_FORBIDDEN -> conflict("SELF_LOCKOUT_FORBIDDEN");
            case LAST_ADMIN_PROTECTED -> conflict("LAST_ADMIN_PROTECTED");
            case DEPENDENCY_UNAVAILABLE -> AuthFailure.unavailable();
        };
    }

    private boolean isAuthAdminRole(long roleId){
        Integer count=db.jdbc.queryForObject(
            "SELECT COUNT(*) FROM dbo.VaiTro WHERE ID=? AND MaVaiTro=N'AUTH_ADMIN'",Integer.class,roleId);
        return count!=null && count>0;
    }

    private boolean hasActiveAuthAdminRole(UUID accountId){
        Integer count=db.jdbc.queryForObject("""
            SELECT COUNT(*) FROM dbo.TaiKhoan_VaiTro tv
            JOIN dbo.VaiTro r ON r.ID=tv.VaiTroID
            WHERE tv.TaiKhoanID=? AND r.MaVaiTro=N'AUTH_ADMIN' AND r.TrangThai=1
            """,Integer.class,accountId.toString());
        return count!=null && count>0;
    }

    private long countActiveAuthAdmins(){
        Long count=db.jdbc.queryForObject("""
            SELECT COUNT(DISTINCT a.ID) FROM dbo.TaiKhoan a
            JOIN dbo.TaiKhoan_VaiTro tv ON tv.TaiKhoanID=a.ID
            JOIN dbo.VaiTro r ON r.ID=tv.VaiTroID
            WHERE a.TrangThai=1 AND r.MaVaiTro=N'AUTH_ADMIN' AND r.TrangThai=1
            """,Long.class);
        return count==null?0L:count;
    }

    private Account lockForAdmin(AuthAccess.Principal actor,UUID target){
        Account account;
        if(target.compareTo(actor.accountId())<0){
            account=db.account(target,true);
            auth.actor(actor,MANAGE,true);
        }else{
            auth.actor(actor,MANAGE,true);
            account=db.account(target,true);
        }
        if(account==null) throw notFound();
        return account;
    }

    private AccountResult result(Account a){
        var roles=a.active()?db.roles(a.id()):List.<Role>of();
        var functions=a.active()?db.functions(a.id()):List.<Function>of();
        var view=new AccountAdmin(a.id(),a.username(),a.active(),roles,functions,links(a.id()));
        try {
            var digest=MessageDigest.getInstance("SHA-256");
            digest.update(a.rowVersion());
            return new AccountResult(view,"\""+Base64.getUrlEncoder().withoutPadding().encodeToString(digest.digest(json.writeValueAsBytes(view)))+"\"");
        }catch(java.io.IOException|java.security.GeneralSecurityException e){throw new IllegalStateException(e);}
    }

    private List<ProfileLink> links(UUID id){
        return db.jdbc.query("""
            SELECT HeThongNguon,LoaiHoSo,DinhDanhNguon FROM dbo.LienKetHoSo
            WHERE TaiKhoanID=? AND KetThucLuc IS NULL ORDER BY HeThongNguon,LoaiHoSo,DinhDanhNguon
            """,(r,n)->new ProfileLink(r.getString(1),r.getString(2),r.getString(3)),id.toString());
    }

    void validateLinks(List<ProfileLink> links){
        if(new HashSet<>(links).size()!=links.size()) throw AuthFailure.invalid();
        for(var link:links){
            if(!trustedSources.contains(link.sourceSystem()) || !Set.of("student","staff").contains(link.profileType())
                || link.sourceId().contains("@")) throw AuthFailure.invalid();
        }
    }

    void insertLink(UUID id,ProfileLink link,Instant now,long audit){
        try {
            db.jdbc.update("""
                INSERT dbo.LienKetHoSo(TaiKhoanID,HeThongNguon,LoaiHoSo,DinhDanhNguon,TaoLuc,XacMinhLuc,CanCuXacMinh,NhatKyTaoID)
                VALUES(?,?,?,?,?,?,?,?)
                """,id.toString(),link.sourceSystem(),link.profileType(),link.sourceId(),time(now),time(now),
                "Admin-verified source list; audit "+audit,audit);
        }catch(DataIntegrityViolationException e){if(duplicate(e))throw conflict("PROFILE_LINK_CONFLICT");throw e;}
    }

    private static boolean duplicate(Throwable e){
        for(Throwable cause=e;cause!=null;cause=cause.getCause())
            if(cause instanceof java.sql.SQLException sql && Set.of(2601,2627,51103).contains(sql.getErrorCode())) return true;
        return false;
    }

    private static AuthFailure conflict(String code){return new AuthFailure(409,code);}
    private static AuthFailure notFound(){return new AuthFailure(404,"NOT_FOUND");}
}

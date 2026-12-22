import java.sql.*;
import java.util.*;

/** Read-only catalogue/least-privilege assertions on the guarded task clone. */
public final class CatalogProbe {
    private static final Set<String> READ = Set.of(
            "mghp.backpay.read", "mghp.benefit.read", "mghp.config.read", "mghp.decision.read",
            "mghp.notification.read", "mghp.record.read", "mghp.report.export", "mghp.report.read",
            "mghp.report.summary", "mghp.round.read", "mghp.self.read", "mghp.signing.read", "mghp.signing.all.read");
    private static final Set<String> WRITE = Set.of(
            "mghp.backpay.manage", "mghp.benefit.review", "mghp.config.manage", "mghp.decision.manage",
            "mghp.decision.publish", "mghp.record.adjust", "mghp.record.review", "mghp.round.manage",
            "mghp.self.interact", "mghp.signing.prepare", "mghp.signing.reconcile", "mghp.signing.sign",
            "mghp.signing.minutes.sign", "mghp.signing.decision.sign", "mghp.signing.final.sign");
    private static int checks;
    private static void require(boolean value, String message) {
        checks++;
        if (!value) throw new IllegalStateException(message);
    }
    private static long count(Connection c, String sql, Object... args) throws SQLException {
        try (var s = c.prepareStatement(sql)) {
            for (int i=0; i<args.length; i++) s.setObject(i+1, args[i]);
            try (var r=s.executeQuery()) { if(!r.next()) throw new IllegalStateException("Missing catalogue aggregate"); return r.getLong(1); }
        }
    }
    private static long binding(Connection c, String table, String role, String module, String permission) throws SQLException {
        if (!Set.of("vai_tro_tran_quyen", "vai_tro_quyen").contains(table)) throw new IllegalArgumentException();
        return count(c, "SELECT COUNT_BIG(*) FROM dbo."+table+" t JOIN dbo.vai_tro r ON r.id=t.vai_tro_id JOIN dbo.quyen q ON q.id=t.quyen_id WHERE r.ma=? AND t.ma_phan_he_ap_dung=? AND q.ma=?",role,module,permission);
    }
    public static void main(String[] args) throws Exception {
        if(args.length!=0) throw new IllegalArgumentException("Fixed task clone only");
        try(var c=UpgradeAuthz.guardedSource().getConnection()) {
            for(var permission:READ) require(count(c,"SELECT COUNT_BIG(*) FROM dbo.quyen WHERE ma=? AND ma_phan_he=N'MGHP' AND chi_doc=1 AND la_quyen_bao_ve=0",permission)==1,"Missing or incorrectly read-classified permission: "+permission);
            for(var permission:WRITE) require(count(c,"SELECT COUNT_BIG(*) FROM dbo.quyen WHERE ma=? AND ma_phan_he=N'MGHP' AND chi_doc=0 AND la_quyen_bao_ve=0",permission)==1,"Missing or incorrectly write-classified permission: "+permission);
            var all=new TreeSet<>(READ); all.addAll(WRITE);
            for(var permission:all) {
                boolean personal=permission.startsWith("mghp.self.");
                boolean otherSignerStep=Set.of("mghp.signing.decision.sign","mghp.signing.final.sign").contains(permission);
                if(!personal&&!otherSignerStep) require(binding(c,"vai_tro_quyen","cv_ctsv","MGHP",permission)==1,"CV default missing: "+permission);
                if(personal) require(binding(c,"vai_tro_quyen","sinh_vien","MGHP",permission)==1,"Student default missing: "+permission);
                require(binding(c,"vai_tro_tran_quyen","admin_ctsv","MGHP",permission)==0,"Admin must not have MGHP business ceiling");
            }
            for(var role:List.of("cv_ctsv","pho_truong_phong","pho_hieu_truong")) {
                String expected=role.equals("cv_ctsv")?"mghp.signing.minutes.sign":role.equals("pho_truong_phong")?"mghp.signing.decision.sign":"mghp.signing.final.sign";
                for(var step:List.of("mghp.signing.minutes.sign","mghp.signing.decision.sign","mghp.signing.final.sign")) {
                    require(binding(c,"vai_tro_tran_quyen",role,"MGHP",step)==(step.equals(expected)?1:0),"Wrong signing step ceiling: "+role+"/"+step);
                }
            }
            for(var role:List.of("pho_truong_phong","pho_hieu_truong")) {
                require(binding(c,"vai_tro_tran_quyen",role,"MGHP","mghp.record.read")==0,"Leader must not get intake dossier access");
                require(binding(c,"vai_tro_tran_quyen",role,"MGHP","mghp.signing.all.read")==0,"Leader must retain assigned-document scope");
            }
            require(count(c,"SELECT COUNT_BIG(*) FROM dbo.quyen WHERE ma=N'ctsv.signing.support' AND ma_phan_he=N'CTSV' AND chi_doc=0 AND la_quyen_bao_ve=0")==1,"Technical support platform permission missing");
            require(binding(c,"vai_tro_quyen","admin_ctsv","CTSV","ctsv.signing.support")==1,"Admin platform support template missing");
            require(binding(c,"vai_tro_quyen","sinh_vien","MGHP","ctsv.files.uploadEvidence")==1,"Student scoped upload permission missing");
            require(binding(c,"vai_tro_quyen","cv_ctsv","MGHP","ctsv.files.uploadDocument")==1,"CV document upload permission missing");
            require(count(c,"SELECT COUNT_BIG(*) FROM dbo.phan_quyen_nguoi_dung p JOIN dbo.vai_tro r ON r.id=p.vai_tro_id WHERE p.la_grant_chuan=1 AND r.cach_gan=N'SUY_DIEN_DONG'")==0,"Dynamic roles must not be directly granted");
            System.out.println("CATALOG_CLONE_PASS checks="+checks+" permissions="+all.size()+" platformSupport=1 businessGrantsCreated=0");
        }
    }
}

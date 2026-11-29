package pbl6.ctsv.mghp.application;

import java.util.*;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.bind.annotation.*;
import pbl6.ctsv.auth.AuthAccess;
import pbl6.ctsv.foundation.api.*;
import static pbl6.ctsv.mghp.application.IntakeRules.*;

/** Whitelisted MGHP read projection; Foundation catalog and other modules are unchanged. */
@RestController @RequestMapping("/api/ctsv/mghp")
@ConditionalOnProperty(name="ctsv.mghp.configuration.enabled",havingValue="true")
class RoundFilterController {
    private final AuthAccess auth; private final FoundationAccess access; private final FoundationRoleAccess roles;
    private final JdbcTemplate jdbc; private final TransactionTemplate tx;
    RoundFilterController(AuthAccess auth, FoundationAccess access, FoundationRoleAccess roles, JdbcTemplate jdbc, PlatformTransactionManager manager) {
        this.auth=auth;this.access=access;this.roles=roles;this.jdbc=jdbc;this.tx=new TransactionTemplate(manager);
    }
    record Item(String id,String code,String name,String status,String semesterId,String semesterCode,String semesterName,String academicYear) {}
    record Page(List<Item> items,int page,int size,long totalElements,boolean hasMore) {}
    @GetMapping("/bo-loc-dot-xet") ResponseEntity<?> read(HttpServletRequest request) {
        for(var p:request.getParameterMap().entrySet()) if(!Set.of("scope","page","size").contains(p.getKey())||p.getValue().length!=1) throw IntakeProblem.invalid("query");
        if(request.getContentLengthLong()>0||request.getHeader("Transfer-Encoding")!=null)throw IntakeProblem.invalid("body");
        var headers=Collections.list(request.getHeaders("Authorization"));
        if(headers.size()!=1||!headers.getFirst().startsWith("Bearer "))throw new IntakeProblem(401,"UNAUTHENTICATED","request");
        var principal=auth.verifyAccessToken(headers.getFirst().substring(7));
        String scope=Optional.ofNullable(request.getParameter("scope")).orElse("rounds");
        if(!Set.of("rounds","signing","reports").contains(scope))throw IntakeProblem.invalid("scope");
        int page=page(request.getParameter("page"),"page",0,0,Integer.MAX_VALUE),size=page(request.getParameter("size"),"size",20,1,100);
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(tx.execute(s->{
            var actor=access.identify(principal,true);long user=actor.userId();
            boolean cv=roles.findActiveGlobalRole(user,"MGHP","mghp_chuyen_vien").isPresent();
            var args=new ArrayList<Object>();String where=" WHERE 1=1";
            if("reports".equals(scope)) {
                if(!cv){
                    boolean leader=roles.findActiveGlobalRole(user,"MGHP","mghp_pho_phong").isPresent()||roles.findActiveGlobalRole(user,"MGHP","mghp_pho_hieu_truong").isPresent();
                    if(!leader)throw new IntakeProblem(403,"FORBIDDEN","request");
                    where+=" AND r.trang_thai=N'completed' AND EXISTS(SELECT 1 FROM dbo.mghp_quyet_dinh q JOIN dbo.mghp_phien_ban_qd v ON v.quyet_dinh_id=q.id JOIN dbo.mghp_cong_bo p ON p.phien_ban_qd_id=v.id WHERE q.dot_xet_id=r.id AND p.thoi_diem_cong_bo IS NOT NULL)";
                }
            } else if("signing".equals(scope)) {
                boolean pp=roles.findActiveGlobalRole(user,"MGHP","mghp_pho_phong").isPresent(),pht=roles.findActiveGlobalRole(user,"MGHP","mghp_pho_hieu_truong").isPresent();
                if(!cv&&!pp&&!pht)throw new IntakeProblem(403,"FORBIDDEN","request");
                where+=" AND EXISTS(SELECT 1 FROM dbo.mghp_quyet_dinh root JOIN dbo.mghp_phien_ban_qd v ON v.quyet_dinh_id=root.id LEFT JOIN dbo.mghp_bien_ban bb ON bb.phien_ban_qd_nguon_id=v.id JOIN dbo.mghp_lien_ket_phien_ban_van_ban l ON l.phien_ban_qd_id=v.id OR l.bien_ban_id=bb.id JOIN dbo.yeu_cau_ky q ON q.phien_ban_van_ban_id=l.phien_ban_van_ban_dung_chung_id WHERE root.dot_xet_id=r.id AND q.phien_ban_adapter=N'ctsv-p11-v1'";
                if(!cv){where+=" AND EXISTS(SELECT 1 FROM dbo.buoc_ky st WHERE st.yeu_cau_ky_id=q.id AND st.nguoi_dung_noi_bo_id=? AND ("+(pp?"st.vai_tro_nguoi_ky=N'pho_phong'":"1=0")+(pht?" OR st.vai_tro_nguoi_ky=N'pho_hieu_truong'":"")+"))";args.add(user);}
                where+=")";
            } else if(!cv) {
                if(actor.studentId()==null)throw new IntakeProblem(403,"FORBIDDEN","request");
                where+=" AND r.trang_thai IN(N'open',N'closed',N'completed')";
            }
            String from=" FROM dbo.mghp_dot_xet r JOIN dbo.hoc_ky h ON h.id=r.hoc_ky_id";
            long total=jdbc.queryForObject("SELECT COUNT_BIG(*)"+from+where,Long.class,args.toArray());
            args.add((long)page*size);args.add(size);
            var items=jdbc.query("SELECT r.id,r.ma_dot_xet,r.ten,r.trang_thai,h.id,h.ma,h.ten,NULLIF(LTRIM(RTRIM(h.nam_hoc_nguon)),N'')"+from+where+" ORDER BY h.ngay_bat_dau DESC,h.id DESC,r.id DESC OFFSET ? ROWS FETCH NEXT ? ROWS ONLY",(row,n)->new Item(row.getString(1),row.getString(2),row.getString(3),row.getString(4),row.getString(5),row.getString(6),row.getString(7),row.getString(8)),args.toArray());
            return new Page(items,page,size,total,(long)page*size+items.size()<total);
        }));
    }
}

package pbl6.ctsv.mghp.application;
import java.time.*;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import static pbl6.ctsv.mghp.application.IntakeMapping.*;
import static pbl6.ctsv.mghp.application.IntakeRules.*;

/** SQL-paged global workload: no load-all-benefits / Java slicing. */
@Service @ConditionalOnProperty(name="ctsv.mghp.applications.enabled",havingValue="true")
class EvidenceDashboard {
 final IntakeRepository i;final Clock clock;
 EvidenceDashboard(IntakeRepository i,Clock clock){this.i=i;this.clock=clock;}
 static final String FROM="""
  FROM dbo.mghp_nghia_vu_minh_chung d
  JOIN dbo.mghp_ngu_canh_cap_nhat_minh_chung c ON c.id=d.ngu_canh_id
  JOIN dbo.mghp_ho_so h ON h.id=c.ho_so_id JOIN dbo.sinh_vien s ON s.id=h.sinh_vien_id
  JOIN dbo.hoc_ky k ON k.id=c.hoc_ky_id JOIN dbo.mghp_chinh_sach p ON p.id=h.chinh_sach_id
  JOIN dbo.mghp_loai_minh_chung t ON t.id=d.loai_minh_chung_id
  OUTER APPLY(SELECT TOP(1) y.id,y.trang_thai state,y.han_xu_ly deadline,y.ket_qua_ket_thuc outcome
   FROM dbo.mghp_yeu_cau_bo_sung y JOIN dbo.mghp_noi_dung_bo_sung x ON x.yeu_cau_bo_sung_id=y.id
   WHERE x.nghia_vu_id=d.id ORDER BY y.so_vong DESC) req
  OUTER APPLY(SELECT TOP(1) v.id,v.loai_thoi_han expiryKind,v.ngay_het_han expiresOn,v.ket_qua result
   FROM dbo.mghp_xac_nhan_minh_chung v JOIN dbo.mghp_ngu_canh_cap_nhat_minh_chung vc ON vc.id=v.ngu_canh_id
   WHERE vc.ho_so_id=c.ho_so_id AND v.loai_minh_chung_id=d.loai_minh_chung_id AND v.chu_the=d.chu_the
   AND NOT EXISTS(SELECT 1 FROM dbo.mghp_xac_nhan_minh_chung n WHERE n.thay_the_id=v.id)
   ORDER BY v.id DESC) proof
  """;
 Object list(Map<String,String> q){
  int page=page(q.get("page"),"page",0,0,1000000),size=page(q.get("size"),"size",20,1,100);
  var args=new ArrayList<Object>();var w=new StringBuilder(" WHERE 1=1");
  if(q.get("q")!=null&&!q.get("q").isBlank()){String search=q.get("q");if(search.length()>128)throw IntakeProblem.invalid("q");w.append(" AND (s.mssv LIKE ? ESCAPE '~' OR s.ho_ten LIKE ? ESCAPE '~')");String like="%"+search.replace("~","~~").replace("%","~%").replace("_","~_").replace("[","~[")+"%";args.add(like);args.add(like);}
  if(q.get("semesterId")!=null){w.append(" AND c.hoc_ky_id=?");args.add(id(q.get("semesterId"),"semesterId"));}
  if(q.get("typeId")!=null){w.append(" AND d.loai_minh_chung_id=?");args.add(id(q.get("typeId"),"typeId"));}
  if(q.get("policyCode")!=null){w.append(" AND p.ma=?");args.add(q.get("policyCode"));}
  if(q.get("due")!=null&&!q.get("due").isEmpty()){
   LocalDate due;try{due=LocalDate.parse(q.get("due"));}catch(DateTimeException e){throw IntakeProblem.invalid("due");}
   w.append(" AND d.can_truoc_ngay<=?");args.add(due);
  }
  String countsWhere=w.toString();var countArgs=new ArrayList<>(args);
  var today=LocalDate.now(clock);
  if(q.get("state")!=null&&!q.get("state").isEmpty()){
   String state=q.get("state");
   if(Set.of("needed","waiting","verification","satisfied","unsatisfied").contains(state)){w.append(" AND d.trang_thai=?");args.add(state);}
   else if(state.equals("overdue")){w.append(" AND req.state IN(N'open',N'expired') AND req.deadline<?");args.add(clock.instant().atOffset(ZoneOffset.UTC));}
   else if(state.equals("expiring")){w.append(" AND proof.result=N'satisfied' AND proof.expiryKind=N'dated' AND proof.expiresOn>=? AND proof.expiresOn<=?");args.add(today);args.add(today.plusDays(30));}
   else if(state.equals("paper_expired")){w.append(" AND proof.result=N'satisfied' AND proof.expiryKind=N'dated' AND proof.expiresOn<?");args.add(today);}
   else if(state.equals("missing_dates"))w.append(" AND (proof.id IS NULL OR proof.expiryKind=N'unknown')");
   else throw IntakeProblem.invalid("state");
  }
  var count=i.row("SELECT COUNT_BIG(*) total "+FROM+w,args.toArray()).get("total");
  var pageArgs=new ArrayList<>(args);pageArgs.add((long)page*size);pageArgs.add(size);
  var items=i.rows("""
   SELECT d.id,c.id contextId,c.ho_so_id applicationId,h.ma_ho_so applicationCode,s.mssv studentCode,s.ho_ten studentName,
    c.hoc_ky_id semesterId,k.ten semesterName,k.nam_hoc_nguon academicYear,p.ma policyCode,t.id typeId,t.ten typeName,
    d.chu_the subjectKey,d.ly_do reason,d.trang_thai status,d.can_truoc_ngay neededBy,
    req.id requestId,req.state requestStatus,req.deadline,req.outcome,
    proof.expiryKind,proof.expiresOn,c.dot_xet_id roundId
   """+FROM+w+" ORDER BY CASE WHEN d.can_truoc_ngay IS NULL THEN 1 ELSE 0 END,d.can_truoc_ngay,d.id OFFSET ? ROWS FETCH NEXT ? ROWS ONLY",pageArgs.toArray()).stream().map(IntakeMapping::wire).toList();
  var counts=i.rows("SELECT d.trang_thai status,COUNT_BIG(*) total "+FROM+countsWhere+" GROUP BY d.trang_thai",countArgs.toArray()).stream().map(IntakeMapping::wire).toList();
  return map("items",items,"page",page,"size",size,"totalElements",count,"counts",counts,"today",today);
 }
 Object options(String search,Long application){
  if(search==null)search="";if(search.length()>128)throw IntakeProblem.invalid("q");String like="%"+search.replace("~","~~").replace("%","~%").replace("_","~_").replace("[","~[")+"%";
  var roots=i.rows("""
   SELECT DISTINCT TOP(50) h.id,h.ma_ho_so code,s.mssv studentCode,s.ho_ten studentName,h.chinh_sach_id policyId,h.phien_ban_chinh_sach_id policyVersionId,p.ma policyCode
   FROM dbo.mghp_ho_so h JOIN dbo.sinh_vien s ON s.id=h.sinh_vien_id JOIN dbo.mghp_chinh_sach p ON p.id=h.chinh_sach_id
   JOIN dbo.mghp_danh_gia_dieu_kien e ON e.ho_so_nguon_id=h.id
   JOIN dbo.mghp_ket_qua_hoc_ky k ON k.danh_gia_dieu_kien_id=e.id
   JOIN dbo.mghp_dong_qd d ON d.id=k.dong_qd_id JOIN dbo.mghp_cong_bo pub ON pub.phien_ban_qd_id=d.phien_ban_qd_id
   WHERE (? IS NULL OR h.id=?) AND (s.mssv LIKE ? ESCAPE '~' OR s.ho_ten LIKE ? ESCAPE '~') ORDER BY h.id DESC
   """,application,application,like,like).stream().map(row->{var root=IntakeMapping.wire(row);root.put("contexts",i.rows("""
    SELECT c.id,c.hoc_ky_id semesterId,k.ten semesterName,c.phien_ban_chinh_sach_id policyVersionId,c.trang_thai status
    FROM dbo.mghp_ngu_canh_cap_nhat_minh_chung c JOIN dbo.hoc_ky k ON k.id=c.hoc_ky_id
    WHERE c.ho_so_id=? AND c.trang_thai<>N'sealed' AND NOT EXISTS(SELECT 1 FROM dbo.mghp_ngu_canh_cap_nhat_minh_chung n WHERE n.ngu_canh_truoc_id=c.id)
    ORDER BY c.id DESC
    """,row.get("id")).stream().map(IntakeMapping::wire).toList());return root;}).toList();
  return map("applications",roots,"semesters",i.rows("""
   SELECT k.id,k.ma code,k.ten name,k.nam_hoc_nguon academicYear,k.ngay_bat_dau starts,k.ngay_ket_thuc ends
   FROM dbo.hoc_ky k
   WHERE EXISTS(SELECT 1 FROM dbo.mghp_dot_xet r WHERE r.hoc_ky_id=k.id)
    OR EXISTS(SELECT 1 FROM dbo.mghp_ngu_canh_cap_nhat_minh_chung c WHERE c.hoc_ky_id=k.id)
    OR (k.he_thong_nguon_id IS NOT NULL AND k.ma_dinh_danh_ben_ngoai IS NOT NULL
        AND k.dang_hien_dien_nguon=1 AND k.trang_thai_chuan_hoa=N'normalized')
   ORDER BY k.ngay_bat_dau DESC,k.id DESC
   """).stream().map(IntakeMapping::wire).toList(),
   "types",i.rows("SELECT id,ma code,ten name FROM dbo.mghp_loai_minh_chung ORDER BY ten,id").stream().map(IntakeMapping::wire).toList(),
   "policies",i.rows("""
    SELECT p.id,p.ma code,p.ten name FROM dbo.mghp_chinh_sach p
    WHERE EXISTS(SELECT 1 FROM dbo.mghp_ho_so h WHERE h.chinh_sach_id=p.id)
     OR EXISTS(SELECT 1 FROM dbo.mghp_phien_ban_chinh_sach v JOIN dbo.mghp_chinh_sach_dot_xet r ON r.phien_ban_chinh_sach_id=v.id WHERE v.chinh_sach_id=p.id)
    ORDER BY p.ma,p.id
    """).stream().map(IntakeMapping::wire).toList());
 }
 Object own(long student,int page,int size){
  var items=i.rows("""
   SELECT y.id,h.id applicationId,h.ma_ho_so applicationCode,k.ten semesterName,k.nam_hoc_nguon academicYear,
    y.trang_thai status,y.ly_do reason,y.han_xu_ly deadline,y.thoi_diem_nhan_phan_hoi respondedAt,y.ket_qua_ket_thuc outcome,
    (SELECT COUNT(*) FROM dbo.mghp_noi_dung_bo_sung x WHERE x.yeu_cau_bo_sung_id=y.id) itemCount
   FROM dbo.mghp_yeu_cau_bo_sung y JOIN dbo.mghp_ho_so h ON h.id=y.ho_so_id
   JOIN dbo.hoc_ky k ON k.id=y.hoc_ky_minh_chung_id JOIN dbo.mghp_ngu_canh_cap_nhat_minh_chung c ON c.id=y.ngu_canh_minh_chung_id AND c.ho_so_id=y.ho_so_id LEFT JOIN dbo.mghp_dot_xet r ON r.id=c.dot_xet_id WHERE y.ngu_canh_minh_chung_id IS NOT NULL AND h.sinh_vien_id=? AND (c.dot_xet_id IS NULL OR r.trang_thai IN ('open','closed','completed'))
   ORDER BY y.thoi_diem_yeu_cau DESC,y.id DESC OFFSET ? ROWS FETCH NEXT ? ROWS ONLY
   """,student,(long)page*size,size).stream().map(IntakeMapping::wire).toList();
  var total=i.row("SELECT COUNT_BIG(*) total FROM dbo.mghp_yeu_cau_bo_sung y JOIN dbo.mghp_ho_so h ON h.id=y.ho_so_id JOIN dbo.mghp_ngu_canh_cap_nhat_minh_chung c ON c.id=y.ngu_canh_minh_chung_id AND c.ho_so_id=y.ho_so_id LEFT JOIN dbo.mghp_dot_xet r ON r.id=c.dot_xet_id WHERE y.ngu_canh_minh_chung_id IS NOT NULL AND h.sinh_vien_id=? AND (c.dot_xet_id IS NULL OR r.trang_thai IN ('open','closed','completed'))",student).get("total");
  return map("items",items,"page",page,"size",size,"totalElements",total);
 }
 Object requests(Map<String,String> q){
  int page=page(q.get("page"),"page",0,0,1000000),size=page(q.get("size"),"size",20,1,100);
  var args=new ArrayList<Object>();String where=" WHERE y.ngu_canh_minh_chung_id IS NOT NULL";
  if(q.get("q")!=null&&!q.get("q").isBlank()){if(q.get("q").length()>128)throw IntakeProblem.invalid("q");where+=" AND (s.mssv LIKE ? OR s.ho_ten LIKE ?)";args.add("%"+q.get("q")+"%");args.add("%"+q.get("q")+"%");}
  if(q.get("semesterId")!=null){where+=" AND y.hoc_ky_minh_chung_id=?";args.add(id(q.get("semesterId"),"semesterId"));}
  if(q.get("state")!=null&&!q.get("state").isBlank()){if(!Set.of("open","responded","completed","cancelled","expired").contains(q.get("state")))throw IntakeProblem.invalid("state");where+=" AND y.trang_thai=?";args.add(q.get("state"));}
  String from=" FROM dbo.mghp_yeu_cau_bo_sung y JOIN dbo.mghp_ho_so h ON h.id=y.ho_so_id JOIN dbo.sinh_vien s ON s.id=h.sinh_vien_id JOIN dbo.hoc_ky k ON k.id=y.hoc_ky_minh_chung_id";
  var total=i.row("SELECT COUNT_BIG(*) total"+from+where,args.toArray()).get("total");args.add((long)page*size);args.add(size);
  return map("items",i.rows("""
   SELECT y.id,y.ngu_canh_minh_chung_id contextId,h.id applicationId,h.ma_ho_so applicationCode,s.mssv studentCode,s.ho_ten studentName,
    k.ten semesterName,y.trang_thai status,y.han_xu_ly deadline,y.ket_qua_ket_thuc outcome,y.ly_do reason,
    (SELECT COUNT(*) FROM dbo.mghp_noi_dung_bo_sung x WHERE x.yeu_cau_bo_sung_id=y.id) itemCount
   """+from+where+" ORDER BY y.thoi_diem_yeu_cau DESC,y.id DESC OFFSET ? ROWS FETCH NEXT ? ROWS ONLY",args.toArray()).stream().map(IntakeMapping::wire).toList(),"page",page,"size",size,"totalElements",total);
 }
}

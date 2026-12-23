package pbl6.ctsv.shcn.shared.access;

import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.UserIdentity;

public class ShcnParticipantPresence {
 public record Presence(boolean student,boolean president,boolean teacher,boolean historyOnly){}
 private final pbl6.ctsv.foundation.api.FoundationSyncReadPort snapshots;
 private final JdbcTemplate jdbc;private final ShcnParticipantRolePort roles;private final String sourceCode;
 public ShcnParticipantPresence(JdbcTemplate jdbc,ShcnParticipantRolePort roles,String sourceCode,pbl6.ctsv.foundation.api.FoundationSyncReadPort snapshots){this.snapshots=snapshots;this.jdbc=jdbc;this.roles=roles;this.sourceCode=sourceCode;}
 public Presence resolve(UserIdentity who){
  try{return find(who);}catch(pbl6.ctsv.foundation.api.FoundationSyncReadPort.ReadUnavailable failure){throw new ShcnParticipantRolePort.Failure();}
 }
 private Presence find(UserIdentity who){
  if(sourceCode==null||sourceCode.isBlank())throw new ShcnParticipantRolePort.Failure();
  var context=snapshots.acquireVerifiedSnapshotGate(who.studentId()==null?Set.of("staff","units","classes","plans"):Set.of("staff","units","classes","plans","students","class-officers","conduct-class-assignments"));
  var sources=jdbc.query("SELECT id FROM dbo.he_thong_ngoai WITH(HOLDLOCK) WHERE ma=? AND loai_he_thong=N'SIS' AND dang_hoat_dong=1",(r,n)->r.getLong(1),sourceCode);
  if(sources.size()!=1||sources.getFirst()!=context.sourceId())throw new ShcnParticipantRolePort.Failure();long source=sources.getFirst();
  boolean student=who.studentId()!=null&&Boolean.TRUE.equals(jdbc.queryForObject("""
   SELECT CASE WHEN EXISTS(SELECT 1 FROM dbo.sinh_vien WITH(HOLDLOCK)
    WHERE id=? AND nguoi_dung_id=? AND he_thong_nguon_id=? AND dang_hien_dien_nguon=1) THEN 1 ELSE 0 END
   """,Boolean.class,who.studentId(),who.userId(),source));
  boolean president=student&&Boolean.TRUE.equals(jdbc.queryForObject("""
   SELECT CASE WHEN EXISTS(SELECT 1 FROM dbo.phan_cong_lop officer WITH(HOLDLOCK)
    JOIN dbo.sinh_vien sv WITH(HOLDLOCK) ON sv.id=officer.sinh_vien_id AND sv.he_thong_nguon_id=officer.he_thong_nguon_id AND sv.dang_hien_dien_nguon=1
    JOIN dbo.hoc_ky h WITH(HOLDLOCK) ON h.id=officer.hoc_ky_id AND h.he_thong_nguon_id=officer.he_thong_nguon_id AND h.dang_hien_dien_nguon=1
    LEFT JOIN dbo.phan_lop_ren_luyen pl WITH(HOLDLOCK) ON pl.sinh_vien_id=sv.id AND pl.hoc_ky_id=h.id AND pl.he_thong_nguon_id=officer.he_thong_nguon_id AND pl.dang_hien_dien_nguon=1
    JOIN dbo.lop_sinh_hoat l WITH(HOLDLOCK) ON l.id=officer.lop_id AND l.he_thong_nguon_id=officer.he_thong_nguon_id AND l.dang_hien_dien_nguon=1
    WHERE officer.he_thong_nguon_id=? AND officer.dang_hien_dien_nguon=1 AND officer.ma_chuc_vu_nguon=N'LT'
     AND CONVERT(varbinary(128),officer.ma_chuc_vu_nguon)=CONVERT(varbinary(128),N'LT')
     AND sv.id=? AND sv.nguoi_dung_id=? AND officer.lop_id=CASE WHEN pl.sinh_vien_id IS NULL THEN sv.lop_hien_tai_id ELSE pl.lop_ren_luyen_id END)
    THEN 1 ELSE 0 END
   """,Boolean.class,source,who.studentId(),who.userId()));
  var staff=roles.resolveStaffIdentity(who.userId());
  if(staff.isEmpty())return new Presence(student,president,false,false);
  if(staff.get().userId()!=who.userId()||who.staffId()!=null&&who.staffId()!=staff.get().staffId())throw new ShcnParticipantRolePort.Failure();
  var classes=roles.resolveCurrentActiveHomeroomClasses(staff.get().maCb());
  boolean current=!classes.isEmpty();
  boolean history=Boolean.TRUE.equals(jdbc.queryForObject("""
   SELECT CASE WHEN EXISTS(SELECT 1 FROM shcn.shcn_lich_hop_lop l WITH(HOLDLOCK)
    JOIN shcn.shcn_dot_sinh_hoat d WITH(HOLDLOCK) ON d.id=l.ma_dot AND d.trang_thai='DA_PHAT_HANH'
    JOIN dbo.hoc_ky h WITH(HOLDLOCK) ON h.ma=d.ma_hoc_ky AND h.he_thong_nguon_id=?
    WHERE l.ma_giao_vien=?) THEN 1 ELSE 0 END
   """,Boolean.class,source,staff.get().maCb()));
  // A replaced GVCN with an unfinished pinned signature still has an ACTIVE task.
  boolean pending=Boolean.TRUE.equals(jdbc.queryForObject("""
   SELECT CASE WHEN EXISTS(SELECT 1 FROM shcn.shcn_lich_hop_lop l WITH(HOLDLOCK)
    JOIN shcn.shcn_dot_sinh_hoat d WITH(HOLDLOCK) ON d.id=l.ma_dot AND d.trang_thai='DA_PHAT_HANH'
    JOIN dbo.hoc_ky h WITH(HOLDLOCK) ON h.ma=d.ma_hoc_ky AND h.he_thong_nguon_id=?
    JOIN shcn.shcn_bien_ban_lop b WITH(HOLDLOCK) ON b.ma_lich_hop=l.id AND b.ma_dot=d.id
    JOIN dbo.can_bo cb WITH(HOLDLOCK) ON cb.ma_cb=l.ma_giao_vien AND cb.he_thong_nguon_id=? AND cb.nguoi_dung_id=?
    WHERE l.ma_giao_vien=? AND b.trang_thai='CHO_GVCN_KY'
      AND (b.ma_giao_vien_ky IS NULL OR b.ma_giao_vien_ky=cb.ma_cb)
      AND cb.dang_hien_dien_nguon=1 AND COALESCE(TRIM(cb.huu_tri_nguon),N'') IN(N'',N'0')
      AND COALESCE(TRIM(cb.het_hieu_luc_nguon),N'') IN(N'',N'0') AND COALESCE(TRIM(cb.ma_bo_phan_nguon),N'')<>N'990')
    THEN 1 ELSE 0 END
   """,Boolean.class,source,source,who.userId(),staff.get().maCb()));
  boolean active=current||pending;
  return new Presence(student,president,active||history,!active&&history);
 }
}

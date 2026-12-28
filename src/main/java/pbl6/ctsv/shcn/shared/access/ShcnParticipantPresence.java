package pbl6.ctsv.shcn.shared.access;

import pbl6.ctsv.shcn.shared.roster.SemesterRosterSql;

import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import pbl6.ctsv.foundation.api.FoundationAuthzPort.UserIdentity;

public class ShcnParticipantPresence {
    public record Presence(boolean student, boolean president, boolean teacher, boolean historyOnly) {
    }

    private final pbl6.ctsv.foundation.api.FoundationSyncReadPort snapshots;
    private final JdbcTemplate jdbc;
    private final ShcnParticipantRolePort roles;
    private final String sourceCode;

    public ShcnParticipantPresence(JdbcTemplate jdbc, ShcnParticipantRolePort roles, String sourceCode,
            pbl6.ctsv.foundation.api.FoundationSyncReadPort snapshots) {
        this.snapshots = snapshots;
        this.jdbc = jdbc;
        this.roles = roles;
        this.sourceCode = sourceCode;
    }

    public Presence resolve(UserIdentity who) {
        try {
            return find(who);
        } catch (pbl6.ctsv.foundation.api.FoundationSyncReadPort.ReadUnavailable failure) {
            throw new ShcnParticipantRolePort.Failure();
        }
    }

    private Presence find(UserIdentity who) {
        if (sourceCode == null || sourceCode.isBlank())
            throw new ShcnParticipantRolePort.Failure();
        var context = snapshots.acquireVerifiedSnapshotGate(
                who.studentId() == null ? Set.of("staff", "units", "classes", "plans")
                        : Set.of("staff", "units", "classes", "plans", "students", "class-officers",
                                "conduct-class-assignments", "academic-results"));
        var sources = jdbc.query(
                "SELECT id FROM dbo.he_thong_ngoai WITH(HOLDLOCK) WHERE ma=? AND loai_he_thong=N'SIS' AND dang_hoat_dong=1",
                (r, n) -> r.getLong(1), sourceCode);
        if (sources.size() != 1 || sources.getFirst() != context.sourceId())
            throw new ShcnParticipantRolePort.Failure();
        long source = sources.getFirst();
        // One lookup across terms for the menu. Every action checks its specific term again.
        Integer role = who.studentId() == null ? null : jdbc.queryForObject(SemesterRosterSql.ALL_TERMS + """
   SELECT MAX(CASE WHEN officer.id IS NULL THEN 1 ELSE 2 END)
   FROM eligible e
   LEFT JOIN dbo.phan_cong_lop officer WITH(HOLDLOCK) ON officer.sinh_vien_id=e.student_id
    AND officer.he_thong_nguon_id=e.he_thong_nguon_id AND officer.hoc_ky_id=e.hoc_ky_id
    AND officer.lop_id=e.class_id AND officer.dang_hien_dien_nguon=1
    AND officer.ma_chuc_vu_nguon=N'LT'
    AND CONVERT(varbinary(128),officer.ma_chuc_vu_nguon)=CONVERT(varbinary(128),N'LT')
   WHERE e.student_id=? AND e.nguoi_dung_id=?
   """, Integer.class, source, who.studentId(), who.userId());
        boolean student = role != null, president = student && role == 2;
        var staff = roles.resolveStaffIdentity(who.userId());
        if (staff.isEmpty())
            return new Presence(student, president, false, false);
        if (staff.get().userId() != who.userId()
                || who.staffId() != null && who.staffId() != staff.get().staffId())
            throw new ShcnParticipantRolePort.Failure();
        var classes = roles.resolveCurrentActiveHomeroomClasses(staff.get().maCb());
        boolean current = !classes.isEmpty();
        boolean history = Boolean.TRUE.equals(jdbc.queryForObject("""
   SELECT CASE WHEN EXISTS(SELECT 1 FROM shcn.shcn_lich_hop_lop l WITH(HOLDLOCK)
    JOIN shcn.shcn_dot_sinh_hoat d WITH(HOLDLOCK) ON d.id=l.ma_dot AND d.trang_thai='DA_PHAT_HANH'
    JOIN dbo.hoc_ky h WITH(HOLDLOCK) ON h.ma=d.ma_hoc_ky AND h.he_thong_nguon_id=?
    WHERE l.ma_giao_vien=?) THEN 1 ELSE 0 END
   """, Boolean.class, source, staff.get().maCb()));
        // A replaced GVCN with an unfinished pinned signature still has an ACTIVE task.
        boolean pending = Boolean.TRUE.equals(jdbc.queryForObject(
                """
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
   """,
                Boolean.class, source, source, who.userId(), staff.get().maCb()));
        boolean active = current || pending;
        return new Presence(student, president, active || history, !active && history);
    }
}

package pbl6.ctsv.hocbong.api;

/** Application consumer authorizes ownership/capability first. Call in the same local TX as
 * the actual submission. Uses the notice writer fence and server clock; rollback must undo both.
 * No HTTP endpoint may call this just to simulate intake. T11.5 must bind its submission here. */
public interface ThongBaoTaiTroAccess {
    record CanCu(long noticeId,long formId,String academicYear,String awardAmount,String annualThreshold,String conditionsJson,String title,String sponsorName) {}
    CanCu chotCanCuTiepNhan(long noticeId);
    /** Own application has already been authorized. Locks same notice fence, independent of visibility/deadline. */
    void kiemTraDuocRut(long noticeId);
    boolean daKhoaRut(long noticeId);
    /** Council consumer must authorize its workflow first; CV manage remains required. No HTTP shortcut. */
    void khoaRut(long noticeId,pbl6.ctsv.hocbong.access.HocBongAccess.Actor actor);
}

package pbl6.ctsv.hocbong.api;

/** Application consumer authorizes ownership/capability first. Call in the same local TX as
 * the actual submission. Uses the notice writer fence and server clock; rollback must undo both.
 * No HTTP endpoint may call this just to simulate intake. T11.5 must bind its submission here. */
public interface ThongBaoTaiTroAccess {
    record CanCu(long noticeId,long formId,String academicYear,String awardAmount,String annualThreshold,String conditionsJson) {}
    CanCu chotCanCuTiepNhan(long noticeId);
}

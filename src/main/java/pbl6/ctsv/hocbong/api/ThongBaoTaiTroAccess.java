package pbl6.ctsv.hocbong.api;

/** Local HBTT consumers authorize capability/ownership first. Catalogue access is read-only.
 * Intake operations run in the submission TX using the notice fence and server clock, so rollback
 * undoes both. No HTTP endpoint may call intake just to simulate a submission. */
public interface ThongBaoTaiTroAccess {
    record NoiDungHoSo(String content,String conditions) {}
    /** Caller has already authorized an existing application. Includes hidden/closed notices; read only. */
    NoiDungHoSo noiDungHoSo(long noticeId);
    record LuaChonHoSo(String id,String title,String academicYear) {}
    record DanhMucHoSo(java.util.List<LuaChonHoSo> items,int page,int size,long totalElements) {}
    /** Read-only catalogue, including hidden/closed notices. Requires record.manage, not notice.manage. */
    DanhMucHoSo danhMucHoSo(int page,int size,String year,pbl6.ctsv.hocbong.access.HocBongAccess.Actor actor);
    record CanCu(long noticeId,long formId,String academicYear,String awardAmount,String annualThreshold,String conditionsJson,String title,String sponsorName) {}
    CanCu chotCanCuTiepNhan(long noticeId);
    /** Own application has already been authorized. Locks same notice fence, independent of visibility/deadline. */
    void kiemTraDuocRut(long noticeId);
    boolean daKhoaRut(long noticeId);
    /** Council consumer must authorize its workflow first; CV manage remains required. No HTTP shortcut. */
    void khoaRut(long noticeId,pbl6.ctsv.hocbong.access.HocBongAccess.Actor actor);
}

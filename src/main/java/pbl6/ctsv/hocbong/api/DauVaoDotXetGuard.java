package pbl6.ctsv.hocbong.api;

/** Run/finalization consumers enforce current in-progress/final states in the caller
 * transaction. Historical use alone must not block replacing inputs before finalization.
 */
public interface DauVaoDotXetGuard {
    void yeuCauDuocSua(long dotXetId);
    /** Shared fund may be used by an active run owned by a different round. */
    default void yeuCauDuocSuaQuy(long hocKyId,long khoaHocId,long nganhNoiBoId) {}
}

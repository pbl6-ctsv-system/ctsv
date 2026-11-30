package pbl6.ctsv.hocbong.api;

/** HB application boundary used by the dotXet writer in the same local transaction.
 * Acquire this fence before the truyVanDotXet fence/root lock; retain through first-use/ghiNhatKy commit.
 */
public interface QuyTacApDungAccess {
    void khoaGhi();
    void kiemTraLuaChon(long quyTacId,boolean graduation,String programType);
}

package pbl6.ctsv.hocbong.api;

/** HB application boundary used by the dotXet writer in the same local transaction.
 * Acquire this fence before the truyVanDotXet fence/root lock; retain through first-use/ghiNhatKy commit.
 */
public interface QuyTacApDungAccess {
    void khoaGhi();
    void kiemTraLuaChon(long quyTacId,boolean graduation,String programType);
    /** Immutable typed format2 policy, read under the caller's existing policy/round fences. */
    BanChup chup(long quyTacId);
    record BanChup(String json,java.util.Set<String> dieuKien){
        public BanChup {dieuKien=java.util.Set.copyOf(dieuKien);}
    }
}

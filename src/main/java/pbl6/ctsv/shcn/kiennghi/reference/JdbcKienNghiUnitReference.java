package pbl6.ctsv.shcn.kiennghi.reference;

import java.util.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.shcn.kiennghi.dto.KienNghiDtos.Unit;
import pbl6.ctsv.shcn.kiennghi.exception.KienNghiFailure;

/** Read-only Foundation projections; never writes units or changes their Entity. */
public final class JdbcKienNghiUnitReference implements KienNghiUnitReferencePort {
    private final JdbcTemplate jdbc;
    private final String sourceCode;

    public JdbcKienNghiUnitReference(JdbcTemplate jdbc, String sourceCode) {
        this.jdbc = jdbc;
        this.sourceCode = sourceCode;
    }

    private static void tx() {
        if (!TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("Unit lookup requires transaction");
    }

    public long source() {
        tx();
        if (sourceCode == null || sourceCode.isBlank())
            throw KienNghiFailure.unavailable();
        var rows = jdbc.query(
                "SELECT id FROM dbo.he_thong_ngoai WITH(HOLDLOCK) WHERE ma=? AND loai_he_thong=N'SIS' AND dang_hoat_dong=1",
                (r, n) -> r.getLong(1), sourceCode);
        if (rows.size() != 1)
            throw KienNghiFailure.unavailable();
        return rows.getFirst();
    }

    public List<Unit> eligible(long source) {
        tx();
        return jdbc.query("""
            SELECT ma,ten,CASE WHEN ma_bo_phan_nguon=N'100' THEN 'PHONG_BAN' ELSE 'KHOA' END nhom
            FROM dbo.don_vi WITH(HOLDLOCK)
            WHERE he_thong_nguon_id=? AND ma_bo_phan_nguon IN(N'100',N'199') AND is_us_nguon IN(N'1',N'2')
              AND ISNULL(luu_tru_nguon,N'')<>N'1' AND dang_hien_dien_nguon=1
            ORDER BY CASE WHEN ma_bo_phan_nguon=N'100' THEN 0 ELSE 1 END,ma
            """, (r, n) -> new Unit(r.getString(1), r.getString(2), r.getString(3)), source);
    }

    public Map<String, String> names(long source) {
        tx();
        var result = new LinkedHashMap<String, String>();
        jdbc.query("SELECT ma,ten FROM dbo.don_vi WITH(HOLDLOCK) WHERE he_thong_nguon_id=?",
                (org.springframework.jdbc.core.RowCallbackHandler) r -> {
                    if (result.putIfAbsent(r.getString(1), r.getString(2)) != null)
                        throw KienNghiFailure.unavailable();
                }, source);
        return Collections.unmodifiableMap(result);
    }
}

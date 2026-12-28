package pbl6.ctsv.shcn.phancongtonghop.signing;

import java.time.OffsetDateTime;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import pbl6.ctsv.shcn.shared.signing.PhanCongSigningOptions.PreparedPlan;
import pbl6.ctsv.shcn.shared.signing.ShcnSigningFailure;
import static pbl6.ctsv.shcn.phancongtonghop.exception.PhanCongTongHopFailure.*;

/** Shared signing DML authorized by PP-01. No CA calls and no dbo DDL. */
public class TongHopSigningInitRepository {
    public static final String ADAPTER = "ctsv-shcn-bgh-pc-v1";
    private final JdbcTemplate jdbc;

    public TongHopSigningInitRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public long prepare(long version, long user, PreparedPlan plan, OffsetDateTime now) {
        if (!TransactionSynchronizationManager.isActualTransactionActive())
            throw new IllegalStateException("Signing initialization requires the approval transaction");
        // A table read also ensures a physical SQL transaction exists before transaction-owned applock.
        jdbc.queryForObject("SELECT COUNT_BIG(*) FROM dbo.phien_ban_van_ban WITH(HOLDLOCK) WHERE id=?",
                Long.class, version);
        Integer lock = jdbc.queryForObject(
                "DECLARE @r int; EXEC @r=sys.sp_getapplock @Resource=?,@LockMode='Exclusive',@LockOwner='Transaction',@LockTimeout=5000; SELECT @r",
                Integer.class, ADAPTER + ":" + version);
        if (lock == null || lock < 0)
            throw unavailable();
        if (jdbc.queryForObject(
                "SELECT COUNT_BIG(*) FROM dbo.he_thong_ngoai WITH(HOLDLOCK) WHERE id=? AND dang_hoat_dong=1",
                Long.class, plan.providerId()) != 1L)
            throw new ShcnSigningFailure(503, "SIGNING_CONFIGURATION_REQUIRED");
        var ids = jdbc.query(
                """
            DECLARE @created TABLE(id bigint);
            INSERT dbo.yeu_cau_ky(ma_yeu_cau,phien_ban_van_ban_id,he_thong_cung_cap_id,che_do_thuc_hien,quy_tac_uy_quyen,
                danh_muc_ca_id,trang_thai,nguoi_yeu_cau_id,thoi_diem_yeu_cau,thoi_diem_tao,thoi_diem_cap_nhat,phien_ban_adapter)
            OUTPUT inserted.id INTO @created
            SELECT ?,?,?,?,NULL,?,N'prepared',?,?,?,?,?
            WHERE NOT EXISTS(SELECT 1 FROM dbo.yeu_cau_ky WITH(UPDLOCK,HOLDLOCK) WHERE phien_ban_van_ban_id=? AND phien_ban_adapter=?)
            SELECT id FROM @created;
            """,
                (r, n) -> r.getLong(1), UUID.randomUUID().toString(), version, plan.providerId(), plan.mode(),
                plan.categoryId().toString(), user, now, now, now, ADAPTER, version, ADAPTER);
        if (ids.size() != 1)
            throw conflict("VERSION_CONFLICT");
        long request = ids.getFirst();
        jdbc.update(
                """
            INSERT dbo.buoc_ky(yeu_cau_ky_id,thu_tu_ky,vai_tro_nguoi_ky,chuc_danh_nguoi_ky,trang_thai,thoi_diem_tao,thoi_diem_cap_nhat)
            VALUES(?,1,N'pho_hieu_truong',N'PHÓ HIỆU TRƯỞNG',N'waiting',?,?)
            """,
                request, now, now);
        return request;
    }
}

package pbl6.ctsv.foundation.authz;

import java.util.UUID;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import pbl6.ctsv.auth.AuthDemoBootstrapHook;
import pbl6.ctsv.foundation.api.FoundationAuthzPort;

@Component
@Profile("deploy")
final class DeployAdminBinding implements AuthDemoBootstrapHook {
    private final JdbcTemplate jdbc;
    private final FoundationAuthzPort authz;

    DeployAdminBinding(JdbcTemplate jdbc, FoundationAuthzPort authz) {
        this.jdbc = jdbc;
        this.authz = authz;
    }

    @Override
    public boolean isEmptyDemo() {
        return Integer.valueOf(1).equals(jdbc.queryForObject("""
                SELECT CASE WHEN DB_NAME() = N'ctsv_demo' AND USER_NAME() = N'ctsv_runtime'
                    AND EXISTS (SELECT 1 FROM sys.extended_properties WHERE class=0 AND name=N'D2Synthetic'
                                AND CONVERT(sysname,value)=N'ctsv_demo')
                    AND NOT EXISTS (SELECT 1 FROM dbo.nguoi_dung)
                    THEN 1 ELSE 0 END
                """, Integer.class));
    }

    @Override
    public void bindAdministrator(UUID accountId, String issuer, UUID correlation) {
        if (!isEmptyDemo()) {
            throw new IllegalStateException("Expected empty demo identity store");
        }
        Long userId = jdbc.queryForObject("""
                SET NOCOUNT ON;
                DECLARE @account uniqueidentifier=?, @issuer nvarchar(512)=?, @correlation uniqueidentifier=?,
                        @now datetimeoffset(7)=TODATETIMEOFFSET(SYSUTCDATETIME(), '+00:00'),
                        @user bigint, @grantId bigint;
                IF @@TRANCOUNT < 1 OR ISNULL(APPLOCK_MODE('public', N'ctsv:authz:admin-ctsv-guard','Transaction'),'') <> 'Exclusive'
                    THROW 51000, 'Expected serialized bootstrap transaction', 1;
                INSERT dbo.nguoi_dung(ho_ten,dia_chi_email,dang_hoat_dong,thoi_diem_tao,thoi_diem_cap_nhat,authz_version)
                VALUES (N'Quản trị demo',N'admin@demo.invalid',1,@now,@now,1);
                SET @user=SCOPE_IDENTITY();
                INSERT dbo.dinh_danh_dang_nhap(nguoi_dung_id,ma_nha_cung_cap,ma_chu_the_dang_nhap,thoi_diem_xac_minh,thoi_diem_tao)
                VALUES (@user,@issuer,LOWER(CONVERT(varchar(36),@account)),@now,@now);
                INSERT dbo.phan_quyen_nguoi_dung(nguoi_dung_id,vai_tro_id,ma_phan_he,bao_gom_don_vi_con,
                    hieu_luc_tu,nguoi_cap_quyen_id,thoi_diem_tao,la_grant_chuan)
                SELECT @user,id,N'CTSV',0,@now,@user,@now,1 FROM dbo.vai_tro
                    WHERE ma=N'admin_ctsv' AND cach_gan=N'GAN_TRUC_TIEP' AND dang_hoat_dong=1;
                IF @@ROWCOUNT <> 1 THROW 51001, 'Canonical admin role unavailable', 1;
                SET @grantId=SCOPE_IDENTITY();
                INSERT dbo.nhat_ky_phan_quyen(actor_user_id,target_type,target_id,action,after_snapshot,reason,correlation_id,created_at)
                VALUES (@user,N'GRANT',CONVERT(nvarchar(30),@grantId),N'GRANT_CREATE',
                    (SELECT @grantId AS grantId,@user AS userId,N'admin_ctsv' AS roleCode,N'CTSV' AS moduleCode,
                        @now AS effectiveFrom FOR JSON PATH, WITHOUT_ARRAY_WRAPPER),
                    N'Bootstrap quản trị demo CTSV',@correlation,@now);
                SELECT @user;
                """, Long.class, accountId.toString(), issuer, correlation.toString());
        if (userId == null || !authz.checkPlatformPermission(userId, "ctsv.sync.manage").allowed()) {
            throw new IllegalStateException("Initial administrator lacks ctsv.sync.manage");
        }
    }
}

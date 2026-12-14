-- AUTHZ-M3 / B2.1. Retain role IDs, existing grants, per-grant DENY and all other modules.
SET NOCOUNT ON;
SET XACT_ABORT ON;
SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
SET ANSI_PADDING ON;
SET ANSI_WARNINGS ON;
SET CONCAT_NULL_YIELDS_NULL ON;
SET ARITHABORT ON;
SET NUMERIC_ROUNDABORT OFF;

DECLARE @version bigint, @lock int, @admin bigint, @permission bigint;
-- Materialize the Flyway transaction before requesting the transaction-owned application lock.
SELECT @version = catalog_version FROM dbo.authz_catalog_meta WHERE id = 1;
IF @@TRANCOUNT = 0 OR @version IS NULL
    THROW 57810, N'AUTHZ-M3 requires a transactional catalogue migration.', 1;

EXEC @lock = sys.sp_getapplock @Resource = N'ctsv:authz:admin-ctsv-guard',
    @LockMode = N'Exclusive', @LockOwner = N'Transaction', @LockTimeout = 5000;
IF @lock IS NULL OR @lock < 0
    THROW 57811, N'AUTHZ-M3 administration gate unavailable.', 1;

SELECT @version = catalog_version FROM dbo.authz_catalog_meta WITH (UPDLOCK, HOLDLOCK) WHERE id = 1;
SELECT @admin = id FROM dbo.vai_tro
WHERE ma = N'admin_ctsv' AND cach_gan = N'GAN_TRUC_TIEP'
  AND pham_vi_mac_dinh = N'TOAN_TRUONG' AND la_vai_tro_bao_ve = 1;
IF @admin IS NULL OR EXISTS (SELECT 1 FROM dbo.quyen WHERE ma = N'ctsv.users.manage')
    THROW 57812, N'AUTHZ-M3 unexpected role or permission. Reconcile the catalogue before upgrading.', 1;

-- Keep the original addresses. Do not infer identities, trim or backfill legacy rows.
IF EXISTS (
    SELECT 1 FROM dbo.nguoi_dung WITH (TABLOCKX, HOLDLOCK)
    WHERE dia_chi_email IS NOT NULL
    GROUP BY LOWER(TRIM(dia_chi_email)) HAVING COUNT_BIG(*) > 1
)
    THROW 57813, N'AUTHZ-M3 duplicate normalized email. Reconcile identities before upgrading.', 1;

DROP INDEX uq_nguoi_dung_dia_chi_email ON dbo.nguoi_dung;
ALTER TABLE dbo.nguoi_dung ALTER COLUMN dia_chi_email nvarchar(254) NULL;
CREATE UNIQUE NONCLUSTERED INDEX uq_nguoi_dung_dia_chi_email
    ON dbo.nguoi_dung(dia_chi_email) WHERE dia_chi_email IS NOT NULL;

UPDATE dbo.vai_tro SET ten = N'Quản trị hệ thống' WHERE id = @admin;
INSERT dbo.quyen(ma, ma_phan_he, chi_doc, la_quyen_bao_ve, dang_hoat_dong)
VALUES (N'ctsv.users.manage', N'CTSV', 0, 0, 1);
SET @permission = CONVERT(bigint, SCOPE_IDENTITY());

INSERT dbo.vai_tro_tran_quyen(vai_tro_id, quyen_id, ma_phan_he_ap_dung, pham_vi_yeu_cau, la_bat_buoc)
VALUES (@admin, @permission, N'CTSV', N'TOAN_TRUONG', 0);
INSERT dbo.vai_tro_quyen(vai_tro_id, quyen_id, ma_phan_he_ap_dung, pham_vi_yeu_cau)
VALUES (@admin, @permission, N'CTSV', N'TOAN_TRUONG');

UPDATE dbo.authz_catalog_meta
SET catalog_version = @version + 1, updated_at = SYSUTCDATETIME()
WHERE id = 1;

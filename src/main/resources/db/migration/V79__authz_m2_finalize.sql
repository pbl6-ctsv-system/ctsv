-- migrationBatch: AUTHZ-M2 finalization (AUTHZ-02).
-- V60/V61/V66 remain immutable. Drops mac_dinh_chan, keeps vai_tro_quyen templates,
-- and relaxes canonical direct-role overlap/indefinite uniqueness to (user, role, module).
SET NOCOUNT ON;
SET XACT_ABORT ON;
SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
SET ANSI_PADDING ON;
SET ANSI_WARNINGS ON;
SET CONCAT_NULL_YIELDS_NULL ON;
SET ARITHABORT ON;
SET NUMERIC_ROUNDABORT OFF;

-- Materialize a caller's JDBC transaction before verifying physical transaction state.
DECLARE @catalog_version bigint;
DECLARE @lock_result int;
SELECT @catalog_version = catalog_version FROM dbo.authz_catalog_meta WHERE id = 1;
IF @@TRANCOUNT = 0 OR @catalog_version IS NULL
    THROW 57801, N'AUTHZ-M2 finalization requires its catalogue coordination row and a physical transaction.', 1;

EXEC @lock_result = sys.sp_getapplock
    @Resource = N'ctsv:authz:admin-ctsv-guard',
    @LockMode = N'Exclusive',
    @LockOwner = N'Transaction',
    @LockTimeout = 5000;
IF @lock_result < 0 OR @lock_result IS NULL
    THROW 57802, N'AUTHZ-M2 finalization could not acquire the administration gate.', 1;

SELECT @catalog_version = catalog_version
FROM dbo.authz_catalog_meta WITH (UPDLOCK, HOLDLOCK)
WHERE id = 1;

IF (SELECT COUNT(*) FROM sys.triggers WHERE is_disabled = 0 AND
    ((object_id = OBJECT_ID(N'dbo.TR_vttq_authz_guard') AND parent_id = OBJECT_ID(N'dbo.vai_tro_tran_quyen')) OR
     (object_id = OBJECT_ID(N'dbo.TR_pqnd_authz_guard') AND parent_id = OBJECT_ID(N'dbo.phan_quyen_nguoi_dung')))) <> 2
    THROW 57803, N'AUTHZ guards must both exist and be enabled before AUTHZ-M2 finalization.', 1;
GO
ALTER TRIGGER dbo.TR_vttq_authz_guard ON dbo.vai_tro_tran_quyen AFTER INSERT,UPDATE,DELETE AS
BEGIN
    SET NOCOUNT ON;
    -- Ceiling rows are static migration-owned data, including mandatory.
    IF EXISTS (SELECT vai_tro_id,quyen_id,ma_phan_he_ap_dung,pham_vi_yeu_cau,la_bat_buoc FROM deleted
      EXCEPT SELECT vai_tro_id,quyen_id,ma_phan_he_ap_dung,pham_vi_yeu_cau,la_bat_buoc FROM inserted)
        THROW 56066,N'Ceiling catalogue metadata is immutable.',1;
    IF EXISTS (SELECT 1 FROM inserted i JOIN dbo.vai_tro r ON r.id=i.vai_tro_id JOIN dbo.quyen p ON p.id=i.quyen_id
      WHERE r.cach_gan IS NULL OR r.pham_vi_mac_dinh IS NULL OR r.pham_vi_mac_dinh<>i.pham_vi_yeu_cau
        OR (i.la_bat_buoc=1 AND NOT (r.ma=N'admin_ctsv' AND p.ma=N'ctsv.roles.manage'
          AND i.ma_phan_he_ap_dung=N'CTSV' AND i.pham_vi_yeu_cau=N'TOAN_TRUONG'))
        OR (r.ma=N'admin_ctsv' AND i.ma_phan_he_ap_dung<>N'CTSV')
        OR (r.ma<>N'admin_ctsv' AND i.ma_phan_he_ap_dung=N'CTSV'))
        THROW 56067,N'Invalid ceiling scope, module or mandatory flag.',1;
END;
GO
ALTER TABLE dbo.vai_tro_tran_quyen
    DROP CONSTRAINT CK_vttq_default_mandatory, DF_vttq_denied;
ALTER TABLE dbo.vai_tro_tran_quyen
    DROP COLUMN mac_dinh_chan;

DROP INDEX UX_pqnd_user_module_indefinite ON dbo.phan_quyen_nguoi_dung;
CREATE UNIQUE INDEX UX_pqnd_user_role_module_indefinite
    ON dbo.phan_quyen_nguoi_dung(nguoi_dung_id, vai_tro_id, ma_phan_he)
    WHERE la_grant_chuan = 1 AND hieu_luc_den IS NULL;

UPDATE dbo.authz_catalog_meta
SET catalog_version = catalog_version + 1,
    updated_at = SYSUTCDATETIME()
WHERE id = 1;
GO
ALTER TRIGGER dbo.TR_pqnd_authz_guard ON dbo.phan_quyen_nguoi_dung AFTER INSERT,UPDATE AS
BEGIN
    SET NOCOUNT ON;
    IF EXISTS (SELECT 1 FROM inserted i JOIN deleted d ON d.id=i.id
      WHERE i.la_grant_chuan<>d.la_grant_chuan OR (d.la_grant_chuan=1 AND
        (i.nguoi_dung_id<>d.nguoi_dung_id OR i.vai_tro_id<>d.vai_tro_id OR
         CONVERT(varbinary(256),i.ma_phan_he)<>CONVERT(varbinary(256),d.ma_phan_he))))
        THROW 56060,N'Canonical marker and grant identity are immutable.',1;
    IF EXISTS (SELECT 1 FROM inserted i JOIN dbo.vai_tro r ON r.id=i.vai_tro_id
      WHERE i.la_grant_chuan=0 AND r.ma IN (N'admin_ctsv',N'pho_hieu_truong',N'pho_truong_phong',N'cv_ctsv'))
        THROW 56061,N'Canonical direct roles require an explicit canonical grant.',1;
    IF EXISTS (SELECT 1 FROM inserted i JOIN dbo.vai_tro r ON r.id=i.vai_tro_id WHERE i.la_grant_chuan=1 AND
      (r.cach_gan IS NULL OR r.cach_gan<>N'GAN_TRUC_TIEP' OR r.pham_vi_mac_dinh IS NULL OR r.pham_vi_mac_dinh<>N'TOAN_TRUONG' OR
       NOT ((r.ma=N'admin_ctsv' AND i.ma_phan_he=N'CTSV') OR
         (r.ma IN (N'pho_hieu_truong',N'pho_truong_phong',N'cv_ctsv') AND i.ma_phan_he IN (N'MGHP',N'HOC_BONG',N'SHCN',N'DRL')))))
        THROW 56062,N'Invalid canonical role/module.',1;
    IF EXISTS (SELECT 1 FROM inserted i JOIN dbo.vai_tro r ON r.id=i.vai_tro_id
      WHERE i.la_grant_chuan=1 AND r.ma<>N'admin_ctsv' AND NOT EXISTS
        (SELECT 1 FROM dbo.can_bo c WHERE c.nguoi_dung_id=i.nguoi_dung_id))
        THROW 56063,N'Business direct role requires staff identity.',1;
    IF EXISTS (SELECT 1 FROM inserted i JOIN dbo.phan_quyen_nguoi_dung p
      ON p.nguoi_dung_id=i.nguoi_dung_id AND p.vai_tro_id=i.vai_tro_id AND p.ma_phan_he=i.ma_phan_he AND p.id<>i.id
      WHERE i.la_grant_chuan=1 AND p.la_grant_chuan=1
        AND (i.hieu_luc_den IS NULL OR i.hieu_luc_tu<i.hieu_luc_den)
        AND (p.hieu_luc_den IS NULL OR p.hieu_luc_tu<p.hieu_luc_den)
        AND (i.hieu_luc_den IS NULL OR p.hieu_luc_tu<i.hieu_luc_den)
        AND (p.hieu_luc_den IS NULL OR i.hieu_luc_tu<p.hieu_luc_den))
        THROW 56064,N'Canonical grant intervals overlap for same role.',1;
END;
GO

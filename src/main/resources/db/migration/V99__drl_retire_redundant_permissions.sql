-- DRL permission catalogue streamlining: retire redundant DRL permissions and DRL uploadDocument binding.
-- V1-V98 remain strictly immutable; ctsv.files.uploadDocument stays in dbo.quyen for other subsystems (e.g. HOC_BONG).
-- Runtime writers must use the same global gate -> catalogue meta lock order.
SET NOCOUNT ON;
SET XACT_ABORT ON;
SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
SET ANSI_PADDING ON;
SET ANSI_WARNINGS ON;
SET CONCAT_NULL_YIELDS_NULL ON;
SET ARITHABORT ON;
SET NUMERIC_ROUNDABORT OFF;

-- A table read materializes a caller's JDBC transaction before ownership is decided.
DECLARE @catalog_version bigint, @owns_transaction bit = 0, @lock_result int;
SELECT @catalog_version = catalog_version FROM dbo.authz_catalog_meta WHERE id = 1;
IF @@TRANCOUNT = 0
BEGIN
    BEGIN TRANSACTION;
    SET @owns_transaction = 1;
END;
BEGIN TRY
    SELECT @catalog_version = catalog_version FROM dbo.authz_catalog_meta WHERE id = 1;
    IF @@TRANCOUNT = 0 OR @catalog_version IS NULL
        THROW 59902, N'DRL permission retirement requires its catalogue coordination row and a physical transaction.', 1;

    EXEC @lock_result = sys.sp_getapplock
        @Resource = N'ctsv:authz:admin-ctsv-guard',
        @LockMode = N'Exclusive',
        @LockOwner = N'Transaction',
        @LockTimeout = 5000;
    IF @lock_result < 0 OR @lock_result IS NULL
        THROW 59903, N'DRL permission retirement could not acquire the administration gate.', 1;

    SELECT @catalog_version = catalog_version
    FROM dbo.authz_catalog_meta WITH (UPDLOCK, HOLDLOCK)
    WHERE id = 1;

    -- Never discard an administrator's persisted fail-closed exception to satisfy an FK or ceiling removal.
    IF EXISTS (
        SELECT 1
        FROM dbo.phan_quyen_nguoi_dung_tu_choi d
        JOIN dbo.quyen p ON p.id = d.quyen_id
        WHERE p.ma IN (N'drl.config.manage', N'drl.approval.read', N'drl.unit.manage')
    )
        THROW 59901, N'Retired DRL permission is referenced by DENY; approved reconciliation is required.', 1;

    IF EXISTS (
        SELECT 1
        FROM dbo.phan_quyen_nguoi_dung_tu_choi d
        JOIN dbo.phan_quyen_nguoi_dung g ON g.id = d.grant_id
        JOIN dbo.quyen p ON p.id = d.quyen_id
        WHERE p.ma = N'ctsv.files.uploadDocument'
          AND g.ma_phan_he = N'DRL'
    )
        THROW 59901, N'Retired DRL uploadDocument binding is referenced by DENY; approved reconciliation is required.', 1;

    IF (SELECT COUNT(*) FROM dbo.quyen
        WHERE ma IN (N'drl.config.manage', N'drl.approval.read', N'drl.unit.manage')
          AND ma_phan_he = N'DRL') <> 3
        OR NOT EXISTS (
            SELECT 1 FROM dbo.quyen
            WHERE ma = N'ctsv.files.uploadDocument' AND ma_phan_he = N'CTSV'
        )
        THROW 59902, N'Unexpected DRL permission catalogue before retirement.', 1;

    IF (SELECT COUNT(*)
        FROM dbo.vai_tro_tran_quyen c
        JOIN dbo.vai_tro r ON r.id = c.vai_tro_id
        JOIN dbo.quyen p ON p.id = c.quyen_id
        WHERE c.ma_phan_he_ap_dung = N'DRL'
          AND ((r.ma = N'cv_ctsv' AND p.ma IN (N'drl.config.manage', N'ctsv.files.uploadDocument'))
            OR (r.ma = N'pho_truong_phong' AND p.ma = N'drl.approval.read')
            OR (r.ma = N'khoa' AND p.ma = N'drl.unit.manage'))) <> 4
        THROW 59902, N'Unexpected DRL role ceiling bindings before retirement.', 1;

    IF (SELECT COUNT(*) FROM sys.triggers WHERE is_disabled = 0 AND
        ((object_id = OBJECT_ID(N'dbo.TR_quyen_authz_guard') AND parent_id = OBJECT_ID(N'dbo.quyen')) OR
         (object_id = OBJECT_ID(N'dbo.TR_vttq_authz_guard') AND parent_id = OBJECT_ID(N'dbo.vai_tro_tran_quyen')))) <> 2
        THROW 59902, N'AUTHZ catalogue guards must both exist and be enabled before DRL retirement.', 1;

    DISABLE TRIGGER dbo.TR_quyen_authz_guard ON dbo.quyen;
    DISABLE TRIGGER dbo.TR_vttq_authz_guard ON dbo.vai_tro_tran_quyen;

    DELETE t
    FROM dbo.vai_tro_quyen t
    JOIN dbo.quyen p ON p.id = t.quyen_id
    WHERE p.ma IN (N'drl.config.manage', N'drl.approval.read', N'drl.unit.manage')
       OR (p.ma = N'ctsv.files.uploadDocument' AND t.ma_phan_he_ap_dung = N'DRL');

    DELETE c
    FROM dbo.vai_tro_tran_quyen c
    JOIN dbo.quyen p ON p.id = c.quyen_id
    WHERE p.ma IN (N'drl.config.manage', N'drl.approval.read', N'drl.unit.manage')
       OR (p.ma = N'ctsv.files.uploadDocument' AND c.ma_phan_he_ap_dung = N'DRL');

    DELETE FROM dbo.quyen
    WHERE ma IN (N'drl.config.manage', N'drl.approval.read', N'drl.unit.manage');

    UPDATE dbo.authz_catalog_meta
    SET catalog_version = catalog_version + 1,
        updated_at = SYSUTCDATETIME()
    WHERE id = 1;

    ENABLE TRIGGER dbo.TR_quyen_authz_guard ON dbo.quyen;
    ENABLE TRIGGER dbo.TR_vttq_authz_guard ON dbo.vai_tro_tran_quyen;

    IF @owns_transaction = 1 COMMIT TRANSACTION;
END TRY
BEGIN CATCH
    -- Flyway/IT owns rollback when a JDBC transaction was already active. SQL Server
    -- restores transactional trigger DDL as well as data on rollback, including doomed TXs.
    IF @owns_transaction = 1 AND XACT_STATE() <> 0 ROLLBACK TRANSACTION;
    THROW;
END CATCH;

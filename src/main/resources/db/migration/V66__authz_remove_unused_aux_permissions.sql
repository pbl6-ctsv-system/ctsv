-- AUTHZ-02.2 v2: retire unused auxiliary permissions; V60/V61 remain immutable.
-- Runtime writers must use the same global gate -> catalogue meta lock order.
SET NOCOUNT ON;
SET XACT_ABORT ON;

-- A table read materializes a caller's JDBC transaction before ownership is decided.
DECLARE @catalog_version bigint, @owns_transaction bit=0, @lock_result int;
SELECT @catalog_version=catalog_version FROM dbo.authz_catalog_meta WHERE id=1;
IF @@TRANCOUNT=0
BEGIN
    BEGIN TRANSACTION;
    SET @owns_transaction=1;
END;
BEGIN TRY
    SELECT @catalog_version=catalog_version FROM dbo.authz_catalog_meta WHERE id=1;
    IF @@TRANCOUNT=0 OR @catalog_version IS NULL
        THROW 56602,N'AUTHZ retirement requires its catalogue coordination row and a physical transaction.',1;
    EXEC @lock_result=sys.sp_getapplock
        @Resource=N'ctsv:authz:admin-ctsv-guard',@LockMode=N'Exclusive',
        @LockOwner=N'Transaction',@LockTimeout=5000;
    IF @lock_result<0 OR @lock_result IS NULL
        THROW 56603,N'AUTHZ retirement could not acquire the administration gate.',1;
    SELECT @catalog_version=catalog_version FROM dbo.authz_catalog_meta WITH(UPDLOCK,HOLDLOCK) WHERE id=1;

    -- Never discard an administrator's persisted fail-closed exception to satisfy an FK.
    IF EXISTS (
        SELECT 1 FROM dbo.phan_quyen_nguoi_dung_tu_choi d
        JOIN dbo.quyen p ON p.id=d.quyen_id
        WHERE p.ma IN(N'ctsv.student.read',N'ctsv.foundation.verify'))
        THROW 56601,N'Retired auxiliary permission is referenced by DENY; approved reconciliation is required.',1;
    IF (SELECT COUNT(*) FROM dbo.quyen WHERE ma IN(N'ctsv.student.read',N'ctsv.foundation.verify'))<>2
        THROW 56602,N'Unexpected auxiliary permission catalogue before AUTHZ retirement.',1;
    IF (SELECT COUNT(*) FROM sys.triggers WHERE is_disabled=0 AND
        ((object_id=OBJECT_ID(N'dbo.TR_quyen_authz_guard') AND parent_id=OBJECT_ID(N'dbo.quyen')) OR
         (object_id=OBJECT_ID(N'dbo.TR_vttq_authz_guard') AND parent_id=OBJECT_ID(N'dbo.vai_tro_tran_quyen'))))<>2
        THROW 56602,N'AUTHZ catalogue guards must both exist and be enabled before retirement.',1;

    DISABLE TRIGGER dbo.TR_quyen_authz_guard ON dbo.quyen;
    DISABLE TRIGGER dbo.TR_vttq_authz_guard ON dbo.vai_tro_tran_quyen;
    DELETE t FROM dbo.vai_tro_quyen t JOIN dbo.quyen p ON p.id=t.quyen_id
        WHERE p.ma IN(N'ctsv.student.read',N'ctsv.foundation.verify');
    DELETE c FROM dbo.vai_tro_tran_quyen c JOIN dbo.quyen p ON p.id=c.quyen_id
        WHERE p.ma IN(N'ctsv.student.read',N'ctsv.foundation.verify');
    DELETE FROM dbo.quyen WHERE ma IN(N'ctsv.student.read',N'ctsv.foundation.verify');
    UPDATE dbo.authz_catalog_meta SET catalog_version=catalog_version+1,updated_at=SYSUTCDATETIME() WHERE id=1;
    ENABLE TRIGGER dbo.TR_quyen_authz_guard ON dbo.quyen;
    ENABLE TRIGGER dbo.TR_vttq_authz_guard ON dbo.vai_tro_tran_quyen;
    IF @owns_transaction=1 COMMIT TRANSACTION;
END TRY
BEGIN CATCH
    -- Flyway/IT owns rollback when a JDBC transaction was already active. SQL Server
    -- restores transactional trigger DDL as well as data on rollback, including doomed TXs.
    IF @owns_transaction=1 AND XACT_STATE()<>0 ROLLBACK TRANSACTION;
    THROW;
END CATCH;

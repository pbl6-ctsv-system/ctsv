-- Synthetic fixtures only. Use sqlcmd -b -d sis_demo inside D2 Integration.
SET NOCOUNT ON;
SET XACT_ABORT ON;
IF DB_NAME() <> N'sis_demo'
   OR ORIGINAL_LOGIN() NOT IN (N'sis_migrate',N'sa')
   OR (ISNULL(IS_MEMBER(N'db_owner'),0) <> 1 AND ISNULL(IS_SRVROLEMEMBER(N'sysadmin'),0) <> 1)
   OR ISNULL(CONVERT(sysname,SERVERPROPERTY('MachineName')),N'') <> N'sqlserver'
   OR ISNULL(CONVERT(sysname,SERVERPROPERTY('ServerName')),N'') <> N'sqlserver'
   OR SERVERPROPERTY('InstanceName') IS NOT NULL OR @@SERVICENAME <> N'MSSQLSERVER'
   OR @@VERSION NOT LIKE '%Linux%'
   OR NOT EXISTS (SELECT 1 FROM sys.extended_properties WHERE class=0 AND name=N'D2Synthetic' AND CONVERT(sysname,value)=DB_NAME())
   OR NOT EXISTS (SELECT 1 FROM dbo.flyway_schema_history WHERE version='10' AND success=1)
   OR CHANGE_TRACKING_CURRENT_VERSION() IS NULL OR (SELECT COUNT(*) FROM sys.change_tracking_tables) <> 27
   OR EXISTS (SELECT 1 FROM sys.foreign_keys WHERE is_disabled=1 OR is_not_trusted=1)
   OR NOT EXISTS (SELECT 1 FROM dbo.DanToc WHERE DanTocID=1 AND MaDanToc=N'D2-SIMULATED-001')
    THROW 52410, 'Expected D2 Integration SIS with V10, fixture and valid FK/CT state.', 1;

BEGIN TRANSACTION;
DECLARE @before bigint = CHANGE_TRACKING_CURRENT_VERSION();
IF NOT EXISTS (SELECT 1 FROM dbo.QuocTich WITH (UPDLOCK,HOLDLOCK)
               WHERE QuocTichID=4101 AND MaQuocTich=N'D4QT01' AND TenQuocTich IN (N'D4 Nation A',N'D4 Nation B',N'D4 Nation C'))
    THROW 52414, 'Expected D4 nationality fixture.', 1;
UPDATE dbo.QuocTich SET TenQuocTich=N'D4 Nation B'
WHERE QuocTichID=4101 AND MaQuocTich=N'D4QT01' AND TenQuocTich=N'D4 Nation A';
DECLARE @changed int=@@ROWCOUNT;
COMMIT TRANSACTION;
SELECT @changed AS changed_rows, @before AS ct_before, CHANGE_TRACKING_CURRENT_VERSION() AS ct_after;

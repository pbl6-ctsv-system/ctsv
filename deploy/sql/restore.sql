-- DEP-027. Only for a new demo Standalone volume, using sqlcmd -b -d master.
-- Compare the external SHA-256 before staging the verified CTSV file.
SET NOCOUNT ON;
SET XACT_ABORT ON;

IF DB_NAME() <> N'master'
   OR ISNULL(CONVERT(nvarchar(128), SERVERPROPERTY('MachineName')), '') <> N'sqlserver'
   OR ISNULL(CONVERT(int, SERVERPROPERTY('ProductMajorVersion')), 0) <> 16
   OR ISNULL(CONVERT(nvarchar(128), SERVERPROPERTY('Edition')), '') NOT LIKE N'Developer%'
   OR NOT EXISTS (SELECT 1 FROM sys.dm_os_host_info WHERE host_platform = N'Linux')
   OR ISNULL(IS_SRVROLEMEMBER('sysadmin'), 0) <> 1
   OR EXISTS (SELECT 1 FROM sys.databases WHERE database_id > 4)
   OR EXISTS (SELECT 1 FROM sys.server_principals WHERE name IN (N'sis_runtime', N'sis_migrate'))
    THROW 52072, 'Expected a fresh isolated D2 Standalone SQL Server.', 1;

DECLARE @file nvarchar(260) = N'/var/opt/mssql/backup/ctsv_demo.bak';
RESTORE VERIFYONLY FROM DISK = @file WITH FILE = 1, CHECKSUM;
RESTORE DATABASE [ctsv_demo] FROM DISK = @file WITH FILE = 1, CHECKSUM, RECOVERY,
    MOVE N'ctsv_demo' TO N'/var/opt/mssql/data/ctsv_demo.mdf',
    MOVE N'ctsv_demo_log' TO N'/var/opt/mssql/data/ctsv_demo_log.ldf';

IF NOT EXISTS (
    SELECT 1 FROM sys.databases
    WHERE name = N'ctsv_demo' AND state_desc = N'ONLINE' AND recovery_model_desc = N'SIMPLE'
      AND compatibility_level = 160 AND collation_name = N'Vietnamese_100_CI_AS_SC'
)
    THROW 52073, 'Restored CTSV database settings differ from the D2 demo.', 1;

DBCC CHECKDB (N'ctsv_demo') WITH NO_INFOMSGS, ALL_ERRORMSGS;
SELECT type_desc, SUM(CONVERT(bigint, size)) / 128.0 AS allocated_mib
FROM sys.master_files WHERE database_id = DB_ID(N'ctsv_demo') GROUP BY type_desc;

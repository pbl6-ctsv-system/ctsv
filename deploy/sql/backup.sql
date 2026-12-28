-- DEP-027. Pause writes before backing up the two simulated databases.
-- Run with sqlcmd -b -d ctsv_demo, then separately with -d sis_demo.
SET NOCOUNT ON;
SET XACT_ABORT ON;

DECLARE @db sysname = DB_NAME();
IF @db NOT IN (N'ctsv_demo', N'sis_demo')
   OR ISNULL(CONVERT(nvarchar(128), SERVERPROPERTY('MachineName')), '') <> N'sqlserver'
   OR ISNULL(CONVERT(int, SERVERPROPERTY('ProductMajorVersion')), 0) <> 16
   OR ISNULL(CONVERT(nvarchar(128), SERVERPROPERTY('Edition')), '') NOT LIKE N'Developer%'
   OR NOT EXISTS (SELECT 1 FROM sys.dm_os_host_info WHERE host_platform = N'Linux')
   OR ISNULL(IS_SRVROLEMEMBER('sysadmin'), 0) <> 1
   OR EXISTS (SELECT 1 FROM sys.databases WHERE database_id > 4 AND name NOT IN (N'ctsv_demo', N'sis_demo'))
    THROW 52070, 'Expected the isolated D2 Integration SQL Server.', 1;

IF DB_ID('ctsv_demo') IS NULL OR DB_ID('sis_demo') IS NULL
    THROW 52074, 'Expected both D2 databases.', 1;
IF NOT EXISTS (SELECT 1 FROM ctsv_demo.sys.extended_properties
               WHERE class=0 AND name=N'D2Synthetic' AND CONVERT(sysname,value)=N'ctsv_demo')
   OR NOT EXISTS (SELECT 1 FROM sis_demo.sys.extended_properties
                  WHERE class=0 AND name=N'D2Synthetic' AND CONVERT(sysname,value)=N'sis_demo')
    THROW 52075, 'Missing synthetic data marker.', 1;
DECLARE @file nvarchar(260) = N'/var/opt/mssql/backup/' + @db + N'.bak';
IF NOT EXISTS (
    SELECT 1 FROM sys.dm_os_file_exists(@file)
    WHERE file_exists = 0 AND file_is_a_directory = 0 AND parent_directory_exists = 1
)
    THROW 52071, 'Require an existing backup directory and a new backup file.', 1;

BACKUP DATABASE @db TO DISK = @file WITH COPY_ONLY, CHECKSUM, NOINIT;
RESTORE VERIFYONLY FROM DISK = @file WITH FILE = 1, CHECKSUM;
SELECT @db AS verified_database, recovery_model_desc, log_reuse_wait_desc
FROM sys.databases WHERE database_id = DB_ID();

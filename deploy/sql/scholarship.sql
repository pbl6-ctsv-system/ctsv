-- Post-Flyway, D2 only. No schema-wide EXECUTE.
SET XACT_ABORT ON;
IF DB_NAME()<>N'ctsv_demo' OR ISNULL(CONVERT(sysname,SERVERPROPERTY('ServerName')),'')<>N'sqlserver'
 OR @@SERVICENAME<>N'MSSQLSERVER' OR SERVERPROPERTY('InstanceName') IS NOT NULL
 OR NOT EXISTS(SELECT 1 FROM sys.extended_properties WHERE class=0 AND name=N'D2Synthetic' AND CONVERT(sysname,value)=DB_NAME())
 OR NOT EXISTS(SELECT 1 FROM sys.database_principals WHERE name=N'ctsv_runtime' AND sid=SUSER_SID(N'ctsv_runtime'))
 THROW 52606,'Expected D2 CTSV runtime',1;
BEGIN TRAN;
GRANT EXECUTE ON OBJECT::dbo.fn_hb_json_sha256 TO ctsv_runtime;
GRANT EXECUTE ON OBJECT::dbo.fn_hb_council_dataset TO ctsv_runtime;
GRANT EXECUTE ON OBJECT::dbo.fn_hbtt_council_dataset TO ctsv_runtime;
EXECUTE AS USER='ctsv_runtime';
IF ISNULL(HAS_PERMS_BY_NAME(N'dbo',N'SCHEMA',N'EXECUTE'),1)<>0
 OR EXISTS(SELECT 1 FROM (VALUES(N'dbo.fn_hb_json_sha256'),(N'dbo.fn_hb_council_dataset'),(N'dbo.fn_hbtt_council_dataset')) f(fn)
           WHERE ISNULL(HAS_PERMS_BY_NAME(fn,N'OBJECT',N'EXECUTE'),0)<>1)
 THROW 52607,'Unexpected runtime permissions',1;
REVERT;
COMMIT;

-- Only after D2 CTSV restore and rebind on the fresh pair instance.
SET NOCOUNT ON;
IF DB_NAME()<>'master' OR DB_ID('sis_demo') IS NOT NULL
 OR ISNULL(CONVERT(sysname,SERVERPROPERTY('ServerName')),'')<>'sqlserver'
 OR NOT EXISTS (SELECT 1 FROM ctsv_demo.sys.extended_properties WHERE class=0
                AND name='D2Synthetic' AND CONVERT(sysname,value)='ctsv_demo')
 OR EXISTS (SELECT 1 FROM sys.server_principals WHERE name IN ('sis_migrate','sis_runtime'))
 THROW 52701,'Expected fresh D2 pair',1;
DECLARE @file nvarchar(260)=N'/var/opt/mssql/backup/sis_demo.bak';
RESTORE VERIFYONLY FROM DISK=@file WITH CHECKSUM;
RESTORE DATABASE sis_demo FROM DISK=@file WITH CHECKSUM, RECOVERY,
 MOVE 'sis_demo' TO '/var/opt/mssql/data/sis_demo.mdf',
 MOVE 'sis_demo_log' TO '/var/opt/mssql/data/sis_demo_log.ldf';
DBCC CHECKDB('sis_demo') WITH NO_INFOMSGS, ALL_ERRORMSGS;
GO
IF NOT EXISTS (SELECT 1 FROM sis_demo.sys.extended_properties WHERE class=0
                AND name='D2Synthetic' AND CONVERT(sysname,value)='sis_demo')
 THROW 52702,'Missing D2 SIS marker',1;
DECLARE @sql nvarchar(max), @sidCount int;
SELECT @sidCount=COUNT(DISTINCT sid), @sql=STRING_AGG(CONVERT(nvarchar(max),N'CREATE LOGIN '+QUOTENAME(name)
 +N' WITH PASSWORD='+QUOTENAME(CASE name WHEN 'sis_runtime' THEN N'$(SisRuntime)' ELSE N'$(SisMigrate)' END,'''')
 +N', DEFAULT_DATABASE=sis_demo, SID='+CONVERT(nvarchar(34),sid,1)+N';'),CHAR(10))
FROM sis_demo.sys.database_principals
WHERE name IN ('sis_runtime','sis_migrate') AND type='S' AND DATALENGTH(sid)=16 AND authentication_type=1;
IF @sidCount<>2 OR @sql IS NULL THROW 52703,'Missing SIS login definitions',1;
EXEC sys.sp_executesql @sql;
IF SUSER_ID('sis_runtime') IS NULL OR SUSER_ID('sis_migrate') IS NULL
 THROW 52704,'Incomplete SIS logins',1;

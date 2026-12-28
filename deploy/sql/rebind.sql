-- Standalone only. sqlcmd -b -d master after restoring the D2 synthetic backup.
SET NOCOUNT ON;
SET XACT_ABORT ON;
IF DB_NAME() <> N'master' OR ISNULL(IS_SRVROLEMEMBER('sysadmin'),0) <> 1
   OR ISNULL(CONVERT(nvarchar(128), SERVERPROPERTY('ServerName')), '') <> N'sqlserver'
   OR ISNULL(CONVERT(int, SERVERPROPERTY('ProductMajorVersion')), 0) <> 16
   OR ISNULL(CONVERT(nvarchar(128), SERVERPROPERTY('Edition')), '') NOT LIKE N'Developer%'
   OR @@VERSION NOT LIKE '%Linux%'
   OR EXISTS (SELECT 1 FROM sys.databases WHERE database_id > 4 AND name <> N'ctsv_demo')
   OR EXISTS (SELECT 1 FROM sys.server_principals WHERE name IN ('sis_migrate','sis_runtime'))
   OR NOT EXISTS (SELECT 1 FROM sys.databases WHERE name = N'ctsv_demo' AND state = 0
                  AND compatibility_level = 160 AND collation_name = N'Vietnamese_100_CI_AS_SC'
                  AND recovery_model_desc = 'SIMPLE' AND is_read_only = 0)
    THROW 52007, 'Expected isolated Standalone with restored ctsv_demo only.', 1;
GO
IF NOT EXISTS (SELECT 1 FROM ctsv_demo.sys.extended_properties
               WHERE class = 0 AND name = N'D2Synthetic' AND CONVERT(sysname,value) = N'ctsv_demo')
    THROW 52008, 'Missing CTSV synthetic marker after restore.', 1;

-- Keep the restored database principals and permissions. Recreate only the server
-- logins on this instance, using fresh demo credentials and the restored SIDs.
DECLARE @logins TABLE (login_name sysname, login_sid varbinary(85), credential nvarchar(128));
INSERT @logins
SELECT name, sid, CASE name WHEN N'ctsv_migrate' THEN N'$(CtsvMigrate)' ELSE N'$(CtsvRuntime)' END
FROM ctsv_demo.sys.database_principals
WHERE name IN (N'ctsv_migrate', N'ctsv_runtime') AND type = 'S' AND default_schema_name = N'dbo'
  AND authentication_type = 1 AND DATALENGTH(sid) = 16;
IF (SELECT COUNT(DISTINCT login_sid) FROM @logins) <> 2
   OR EXISTS (SELECT 1 FROM @logins l JOIN sys.server_principals p
              ON p.name = l.login_name OR p.sid = l.login_sid
              WHERE p.sid <> l.login_sid OR p.name <> l.login_name OR p.is_disabled = 1
                 OR EXISTS (SELECT 1 FROM sys.server_role_members r WHERE r.member_principal_id = p.principal_id))
    THROW 52009, 'Missing or conflicting restored CTSV principals.', 1;

DECLARE @sql nvarchar(max);
SELECT @sql = STRING_AGG(CONVERT(nvarchar(max), N'CREATE LOGIN ' + QUOTENAME(login_name)
              + N' WITH PASSWORD = ' + QUOTENAME(credential, '''')
              + N', DEFAULT_DATABASE = ctsv_demo, SID = ' + CONVERT(varchar(34),login_sid,1) + N';'), CHAR(10))
FROM @logins WHERE SUSER_ID(login_name) IS NULL;
IF @sql IS NOT NULL EXEC sys.sp_executesql @sql;
GO

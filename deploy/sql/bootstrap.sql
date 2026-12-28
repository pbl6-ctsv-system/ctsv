-- Integration only. sqlcmd -b -d master, before Flyway and again after both migrations.
-- Supply only locally generated SQLCMD password variables. Never echo the input.
SET NOCOUNT ON;
SET XACT_ABORT ON;
IF DB_NAME() <> N'master' OR ISNULL(IS_SRVROLEMEMBER('sysadmin'),0) <> 1
   OR ISNULL(CONVERT(nvarchar(128), SERVERPROPERTY('ServerName')), '') <> N'sqlserver'
   OR ISNULL(CONVERT(int, SERVERPROPERTY('ProductMajorVersion')), 0) <> 16
   OR ISNULL(CONVERT(nvarchar(128), SERVERPROPERTY('Edition')), '') NOT LIKE N'Developer%'
   OR @@VERSION NOT LIKE '%Linux%'
   OR EXISTS (SELECT 1 FROM sys.databases WHERE database_id > 4 AND name NOT IN ('ctsv_demo','sis_demo'))
    THROW 52001, 'Expected the isolated Integration SQL Server 2022 Developer container.', 1;

IF EXISTS (SELECT 1 FROM sys.databases WHERE database_id > 4 AND
           (state <> 0 OR is_read_only = 1 OR compatibility_level <> 160
            OR collation_name <> 'Vietnamese_100_CI_AS_SC' OR recovery_model_desc <> 'SIMPLE'))
    THROW 52002, 'Unexpected existing demo database configuration.', 1;
IF EXISTS (SELECT 1 FROM sys.server_principals p
           WHERE p.name IN ('ctsv_migrate','ctsv_runtime','sis_migrate','sis_runtime')
             AND (p.type <> 'S' OR p.is_disabled = 1 OR EXISTS (
                 SELECT 1 FROM sys.server_role_members r WHERE r.member_principal_id = p.principal_id)))
    THROW 52003, 'Unexpected demo login type, state or server membership.', 1;

-- Reject an unrelated database with the same name before creating its counterpart.
IF DB_ID(N'ctsv_demo') IS NOT NULL
    EXEC(N'IF NOT EXISTS (SELECT 1 FROM ctsv_demo.sys.extended_properties
          WHERE class = 0 AND name = N''D2Synthetic'' AND CONVERT(sysname,value) = N''ctsv_demo'')
          THROW 52004, ''Database missing D2 synthetic marker.'', 1;');
IF DB_ID(N'sis_demo') IS NOT NULL
    EXEC(N'IF NOT EXISTS (SELECT 1 FROM sis_demo.sys.extended_properties
          WHERE class = 0 AND name = N''D2Synthetic'' AND CONVERT(sysname,value) = N''sis_demo'')
          THROW 52004, ''Database missing D2 synthetic marker.'', 1;');

IF DB_ID(N'ctsv_demo') IS NULL
BEGIN
    EXEC(N'CREATE DATABASE ctsv_demo COLLATE Vietnamese_100_CI_AS_SC');
    ALTER DATABASE ctsv_demo SET COMPATIBILITY_LEVEL = 160;
    ALTER DATABASE ctsv_demo SET RECOVERY SIMPLE;
    EXEC ctsv_demo.sys.sp_addextendedproperty @name=N'D2Synthetic', @value=N'ctsv_demo';
END;
IF DB_ID(N'sis_demo') IS NULL
BEGIN
    EXEC(N'CREATE DATABASE sis_demo COLLATE Vietnamese_100_CI_AS_SC');
    ALTER DATABASE sis_demo SET COMPATIBILITY_LEVEL = 160;
    ALTER DATABASE sis_demo SET RECOVERY SIMPLE;
    EXEC sis_demo.sys.sp_addextendedproperty @name=N'D2Synthetic', @value=N'sis_demo';
END;
GO
IF SUSER_ID('ctsv_migrate') IS NULL
    CREATE LOGIN ctsv_migrate WITH PASSWORD = '$(CtsvMigrate)', DEFAULT_DATABASE = ctsv_demo;
IF SUSER_ID('ctsv_runtime') IS NULL
    CREATE LOGIN ctsv_runtime WITH PASSWORD = '$(CtsvRuntime)', DEFAULT_DATABASE = ctsv_demo;
IF SUSER_ID('sis_migrate') IS NULL
    CREATE LOGIN sis_migrate WITH PASSWORD = '$(SisMigrate)', DEFAULT_DATABASE = sis_demo;
IF SUSER_ID('sis_runtime') IS NULL
    CREATE LOGIN sis_runtime WITH PASSWORD = '$(SisRuntime)', DEFAULT_DATABASE = sis_demo;
GO
USE ctsv_demo;
IF USER_ID('ctsv_migrate') IS NULL CREATE USER ctsv_migrate FOR LOGIN ctsv_migrate WITH DEFAULT_SCHEMA = dbo;
IF USER_ID('ctsv_runtime') IS NULL CREATE USER ctsv_runtime FOR LOGIN ctsv_runtime WITH DEFAULT_SCHEMA = dbo;
IF EXISTS (SELECT 1 FROM sys.database_principals WHERE name IN ('ctsv_migrate','ctsv_runtime')
           AND (sid <> SUSER_SID(name) OR default_schema_name <> N'dbo'))
   OR IS_ROLEMEMBER('db_owner','ctsv_runtime') = 1
    THROW 52005, 'Unexpected CTSV database principal.', 1;
IF IS_ROLEMEMBER('db_owner','ctsv_migrate') = 0 ALTER ROLE db_owner ADD MEMBER ctsv_migrate;
IF OBJECT_ID(N'dbo.flyway_schema_history', N'U') IS NOT NULL
BEGIN
    -- Preserve the more specific DENYs and procedure rights established by V104.
    IF IS_ROLEMEMBER('drl_form_runtime','ctsv_runtime') = 0 ALTER ROLE drl_form_runtime ADD MEMBER ctsv_runtime;
    DENY INSERT, UPDATE, DELETE ON dbo.flyway_schema_history TO ctsv_runtime;
    GRANT SELECT, INSERT, UPDATE, DELETE ON SCHEMA::dbo TO ctsv_runtime;
    GRANT SELECT, INSERT, UPDATE, DELETE ON SCHEMA::shcn TO ctsv_runtime;
END;
GO
USE sis_demo;
IF USER_ID('sis_migrate') IS NULL CREATE USER sis_migrate FOR LOGIN sis_migrate WITH DEFAULT_SCHEMA = dbo;
IF USER_ID('sis_runtime') IS NULL CREATE USER sis_runtime FOR LOGIN sis_runtime WITH DEFAULT_SCHEMA = dbo;
IF EXISTS (SELECT 1 FROM sys.database_principals WHERE name IN ('sis_migrate','sis_runtime')
           AND (sid <> SUSER_SID(name) OR default_schema_name <> N'dbo'))
   OR IS_ROLEMEMBER('db_owner','sis_runtime') = 1
    THROW 52006, 'Unexpected SIS database principal.', 1;
IF IS_ROLEMEMBER('db_owner','sis_migrate') = 0 ALTER ROLE db_owner ADD MEMBER sis_migrate;
GRANT SELECT ON SCHEMA::dbo TO sis_runtime;
DECLARE @ct nvarchar(max);
SELECT @ct = STRING_AGG(CONVERT(nvarchar(max), N'GRANT VIEW CHANGE TRACKING ON dbo.'
              + QUOTENAME(OBJECT_NAME(object_id)) + N' TO sis_runtime;'), CHAR(10))
FROM sys.change_tracking_tables;
IF @ct IS NOT NULL EXEC sys.sp_executesql @ct;
GO

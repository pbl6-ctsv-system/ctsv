SET NOCOUNT ON;
IF DB_NAME() <> 'master' OR CONVERT(sysname,SERVERPROPERTY('ServerName')) <> 'sqlserver'
 OR @@SERVICENAME <> 'MSSQLSERVER' OR SERVERPROPERTY('InstanceName') IS NOT NULL
 OR EXISTS(SELECT 1 FROM sys.databases WHERE database_id>4)
 THROW 52910,'Expected empty S9 SQL host',1;
RESTORE VERIFYONLY FROM DISK='/tmp/ctsv.bak' WITH CHECKSUM,
 MOVE 'ctsv_dev' TO '/var/opt/mssql/data/ctsv_demo.mdf',
 MOVE 'ctsv_dev_log' TO '/var/opt/mssql/data/ctsv_demo.ldf';
RESTORE DATABASE ctsv_demo FROM DISK='/tmp/ctsv.bak' WITH CHECKSUM,
 MOVE 'ctsv_dev' TO '/var/opt/mssql/data/ctsv_demo.mdf',
 MOVE 'ctsv_dev_log' TO '/var/opt/mssql/data/ctsv_demo.ldf';
GO
DBCC CHECKDB('ctsv_demo') WITH NO_INFOMSGS, ALL_ERRORMSGS;
GO
USE ctsv_demo;
GO
SET XACT_ABORT ON;
IF DB_NAME()<>'ctsv_demo' OR ISNULL(CONVERT(sysname,SERVERPROPERTY('ServerName')),'')<>'sqlserver'
 OR @@SERVICENAME<>'MSSQLSERVER' OR SERVERPROPERTY('InstanceName') IS NOT NULL
 OR EXISTS(SELECT 1 FROM sys.databases WHERE database_id>4 AND name<>DB_NAME())
 OR NOT EXISTS(SELECT 1 FROM sys.extended_properties WHERE class=0 AND name='ctsv_dev_owner')
 OR ISNULL((SELECT TOP 1 version FROM dbo.flyway_schema_history ORDER BY installed_rank DESC),'')<>'145'
 OR EXISTS(SELECT 1 FROM dbo.flyway_schema_history WHERE success=0)
 OR EXISTS(SELECT 1 FROM dbo.tep_dinh_kem)
 OR EXISTS(SELECT 1 FROM dbo.yeu_cau_ky)
 OR EXISTS(SELECT 1 FROM dbo.dinh_danh_dang_nhap WHERE ma_nha_cung_cap<>'https://127.0.0.1:8443')
 OR NOT EXISTS(SELECT 1 FROM dbo.he_thong_ngoai WHERE ma='DEV-SIS-SYNC' AND loai_he_thong='SIS')
 OR SUSER_SID('ctsv_runtime') IS NULL OR USER_ID('ctsv_runtime') IS NOT NULL
 THROW 52911,'Expected newly restored S9 baseline',1;
BEGIN TRAN;
EXEC sys.sp_dropextendedproperty @name=N'ctsv_dev_owner';
EXEC sys.sp_addextendedproperty @name=N'ctsv_standalone',@value=N'S9-local';
UPDATE dbo.RefreshToken SET ThuHoiLuc=SYSUTCDATETIME() WHERE ThuHoiLuc IS NULL;
UPDATE dbo.dinh_danh_dang_nhap SET ma_nha_cung_cap=N'https://ctsv.home.arpa'
 WHERE ma_nha_cung_cap=N'https://127.0.0.1:8443';
IF @@ROWCOUNT<>1294 THROW 52912,'Unexpected issuer mapping count',1;
CREATE USER ctsv_runtime FOR LOGIN ctsv_runtime WITH DEFAULT_SCHEMA=dbo;
ALTER ROLE drl_form_runtime ADD MEMBER ctsv_runtime;
GRANT SELECT,INSERT,UPDATE,DELETE ON SCHEMA::dbo TO ctsv_runtime;
GRANT SELECT,INSERT,UPDATE,DELETE ON SCHEMA::shcn TO ctsv_runtime;
DENY INSERT,UPDATE,DELETE ON dbo.flyway_schema_history TO ctsv_runtime;
GRANT EXECUTE ON OBJECT::dbo.fn_hb_json_sha256 TO ctsv_runtime;
GRANT EXECUTE ON OBJECT::dbo.fn_hb_council_dataset TO ctsv_runtime;
GRANT EXECUTE ON OBJECT::dbo.fn_hbtt_council_dataset TO ctsv_runtime;
COMMIT;
GO

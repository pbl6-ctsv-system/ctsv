-- Owner-approved DEV metadata correction only. Not a Flyway migration or application seed.
SET NOCOUNT ON;
SET XACT_ABORT ON;
SET QUOTED_IDENTIFIER ON;
SET ANSI_NULLS ON;
SET ANSI_PADDING ON;
SET ANSI_WARNINGS ON;
SET ARITHABORT ON;
SET CONCAT_NULL_YIELDS_NULL ON;
SET NUMERIC_ROUNDABORT OFF;
IF DB_NAME()<>N'ctsv_dev' OR CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName'))<>N'DEV2022'
 THROW 51000,'Wrong DEV database/instance',1;
DECLARE @expected TABLE(id bigint PRIMARY KEY,code nvarchar(128));
INSERT @expected VALUES(1,N'DEV-2026-1'),(2,N'TLX-20261121-d94764'),(3,N'TLX-20261121-76a266'),(4,N'P10UI-20261122'),(5,N'SUPPORT-DEV-20261125');
IF (SELECT COUNT(*) FROM @expected x JOIN dbo.hoc_ky h ON h.id=x.id AND h.ma=x.code)=5
 AND NOT EXISTS(SELECT 1 FROM @expected x JOIN dbo.hoc_ky h ON h.id=x.id WHERE h.nam_hoc_nguon IS NOT NULL AND h.nam_hoc_nguon<>N'2026-2027')
 BEGIN
  DECLARE @backup nvarchar(4000)=N'D:\DevTools\SQL2022Data\MSSQL16.DEV2022\MSSQL\Backup\ctsv_dev_before_year_filter_'+CONVERT(char(8),GETDATE(),112)+N'_'+REPLACE(CONVERT(char(8),GETDATE(),108),N':',N'')+N'.bak';
  BACKUP DATABASE ctsv_dev TO DISK=@backup WITH COPY_ONLY,CHECKSUM;
  RESTORE VERIFYONLY FROM DISK=@backup WITH CHECKSUM;
  SELECT @backup backupPath;
 END
ELSE THROW 51000,'Semester identity/year mismatch: no data changed',1;

CREATE TABLE #proof(tableName sysname PRIMARY KEY,oldHash varbinary(32),newHash varbinary(32));
INSERT #proof(tableName) VALUES(N'mghp_quyet_dinh'),(N'mghp_phien_ban_qd'),(N'mghp_bien_ban'),(N'mghp_lien_ket_phien_ban_van_ban'),(N'yeu_cau_ky'),(N'buoc_ky'),(N'bien_nhan_ky'),(N'tep_ket_qua_ky'),(N'tep_dinh_kem'),(N'mghp_cong_bo'),(N'cong_sv_ket_qua_mghp');
DECLARE @table sysname,@sql nvarchar(max);
DECLARE beforeCursor CURSOR LOCAL FAST_FORWARD FOR SELECT tableName FROM #proof;
OPEN beforeCursor;FETCH NEXT FROM beforeCursor INTO @table;
WHILE @@FETCH_STATUS=0 BEGIN
 SET @sql=N'UPDATE #proof SET oldHash=HASHBYTES(''SHA2_256'',(SELECT * FROM dbo.'+QUOTENAME(@table)+N' ORDER BY id FOR JSON PATH,INCLUDE_NULL_VALUES)) WHERE tableName=@name';
 EXEC sp_executesql @sql,N'@name sysname',@table;FETCH NEXT FROM beforeCursor INTO @table;
END
CLOSE beforeCursor;DEALLOCATE beforeCursor;

BEGIN TRANSACTION;
DECLARE @changed TABLE(id bigint,oldYear nvarchar(512),newYear nvarchar(512));
-- Compare-and-set: do not overwrite user/SIS corrections made after preflight.
UPDATE h SET nam_hoc_nguon=N'2026-2027'
 OUTPUT inserted.id,deleted.nam_hoc_nguon,inserted.nam_hoc_nguon INTO @changed
 FROM dbo.hoc_ky h WITH(UPDLOCK,HOLDLOCK) JOIN @expected x ON x.id=h.id AND x.code=h.ma
 WHERE h.nam_hoc_nguon IS NULL;
IF EXISTS(SELECT 1 FROM @expected x JOIN dbo.hoc_ky h ON h.id=x.id WHERE h.nam_hoc_nguon<>N'2026-2027' OR h.nam_hoc_nguon IS NULL)
 THROW 51000,'Concurrent semester change: rolled back',1;
INSERT dbo.nhat_ky_thao_tac(su_kien_id,loai_chu_the_thao_tac,hanh_dong,loai_doi_tuong,doi_tuong_id,ly_do,thoi_diem_tao)
 SELECT NEWID(),N'system',N'DEV_SEMESTER_YEAR_BACKFILL',N'hoc_ky',CONVERT(nvarchar(20),id),N'Owner approved 27/11/2026: NULL -> 2026-2027; synthetic semesters 1-4 dated Sep2026-Jan2027; semester5 explicitly approved. No source dates/signed snapshots changed.',SYSDATETIMEOFFSET() FROM @changed;
DECLARE afterCursor CURSOR LOCAL FAST_FORWARD FOR SELECT tableName FROM #proof;
OPEN afterCursor;FETCH NEXT FROM afterCursor INTO @table;
WHILE @@FETCH_STATUS=0 BEGIN
 SET @sql=N'UPDATE #proof SET newHash=HASHBYTES(''SHA2_256'',(SELECT * FROM dbo.'+QUOTENAME(@table)+N' ORDER BY id FOR JSON PATH,INCLUDE_NULL_VALUES)) WHERE tableName=@name';
 EXEC sp_executesql @sql,N'@name sysname',@table;FETCH NEXT FROM afterCursor INTO @table;
END
CLOSE afterCursor;DEALLOCATE afterCursor;
IF EXISTS(SELECT 1 FROM #proof WHERE oldHash<>newHash OR oldHash IS NULL OR newHash IS NULL) THROW 51000,'Protected publication/signing data changed: rolled back',1;
COMMIT;
SELECT * FROM @changed;
SELECT tableName,CONVERT(varchar(64),oldHash,2) beforeSha256,CONVERT(varchar(64),newHash,2) afterSha256 FROM #proof;
SELECT id,ma,nam_hoc_nguon,ngay_bat_dau,ngay_ket_thuc FROM dbo.hoc_ky WHERE id IN(1,2,3,4,5);

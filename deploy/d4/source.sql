SET XACT_ABORT ON;
SET NOCOUNT ON;
IF DB_NAME() <> N'ctsv_demo' OR ISNULL(CONVERT(sysname,SERVERPROPERTY('ServerName')),N'') <> 'sqlserver'
    OR NOT EXISTS (SELECT 1 FROM sys.extended_properties WHERE class=0 AND name=N'D2Synthetic' AND CONVERT(sysname,value)=DB_NAME())
    OR DB_ID(N'sis_demo') IS NULL OR NOT EXISTS (SELECT 1 FROM sis_demo.sys.extended_properties WHERE class=0 AND name=N'D2Synthetic' AND CONVERT(sysname,value)='sis_demo')
    THROW 52400, 'D2 Integration required', 1;
BEGIN TRAN;
IF NOT EXISTS (SELECT 1 FROM dbo.he_thong_ngoai WHERE ma='SIMULATED')
    INSERT dbo.he_thong_ngoai(ma,ten,dang_hoat_dong,loai_he_thong) VALUES('SIMULATED',N'D4 synthetic SIS',1,N'SIS');
-- Upgrade only the original synthetic fixture, without changing the source ID or checkpoints.
UPDATE dbo.he_thong_ngoai SET loai_he_thong=N'SIS'
WHERE ma='SIMULATED' AND ten=N'D4 synthetic SIS' AND dang_hoat_dong=1 AND loai_he_thong IS NULL;
IF @@ROWCOUNT > 1 THROW 52402, 'Ambiguous synthetic source', 1;
IF NOT EXISTS (SELECT 1 FROM dbo.he_thong_ngoai WHERE ma='SIMULATED' AND ten=N'D4 synthetic SIS' AND dang_hoat_dong=1 AND loai_he_thong=N'SIS')
    THROW 52401, 'Unexpected synthetic source', 1;
SELECT id,ma,dang_hoat_dong FROM dbo.he_thong_ngoai WHERE ma='SIMULATED';
COMMIT;

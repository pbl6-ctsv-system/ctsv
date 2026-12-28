-- D2 only. An inactive synthetic source and a tracked SIS row, no accounts or SYNC.
SET NOCOUNT ON;
SET XACT_ABORT ON;
IF DB_NAME() NOT IN (N'ctsv_demo', N'sis_demo')
   OR ISNULL(CONVERT(sysname, SERVERPROPERTY('ServerName')), '') <> N'sqlserver'
   OR @@VERSION NOT LIKE '%Linux%'
   OR NOT EXISTS (SELECT 1 FROM sys.extended_properties WHERE class=0 AND name=N'D2Synthetic'
                  AND CONVERT(sysname,value)=DB_NAME())
    THROW 52080, 'Synthetic demo only.', 1;

DECLARE @code nvarchar(32)=N'D2-SIMULATED-001', @label nvarchar(80)=N'Dữ liệu giả D2';
IF DB_NAME()=N'ctsv_demo'
BEGIN
    IF NOT EXISTS (SELECT 1 FROM dbo.he_thong_ngoai WHERE ma=@code)
        INSERT dbo.he_thong_ngoai(ma,ten,dang_hoat_dong) VALUES(@code,@label,0);
END
ELSE
BEGIN
    IF NOT EXISTS (SELECT 1 FROM dbo.DanToc WHERE MaDanToc=@code)
        INSERT dbo.DanToc(MaDanToc,TenDanToc) VALUES(@code,@label);
END;

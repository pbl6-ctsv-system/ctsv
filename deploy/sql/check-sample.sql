SET NOCOUNT ON;
IF DB_NAME() NOT IN (N'ctsv_demo',N'sis_demo')
    OR NOT EXISTS (SELECT 1 FROM sys.extended_properties WHERE class=0 AND name=N'D2Synthetic'
                   AND CONVERT(sysname,value)=DB_NAME())
    THROW 52081, 'Synthetic database required.', 1;
DECLARE @code nvarchar(32)=N'D2-SIMULATED-001', @label nvarchar(80)=N'Dữ liệu giả D2';
IF DB_NAME()=N'ctsv_demo'
BEGIN
    IF (SELECT COUNT(*) FROM dbo.he_thong_ngoai WHERE ma=@code AND ten=@label AND dang_hoat_dong=0)<>1
        THROW 52082, 'CTSV demo row mismatch.', 1;
    SELECT id, HASHBYTES('SHA2_256',CONCAT(ma,ten,dang_hoat_dong)) AS sample_hash
    FROM dbo.he_thong_ngoai WHERE ma=@code;
END
ELSE
BEGIN
    IF (SELECT COUNT(*) FROM dbo.DanToc WHERE MaDanToc=@code AND TenDanToc=@label)<>1
        THROW 52083, 'SIS demo row mismatch.', 1;
    SELECT DanTocID, HASHBYTES('SHA2_256',CONCAT(MaDanToc,TenDanToc)) AS sample_hash,
           CHANGE_TRACKING_CURRENT_VERSION() AS ct FROM dbo.DanToc WHERE MaDanToc=@code;
END;

-- Owner-run DEV fixture only. Does not change passwords, migrations or other grants.
SET NOCOUNT ON;
SET XACT_ABORT ON;

IF DB_NAME()<>N'ctsv_dev'
 OR ISNULL(CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName')),N'')<>N'DEV2022'
 OR NOT EXISTS(SELECT 1 FROM sys.databases WHERE database_id=DB_ID() AND SUSER_SNAME(owner_sid)=ORIGINAL_LOGIN())
 OR NOT EXISTS(SELECT 1 FROM sys.extended_properties WHERE class=0 AND name=N'ctsv_dev_owner' AND CONVERT(nvarchar(128),value)=N'ctsv-local-dev-v1')
 THROW 51980,'Expected owned ctsv_dev on DEV2022 with DEV marker.',1;

BEGIN TRY
 BEGIN TRANSACTION;
 DECLARE @Users TABLE(id bigint PRIMARY KEY);
 INSERT @Users(id)
 SELECT DISTINCT u.id
 FROM dbo.TaiKhoan a WITH(HOLDLOCK)
 JOIN dbo.dinh_danh_dang_nhap d WITH(HOLDLOCK) ON d.ma_chu_the_dang_nhap=CONVERT(nvarchar(36),a.ID)
 JOIN dbo.nguoi_dung u WITH(UPDLOCK,HOLDLOCK) ON u.id=d.nguoi_dung_id
 WHERE a.TenDangNhapChuanHoa=N'dev.chuyenvien' AND a.TrangThai=1
  AND d.thoi_diem_xac_minh IS NOT NULL AND u.dang_hoat_dong=1 AND u.thoi_diem_xoa IS NULL
  AND u.dia_chi_email=N'dev.specialist@example.invalid';
 IF (SELECT COUNT(*) FROM @Users)<>1
  THROW 51980,'Expected one verified synthetic dev.chuyenvien identity; run DEV setup first.',1;
 IF (SELECT COUNT(*) FROM dbo.vai_tro WITH(HOLDLOCK) WHERE ma=N'hoc_bong_chuyen_vien' AND dang_hoat_dong=1)<>1
  THROW 51980,'Missing or ambiguous active Scholarship role; verify migrations.',1;

 DECLARE @UserId bigint=(SELECT id FROM @Users),
  @RoleId bigint=(SELECT id FROM dbo.vai_tro WHERE ma=N'hoc_bong_chuyen_vien' AND dang_hoat_dong=1),
  @Now datetimeoffset(7)=TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00'),@Created int=0;

 IF NOT EXISTS(SELECT 1 FROM dbo.phan_quyen_nguoi_dung WITH(UPDLOCK,HOLDLOCK)
  WHERE nguoi_dung_id=@UserId AND vai_tro_id=@RoleId AND ma_phan_he=N'HOC_BONG' AND don_vi_id IS NULL
   AND (hieu_luc_tu IS NULL OR hieu_luc_tu<=@Now) AND (hieu_luc_den IS NULL OR hieu_luc_den>@Now))
 BEGIN
  IF EXISTS(SELECT 1 FROM dbo.phan_quyen_nguoi_dung
   WHERE nguoi_dung_id=@UserId AND vai_tro_id=@RoleId AND ma_phan_he=N'HOC_BONG' AND don_vi_id IS NULL
    AND (hieu_luc_den IS NULL OR hieu_luc_den>@Now))
   THROW 51980,'Future grant exists; review it instead of overwriting.',1;
  -- Synthetic setup by the SQL owner, not an authenticated application-admin action.
  INSERT dbo.phan_quyen_nguoi_dung(nguoi_dung_id,vai_tro_id,ma_phan_he,don_vi_id,bao_gom_don_vi_con,hieu_luc_tu,hieu_luc_den,thoi_diem_tao)
  VALUES(@UserId,@RoleId,N'HOC_BONG',NULL,0,@Now,NULL,@Now);
  UPDATE dbo.nguoi_dung SET dang_hoat_dong=dang_hoat_dong WHERE id=@UserId;
  SET @Created=1;
 END;
 COMMIT TRANSACTION;
 SELECT N'dev.chuyenvien' AS username,N'hoc_bong_chuyen_vien' AS role_code,N'HOC_BONG' AS module_code,@Created AS created;
END TRY
BEGIN CATCH
 IF XACT_STATE()<>0 ROLLBACK TRANSACTION;
 THROW;
END CATCH;

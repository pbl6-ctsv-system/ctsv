-- Owner-run SQL in SSMS, DEV only. Grants specialist access; does not grant leadership/faculty roles.
USE [ctsv_dev];
SET NOCOUNT ON;
SET XACT_ABORT ON;
IF ISNULL(CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName')),N'')<>N'DEV2022'
 OR NOT EXISTS(SELECT 1 FROM sys.extended_properties WHERE class=0 AND name=N'ctsv_dev_owner' AND CONVERT(nvarchar(128),value)=N'ctsv-local-dev-v1')
 OR NOT EXISTS(SELECT 1 FROM sys.databases WHERE database_id=DB_ID() AND (SUSER_SNAME(owner_sid)=ORIGINAL_LOGIN() OR IS_SRVROLEMEMBER('sysadmin')=1))
 THROW 51980,N'Expected owned DEV database/instance/marker.',1;

BEGIN TRY
 BEGIN TRANSACTION;
 DECLARE @Now datetimeoffset(7)=TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00'),
  @Correlation uniqueidentifier=NEWID(),@AuthChanged bit=0;
 DECLARE @AccountId uniqueidentifier=(SELECT ID FROM dbo.TaiKhoan WITH(UPDLOCK,HOLDLOCK)
  WHERE TenDangNhapChuanHoa=N'dev.chuyenvien' AND TrangThai=1);
 IF @AccountId IS NULL THROW 51980,N'Missing active dev.chuyenvien account.',1;
 DECLARE @UserId bigint=(SELECT DISTINCT u.id FROM dbo.dinh_danh_dang_nhap d WITH(HOLDLOCK)
  JOIN dbo.nguoi_dung u WITH(UPDLOCK,HOLDLOCK) ON u.id=d.nguoi_dung_id
  WHERE d.ma_chu_the_dang_nhap=CONVERT(nvarchar(36),@AccountId) AND d.thoi_diem_xac_minh IS NOT NULL
   AND u.dang_hoat_dong=1 AND u.thoi_diem_xoa IS NULL);
 IF @UserId IS NULL THROW 51980,N'Missing verified Foundation identity.',1;

 DECLARE @Wanted TABLE(module_code nvarchar(128) PRIMARY KEY,role_code nvarchar(128) NOT NULL,role_id bigint NULL);
 INSERT @Wanted(module_code,role_code) VALUES(N'HOC_BONG',N'hoc_bong_chuyen_vien'),(N'SHCN',N'shcn_chuyen_vien');
 UPDATE w SET role_id=r.id FROM @Wanted w JOIN dbo.vai_tro r WITH(HOLDLOCK) ON r.ma=w.role_code AND r.dang_hoat_dong=1;
 IF EXISTS(SELECT 1 FROM @Wanted WHERE role_id IS NULL)
  THROW 51980,N'Missing active Foundation role; verify migrations, do not invent role IDs.',1;
 DECLARE @AuthRole bigint=(SELECT ID FROM dbo.VaiTro WITH(HOLDLOCK) WHERE MaVaiTro=N'shcn_chuyen_vien' AND TrangThai=1);
 IF @AuthRole IS NULL THROW 51980,N'Missing active SHCN Auth role.',1;
 IF NOT EXISTS(SELECT 1 FROM dbo.VaiTro_ChucNang e JOIN dbo.ChucNang c ON c.ID=e.ChucNangID
  WHERE e.VaiTroID=@AuthRole AND c.MaChucNang=N'shcn.dot.read' AND c.TrangThai=1)
  THROW 51980,N'Missing SHCN role-permission catalogue; verify V18/V70.',1;

 -- Refuse future grants instead of overwriting or creating overlapping access.
 IF EXISTS(SELECT 1 FROM @Wanted w JOIN dbo.phan_quyen_nguoi_dung p WITH(UPDLOCK,HOLDLOCK)
  ON p.nguoi_dung_id=@UserId AND p.vai_tro_id=w.role_id AND p.ma_phan_he=w.module_code AND p.don_vi_id IS NULL
  WHERE p.hieu_luc_tu>@Now AND (p.hieu_luc_den IS NULL OR p.hieu_luc_den>@Now))
  THROW 51980,N'Future grant exists; review before applying.',1;
 DECLARE @NewGrants TABLE(id bigint,role_id bigint,module_code nvarchar(128));
 INSERT dbo.phan_quyen_nguoi_dung(nguoi_dung_id,vai_tro_id,ma_phan_he,don_vi_id,bao_gom_don_vi_con,hieu_luc_tu,thoi_diem_tao)
 OUTPUT INSERTED.id,INSERTED.vai_tro_id,INSERTED.ma_phan_he INTO @NewGrants
 SELECT @UserId,w.role_id,w.module_code,NULL,0,@Now,@Now FROM @Wanted w
 WHERE NOT EXISTS(SELECT 1 FROM dbo.phan_quyen_nguoi_dung p WITH(UPDLOCK,HOLDLOCK)
  WHERE p.nguoi_dung_id=@UserId AND p.vai_tro_id=w.role_id AND p.ma_phan_he=w.module_code AND p.don_vi_id IS NULL
   AND (p.hieu_luc_tu IS NULL OR p.hieu_luc_tu<=@Now) AND (p.hieu_luc_den IS NULL OR p.hieu_luc_den>@Now));
 INSERT dbo.nhat_ky_thao_tac(su_kien_id,loai_chu_the_thao_tac,hanh_dong,loai_doi_tuong,doi_tuong_id,ma_lien_ket_yeu_cau,ly_do,thoi_diem_tao)
 SELECT NEWID(),N'system',N'DEV_ROLE_GRANTED',N'phan_quyen_nguoi_dung',CONVERT(nvarchar(128),g.id),@Correlation,
  N'Owner-run DEV specialist grant: '+g.module_code+N'; SQL login: '+ORIGINAL_LOGIN(),@Now FROM @NewGrants g;
 IF EXISTS(SELECT 1 FROM @NewGrants) UPDATE dbo.nguoi_dung SET dang_hoat_dong=dang_hoat_dong WHERE id=@UserId;

 -- SHCN additionally requires the Auth account-role membership; Foundation scope alone is insufficient.
 IF NOT EXISTS(SELECT 1 FROM dbo.TaiKhoan_VaiTro WITH(UPDLOCK,HOLDLOCK) WHERE TaiKhoanID=@AccountId AND VaiTroID=@AuthRole)
 BEGIN
  DECLARE @Before bigint=(SELECT PhienBanToken FROM dbo.TaiKhoan WHERE ID=@AccountId),@After bigint;
  SET @After=@Before+1;
  INSERT dbo.TaiKhoan_VaiTro(TaiKhoanID,VaiTroID) VALUES(@AccountId,@AuthRole);
  UPDATE dbo.TaiKhoan SET PhienBanToken=@After,ThoiDiemCapNhat=@Now WHERE ID=@AccountId;
  UPDATE dbo.RefreshToken SET ThuHoiLuc=@Now WHERE TaiKhoanID=@AccountId AND ThuHoiLuc IS NULL AND HetHanLuc>@Now;
  INSERT dbo.NhatKyAuth(SuKienID,MaTuongQuan,ThoiDiem,TacNhanHeThong,TaiKhoanDichID,HanhDong,LyDo,VaiTroID,PhienBanTokenTruoc,PhienBanTokenSau)
  VALUES(NEWID(),@Correlation,@Now,'dev-sql',@AccountId,'TOKENS_REVOKED',N'Owner-run DEV SHCN role grant',NULL,@Before,@After),
        (NEWID(),@Correlation,@Now,'dev-sql',@AccountId,'ACCOUNT_ROLE_GRANTED',N'Owner-run DEV SHCN role grant',@AuthRole,@Before,@After);
  SET @AuthChanged=1;
 END;
 COMMIT TRANSACTION;
 SELECT N'dev.chuyenvien' AS username,w.module_code,w.role_code,
  CASE WHEN EXISTS(SELECT 1 FROM @NewGrants g WHERE g.role_id=w.role_id AND g.module_code=w.module_code) THEN 1 ELSE 0 END AS foundation_grant_created,
  CASE WHEN w.module_code=N'SHCN' THEN @AuthChanged ELSE 0 END AS auth_role_created
 FROM @Wanted w;
END TRY
BEGIN CATCH
 IF XACT_STATE()<>0 ROLLBACK TRANSACTION;
 THROW;
END CATCH;

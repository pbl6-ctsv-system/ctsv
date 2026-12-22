-- Explicit local fixture mapping, not a migration of arbitrary users or a production seed.
SET NOCOUNT ON; SET XACT_ABORT ON;
SET ANSI_NULLS ON; SET QUOTED_IDENTIFIER ON; SET ANSI_PADDING ON; SET ANSI_WARNINGS ON;
SET ARITHABORT ON; SET CONCAT_NULL_YIELDS_NULL ON; SET NUMERIC_ROUNDABORT OFF;
IF DB_NAME() NOT IN ('ctsv_dev','ctsv_authz_upgrade_test_20261214') THROW 56981,'Wrong task database',1;
IF CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName'))<>'DEV2022' THROW 56981,'Wrong SQL instance',1;
IF NOT EXISTS(SELECT 1 FROM sys.databases WHERE database_id=DB_ID() AND owner_sid=SUSER_SID()) THROW 56981,'Wrong DB owner',1;
IF NOT EXISTS(SELECT 1 FROM sys.extended_properties WHERE class=0 AND name='ctsv_dev_owner' AND CONVERT(nvarchar(128),value)='ctsv-local-dev-v1') THROW 56981,'DEV owner marker missing',1;
IF DB_NAME()='ctsv_authz_upgrade_test_20261214' AND NOT EXISTS(SELECT 1 FROM sys.extended_properties WHERE class=0 AND name='ctsv_authz_upgrade_owner' AND CONVERT(nvarchar(128),value)='ctsv-authz-upgrade-20261214') THROW 56981,'Task clone marker missing',1;
IF (SELECT MAX(TRY_CONVERT(int,version)) FROM dbo.flyway_schema_history WHERE success=1)<>99 OR EXISTS(SELECT 1 FROM dbo.flyway_schema_history WHERE success=0) THROW 56981,'Expected validated V99',1;
BEGIN TRANSACTION;
BEGIN TRY
 DECLARE @lock int,@now datetimeoffset(7)=TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00');
 EXEC @lock=sys.sp_getapplock @Resource=N'ctsv:authz:admin-ctsv-guard',@LockMode='Exclusive',@LockOwner='Transaction',@LockTimeout=5000;
 IF @lock<0 OR @lock IS NULL THROW 56981,'Cannot lock authorization fixture',1;
 DECLARE @targets TABLE(user_id bigint PRIMARY KEY,email nvarchar(320),role_code nvarchar(128),module_code nvarchar(64));
 INSERT @targets VALUES(1,N'dev.admin@example.invalid',N'admin_ctsv',N'CTSV'),(3,N'dev.specialist@example.invalid',N'cv_ctsv',N'MGHP'),(4,N'dev.p11.phophong@example.invalid',N'pho_truong_phong',N'MGHP'),(5,N'dev.p11.phohieutruong@example.invalid',N'pho_hieu_truong',N'MGHP');
 IF (SELECT COUNT(*) FROM dbo.nguoi_dung u WITH(UPDLOCK,HOLDLOCK) JOIN @targets t ON t.user_id=u.id AND t.email=u.dia_chi_email WHERE u.dang_hoat_dong=1 AND u.thoi_diem_xoa IS NULL)<>4 THROW 56981,'DEV account/identity mismatch',1;
 IF EXISTS(SELECT 1 FROM @targets t WHERE NOT EXISTS(SELECT 1 FROM dbo.dinh_danh_dang_nhap d JOIN dbo.TaiKhoan a ON LOWER(CONVERT(varchar(36),a.ID)) COLLATE Latin1_General_100_BIN2=d.ma_chu_the_dang_nhap COLLATE Latin1_General_100_BIN2 WHERE d.nguoi_dung_id=t.user_id AND d.ma_nha_cung_cap=N'https://127.0.0.1:8443' AND d.thoi_diem_xac_minh IS NOT NULL AND a.TrangThai=1)) THROW 56981,'Verified active L0 identity required',1;
 IF (SELECT COUNT(*) FROM dbo.vai_tro r JOIN @targets t ON t.role_code=r.ma WHERE r.cach_gan=N'GAN_TRUC_TIEP' AND r.dang_hoat_dong=1)<>4 THROW 56981,'Canonical direct roles required',1;
 -- These two existing DEV signers had no can_bo binding. Never bind them to an unrelated SIS employee.
 INSERT dbo.can_bo(nguoi_dung_id,ma_cb,ho_ten,dia_chi_email,dang_hien_dien_nguon,trang_thai_chuan_hoa)
 SELECT u.id,N'AUTHZ-20261214-'+CONVERT(nvarchar(20),u.id),u.ho_ten,u.dia_chi_email,1,N'verified'
 FROM dbo.nguoi_dung u WHERE u.id IN(4,5) AND NOT EXISTS(SELECT 1 FROM dbo.can_bo cb WHERE cb.nguoi_dung_id=u.id);
 IF EXISTS(SELECT 1 FROM @targets t WHERE t.module_code=N'MGHP' AND (SELECT COUNT(*) FROM dbo.can_bo cb WHERE cb.nguoi_dung_id=t.user_id)<>1) THROW 56981,'Unique staff binding required',1;
 DECLARE @created TABLE(id bigint,user_id bigint,role_id bigint,module_code nvarchar(64));
 INSERT dbo.phan_quyen_nguoi_dung(nguoi_dung_id,vai_tro_id,ma_phan_he,don_vi_id,bao_gom_don_vi_con,hieu_luc_tu,hieu_luc_den,nguoi_cap_quyen_id,thoi_diem_tao,la_grant_chuan)
 OUTPUT inserted.id,inserted.nguoi_dung_id,inserted.vai_tro_id,inserted.ma_phan_he INTO @created
 SELECT t.user_id,r.id,t.module_code,NULL,0,@now,NULL,1,@now,1 FROM @targets t JOIN dbo.vai_tro r ON r.ma=t.role_code
 WHERE NOT EXISTS(SELECT 1 FROM dbo.phan_quyen_nguoi_dung p WHERE p.nguoi_dung_id=t.user_id AND p.vai_tro_id=r.id AND p.ma_phan_he=t.module_code AND p.la_grant_chuan=1 AND (p.hieu_luc_den IS NULL OR p.hieu_luc_den>@now));
 UPDATE u SET authz_version=authz_version+1,thoi_diem_cap_nhat=@now FROM dbo.nguoi_dung u WHERE EXISTS(SELECT 1 FROM @created c WHERE c.user_id=u.id);
 INSERT dbo.nhat_ky_phan_quyen(actor_user_id,target_type,target_id,action,before_snapshot,after_snapshot,reason,correlation_id,created_at)
 SELECT 1,N'GRANT',CONVERT(nvarchar(20),c.id),N'GRANT_CREATE',NULL,(SELECT CONVERT(varchar(20),c.id) grantId,CONVERT(varchar(20),c.user_id) userId,r.ma roleCode,c.module_code moduleCode,CONVERT(varchar(42),@now,127) effectiveFrom FOR JSON PATH,WITHOUT_ARRAY_WRAPPER),N'Owner AUTHZ-20261214: canonical DEV mapping; preserve all MGHP dossiers/PDF',NEWID(),@now FROM @created c JOIN dbo.vai_tro r ON r.id=c.role_id;
 COMMIT;
 SELECT DB_NAME() database_name,(SELECT COUNT(*) FROM @created) created_grants,(SELECT COUNT(*) FROM dbo.can_bo WHERE ma_cb LIKE N'AUTHZ-20261214-%') task_staff_bindings;
END TRY
BEGIN CATCH
 IF @@TRANCOUNT>0 ROLLBACK;
 THROW;
END CATCH;

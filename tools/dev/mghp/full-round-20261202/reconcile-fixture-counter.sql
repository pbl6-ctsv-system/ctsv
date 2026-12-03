-- Repair only stale test-fixture allocation metadata; never alter a policy/result/history row.
SET NOCOUNT ON; SET XACT_ABORT ON;
IF DB_NAME()<>N'ctsv_dev' OR NOT EXISTS(SELECT 1 FROM sys.extended_properties WHERE class=0 AND name=N'ctsv_dev_owner' AND CONVERT(nvarchar(128),value)=N'ctsv-local-dev-v1') THROW 51990,N'Wrong DEV',1;
BEGIN TRY BEGIN TRANSACTION;
DECLARE @locked int; EXEC @locked=sys.sp_getapplock @Resource=N'ctsv.mghp.configuration',@LockMode='Exclusive',@LockOwner='Transaction',@LockTimeout=5000;
IF @locked<0 THROW 51990,N'Configuration busy',1;
IF NOT EXISTS(SELECT 1 FROM dbo.mghp_policy_catalog_root WITH(UPDLOCK,HOLDLOCK) WHERE policy_id=2 AND next_physical_number=5)
 OR NOT EXISTS(SELECT 1 FROM dbo.mghp_phien_ban_chinh_sach p WHERE p.id=10025 AND p.chinh_sach_id=2 AND p.phien_ban=5 AND p.ten_tai_thoi_diem_chot=N'SYNTHETIC EL · Sinh viên khuyết tật' AND NOT EXISTS(SELECT 1 FROM dbo.mghp_policy_content_revision r WHERE r.physical_id=p.id))
 OR (SELECT MAX(phien_ban) FROM dbo.mghp_phien_ban_chinh_sach WHERE chinh_sach_id=2)<>5 THROW 51990,N'Fixture counter evidence differs; stop',1;
UPDATE dbo.mghp_policy_catalog_root SET next_physical_number=6 WHERE policy_id=2 AND next_physical_number=5;
DECLARE @actor bigint=(SELECT d.nguoi_dung_id FROM dbo.TaiKhoan a JOIN dbo.dinh_danh_dang_nhap d ON d.ma_chu_the_dang_nhap=CONVERT(nvarchar(36),a.ID) WHERE a.TenDangNhapChuanHoa=N'dev.chuyenvien');
INSERT dbo.nhat_ky_thao_tac(su_kien_id,loai_chu_the_thao_tac,nguoi_dung_id,hanh_dong,loai_doi_tuong,doi_tuong_id,ly_do,thoi_diem_tao)
 VALUES(NEWID(),N'user',@actor,N'DEV_FIXTURE_COUNTER_RECONCILE',N'mghp_policy_catalog_root',N'2',N'FR20261202: orphan test policy 10025 (30/11) occupies physical 5; advance only next physical 5 -> 6. No policy content/history/result changed.',SYSDATETIMEOFFSET());
COMMIT;
SELECT N'M2 fixture next physical 5 -> 6; no content/result changed' result;
END TRY BEGIN CATCH IF @@TRANCOUNT>0 ROLLBACK; THROW; END CATCH;

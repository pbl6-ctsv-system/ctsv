-- ctsv.shcn.dev.legacy-faculty-2520 v1.0.0, owner-authorized DEV data import.
-- Run only through Import-LegacyFaculty2520.ps1 in its serializable transaction.
-- @p0 source ID; @p1 actual import user; @p2 actual import account;
-- @p3 stable operation UUID; @p4 source-derived JSON plan; @p5 provenance reason.
SET NOCOUNT ON;
SET XACT_ABORT ON;
SET LOCK_TIMEOUT 10000;
SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
SET ANSI_PADDING ON;
SET ANSI_WARNINGS ON;
SET ARITHABORT ON;
SET CONCAT_NULL_YIELDS_NULL ON;
SET NUMERIC_ROUNDABORT OFF;
IF @@TRANCOUNT<>1 THROW 52920,'An explicit import transaction is required.',1;
IF DB_NAME()<>N'ctsv_dev' OR CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName'))<>N'DEV2022'
 OR NOT EXISTS(SELECT 1 FROM sys.databases WHERE database_id=DB_ID() AND SUSER_SNAME(owner_sid)=SUSER_SNAME() AND compatibility_level=160 AND collation_name=N'Vietnamese_100_CI_AS_SC')
 OR NOT EXISTS(SELECT 1 FROM sys.extended_properties WHERE class=0 AND name=N'ctsv_dev_owner' AND CONVERT(nvarchar(128),value)=N'ctsv-local-dev-v1')
 THROW 52920,'Exact owned DEV target required.',1;
IF NOT EXISTS(SELECT 1 FROM dbo.he_thong_ngoai WITH(HOLDLOCK) WHERE id=@p0 AND ma=N'DEV-SIS-SYNC' AND loai_he_thong=N'SIS' AND dang_hoat_dong=1)
 OR (SELECT COUNT_BIG(*) FROM dbo.dong_bo_trang_thai WITH(HOLDLOCK) WHERE he_thong_nguon_id=@p0)<>27
 OR EXISTS(SELECT 1 FROM dbo.dong_bo_trang_thai WITH(HOLDLOCK) WHERE he_thong_nguon_id=@p0 AND (source_epoch<>'8d562d07-9e01-433e-819c-f811e843857b' OR dang_ghi_do=1 OR ma_loi_cuoi IS NOT NULL))
 OR (SELECT COUNT(DISTINCT ct_version) FROM dbo.dong_bo_trang_thai WITH(HOLDLOCK) WHERE he_thong_nguon_id=@p0)<>1
 THROW 52920,'Verified source epoch/checkpoints required.',1;
IF (SELECT COUNT_BIG(*) FROM dbo.hoc_ky WITH(HOLDLOCK) WHERE id=10110 AND he_thong_nguon_id=@p0 AND ma=N'2520' AND nam_hoc_nguon=N'2025-2026' AND ma_dinh_danh_ben_ngoai=N'17' AND dang_hien_dien_nguon=1)<>1
 THROW 52920,'Reviewed HK2 semester identity changed.',1;
IF (SELECT COUNT_BIG(*) FROM dbo.phan_cong_co_van_lop WITH(HOLDLOCK) WHERE he_thong_nguon_id=@p0 AND hoc_ky_id=10110 AND dang_hien_dien_nguon=1)<>482
 THROW 52920,'Reviewed source row count changed.',1;
IF NOT EXISTS(SELECT 1 FROM dbo.TaiKhoan a WITH(HOLDLOCK) JOIN dbo.dinh_danh_dang_nhap i WITH(HOLDLOCK) ON i.ma_chu_the_dang_nhap=LOWER(CONVERT(varchar(36),a.ID)) AND i.ma_nha_cung_cap=N'https://127.0.0.1:8443' JOIN dbo.nguoi_dung u WITH(HOLDLOCK) ON u.id=i.nguoi_dung_id WHERE LOWER(CONVERT(varchar(36),a.ID))=@p2 AND u.id=@p1 AND a.TenDangNhap=N'11088' AND a.TrangThai=1 AND u.dang_hoat_dong=1 AND u.thoi_diem_xoa IS NULL AND i.thoi_diem_xac_minh IS NOT NULL)
 THROW 52920,'Verified actual import actor required.',1;
DECLARE @lock int;
EXEC @lock=sys.sp_getapplock @Resource=N'shcn.dev.legacy-faculty.2025-2026.2520.v1',@LockMode='Exclusive',@LockOwner='Transaction',@LockTimeout=10000;
IF @lock<0 THROW 52920,'Another legacy import is running.',1;

DECLARE @source TABLE(faculty varchar(32),maLop varchar(32),maGiaoVien varchar(32),sourceAssignmentId nvarchar(128),sourceAssignmentLocalId nvarchar(32));
IF EXISTS(
 SELECT 1 FROM dbo.phan_cong_co_van_lop p WITH(HOLDLOCK)
 LEFT JOIN dbo.lop_sinh_hoat l WITH(HOLDLOCK) ON l.id=p.lop_id AND l.he_thong_nguon_id=p.he_thong_nguon_id
 LEFT JOIN dbo.don_vi f WITH(HOLDLOCK) ON f.id=l.khoa_quan_ly_id AND f.he_thong_nguon_id=p.he_thong_nguon_id
 LEFT JOIN dbo.can_bo c WITH(HOLDLOCK) ON c.id=p.can_bo_chu_nhiem_id AND c.he_thong_nguon_id=p.he_thong_nguon_id
 WHERE p.he_thong_nguon_id=@p0 AND p.hoc_ky_id=10110 AND p.dang_hien_dien_nguon=1 AND p.can_bo_chu_nhiem_id IS NOT NULL
 AND (l.id IS NULL OR l.dang_hien_dien_nguon<>1 OR f.id IS NULL OR f.dang_hien_dien_nguon<>1 OR TRIM(f.ma_bo_phan_nguon)<>N'199' OR c.id IS NULL OR c.dang_hien_dien_nguon<>1
 OR l.ma IS NULL OR c.ma_cb IS NULL OR f.ma IS NULL OR l.ma<>TRIM(l.ma) OR c.ma_cb<>TRIM(c.ma_cb)
 OR DATALENGTH(l.ma)>64 OR DATALENGTH(c.ma_cb)>64 OR DATALENGTH(f.ma)>64
 OR CONVERT(nvarchar(128),CONVERT(varchar(32),l.ma)) COLLATE Latin1_General_100_BIN2<>l.ma COLLATE Latin1_General_100_BIN2
 OR CONVERT(nvarchar(128),CONVERT(varchar(32),c.ma_cb)) COLLATE Latin1_General_100_BIN2<>c.ma_cb COLLATE Latin1_General_100_BIN2
 OR (SELECT COUNT_BIG(*) FROM dbo.lop_sinh_hoat x WITH(HOLDLOCK) WHERE x.he_thong_nguon_id=@p0 AND x.ma=l.ma)<>1
 OR (SELECT COUNT_BIG(*) FROM dbo.can_bo x WITH(HOLDLOCK) WHERE x.he_thong_nguon_id=@p0 AND x.ma_cb=c.ma_cb)<>1))
 THROW 52920,'Missing/ambiguous/lossy source mappings; no historical teacher may be replaced.',1;
INSERT @source
 SELECT f.ma,l.ma,c.ma_cb,p.ma_dinh_danh_ben_ngoai,CONVERT(nvarchar(32),p.id)
 FROM dbo.phan_cong_co_van_lop p WITH(HOLDLOCK)
 JOIN dbo.lop_sinh_hoat l WITH(HOLDLOCK) ON l.id=p.lop_id AND l.he_thong_nguon_id=p.he_thong_nguon_id
 JOIN dbo.don_vi f WITH(HOLDLOCK) ON f.id=l.khoa_quan_ly_id AND f.he_thong_nguon_id=p.he_thong_nguon_id
 JOIN dbo.can_bo c WITH(HOLDLOCK) ON c.id=p.can_bo_chu_nhiem_id AND c.he_thong_nguon_id=p.he_thong_nguon_id
 WHERE p.he_thong_nguon_id=@p0 AND p.hoc_ky_id=10110 AND p.dang_hien_dien_nguon=1 AND p.can_bo_chu_nhiem_id IS NOT NULL;
IF (SELECT COUNT_BIG(*) FROM @source)<>470 OR (SELECT COUNT(DISTINCT faculty) FROM @source)<>9 OR EXISTS(SELECT maLop FROM @source GROUP BY maLop HAVING COUNT_BIG(*)<>1)
 THROW 52920,'Expected 470 unambiguous assignments in nine faculties.',1;
DECLARE @wanted TABLE(faculty varchar(32),maLop varchar(32),maGiaoVien varchar(32),sourceAssignmentId nvarchar(128),sourceAssignmentLocalId nvarchar(32),ghiChu nvarchar(max));
INSERT @wanted SELECT faculty,maLop,maGiaoVien,sourceAssignmentId,sourceAssignmentLocalId,ghiChu
 FROM OPENJSON(@p4) WITH(faculty varchar(32),maLop varchar(32),maGiaoVien varchar(32),sourceAssignmentId nvarchar(128),sourceAssignmentLocalId nvarchar(32),ghiChu nvarchar(max));
IF (SELECT COUNT_BIG(*) FROM @wanted)<>470
 OR EXISTS(SELECT * FROM @source EXCEPT SELECT faculty,maLop,maGiaoVien,sourceAssignmentId,sourceAssignmentLocalId FROM @wanted)
 OR EXISTS(SELECT faculty,maLop,maGiaoVien,sourceAssignmentId,sourceAssignmentLocalId FROM @wanted EXCEPT SELECT * FROM @source)
 OR EXISTS(SELECT 1 FROM @wanted WHERE ghiChu IS NULL OR CHARINDEX(N'mã kỳ 2520',ghiChu)=0 OR CHARINDEX(N'source ID '+sourceAssignmentId+N', CTSV ID '+sourceAssignmentLocalId,ghiChu)=0)
 THROW 52920,'The reviewed plan differs from the exact live source.',1;

DECLARE @roots TABLE(id bigint,faculty varchar(32));
INSERT @roots SELECT id,ma_khoa FROM shcn.shcn_danh_sach_phan_cong_khoa WITH(UPDLOCK,HOLDLOCK) WHERE nam_hoc=N'2025-2026';
DECLARE @reused bit=0,@now datetimeoffset(7)=TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00');
IF EXISTS(SELECT 1 FROM @roots)
BEGIN
 IF (SELECT COUNT_BIG(*) FROM @roots)<>9
 OR EXISTS(SELECT 1 FROM shcn.shcn_danh_sach_phan_cong_khoa r JOIN @roots x ON x.id=r.id WHERE r.trang_thai<>'DA_GUI_CHUYEN_VIEN' OR r.ly_do_dieu_chinh<>@p5 OR r.ma_nguoi_lap<>@p2 OR r.phien_ban<>1 OR r.ma_danh_sach_truoc IS NOT NULL)
 OR (SELECT COUNT_BIG(*) FROM dbo.nhat_ky_thao_tac WITH(HOLDLOCK) WHERE ma_lien_ket_yeu_cau=@p3 AND hanh_dong=N'SHCN_DEV_LEGACY_FACULTY_IMPORTED')<>9
 OR (SELECT COUNT_BIG(*) FROM shcn.shcn_phan_cong_gvcn_khoa d JOIN @roots r ON r.id=d.ma_danh_sach_khoa)<>470
 OR EXISTS(SELECT r.faculty,d.ma_lop,d.ma_giao_vien,d.ghi_chu FROM shcn.shcn_phan_cong_gvcn_khoa d JOIN @roots r ON r.id=d.ma_danh_sach_khoa EXCEPT SELECT faculty,maLop,maGiaoVien,ghiChu FROM @wanted)
 OR EXISTS(SELECT faculty,maLop,maGiaoVien,ghiChu FROM @wanted EXCEPT SELECT r.faculty,d.ma_lop,d.ma_giao_vien,d.ghi_chu FROM shcn.shcn_phan_cong_gvcn_khoa d JOIN @roots r ON r.id=d.ma_danh_sach_khoa)
 THROW 52920,'Existing owner data or a changed prior import must be preserved for review.',1;
 SET @reused=1;
END
ELSE
BEGIN
 IF EXISTS(SELECT 1 FROM shcn.shcn_danh_sach_phan_cong_tong_hop WITH(HOLDLOCK) WHERE nam_hoc=N'2025-2026')
 THROW 52920,'Existing consolidated workflow requires separate review.',1;
 INSERT shcn.shcn_danh_sach_phan_cong_khoa(ma_khoa,nam_hoc,phien_ban,ma_danh_sach_truoc,hieu_luc_tu,hieu_luc_den,trang_thai,ma_nguoi_lap,ngay_gui_chuyen_vien,ly_do_dieu_chinh,ngay_tao,ngay_cap_nhat)
 OUTPUT inserted.id,inserted.ma_khoa INTO @roots
 SELECT DISTINCT faculty,N'2025-2026',1,NULL,@now,NULL,'NHAP',@p2,NULL,@p5,@now,@now FROM @source;
 INSERT shcn.shcn_phan_cong_gvcn_khoa(ma_danh_sach_khoa,ma_lop,ma_giao_vien,ghi_chu,ngay_tao,ngay_cap_nhat)
 SELECT r.id,s.maLop,s.maGiaoVien,w.ghiChu,@now,@now FROM @source s JOIN @roots r ON r.faculty=s.faculty JOIN @wanted w ON w.faculty=s.faculty AND w.maLop=s.maLop;
 IF @@ROWCOUNT<>470 THROW 52920,'Import line count changed.',1;
 -- This is a DEV legacy import receipt, not a BGH approval or a historical signature.
 UPDATE r SET trang_thai='DA_GUI_CHUYEN_VIEN',ngay_gui_chuyen_vien=@now,hieu_luc_tu=@now,ngay_cap_nhat=@now
 FROM shcn.shcn_danh_sach_phan_cong_khoa r JOIN @roots x ON x.id=r.id WHERE r.trang_thai='NHAP';
 IF @@ROWCOUNT<>9 THROW 52920,'Import faculty count changed.',1;
 INSERT dbo.nhat_ky_thao_tac(su_kien_id,loai_chu_the_thao_tac,nguoi_dung_id,hanh_dong,loai_doi_tuong,doi_tuong_id,ma_lien_ket_yeu_cau,ly_do,thoi_diem_tao)
 SELECT NEWID(),N'dev_maintenance',@p1,N'SHCN_DEV_LEGACY_FACULTY_IMPORTED',N'shcn_danh_sach_phan_cong_khoa',CONVERT(nvarchar(32),id),@p3,@p5,@now FROM @roots;
END;
SELECT r.id,r.ma_khoa faculty,r.phien_ban version,r.trang_thai status,COUNT_BIG(d.id) assignments,@reused reused
 FROM @roots x JOIN shcn.shcn_danh_sach_phan_cong_khoa r ON r.id=x.id
 JOIN shcn.shcn_phan_cong_gvcn_khoa d ON d.ma_danh_sach_khoa=r.id
 GROUP BY r.id,r.ma_khoa,r.phien_ban,r.trang_thai ORDER BY r.ma_khoa;

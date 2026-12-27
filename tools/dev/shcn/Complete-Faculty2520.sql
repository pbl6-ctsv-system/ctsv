-- ctsv.shcn.dev.complete-faculty-2520 v1.0.0; owner 25/12/2026: only 482 source classes.
-- @p0 source ID; @p1 actual import user; @p2 actual import account; @p3 operation UUID;
-- @p4 complete saved plan JSON; @p5 original roots/CAS JSON; @p6 new provenance reason.
-- Run only in the wrapper's serializable transaction. No source/auth/signing mutation.
SET NOCOUNT ON; SET XACT_ABORT ON; SET LOCK_TIMEOUT 10000;
SET ANSI_NULLS ON; SET QUOTED_IDENTIFIER ON; SET ANSI_PADDING ON;
SET ANSI_WARNINGS ON; SET ARITHABORT ON; SET CONCAT_NULL_YIELDS_NULL ON; SET NUMERIC_ROUNDABORT OFF;
IF @@TRANCOUNT<>1 OR DB_NAME()<>N'ctsv_dev' OR CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName'))<>N'DEV2022'
 OR NOT EXISTS(SELECT 1 FROM sys.databases WHERE database_id=DB_ID() AND SUSER_SNAME(owner_sid)=SUSER_SNAME() AND compatibility_level=160 AND collation_name=N'Vietnamese_100_CI_AS_SC')
 OR NOT EXISTS(SELECT 1 FROM sys.extended_properties WHERE class=0 AND name=N'ctsv_dev_owner' AND CONVERT(nvarchar(128),value)=N'ctsv-local-dev-v1')
 THROW 52930,'Owned DEV target and explicit transaction required.',1;
IF (SELECT COUNT_BIG(*) FROM dbo.dong_bo_trang_thai WITH(HOLDLOCK) WHERE he_thong_nguon_id=@p0)<>27
 OR EXISTS(SELECT 1 FROM dbo.dong_bo_trang_thai WITH(HOLDLOCK) WHERE he_thong_nguon_id=@p0 AND (source_epoch<>'8d562d07-9e01-433e-819c-f811e843857b' OR dang_ghi_do=1 OR ma_loi_cuoi IS NOT NULL))
 OR (SELECT COUNT(DISTINCT ct_version) FROM dbo.dong_bo_trang_thai WITH(HOLDLOCK) WHERE he_thong_nguon_id=@p0)<>1
 THROW 52930,'Clean reviewed source epoch required.',1;
IF NOT EXISTS(SELECT 1 FROM dbo.hoc_ky WITH(HOLDLOCK) WHERE id=10110 AND ma=N'2520' AND nam_hoc_nguon=N'2025-2026' AND ma_dinh_danh_ben_ngoai=N'17' AND he_thong_nguon_id=@p0 AND dang_hien_dien_nguon=1)
 THROW 52930,'Exact owner-selected semester required.',1;
IF NOT EXISTS(SELECT 1 FROM dbo.TaiKhoan a WITH(HOLDLOCK) JOIN dbo.dinh_danh_dang_nhap i WITH(HOLDLOCK) ON i.ma_chu_the_dang_nhap=LOWER(CONVERT(varchar(36),a.ID)) AND i.ma_nha_cung_cap=N'https://127.0.0.1:8443' JOIN dbo.nguoi_dung u WITH(HOLDLOCK) ON u.id=i.nguoi_dung_id WHERE LOWER(CONVERT(varchar(36),a.ID))=@p2 AND u.id=@p1 AND a.TenDangNhap=N'11088' AND a.TrangThai=1 AND u.dang_hoat_dong=1 AND u.thoi_diem_xoa IS NULL AND i.thoi_diem_xac_minh IS NOT NULL)
 THROW 52930,'Verified actual DEV import actor required.',1;
DECLARE @lock int;
EXEC @lock=sys.sp_getapplock @Resource=N'shcn.dev.legacy-faculty.2025-2026.2520.v1',@LockMode='Exclusive',@LockOwner='Transaction',@LockTimeout=10000;
IF @lock<0 THROW 52930,'A related DEV import is running.',1;
IF EXISTS(SELECT 1 FROM shcn.shcn_danh_sach_phan_cong_tong_hop WITH(UPDLOCK,HOLDLOCK) WHERE nam_hoc=N'2025-2026')
 THROW 52930,'A consolidated workflow now exists; preserve it for review.',1;

DECLARE @scope TABLE(faculty varchar(32),maLop varchar(32),sourceTeacher varchar(32) NULL);
INSERT @scope
 SELECT f.ma,l.ma,c.ma_cb FROM dbo.phan_cong_co_van_lop p WITH(HOLDLOCK)
 JOIN dbo.hoc_ky h WITH(HOLDLOCK) ON h.id=p.hoc_ky_id AND h.he_thong_nguon_id=p.he_thong_nguon_id AND h.dang_hien_dien_nguon=1
 JOIN dbo.lop_sinh_hoat l WITH(HOLDLOCK) ON l.id=p.lop_id AND l.he_thong_nguon_id=p.he_thong_nguon_id AND l.dang_hien_dien_nguon=1
 JOIN dbo.don_vi f WITH(HOLDLOCK) ON f.id=l.khoa_quan_ly_id AND f.he_thong_nguon_id=p.he_thong_nguon_id AND f.dang_hien_dien_nguon=1 AND TRIM(f.ma_bo_phan_nguon)=N'199'
 LEFT JOIN dbo.can_bo c WITH(HOLDLOCK) ON c.id=p.can_bo_chu_nhiem_id AND c.he_thong_nguon_id=p.he_thong_nguon_id
 WHERE p.he_thong_nguon_id=@p0 AND p.dang_hien_dien_nguon=1 AND h.id=10110;
IF (SELECT COUNT_BIG(*) FROM @scope)<>482 OR (SELECT COUNT(sourceTeacher) FROM @scope)<>470 OR EXISTS(SELECT maLop FROM @scope GROUP BY maLop HAVING COUNT_BIG(*)<>1)
 THROW 52930,'Reviewed 482 classes / 470 source GVCN changed.',1;
DECLARE @wanted TABLE(faculty varchar(32),maLop varchar(32),maGiaoVien varchar(32),ghiChu nvarchar(max),origin varchar(40));
INSERT @wanted SELECT faculty,maLop,maGiaoVien,ghiChu,origin FROM OPENJSON(@p4) WITH(faculty varchar(32),maLop varchar(32),maGiaoVien varchar(32),ghiChu nvarchar(max),origin varchar(40));
IF (SELECT COUNT_BIG(*) FROM @wanted)<>482 OR (SELECT COUNT_BIG(*) FROM @wanted WHERE origin='DEV_RANDOM_SAME_FACULTY')<>12
 OR (SELECT COUNT_BIG(*) FROM @wanted WHERE origin='EXISTING_LEGACY')<>470
 OR EXISTS(SELECT maLop FROM @wanted GROUP BY maLop HAVING COUNT_BIG(*)<>1)
 OR EXISTS(SELECT faculty,maLop FROM @scope EXCEPT SELECT faculty,maLop FROM @wanted)
 OR EXISTS(SELECT faculty,maLop FROM @wanted EXCEPT SELECT faculty,maLop FROM @scope)
 OR EXISTS(SELECT 1 FROM @wanted w JOIN @scope s ON s.maLop=w.maLop WHERE (s.sourceTeacher IS NOT NULL AND (w.origin<>'EXISTING_LEGACY' OR w.maGiaoVien<>s.sourceTeacher)) OR (s.sourceTeacher IS NULL AND w.origin<>'DEV_RANDOM_SAME_FACULTY'))
 THROW 52930,'The plan must preserve all 470 source relations and fill only the 12 source gaps.',1;
IF EXISTS(
 SELECT 1 FROM @wanted w
 LEFT JOIN dbo.don_vi f WITH(HOLDLOCK) ON f.ma=w.faculty AND f.he_thong_nguon_id=@p0 AND f.dang_hien_dien_nguon=1
 LEFT JOIN dbo.can_bo c WITH(HOLDLOCK) ON c.ma_cb=w.maGiaoVien AND c.he_thong_nguon_id=@p0
 WHERE w.origin='DEV_RANDOM_SAME_FACULTY' AND
 (c.id IS NULL OR c.don_vi_nguon_id<>f.id OR f.id IS NULL OR c.dang_hien_dien_nguon<>1 OR ISNULL(c.huu_tri_nguon,N'0')=N'1' OR ISNULL(c.het_hieu_luc_nguon,N'0')=N'1'
 OR (SELECT COUNT_BIG(*) FROM dbo.can_bo x WITH(HOLDLOCK) WHERE x.he_thong_nguon_id=@p0 AND x.ma_cb=w.maGiaoVien)<>1
 OR CONVERT(nvarchar(128),CONVERT(varchar(32),c.ma_cb)) COLLATE Latin1_General_100_BIN2<>c.ma_cb COLLATE Latin1_General_100_BIN2
 OR w.ghiChu IS NULL OR CHARINDEX(N'ngẫu nhiên',w.ghiChu)=0 OR CHARINDEX(N'2520',w.ghiChu)=0))
 THROW 52930,'New random assignments require existing selectable same-faculty teachers and provenance.',1;
DECLARE @original TABLE(id bigint,faculty varchar(32),token varchar(16));
INSERT @original SELECT id,faculty,token FROM OPENJSON(@p5) WITH(id bigint,faculty varchar(32),token varchar(16));
IF (SELECT COUNT_BIG(*) FROM @original)<>9
 OR (SELECT COUNT_BIG(*) FROM shcn.shcn_phan_cong_gvcn_khoa d WITH(HOLDLOCK) JOIN @original r ON r.id=d.ma_danh_sach_khoa)<>470
 OR EXISTS(SELECT o.faculty,d.ma_lop,d.ma_giao_vien,d.ghi_chu FROM @original o JOIN shcn.shcn_phan_cong_gvcn_khoa d WITH(HOLDLOCK) ON d.ma_danh_sach_khoa=o.id EXCEPT SELECT faculty,maLop,maGiaoVien,ghiChu FROM @wanted WHERE origin='EXISTING_LEGACY')
 OR EXISTS(SELECT faculty,maLop,maGiaoVien,ghiChu FROM @wanted WHERE origin='EXISTING_LEGACY' EXCEPT SELECT o.faculty,d.ma_lop,d.ma_giao_vien,d.ghi_chu FROM @original o JOIN shcn.shcn_phan_cong_gvcn_khoa d WITH(HOLDLOCK) ON d.ma_danh_sach_khoa=o.id)
 THROW 52930,'Original legacy assignments or notes changed.',1;
DECLARE @affected TABLE(faculty varchar(32) PRIMARY KEY);
INSERT @affected SELECT DISTINCT faculty FROM @wanted WHERE origin='DEV_RANDOM_SAME_FACULTY';
IF (SELECT COUNT_BIG(*) FROM @affected)<>4 OR EXISTS(SELECT faculty FROM @affected EXCEPT SELECT value FROM STRING_SPLIT('101,103,106,107',','))
 THROW 52930,'Only the four reviewed faculties may change.',1;
DECLARE @reused bit=0;
IF EXISTS(SELECT 1 FROM dbo.nhat_ky_thao_tac WITH(HOLDLOCK) WHERE ma_lien_ket_yeu_cau=@p3 AND hanh_dong=N'SHCN_DEV_RANDOM_2520_COMPLETED')
BEGIN
 IF (SELECT COUNT_BIG(*) FROM dbo.nhat_ky_thao_tac WITH(HOLDLOCK) WHERE ma_lien_ket_yeu_cau=@p3 AND hanh_dong=N'SHCN_DEV_RANDOM_2520_COMPLETED')<>4
 OR (SELECT COUNT_BIG(*) FROM shcn.shcn_danh_sach_phan_cong_khoa WITH(UPDLOCK,HOLDLOCK) WHERE nam_hoc=N'2025-2026' AND trang_thai='DA_GUI_CHUYEN_VIEN')<>9
 OR (SELECT COUNT_BIG(*) FROM shcn.shcn_danh_sach_phan_cong_khoa r WITH(HOLDLOCK) JOIN shcn.shcn_phan_cong_gvcn_khoa d WITH(HOLDLOCK) ON d.ma_danh_sach_khoa=r.id WHERE r.nam_hoc=N'2025-2026' AND r.trang_thai='DA_GUI_CHUYEN_VIEN')<>482
 OR EXISTS(SELECT faculty,maLop,maGiaoVien,ghiChu FROM @wanted EXCEPT SELECT r.ma_khoa,d.ma_lop,d.ma_giao_vien,d.ghi_chu FROM shcn.shcn_danh_sach_phan_cong_khoa r WITH(HOLDLOCK) JOIN shcn.shcn_phan_cong_gvcn_khoa d WITH(HOLDLOCK) ON d.ma_danh_sach_khoa=r.id WHERE r.nam_hoc=N'2025-2026' AND r.trang_thai='DA_GUI_CHUYEN_VIEN')
 OR EXISTS(SELECT r.ma_khoa,d.ma_lop,d.ma_giao_vien,d.ghi_chu FROM shcn.shcn_danh_sach_phan_cong_khoa r WITH(HOLDLOCK) JOIN shcn.shcn_phan_cong_gvcn_khoa d WITH(HOLDLOCK) ON d.ma_danh_sach_khoa=r.id WHERE r.nam_hoc=N'2025-2026' AND r.trang_thai='DA_GUI_CHUYEN_VIEN' EXCEPT SELECT faculty,maLop,maGiaoVien,ghiChu FROM @wanted)
 THROW 52930,'The previous completion was changed; preserve it for review.',1;
 SET @reused=1;
END
ELSE
BEGIN
 IF (SELECT COUNT_BIG(*) FROM shcn.shcn_danh_sach_phan_cong_khoa WITH(UPDLOCK,HOLDLOCK) WHERE nam_hoc=N'2025-2026')<>9
 OR EXISTS(SELECT 1 FROM @original o LEFT JOIN shcn.shcn_danh_sach_phan_cong_khoa r WITH(UPDLOCK,HOLDLOCK) ON r.id=o.id WHERE r.id IS NULL OR r.ma_khoa<>o.faculty OR r.nam_hoc<>N'2025-2026' OR r.trang_thai<>'DA_GUI_CHUYEN_VIEN' OR r.phien_ban_ghi<>CONVERT(binary(8),o.token,2))
 THROW 52930,'A parent list changed after planning; no overwrite.',1;
 DECLARE @now datetimeoffset(7)=TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00');
 DECLARE @newRoots TABLE(id bigint,faculty varchar(32));
 INSERT shcn.shcn_danh_sach_phan_cong_khoa(ma_khoa,nam_hoc,phien_ban,ma_danh_sach_truoc,hieu_luc_tu,hieu_luc_den,trang_thai,ma_nguoi_lap,ngay_gui_chuyen_vien,ly_do_dieu_chinh,ngay_tao,ngay_cap_nhat)
 OUTPUT inserted.id,inserted.ma_khoa INTO @newRoots
 SELECT r.ma_khoa,r.nam_hoc,r.phien_ban+1,r.id,@now,NULL,'NHAP',@p2,NULL,@p6,@now,@now
 FROM @original o JOIN @affected a ON a.faculty=o.faculty JOIN shcn.shcn_danh_sach_phan_cong_khoa r ON r.id=o.id;
 INSERT shcn.shcn_phan_cong_gvcn_khoa(ma_danh_sach_khoa,ma_lop,ma_giao_vien,ghi_chu,ngay_tao,ngay_cap_nhat)
 SELECT n.id,w.maLop,w.maGiaoVien,w.ghiChu,@now,@now FROM @newRoots n JOIN @wanted w ON w.faculty=n.faculty;
 -- Retain immutable old versions. Only close their interval and publish the replacement.
 UPDATE r SET trang_thai='DA_THAY_THE',hieu_luc_den=@now,ngay_cap_nhat=@now
 FROM shcn.shcn_danh_sach_phan_cong_khoa r JOIN @original o ON o.id=r.id JOIN @affected a ON a.faculty=o.faculty;
 IF @@ROWCOUNT<>4 THROW 52930,'Expected four predecessor transitions.',1;
 UPDATE r SET trang_thai='DA_GUI_CHUYEN_VIEN',hieu_luc_tu=@now,ngay_gui_chuyen_vien=@now,ngay_cap_nhat=@now
 FROM shcn.shcn_danh_sach_phan_cong_khoa r JOIN @newRoots n ON n.id=r.id WHERE r.trang_thai='NHAP';
 IF @@ROWCOUNT<>4 THROW 52930,'Expected four complete replacements.',1;
 INSERT dbo.nhat_ky_thao_tac(su_kien_id,loai_chu_the_thao_tac,nguoi_dung_id,hanh_dong,loai_doi_tuong,doi_tuong_id,ma_lien_ket_yeu_cau,ly_do,thoi_diem_tao)
 SELECT NEWID(),N'dev_maintenance',@p1,N'SHCN_DEV_RANDOM_2520_COMPLETED',N'shcn_danh_sach_phan_cong_khoa',CONVERT(nvarchar(32),id),@p3,@p6,@now FROM @newRoots;
END;
SELECT r.id,r.ma_khoa faculty,r.phien_ban version,r.trang_thai status,COUNT_BIG(d.id) assignments,@reused reused
FROM shcn.shcn_danh_sach_phan_cong_khoa r JOIN shcn.shcn_phan_cong_gvcn_khoa d ON d.ma_danh_sach_khoa=r.id
WHERE r.nam_hoc=N'2025-2026' AND r.trang_thai='DA_GUI_CHUYEN_VIEN'
GROUP BY r.id,r.ma_khoa,r.phien_ban,r.trang_thai ORDER BY r.ma_khoa;

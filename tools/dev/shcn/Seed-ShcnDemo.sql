-- Caller supplies the reviewed JSON and the local SIS source in a serializable transaction.
SET NOCOUNT ON;
SET XACT_ABORT ON;
SET QUOTED_IDENTIFIER ON;
SET ARITHABORT ON;
DECLARE @now datetimeoffset=SYSDATETIMEOFFSET(), @year nvarchar(20)=N'2025-2026',
 @tag varchar(64)='shcn.demo.2520.v1', @total bigint, @round bigint, @template bigint, @notice bigint,
 @owner varchar(36), @deputy varchar(36), @lock int;

EXEC @lock=sys.sp_getapplock @Resource='shcn.demo.2520.v1',@LockMode='Exclusive',@LockOwner='Transaction',@LockTimeout=5000;
IF @lock<0 THROW 55000,'Another demo seed is running.',1;
SELECT * INTO #classes FROM OPENJSON(@json,'$.classes') WITH(
 classCode varchar(32),teacher varchar(32),faculty varchar(32),kind varchar(32),audience varchar(32),
 meeting date,firstPeriod smallint,lastPeriod smallint,room varchar(32));
IF (SELECT COUNT(DISTINCT classCode) FROM #classes)<>396 OR (SELECT COUNT(*) FROM #classes)<>396
 THROW 55001,'Invalid demo scope.',1;

DECLARE @p1 bigint=(SELECT id FROM dbo.hoc_ky WHERE ma='2520' AND he_thong_nguon_id=@p0 AND dang_hien_dien_nguon=1 AND nam_hoc_nguon=@year);
;/*ROSTER*/
SELECT class_code,faculty_code,nguoi_dung_id INTO #eligible FROM eligible;
IF EXISTS(SELECT classCode,faculty FROM #classes EXCEPT SELECT class_code,faculty_code FROM #eligible)
 OR EXISTS(SELECT class_code,faculty_code FROM #eligible EXCEPT SELECT classCode,faculty FROM #classes)
 THROW 55002,'Semester roster differs from the approved 396 classes. Check SIS sync.',1;

DECLARE @heads TABLE(faculty varchar(32) PRIMARY KEY,staff varchar(32),account varchar(36));
INSERT @heads(faculty,staff) VALUES ('101','10062'),('102','11333'),('103','10237'),('105','10189'),('106','10514'),
 ('107','10354'),('110','10477'),('118','10508'),('121','10412');
SELECT c.ma_cb code,f.ma faculty,LOWER(CONVERT(varchar(36),a.ID)) account INTO #staff
FROM dbo.can_bo c JOIN dbo.don_vi f ON f.id=c.don_vi_nguon_id AND f.he_thong_nguon_id=@p0 AND f.dang_hien_dien_nguon=1
JOIN dbo.nguoi_dung u ON u.id=c.nguoi_dung_id AND u.dang_hoat_dong=1 AND u.thoi_diem_xoa IS NULL
JOIN dbo.dinh_danh_dang_nhap d ON d.nguoi_dung_id=u.id AND d.ma_nha_cung_cap='https://127.0.0.1:8443' AND d.thoi_diem_xac_minh IS NOT NULL
JOIN dbo.TaiKhoan a ON CONVERT(varchar(36),a.ID)=d.ma_chu_the_dang_nhap AND a.TrangThai=1
WHERE c.he_thong_nguon_id=@p0 AND c.dang_hien_dien_nguon=1;
UPDATE h SET account=(SELECT account FROM #staff s WHERE s.code=h.staff AND s.faculty=h.faculty) FROM @heads h;
SET @owner=(SELECT account FROM #staff WHERE code='11088');
SET @deputy=(SELECT account FROM #staff WHERE code='10355');
DECLARE @missing int=(SELECT COUNT(*) FROM #classes c WHERE (SELECT COUNT(*) FROM #staff s WHERE s.code=c.teacher)<>1);
DECLARE @issues int=IIF(@owner IS NULL OR @deputy IS NULL OR EXISTS(SELECT 1 FROM @heads WHERE account IS NULL),1,0);
SELECT @total=id FROM shcn.shcn_danh_sach_phan_cong_tong_hop WHERE nam_hoc=@year AND ma_hoc_ky='2520'
 AND ma_ho_so_tai_lieu=@tag+':assignment' AND trang_thai='CO_HIEU_LUC';
SELECT @round=id FROM shcn.shcn_dot_sinh_hoat WHERE ma_danh_sach_phan_cong_tong_hop=@total
 AND ma_hoc_ky='2520' AND trang_thai='DA_PHAT_HANH' AND ten_dot=N'[DEMO] SHCN đợt 2';
DECLARE @conflict bit=IIF(EXISTS(SELECT 1 FROM shcn.shcn_danh_sach_phan_cong_tong_hop WHERE nam_hoc=@year AND (@total IS NULL OR id<>@total))
 OR EXISTS(SELECT 1 FROM shcn.shcn_dot_sinh_hoat WHERE ma_hoc_ky='2520' AND (@round IS NULL OR id<>@round))
 OR EXISTS(SELECT 1 FROM shcn.shcn_danh_sach_phan_cong_khoa k WHERE nam_hoc=@year AND NOT EXISTS
 (SELECT 1 FROM shcn.shcn_tong_hop_nguon_khoa n WHERE n.ma_danh_sach_tong_hop=@total AND n.ma_danh_sach_khoa=k.id)),1,0);
IF @write=1 AND (@conflict=1 OR @issues=1 OR @missing>0) THROW 55003,'Existing SHCN work or missing local accounts. Run plan.',1;
IF @write=1 AND @total IS NULL
BEGIN
 INSERT shcn.shcn_danh_sach_phan_cong_khoa(ma_khoa,nam_hoc,phien_ban,hieu_luc_tu,trang_thai,ma_nguoi_lap,ly_do_dieu_chinh,ngay_tao,ngay_cap_nhat)
 SELECT faculty,@year,1,@now,'NHAP',account,@tag,@now,@now FROM @heads;
 INSERT shcn.shcn_phan_cong_gvcn_khoa(ma_danh_sach_khoa,ma_lop,ma_giao_vien,ghi_chu,ngay_tao,ngay_cap_nhat)
 SELECT k.id,c.classCode,c.teacher,N'[DEMO] HK2 2520',@now,@now FROM #classes c JOIN shcn.shcn_danh_sach_phan_cong_khoa k
 ON k.ma_khoa=c.faculty AND k.nam_hoc=@year;
 IF @@ROWCOUNT<>396 THROW 55004,'Incomplete faculty assignments.',1;
 UPDATE shcn.shcn_danh_sach_phan_cong_khoa SET trang_thai='DA_GUI_CHUYEN_VIEN',ngay_gui_chuyen_vien=@now
 WHERE nam_hoc=@year AND ly_do_dieu_chinh=@tag;
 INSERT shcn.shcn_danh_sach_phan_cong_tong_hop(nam_hoc,ma_hoc_ky,phien_ban,trang_thai,ma_nguoi_tong_hop,ghi_chu,ngay_tao,ngay_cap_nhat)
 VALUES(@year,'2520',1,'NHAP',@owner,N'[DEMO] Mô phỏng, không ký CA',@now,@now);
 SET @total=SCOPE_IDENTITY();
 INSERT shcn.shcn_tong_hop_nguon_khoa(ma_danh_sach_tong_hop,ma_danh_sach_khoa,ma_khoa)
 SELECT @total,id,ma_khoa FROM shcn.shcn_danh_sach_phan_cong_khoa WHERE nam_hoc=@year AND ly_do_dieu_chinh=@tag;
 UPDATE shcn.shcn_danh_sach_phan_cong_tong_hop SET trang_thai='CO_HIEU_LUC',ma_nguoi_xac_nhan=@deputy,
 ngay_xac_nhan=@now,ngay_co_hieu_luc=@now,ma_ho_so_tai_lieu=@tag+':assignment' WHERE id=@total;
END;
IF @total IS NOT NULL AND EXISTS(SELECT classCode,teacher,faculty FROM #classes EXCEPT
 SELECT p.ma_lop,p.ma_giao_vien,n.ma_khoa FROM shcn.shcn_tong_hop_nguon_khoa n
 JOIN shcn.shcn_phan_cong_gvcn_khoa p ON p.ma_danh_sach_khoa=n.ma_danh_sach_khoa WHERE n.ma_danh_sach_tong_hop=@total)
 THROW 55005,'Demo assignments changed.',1;
IF @write=1 AND @publish=1 AND @round IS NULL
BEGIN
 IF EXISTS(SELECT 1 FROM #classes c JOIN shcn.shcn_lich_hop_lop l ON l.ngay_hop=c.meeting AND l.tiet_dau<=c.lastPeriod AND c.firstPeriod<=l.tiet_cuoi
 AND (l.ma_giao_vien=c.teacher OR l.ma_phong=c.room)) THROW 55006,'Schedule conflicts with another round.',1;
 INSERT shcn.shcn_dot_sinh_hoat(ma_hoc_ky,ten_dot,ma_danh_sach_phan_cong_tong_hop,tiet_uu_tien_dau,tiet_uu_tien_cuoi,
 trang_thai,ma_nguoi_tao,ngay_tao,ngay_cap_nhat)
 VALUES('2520',N'[DEMO] SHCN đợt 2',@total,JSON_VALUE(@json,'$.firstPeriod'),JSON_VALUE(@json,'$.lastPeriod'),'NHAP',@owner,@now,@now);
 SET @round=SCOPE_IDENTITY();
 INSERT shcn.shcn_doi_tuong_ap_dung(ma_dot,loai_doi_tuong,ma_doi_tuong,hinh_thuc,tu_ngay,den_ngay,ngay_tao,ngay_cap_nhat)
 SELECT @round,kind,code,mode,starts,ends,@now,@now FROM OPENJSON(@json,'$.audiences')
 WITH(kind varchar(32),code varchar(32),mode varchar(16),starts date,ends date);
 INSERT shcn.shcn_mau_bien_ban(ma_dot,ten_mau,trang_thai,cau_hinh_hanh_chinh,ma_nguoi_cap_nhat,ngay_tao,ngay_cap_nhat)
 VALUES(@round,N'[DEMO] BM_CNL_01','NHAP',JSON_QUERY(@json,'$.template'),@owner,@now,@now);
 SET @template=SCOPE_IDENTITY();
 INSERT shcn.shcn_muc_bien_ban(ma_mau,ma_muc,tieu_de,loai_muc,bat_buoc,la_muc_he_thong,thu_tu_hien_thi,cau_hinh_truong,ngay_tao,ngay_cap_nhat)
 SELECT @template,code,title,kind,required,systemSection,position,fields,@now,@now FROM OPENJSON(@json,'$.sections')
 WITH(code varchar(32),title nvarchar(500),kind varchar(32),required bit,systemSection bit,position int,fields nvarchar(max) AS JSON);
 UPDATE shcn.shcn_mau_bien_ban SET trang_thai='DA_KHOA' WHERE id=@template;
 INSERT shcn.shcn_lich_hop_lop(ma_dot,ma_phan_cong_khoa,ma_doi_tuong_ap_dung,ma_lop,ma_giao_vien,ma_khoa,hinh_thuc,
 ngay_hop,tiet_dau,tiet_cuoi,ma_phong,ma_dat_phong,trang_thai_xep_lich,ngay_tao,ngay_cap_nhat)
 SELECT @round,p.id,a.id,c.classCode,c.teacher,c.faculty,a.hinh_thuc,c.meeting,c.firstPeriod,c.lastPeriod,c.room,
 CASE WHEN c.room IS NOT NULL THEN CONCAT('DEMO-2520-',@round,'-',c.classCode) END,'DA_XEP_LICH',@now,@now
 FROM #classes c JOIN shcn.shcn_doi_tuong_ap_dung a ON a.ma_dot=@round AND a.loai_doi_tuong=c.kind AND a.ma_doi_tuong=c.audience
 JOIN shcn.shcn_tong_hop_nguon_khoa n ON n.ma_danh_sach_tong_hop=@total AND n.ma_khoa=c.faculty
 JOIN shcn.shcn_phan_cong_gvcn_khoa p ON p.ma_danh_sach_khoa=n.ma_danh_sach_khoa AND p.ma_lop=c.classCode;
 IF @@ROWCOUNT<>396 THROW 55007,'Incomplete demo schedules.',1;
 INSERT shcn.shcn_thong_bao_dot(ma_dot,phien_ban,trang_thai,ma_ho_so_tai_lieu,ma_nguoi_tao,ngay_trinh_ky,ma_nguoi_duyet_ky,ngay_duyet_ky,ngay_tao,ngay_cap_nhat)
 VALUES(@round,1,'DA_DUYET_KY',@tag+':notice',@owner,@now,@deputy,@now,@now,@now);
 SET @notice=SCOPE_IDENTITY();
 UPDATE shcn.shcn_dot_sinh_hoat SET trang_thai='DA_PHAT_HANH',ma_thong_bao_phat_hanh=@notice,
 ma_nguoi_phat_hanh=@owner,ngay_phat_hanh=@now WHERE id=@round;
END;
SELECT @conflict existingWork,@issues missingManagersOrHeads,@missing classesMissingTeacherAccount,
 (SELECT COUNT(*) FROM #eligible WHERE nguoi_dung_id IS NULL) studentsWithoutUserLink,
 @total assignmentId,@round roundId,(SELECT COUNT(*) FROM shcn.shcn_lich_hop_lop WHERE ma_dot=@round) schedules,
 (SELECT COUNT(*) FROM shcn.shcn_bien_ban_lop WHERE ma_dot=@round) minutesCount,
 (SELECT COUNT(*) FROM shcn.shcn_bao_cao_khoa WHERE ma_dot=@round) reports,
 (SELECT COUNT(*) FROM shcn.shcn_kien_nghi WHERE ma_dot=@round AND loai_ban_ghi='GOC') originals;

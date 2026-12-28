-- S3 read-only. sqlcmd -b -d ctsv_demo -v Scale=small (or large)
SET NOCOUNT ON;
SET XACT_ABORT ON;
SET LOCK_TIMEOUT 5000;
DECLARE @scale nvarchar(32)=N'$(Scale)';
IF DB_NAME()<>N'ctsv_demo' OR ISNULL(CONVERT(sysname,SERVERPROPERTY('ServerName')),N'')<>N'sqlserver'
    OR SERVERPROPERTY('InstanceName') IS NOT NULL
    OR NOT EXISTS (SELECT 1 FROM sys.extended_properties WHERE class=0 AND name=N'D2Synthetic' AND CONVERT(sysname,value)=DB_NAME())
    OR NOT EXISTS (SELECT 1 FROM sis_demo.sys.extended_properties WHERE class=0 AND name=N'D2Synthetic' AND CONVERT(sysname,value)=N'sis_demo')
    OR @@VERSION NOT LIKE '%Linux%' OR @scale NOT IN (N'small',N'large')
    OR NOT EXISTS (SELECT 1 FROM sys.extended_properties WHERE class=0 AND name=N'S3Scale' AND CONVERT(sysname,value)=@scale)
    OR NOT EXISTS (SELECT 1 FROM sis_demo.sys.extended_properties WHERE class=0 AND name=N'S3Scale' AND CONVERT(sysname,value)=@scale)
    THROW 52540,'Expected matching isolated S3 databases',1;
DECLARE @n int=IIF(@scale='small',360,14000), @classes int=IIF(@scale='small',12,400);
DECLARE @source bigint=(SELECT id FROM dbo.he_thong_ngoai WHERE ma=N'SIMULATED' AND loai_he_thong='SIS' AND dang_hoat_dong=1);
IF @source IS NULL THROW 52541,'Missing active synthetic SIS',1;
DECLARE @epoch uniqueidentifier=(SELECT TOP(1) source_epoch FROM dbo.dong_bo_trang_thai WHERE he_thong_nguon_id=@source);
IF EXISTS(SELECT 1 FROM dbo.dong_bo_goi WHERE trang_thai=N'RUNNING')
   OR EXISTS(SELECT 1 FROM dbo.dong_bo_luot WHERE trang_thai='RUNNING')
   OR EXISTS(SELECT 1 FROM dbo.dong_bo_goi_muc WHERE trang_thai IN ('RUNNING','PENDING'))
    THROW 52442,'Wait for all running sessions to finish',1;

-- The only writes in this script are to batch-local variables. Names from foundation-resources.json.
DECLARE @catalog TABLE (
    resource sysname PRIMARY KEY, src sysname, pk sysname, dest sysname,
    sis_count int, ctsv_count int, missing_count int, source_digest char(64)
);
INSERT @catalog(resource,src,pk,dest) VALUES
    ('units','DonVi','ID','don_vi'),
    ('ethnicities','DanToc','DanTocID','dan_toc'),
    ('nationalities','QuocTich','QuocTichID','quoc_tich'),
    ('localities','DiaPhuong','DiaPhuongID','dia_phuong'),
    ('plans','KeHoach','ID','hoc_ky'),
    ('cohorts','KhoaHoc','ID','khoa_hoc'),
    ('national-majors','NganhQG','ID','nganh_quoc_gia'),
    ('programs','Nganh','ID','chuong_trinh_dao_tao'),
    ('classes','Lop','ID','lop_sinh_hoat'),
    ('students','HoSoSV','ID','sinh_vien'),
    ('academic-results','HocVu','ID','du_lieu_hoc_vu_dong_bo'),
    ('staff','HoSoCanBo','ID','can_bo'),
    ('class-advisors','CVHT_GV','ID','phan_cong_co_van_lop'),
    ('class-officers','PhanCongLop','ID','phan_cong_lop'),
    ('courses','HocPhan','ID','hoc_phan'),
    ('curriculum-items','KhungCT','ID','khung_chuong_trinh'),
    ('course-results','DiemKyHoc','ID','diem_ky_hoc'),
    ('reference-values','TieuThuc','ID','tieu_thuc'),
    ('rooms','PhongHoc','ID','phong_hoc'),
    ('room-usage','LichSuDungPhong','ID','lich_su_dung_phong'),
    ('room-locks','KhoaPhong','ID','khoa_phong'),
    ('room-lock-details','KhoaPhongChiTiet','ID','chi_tiet_khoa_phong'),
    ('conduct-class-assignments','PhanLopRenLuyen','ID','phan_lop_ren_luyen'),
    ('class-merges','GhepLopSinhHoat','ID','ghep_lop_sinh_hoat'),
    ('tuition-paid-lines','HocPhiNop','ID','hoc_phi_sinh_vien_ky'),
    ('tuition-due-lines','HocPhiCanNop','ID','hoc_phi_sinh_vien_ky'),
    ('course-sections','LopHocPhan','ID','lop_hoc_phan');

DECLARE @references TABLE(resource sysname, src_field sysname, dest_field sysname, parent_table sysname);
INSERT @references VALUES
    ('programs','NganhQGID','nganh_quoc_gia_id','nganh_quoc_gia'),
    ('programs','KyBDauID','hoc_ky_bat_dau_id','hoc_ky'),
    ('programs','KyKThucID','hoc_ky_ket_thuc_id','hoc_ky'),
    ('programs','KhoaQLID','khoa_quan_ly_id','don_vi'),
    ('classes','NganhID','chuong_trinh_dao_tao_id','chuong_trinh_dao_tao'),
    ('classes','KhoaQLID','khoa_quan_ly_id','don_vi'),
    ('classes','KhoaHocID','khoa_hoc_id','khoa_hoc'),
    ('students','NoiSinhID','noi_sinh_id','dia_phuong'),
    ('students','DanTocID','dan_toc_id','dan_toc'),
    ('students','QuocTichID','quoc_tich_id','quoc_tich'),
    ('students','LopID','lop_hien_tai_id','lop_sinh_hoat'),
    ('students','KhoaQLID','khoa_quan_ly_hien_tai_id','don_vi'),
    ('students','KhoaHocID','khoa_hoc_hien_tai_id','khoa_hoc'),
    ('students','NganhID','chuong_trinh_hien_tai_id','chuong_trinh_dao_tao'),
    ('students','HocKyApDungID','hoc_ky_ap_dung_nguon_id','hoc_ky'),
    ('students','HocKyBDID','hoc_ky_bat_dau_nguon_id','hoc_ky'),
    ('students','HocKyKTID','hoc_ky_ket_thuc_nguon_id','hoc_ky'),
    ('students','HocKyHanHocID','hoc_ky_han_hoc_nguon_id','hoc_ky'),
    ('academic-results','HoSoSVID','sinh_vien_id','sinh_vien'),
    ('academic-results','KeHoachID','hoc_ky_id','hoc_ky'),
    ('academic-results','NganhID','chuong_trinh_dao_tao_id','chuong_trinh_dao_tao'),
    ('staff','DonViID','don_vi_nguon_id','don_vi'),
    ('class-advisors','LopID','lop_id','lop_sinh_hoat'),
    ('class-advisors','KeHoachID','hoc_ky_id','hoc_ky'),
    ('class-advisors','HoSoCanBoID','can_bo_id','can_bo'),
    ('class-advisors','HoSoGVCNID','can_bo_chu_nhiem_id','can_bo'),
    ('class-officers','LopID','lop_id','lop_sinh_hoat'),
    ('class-officers','KeHoachID','hoc_ky_id','hoc_ky'),
    ('class-officers','HoSoSVID','sinh_vien_id','sinh_vien'),
    ('curriculum-items','HocPhanID','hoc_phan_id','hoc_phan'),
    ('curriculum-items','HocPhanDuocThayTheID','hoc_phan_duoc_thay_the_id','hoc_phan'),
    ('course-results','KeHoachID','hoc_ky_id','hoc_ky'),
    ('course-results','HoSoSVID','sinh_vien_id','sinh_vien'),
    ('course-results','HocPhanID','hoc_phan_id','hoc_phan'),
    ('course-results','HocPhanTuongDuongID','hoc_phan_tuong_duong_id','hoc_phan'),
    ('conduct-class-assignments','KeHoachID','hoc_ky_id','hoc_ky'),
    ('conduct-class-assignments','HoSoSVID','sinh_vien_id','sinh_vien'),
    ('conduct-class-assignments','LopRenLuyenID','lop_ren_luyen_id','lop_sinh_hoat'),
    ('class-merges','KeHoachID','hoc_ky_id','hoc_ky'),
    ('class-merges','LopGocID','lop_goc_id','lop_sinh_hoat'),
    ('class-merges','LopNhanID','lop_nhan_id','lop_sinh_hoat'),
    ('course-sections','KeHoachID','hoc_ky_id','hoc_ky'),
    ('course-sections','HoSoCanBoID','can_bo_id','can_bo'),
    ('course-sections','HocPhanID','hoc_phan_id','hoc_phan');

-- Audit each direct mapping and compare every numeric parent through its source identity.
-- SQL text uses only the catalog above. No dynamic inputs from SQLCMD or database rows.
DECLARE @r sysname,@src sysname,@pk sysname,@dest sysname,@q nvarchar(max),@check nvarchar(max),
        @rows int,@matched int,@miss int,@digest char(64),@fields nvarchar(256);
DECLARE maps CURSOR LOCAL FAST_FORWARD FOR SELECT resource,src,pk,dest FROM @catalog;
OPEN maps;
FETCH NEXT FROM maps INTO @r,@src,@pk,@dest;
WHILE @@FETCH_STATUS=0
BEGIN
    SET @q=N'SELECT @rows=COUNT(*) FROM sis_demo.dbo.'+QUOTENAME(@src)+N';
        SELECT @matched=COUNT(*) FROM dbo.'+QUOTENAME(@dest)+N' WHERE he_thong_nguon_id=@source AND dang_hien_dien_nguon=1;';
    SET @miss=0;
    IF @dest<>N'hoc_phi_sinh_vien_ky'
    BEGIN
        SELECT @check=STRING_AGG(CONVERT(nvarchar(max),N'
            OR (s.'+QUOTENAME(src_field)+N' IS NULL AND t.'+QUOTENAME(dest_field)+N' IS NOT NULL)
            OR (s.'+QUOTENAME(src_field)+N' IS NOT NULL AND NOT EXISTS (
                SELECT 1 FROM dbo.'+QUOTENAME(parent_table)+N' p WHERE p.id=t.'+QUOTENAME(dest_field)+N'
                  AND p.he_thong_nguon_id=@source AND p.dang_hien_dien_nguon=1
                  AND p.ma_dinh_danh_ben_ngoai=CONVERT(nvarchar(128),s.'+QUOTENAME(src_field)+N')))'),N'')
        FROM @references WHERE resource=@r;
        SET @q+=N'SELECT @miss=COUNT(*) FROM sis_demo.dbo.'+QUOTENAME(@src)+N' s
            LEFT JOIN dbo.'+QUOTENAME(@dest)+N' t ON t.he_thong_nguon_id=@source
                AND t.ma_dinh_danh_ben_ngoai=CONVERT(nvarchar(128),s.'+QUOTENAME(@pk)+N')
                AND t.dang_hien_dien_nguon=1
            WHERE t.id IS NULL OR NOT EXISTS (
                SELECT 1 FROM dbo.dong_bo_hien_dien h WHERE h.he_thong_nguon_id=@source AND h.tai_nguyen=@r
                  AND h.source_id=s.'+QUOTENAME(@pk)+N' AND h.local_id=t.id AND h.dang_hien_dien=1
            )'+COALESCE(@check,N'')+N';';
    END;
    -- S3 v1. Exclude server-generated update times on the two tables with clock defaults.
    SET @fields=CASE @src WHEN 'DonVi' THEN N'ID,MaDV,TenDV,MaBP,dang_hoat_dong'
        WHEN 'LopHocPhan' THEN N'ID,MaLopHP,TenLopHP,KeHoachID,HoSoCanBoID,HocPhanID' ELSE N'*' END;
    SET @q+=N'SELECT @digest=CONVERT(char(64),HASHBYTES(''SHA2_256'',(SELECT '+@fields+
        N' FROM sis_demo.dbo.'+QUOTENAME(@src)+N' ORDER BY '+QUOTENAME(@pk)+N' FOR JSON PATH, INCLUDE_NULL_VALUES)),2);';
    EXEC sys.sp_executesql @q,N'@source bigint,@r sysname,@rows int OUTPUT,@matched int OUTPUT,@miss int OUTPUT,@digest char(64) OUTPUT',
        @source,@r,@rows OUTPUT,@matched OUTPUT,@miss OUTPUT,@digest OUTPUT;
    UPDATE @catalog SET sis_count=@rows,ctsv_count=@matched,missing_count=@miss,source_digest=@digest WHERE resource=@r;
    FETCH NEXT FROM maps INTO @r,@src,@pk,@dest;
END;
CLOSE maps;
DEALLOCATE maps;

SELECT c.resource,c.sis_count,c.ctsv_count,c.missing_count,t.ct_version,t.dang_ghi_do,t.ma_loi_cuoi
FROM @catalog c LEFT JOIN dbo.dong_bo_trang_thai t ON t.tai_nguyen=c.resource AND t.he_thong_nguon_id=@source
ORDER BY c.resource;
IF (SELECT COUNT(*) FROM @catalog)<>27 OR (SELECT COUNT(*) FROM @references)<>44 OR
    EXISTS(SELECT 1 FROM @catalog WHERE source_digest IS NULL OR ISNULL(sis_count,0)<=0 OR missing_count<>0
           OR (dest<>N'hoc_phi_sinh_vien_ky' AND ISNULL(ctsv_count,0)<>sis_count))
    THROW 52443,'S3 source count, direct mapping, parent ID or target count mismatch',1;

-- A checkpoint must be backed by a successful run of a completed group and a successful group item.
IF (SELECT COUNT(*) FROM dbo.dong_bo_trang_thai WHERE he_thong_nguon_id=@source)<>27
   OR (SELECT COUNT(*) FROM @catalog c
        JOIN dbo.dong_bo_trang_thai t ON t.tai_nguyen=c.resource AND t.he_thong_nguon_id=@source
        JOIN dbo.dong_bo_luot l ON l.id=t.luot_thanh_cong AND l.tai_nguyen=t.tai_nguyen AND l.he_thong_nguon_id=@source
        JOIN dbo.dong_bo_goi g ON g.id=l.goi_id AND g.he_thong_nguon_id=@source
        JOIN dbo.dong_bo_goi_muc m ON m.goi_id=g.id AND m.tai_nguyen=c.resource AND m.dong_bo_luot_id=l.id
        WHERE t.dang_ghi_do=0 AND t.source_epoch=@epoch AND t.ct_version=l.den_version AND l.source_epoch=@epoch
          AND t.bootstrap_source_epoch IS NULL AND t.ma_loi_cuoi IS NULL AND t.thoi_diem_thanh_cong_cuoi IS NOT NULL
          AND l.trang_thai='SUCCESS' AND l.thoi_diem_ket_thuc IS NOT NULL AND m.trang_thai=N'SUCCESS'
          AND g.trang_thai='SUCCESS' AND g.thoi_diem_ket_thuc IS NOT NULL AND g.nguoi_kich_hoat_id IS NOT NULL)<>27
    THROW 52444,'Incomplete, failed, dirty or mismatched checkpoint history',1;
IF NOT EXISTS (SELECT 1 FROM dbo.dong_bo_goi WHERE he_thong_nguon_id=@source AND pham_vi='ALL'
               AND tong_so_muc=27 AND so_muc_thanh_cong=27 AND trang_thai='SUCCESS')
    THROW 52445,'Expected a completed ALL group',1;
IF EXISTS (SELECT 1 FROM @catalog c WHERE NOT EXISTS (
    SELECT 1 FROM dbo.dong_bo_luot l WHERE l.he_thong_nguon_id=@source AND l.tai_nguyen=c.resource
      AND l.che_do='full' AND l.trang_thai='SUCCESS' AND l.source_epoch=@epoch AND l.so_ban_ghi=c.sis_count))
    THROW 52446,'Missing full baseline evidence',1;


IF (SELECT sis_count FROM @catalog WHERE resource='students')<>@n
 OR (SELECT sis_count FROM @catalog WHERE resource='classes')<>@classes+1
 OR (SELECT sis_count FROM @catalog WHERE resource='academic-results')<>2*@n+5
 OR (SELECT sis_count FROM @catalog WHERE resource='course-results')<>10*@n
 OR (SELECT sis_count FROM @catalog WHERE resource='plans')<>3
    THROW 52542,'Wrong S3 scale or incomplete academic input',1;

-- The three source terms have no summer alias. Sum independently before combining.
DECLARE @fees TABLE(sv bigint,term bigint,due decimal(38,10),paid decimal(38,10),PRIMARY KEY(sv,term));
INSERT @fees
SELECT COALESCE(d.HoSoSVID,p.HoSoSVID),COALESCE(d.KeHoachID,p.KeHoachID),ISNULL(d.total,0),ISNULL(p.total,0)
FROM (SELECT HoSoSVID,KeHoachID,SUM(SoTien) total FROM sis_demo.dbo.HocPhiCanNop GROUP BY HoSoSVID,KeHoachID) d
FULL JOIN (SELECT HoSoSVID,KeHoachID,SUM(HocPhiNop) total FROM sis_demo.dbo.HocPhiNop GROUP BY HoSoSVID,KeHoachID) p
ON p.HoSoSVID=d.HoSoSVID AND p.KeHoachID=d.KeHoachID;
IF NOT EXISTS (SELECT 1 FROM @fees WHERE sv=1 AND term=2 AND paid=6000000 AND due=6000000)
 OR NOT EXISTS (SELECT 1 FROM @fees WHERE sv=6 AND term=2 AND paid=0 AND due>0)
 OR (SELECT COUNT(*) FROM @fees)<>(SELECT ctsv_count FROM @catalog WHERE resource='tuition-paid-lines')
 OR EXISTS (
    SELECT sv,term,due,paid FROM @fees EXCEPT
    SELECT TRY_CONVERT(bigint,s.ma_dinh_danh_ben_ngoai),TRY_CONVERT(bigint,k.ma_dinh_danh_ben_ngoai),h.hoc_phi,h.hoc_phi_da_nop
    FROM dbo.hoc_phi_sinh_vien_ky h
    JOIN dbo.sinh_vien s ON s.id=h.sinh_vien_id AND s.he_thong_nguon_id=@source
    JOIN dbo.hoc_ky k ON k.id=h.hoc_ky_id AND k.he_thong_nguon_id=@source
    JOIN dbo.dong_bo_luot p ON p.id=h.luot_thuc_nop_id AND p.tai_nguyen='tuition-paid-lines'
    JOIN dbo.dong_bo_luot d ON d.id=h.luot_phai_nop_id AND d.tai_nguyen='tuition-due-lines'
    WHERE h.he_thong_nguon_id=@source AND h.dang_hien_dien_nguon=1 AND h.trang_thai_chuan_hoa='VALID'
      AND p.goi_id=d.goi_id AND p.den_version=d.den_version AND p.source_epoch=@epoch AND d.source_epoch=@epoch
      AND p.trang_thai='SUCCESS' AND d.trang_thai='SUCCESS')
    THROW 52543,'Tuition totals, missing-side case or provenance mismatch',1;

-- Validate inputs, not business outcomes or S4 account bindings.
DECLARE @b bigint=(SELECT id FROM dbo.hoc_ky WHERE ma='2520' AND he_thong_nguon_id=@source),
        @c bigint=(SELECT id FROM dbo.hoc_ky WHERE ma='2610' AND he_thong_nguon_id=@source),
        @class bigint=(SELECT id FROM dbo.lop_sinh_hoat WHERE ma_dinh_danh_ben_ngoai='1' AND he_thong_nguon_id=@source);
IF (SELECT COUNT(*) FROM dbo.du_lieu_hoc_vu_dong_bo WHERE hoc_ky_id=@c AND he_thong_nguon_id=@source)<>5
 OR (SELECT COUNT(DISTINCT s.id) FROM dbo.sinh_vien s
     JOIN dbo.lop_sinh_hoat l ON l.id=s.lop_hien_tai_id AND l.chuong_trinh_dao_tao_id=s.chuong_trinh_hien_tai_id
     JOIN dbo.don_vi f ON f.id=l.khoa_quan_ly_id AND f.ma_bo_phan_nguon='199' AND f.dang_hien_dien_nguon=1
     JOIN dbo.du_lieu_hoc_vu_dong_bo a ON a.sinh_vien_id=s.id AND a.chuong_trinh_dao_tao_id=s.chuong_trinh_hien_tai_id
     WHERE s.he_thong_nguon_id=@source AND a.hoc_ky_id=@c AND a.hp_dang_ky>0 AND l.id=@class
       AND l.hinh_thuc_dao_tao_nguon='HT1' AND s.trang_thai_hoc_tap_nguon='DANG_HOC'
       AND s.hoc_ky_ap_dung_nguon_id=@c AND s.hoc_ky_ket_thuc_nguon_id IS NULL
       AND TRY_CONVERT(date,s.ngay_nhap_hoc_nguon,23) IS NOT NULL)<>5
 OR (SELECT COUNT(*) FROM dbo.phan_cong_lop o JOIN dbo.sinh_vien s ON s.id=o.sinh_vien_id
     WHERE o.hoc_ky_id=@c AND o.lop_id=@class AND o.ma_chuc_vu_nguon='LT' AND s.mssv='S3SV00001')<>1
 OR (SELECT COUNT(*) FROM dbo.phan_cong_co_van_lop WHERE hoc_ky_id=@c AND lop_id=@class)<>1
 OR NOT EXISTS (SELECT 1 FROM dbo.can_bo cb JOIN dbo.don_vi u ON u.id=cb.don_vi_nguon_id
                WHERE cb.he_thong_nguon_id=@source AND cb.ma_chuc_vu_nguon='CV1204' AND u.ma='120')
 OR NOT EXISTS (SELECT 1 FROM dbo.can_bo cb JOIN dbo.lop_sinh_hoat l ON l.khoa_quan_ly_id=cb.don_vi_nguon_id
                WHERE l.id=@class AND cb.ma_chuc_vu_nguon='CV1209')
    THROW 52544,'Unexpected term C class, study evidence or staff inputs',1;

IF EXISTS (
    SELECT * FROM (VALUES (1,9,90),(2,8,80),(3,7,65),(4,7,64),(5,7,65)) expected(sv,average,conduct)
    EXCEPT
    SELECT TRY_CONVERT(int,s.ma_dinh_danh_ben_ngoai),a.diem_tb_hoc_bong,TRY_CONVERT(decimal(10,2),a.diem_ren_luyen_nguon)
    FROM dbo.sinh_vien s JOIN dbo.du_lieu_hoc_vu_dong_bo a ON a.sinh_vien_id=s.id
    WHERE a.hoc_ky_id=@b AND s.he_thong_nguon_id=@source)
 OR (SELECT COUNT(*) FROM (
     SELECT s.id FROM dbo.sinh_vien s JOIN dbo.diem_ky_hoc g ON g.sinh_vien_id=s.id
     WHERE g.hoc_ky_id=@b AND s.he_thong_nguon_id=@source AND TRY_CONVERT(int,s.ma_dinh_danh_ben_ngoai) BETWEEN 1 AND 5
     GROUP BY s.id,s.ma_dinh_danh_ben_ngoai
     HAVING COUNT(DISTINCT g.hoc_phan_id)=5 AND COUNT(g.diem_nguon)=5
       AND IIF(MIN(g.diem_nguon)<5,1,0)=IIF(s.ma_dinh_danh_ben_ngoai='5',1,0)) courses)<>5
    THROW 52545,'KKHT boundary students differ',1;

DECLARE @nation nvarchar(128)=(SELECT TenQuocTich FROM sis_demo.dbo.QuocTich WHERE QuocTichID=1 AND MaQuocTich='S3QT01');
IF @nation IS NULL OR @nation NOT IN ('S3 Nation A','S3 Nation B')
 OR NOT EXISTS(SELECT 1 FROM dbo.quoc_tich WHERE he_thong_nguon_id=@source AND ma='S3QT01' AND ten=@nation)
 OR (@nation='S3 Nation B' AND NOT EXISTS (
     SELECT 1 FROM dbo.dong_bo_luot WHERE he_thong_nguon_id=@source AND tai_nguyen='nationalities'
       AND source_epoch=@epoch AND che_do='incremental' AND tu_version<den_version AND trang_thai='SUCCESS' AND so_ban_ghi=1))
    THROW 52546,'Missing nationality or incremental evidence',1;
SELECT @scale AS scale,@nation AS nationality,COUNT(*) AS clean_resources,SUM(sis_count) AS input_rows,
       SUM(CASE WHEN resource<>'tuition-due-lines' THEN ctsv_count ELSE 0 END) AS target_rows FROM @catalog;
SELECT CONVERT(char(64),HASHBYTES('SHA2_256',(SELECT resource,source_digest FROM @catalog ORDER BY resource FOR JSON PATH)),2) AS s3_v1_sha256;

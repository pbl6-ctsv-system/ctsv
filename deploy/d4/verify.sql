-- Read-only D4 Integration check. Run with no concurrent writer.
-- sqlcmd -b -d ctsv_demo -v SourceCode=SIMULATED ExpectedEpoch=<provider UUID> Stage=baseline|delta|final
SET NOCOUNT ON;
SET XACT_ABORT ON;
SET LOCK_TIMEOUT 5000;
DECLARE @stage varchar(16)='$(Stage)', @epoch uniqueidentifier=TRY_CONVERT(uniqueidentifier,'$(ExpectedEpoch)');
IF DB_NAME()<>N'ctsv_demo' OR ISNULL(CONVERT(sysname,SERVERPROPERTY('ServerName')),N'')<>N'sqlserver'
    OR SERVERPROPERTY('InstanceName') IS NOT NULL
    OR NOT EXISTS (SELECT 1 FROM sys.extended_properties WHERE class=0 AND name=N'D2Synthetic' AND CONVERT(sysname,value)=DB_NAME())
    OR NOT EXISTS (SELECT 1 FROM sis_demo.sys.extended_properties WHERE class=0 AND name=N'D2Synthetic' AND CONVERT(sysname,value)=N'sis_demo')
    OR @epoch IS NULL OR '$(SourceCode)'<>'SIMULATED' OR @stage NOT IN ('baseline','delta','final')
    THROW 52440,'D2 Integration, synthetic source, stage and epoch required',1;

DECLARE @source bigint=(SELECT id FROM dbo.he_thong_ngoai WHERE ma=N'SIMULATED' AND dang_hoat_dong=1);
IF @source IS NULL THROW 52441,'Missing active D4 source',1;
IF EXISTS(SELECT 1 FROM dbo.dong_bo_goi WHERE trang_thai=N'RUNNING')
   OR EXISTS(SELECT 1 FROM dbo.dong_bo_luot WHERE trang_thai='RUNNING')
   OR EXISTS(SELECT 1 FROM dbo.dong_bo_goi_muc WHERE trang_thai IN ('RUNNING','PENDING'))
    THROW 52442,'Wait for all running sessions to finish',1;

-- The only writes in this script are to batch-local variables. Names from foundation-resources.json.
DECLARE @catalog TABLE (
    resource sysname PRIMARY KEY, src sysname, pk sysname, dest sysname, expected int,
    sis_count int, ctsv_count int, missing_count int
);
INSERT @catalog(resource,src,pk,dest,expected) VALUES
    ('units','DonVi','ID','don_vi',3),
    ('ethnicities','DanToc','DanTocID','dan_toc',1),
    ('nationalities','QuocTich','QuocTichID','quoc_tich',1),
    ('localities','DiaPhuong','DiaPhuongID','dia_phuong',1),
    ('plans','KeHoach','ID','hoc_ky',1),
    ('cohorts','KhoaHoc','ID','khoa_hoc',1),
    ('national-majors','NganhQG','ID','nganh_quoc_gia',1),
    ('programs','Nganh','ID','chuong_trinh_dao_tao',2),
    ('classes','Lop','ID','lop_sinh_hoat',2),
    ('students','HoSoSV','ID','sinh_vien',2),
    ('academic-results','HocVu','ID','du_lieu_hoc_vu_dong_bo',2),
    ('staff','HoSoCanBo','ID','can_bo',3),
    ('class-advisors','CVHT_GV','ID','phan_cong_co_van_lop',2),
    ('class-officers','PhanCongLop','ID','phan_cong_lop',2),
    ('courses','HocPhan','ID','hoc_phan',1),
    ('curriculum-items','KhungCT','ID','khung_chuong_trinh',1),
    ('course-results','DiemKyHoc','ID','diem_ky_hoc',1),
    ('reference-values','TieuThuc','ID','tieu_thuc',1),
    ('rooms','PhongHoc','ID','phong_hoc',1),
    ('room-usage','LichSuDungPhong','ID','lich_su_dung_phong',1),
    ('room-locks','KhoaPhong','ID','khoa_phong',1),
    ('room-lock-details','KhoaPhongChiTiet','ID','chi_tiet_khoa_phong',1),
    ('conduct-class-assignments','PhanLopRenLuyen','ID','phan_lop_ren_luyen',2),
    ('class-merges','GhepLopSinhHoat','ID','ghep_lop_sinh_hoat',1),
    ('tuition-paid-lines','HocPhiNop','ID','hoc_phi_sinh_vien_ky',1),
    ('tuition-due-lines','HocPhiCanNop','ID','hoc_phi_sinh_vien_ky',1),
    ('course-sections','LopHocPhan','ID','lop_hoc_phan',1);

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
        @rows int,@matched int,@miss int;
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
    EXEC sys.sp_executesql @q,N'@source bigint,@r sysname,@rows int OUTPUT,@matched int OUTPUT,@miss int OUTPUT',
        @source,@r,@rows OUTPUT,@matched OUTPUT,@miss OUTPUT;
    UPDATE @catalog SET sis_count=@rows,ctsv_count=@matched,missing_count=@miss WHERE resource=@r;
    FETCH NEXT FROM maps INTO @r,@src,@pk,@dest;
END;
CLOSE maps;
DEALLOCATE maps;

SELECT c.resource,c.sis_count,c.ctsv_count,c.missing_count,t.ct_version,t.dang_ghi_do,t.ma_loi_cuoi
FROM @catalog c LEFT JOIN dbo.dong_bo_trang_thai t ON t.tai_nguyen=c.resource AND t.he_thong_nguon_id=@source
ORDER BY c.resource;
IF (SELECT COUNT(*) FROM @catalog)<>27 OR (SELECT COUNT(*) FROM @references)<>44 OR
    EXISTS(SELECT 1 FROM @catalog WHERE ISNULL(sis_count,-1)<>expected OR ISNULL(ctsv_count,-1)<>expected OR missing_count<>0)
    THROW 52443,'D4 source count, direct mapping, parent ID or target count mismatch',1;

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
          AND g.thoi_diem_ket_thuc IS NOT NULL AND g.nguoi_kich_hoat_id IS NOT NULL)<>27
    THROW 52444,'Incomplete, failed, dirty or mismatched checkpoint history',1;
IF NOT EXISTS (SELECT 1 FROM dbo.dong_bo_goi WHERE he_thong_nguon_id=@source AND pham_vi='ALL'
               AND tong_so_muc=27 AND so_muc_thanh_cong=27 AND trang_thai='SUCCESS')
    THROW 52445,'Expected a completed ALL group',1;
IF EXISTS (SELECT 1 FROM @catalog c WHERE NOT EXISTS (
    SELECT 1 FROM dbo.dong_bo_luot l WHERE l.he_thong_nguon_id=@source AND l.tai_nguyen=c.resource
      AND l.che_do='full' AND l.trang_thai='SUCCESS' AND l.source_epoch=@epoch AND l.so_ban_ghi=c.sis_count))
    THROW 52446,'Missing full baseline evidence',1;

-- The fixture has one row per tuition side. Compare sums through the student and normalized semester.
IF NOT EXISTS (
    SELECT 1 FROM dbo.hoc_phi_sinh_vien_ky h
    JOIN dbo.sinh_vien s ON s.id=h.sinh_vien_id AND s.he_thong_nguon_id=@source
    JOIN dbo.hoc_ky k ON k.id=h.hoc_ky_id AND k.he_thong_nguon_id=@source
    JOIN dbo.dong_bo_luot p ON p.id=h.luot_thuc_nop_id AND p.tai_nguyen='tuition-paid-lines'
    JOIN dbo.dong_bo_luot d ON d.id=h.luot_phai_nop_id AND d.tai_nguyen='tuition-due-lines'
    WHERE h.he_thong_nguon_id=@source AND h.dang_hien_dien_nguon=1 AND s.mssv='D4SV01' AND k.ma='2610'
      AND p.goi_id=d.goi_id AND p.den_version=d.den_version AND p.source_epoch=@epoch AND d.source_epoch=@epoch
      AND p.trang_thai='SUCCESS' AND d.trang_thai='SUCCESS' AND p.doi_chieu_json IS NOT NULL AND d.doi_chieu_json IS NOT NULL
      AND h.hoc_phi_da_nop=(SELECT SUM(HocPhiNop) FROM sis_demo.dbo.HocPhiNop WHERE HoSoSVID=4101 AND KeHoachID=4101)
      AND h.hoc_phi=(SELECT SUM(SoTien) FROM sis_demo.dbo.HocPhiCanNop WHERE HoSoSVID=4101 AND KeHoachID=4101))
   OR NOT EXISTS (SELECT 1 FROM dbo.dong_bo_trang_thai p JOIN dbo.dong_bo_trang_thai d
          ON p.he_thong_nguon_id=d.he_thong_nguon_id AND p.ct_version=d.ct_version
          WHERE p.he_thong_nguon_id=@source AND p.tai_nguyen='tuition-paid-lines' AND d.tai_nguyen='tuition-due-lines')
    THROW 52447,'Tuition pair totals, anchors or provenance differ',1;

IF NOT EXISTS(SELECT 1 FROM dbo.quoc_tich q JOIN sis_demo.dbo.QuocTich n ON n.QuocTichID=4101
              WHERE q.he_thong_nguon_id=@source AND q.ma_dinh_danh_ben_ngoai=N'4101' AND q.ma=n.MaQuocTich
                AND q.ten=n.TenQuocTich AND q.ten=CASE WHEN @stage='baseline' THEN N'D4 Nation A' WHEN @stage='delta' THEN N'D4 Nation B' ELSE N'D4 Nation C' END)
    THROW 52448,'Nationality sample mismatch',1;
IF @stage='final' AND NOT EXISTS (
    SELECT 1 FROM dbo.dong_bo_luot l
    WHERE l.he_thong_nguon_id=@source AND l.tai_nguyen='nationalities' AND l.source_epoch=@epoch
      AND l.che_do='full' AND l.trang_thai='SUCCESS' AND l.den_version>=4 AND l.so_ban_ghi=1)
    THROW 52451,'No full resync after retention test',1;
IF @stage IN ('delta','final')
BEGIN
    IF (SELECT COUNT(*) FROM dbo.dong_bo_luot WHERE he_thong_nguon_id=@source AND tai_nguyen='nationalities'
          AND source_epoch=@epoch AND che_do='incremental' AND tu_version<den_version AND trang_thai='SUCCESS'
          AND so_ban_ghi=1)<>1
        THROW 52449,'Expected one incremental nationality change',1;
    IF (SELECT COUNT(DISTINCT b.nguoi_dung_id) FROM dbo.dinh_danh_dang_nhap b
        JOIN dbo.TaiKhoan a ON a.ID=TRY_CONVERT(uniqueidentifier,b.ma_chu_the_dang_nhap) AND a.TrangThai=1
        JOIN dbo.nguoi_dung u ON u.id=b.nguoi_dung_id AND u.dang_hoat_dong=1
        WHERE b.ma_nha_cung_cap=N'https://issuer.ctsv.home.arpa' AND b.thoi_diem_xac_minh IS NOT NULL
          AND (EXISTS (SELECT 1 FROM dbo.can_bo cb WHERE cb.nguoi_dung_id=u.id AND cb.he_thong_nguon_id=@source
                       AND cb.ma_cb IN (N'D4CB01',N'D4CB02',N'D4CB03'))
            OR EXISTS (SELECT 1 FROM dbo.sinh_vien sv WHERE sv.nguoi_dung_id=u.id AND sv.he_thong_nguon_id=@source
                       AND sv.mssv IN (N'D4SV01',N'D4SV02'))))<>5
        THROW 52450,'Expected five distinct verified business account bindings',1;
END;
SELECT trang_thai,ma_loi,COUNT(*) AS groups_count FROM dbo.dong_bo_goi
WHERE he_thong_nguon_id=@source GROUP BY trang_thai,ma_loi;
SELECT @stage AS stage,COUNT(*) AS clean_resources,SUM(sis_count) AS input_rows,
       SUM(CASE WHEN resource<>'tuition-due-lines' THEN ctsv_count ELSE 0 END) AS target_rows FROM @catalog;

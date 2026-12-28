-- SQL Server 2022 Developer. Only a fresh, isolated S3 SIS. SQLCMD -b -d sis_demo -v Scale=small|large.
SET NOCOUNT ON;
SET XACT_ABORT ON;
DECLARE @scale nvarchar(20)=N'$(Scale)';
IF @scale NOT IN ('small','large') OR DB_NAME() <> N'sis_demo'
   OR ORIGINAL_LOGIN() NOT IN (N'sis_migrate',N'sa') OR ISNULL(IS_MEMBER(N'db_owner'),0)<>1
   OR ISNULL(CONVERT(sysname,SERVERPROPERTY('MachineName')),N'') <> N'sqlserver'
   OR ISNULL(CONVERT(sysname,SERVERPROPERTY('ServerName')),N'') <> N'sqlserver'
   OR SERVERPROPERTY('InstanceName') IS NOT NULL OR @@SERVICENAME <> N'MSSQLSERVER'
   OR @@VERSION NOT LIKE '%Linux%' OR CONVERT(int,SERVERPROPERTY('ProductMajorVersion'))<>16
   OR NOT EXISTS (SELECT 1 FROM sys.extended_properties WHERE class=0 AND name=N'D2Synthetic' AND CONVERT(sysname,value)=DB_NAME())
   OR NOT EXISTS (SELECT 1 FROM sys.extended_properties WHERE class=0 AND name=N'S3Scale' AND CONVERT(sysname,value)=@scale)
   OR NOT EXISTS (SELECT 1 FROM dbo.flyway_schema_history WHERE version='10' AND success=1)
   OR EXISTS (SELECT 1 FROM dbo.flyway_schema_history WHERE success=0 OR TRY_CONVERT(int,version)>10)
   OR CHANGE_TRACKING_CURRENT_VERSION() IS NULL OR (SELECT COUNT(*) FROM sys.change_tracking_tables)<>27
   OR EXISTS (SELECT 1 FROM sys.foreign_keys WHERE is_disabled=1 OR is_not_trusted=1)
    THROW 52701,'Wrong S3 target, schema or change tracking.',1;
DECLARE @n int=IIF(@scale='small',360,14000), @classes int=IIF(@scale='small',12,400), @faculties int=IIF(@scale='small',3,9);
BEGIN TRANSACTION;
-- Full set only. Refuse to overwrite even an earlier successful run.
IF EXISTS (SELECT 1 FROM dbo.DanToc WITH (UPDLOCK,HOLDLOCK))
 OR EXISTS (SELECT 1 FROM dbo.QuocTich WITH (UPDLOCK,HOLDLOCK))
 OR EXISTS (SELECT 1 FROM dbo.DiaPhuong WITH (UPDLOCK,HOLDLOCK))
 OR EXISTS (SELECT 1 FROM dbo.TieuThuc WITH (UPDLOCK,HOLDLOCK))
 OR EXISTS (SELECT 1 FROM dbo.DonVi WITH (UPDLOCK,HOLDLOCK))
 OR EXISTS (SELECT 1 FROM dbo.KeHoach WITH (UPDLOCK,HOLDLOCK))
 OR EXISTS (SELECT 1 FROM dbo.KhoaHoc WITH (UPDLOCK,HOLDLOCK))
 OR EXISTS (SELECT 1 FROM dbo.NganhQG WITH (UPDLOCK,HOLDLOCK))
 OR EXISTS (SELECT 1 FROM dbo.Nganh WITH (UPDLOCK,HOLDLOCK))
 OR EXISTS (SELECT 1 FROM dbo.Lop WITH (UPDLOCK,HOLDLOCK))
 OR EXISTS (SELECT 1 FROM dbo.HoSoSV WITH (UPDLOCK,HOLDLOCK))
 OR EXISTS (SELECT 1 FROM dbo.HoSoCanBo WITH (UPDLOCK,HOLDLOCK))
 OR EXISTS (SELECT 1 FROM dbo.CVHT_GV WITH (UPDLOCK,HOLDLOCK))
 OR EXISTS (SELECT 1 FROM dbo.PhanCongLop WITH (UPDLOCK,HOLDLOCK))
 OR EXISTS (SELECT 1 FROM dbo.GhepLopSinhHoat WITH (UPDLOCK,HOLDLOCK))
 OR EXISTS (SELECT 1 FROM dbo.PhanLopRenLuyen WITH (UPDLOCK,HOLDLOCK))
 OR EXISTS (SELECT 1 FROM dbo.HocPhan WITH (UPDLOCK,HOLDLOCK))
 OR EXISTS (SELECT 1 FROM dbo.KhungCT WITH (UPDLOCK,HOLDLOCK))
 OR EXISTS (SELECT 1 FROM dbo.HocVu WITH (UPDLOCK,HOLDLOCK))
 OR EXISTS (SELECT 1 FROM dbo.DiemKyHoc WITH (UPDLOCK,HOLDLOCK))
 OR EXISTS (SELECT 1 FROM dbo.HocPhiNop WITH (UPDLOCK,HOLDLOCK))
 OR EXISTS (SELECT 1 FROM dbo.HocPhiCanNop WITH (UPDLOCK,HOLDLOCK))
 OR EXISTS (SELECT 1 FROM dbo.PhongHoc WITH (UPDLOCK,HOLDLOCK))
 OR EXISTS (SELECT 1 FROM dbo.LopHocPhan WITH (UPDLOCK,HOLDLOCK))
 OR EXISTS (SELECT 1 FROM dbo.LichSuDungPhong WITH (UPDLOCK,HOLDLOCK))
 OR EXISTS (SELECT 1 FROM dbo.KhoaPhong WITH (UPDLOCK,HOLDLOCK))
 OR EXISTS (SELECT 1 FROM dbo.KhoaPhongChiTiet WITH (UPDLOCK,HOLDLOCK))
    THROW 52702,'S3 requires a fresh SIS. Verify an existing set instead of reloading.',1;

SET IDENTITY_INSERT dbo.DanToc ON;
INSERT dbo.DanToc(DanTocID,MaDanToc,TenDanToc)
VALUES (1,'S3DT01',N'Dân tộc mẫu');
SET IDENTITY_INSERT dbo.DanToc OFF;
SET IDENTITY_INSERT dbo.QuocTich ON;
INSERT dbo.QuocTich(QuocTichID,MaQuocTich,TenQuocTich)
VALUES (1,'S3QT01','S3 Nation A');
SET IDENTITY_INSERT dbo.QuocTich OFF;
SET IDENTITY_INSERT dbo.DiaPhuong ON;
INSERT dbo.DiaPhuong(DiaPhuongID,MaDP,TenDP)
VALUES (1,'S3DP01',N'Địa phương mẫu');
SET IDENTITY_INSERT dbo.DiaPhuong OFF;
SET IDENTITY_INSERT dbo.TieuThuc ON;
INSERT dbo.TieuThuc(ID,Ma,Ten,GiaTri)
VALUES (1,'S3TT01',N'Tiêu thức mẫu','1');
SET IDENTITY_INSERT dbo.TieuThuc OFF;

SET IDENTITY_INSERT dbo.DonVi ON;
INSERT dbo.DonVi(ID,MaDV,TenDV,MaBP,dang_hoat_dong)
SELECT value,CONCAT('S3K',value),CONCAT(N'Khoa mẫu ',value),'199',1 FROM GENERATE_SERIES(1,@faculties)
UNION ALL SELECT 120,'120',N'Phòng công tác sinh viên','100',1
UNION ALL SELECT 121,'121',N'Ban giám hiệu','100',1;
SET IDENTITY_INSERT dbo.DonVi OFF;
SET IDENTITY_INSERT dbo.KeHoach ON;
INSERT dbo.KeHoach(ID,MaKH,TenKH,NamHoc,NgayDau,TuanDau,SoTuan)
VALUES (1,'2510',N'Học kỳ 1 năm 2025-2026','2025-2026','2025-08-04','1',21),
       (2,'2520',N'Học kỳ 2 năm 2025-2026','2025-2026','2026-01-05','1',21),
       (3,'2610',N'Học kỳ 1 năm 2026-2027','2026-2027','2026-08-17','1',21);
SET IDENTITY_INSERT dbo.KeHoach OFF;
SET IDENTITY_INSERT dbo.KhoaHoc ON;
INSERT dbo.KhoaHoc(ID,MaKH,NamTuyenSinh)
VALUES (1,'S3K25A',2025),(2,'S3K25B',2025);
SET IDENTITY_INSERT dbo.KhoaHoc OFF;
SET IDENTITY_INSERT dbo.NganhQG ON;
INSERT dbo.NganhQG(ID,MaNganhQG,TenNganhQG,CapDT)
VALUES (1,'S3QG01',N'Ngành quốc gia mẫu','DH');
SET IDENTITY_INSERT dbo.NganhQG OFF;
SET IDENTITY_INSERT dbo.Nganh ON;
INSERT dbo.Nganh(ID,MaNganh,TenNganh,NganhQGID,KhoaQLID,KyBDauID,SoTinChi,SoHK,InUse,LoaiCTDT,BatDau,CapDT)
SELECT value,CONCAT('S3N',value),CONCAT(N'Chương trình ',value),1,value,1,120,8,'1',IIF(value%2=1,'CN','KS'),'2025','DH'
FROM GENERATE_SERIES(1,@faculties);
SET IDENTITY_INSERT dbo.Nganh OFF;
SET IDENTITY_INSERT dbo.Lop ON;
INSERT dbo.Lop(ID,MaLop,TenLop,NganhID,KhoaQLID,KhoaHocID,MaKhung,HinhThuc,LopGhep,CapDT)
SELECT value,CONCAT('S3L',RIGHT(CONCAT('000',value),3)),CONCAT(N'Lớp ',value),faculty,faculty,IIF(value=1,1,2),CONCAT('S3CT',faculty),'HT1','0','DH'
FROM GENERATE_SERIES(1,@classes) CROSS APPLY (VALUES (1+(value-1)%@faculties)) f(faculty)
UNION ALL SELECT 401,'S3L401',N'Lớp ghép kỳ A',2,2,2,'S3CT2','HT1','1','DH';
SET IDENTITY_INSERT dbo.Lop OFF;

-- Class 1 has five students. The other classes are packed in two bands.
DECLARE @size int=IIF(@scale='small',32,35), @band int=IIF(@scale='small',10,369);
SET IDENTITY_INSERT dbo.HoSoSV ON;
INSERT dbo.HoSoSV(ID,MaSV,MaHS,HoTen,NgaySinh,LopID,KhoaQLID,KhoaHocID,NganhID,NoiSinhID,DanTocID,QuocTichID,HocKyBDID,HocKyApDungID,Email,TrangThaiHocTap,NgayNhapHoc,CapDT,HeDT)
SELECT value,CONCAT('S3SV',num),CONCAT('S3HS',num),CONCAT(N'Sinh viên ',num),DATEADD(day,value%360,CONVERT(date,'20070101')),
       l.ID,l.KhoaQLID,l.KhoaHocID,l.NganhID,1,1,1,1,IIF(value<=5,3,2),CONCAT('s3sv',num,'@demo.invalid'),'DANG_HOC','2025-08-01','DH','HT1'
FROM GENERATE_SERIES(1,@n)
CROSS APPLY (VALUES (RIGHT(CONCAT('00000',value),5))) d(num)
JOIN dbo.Lop l ON l.ID=CASE WHEN value<=5 THEN 1 WHEN value<=5+@size*@band THEN 2+(value-6)/@size
    WHEN @scale='small' THEN 12 ELSE 2+@band+(value-6-@size*@band)/36 END;
SET IDENTITY_INSERT dbo.HoSoSV OFF;
SET IDENTITY_INSERT dbo.HoSoCanBo ON;
INSERT dbo.HoSoCanBo(ID,MaHS,DonViID,HoTen,MaChucVu,Email,HuuTri,HetHL,MaBP)
SELECT value*10+slot,CONCAT('S3CB',value,slot),value,CONCAT(title,N' Khoa ',value),positionCode,
       CONCAT('s3cb',value,slot,'@demo.invalid'),'0','0','199'
FROM GENERATE_SERIES(1,@faculties)
CROSS JOIN (VALUES(1,N'Trưởng khoa','CV1209'),(2,N'Phó khoa','CV1210'),(3,N'Thư ký','GV'),(4,N'Cố vấn','GV')) p(slot,title,positionCode)
UNION ALL SELECT 101,'S3CV',120,N'Chuyên viên mẫu','CV','s3cv@demo.invalid','0','0','100'
UNION ALL SELECT 102,'S3PP',120,N'Phó phòng mẫu','CV1204','s3pp@demo.invalid','0','0','100'
UNION ALL SELECT 103,'S3PHT',121,N'Phó hiệu trưởng mẫu','PHT','s3pht@demo.invalid','0','0','100';
SET IDENTITY_INSERT dbo.HoSoCanBo OFF;
SET IDENTITY_INSERT dbo.CVHT_GV ON;
INSERT dbo.CVHT_GV(ID,LopID,KeHoachID,HoSoCanBoID,NgayGan)
SELECT l.ID*10+k.ID,l.ID,k.ID,l.KhoaQLID*10+4,CONVERT(datetimeoffset,k.NgayDau)
FROM dbo.Lop l JOIN dbo.KeHoach k ON l.ID=1 OR k.ID<=2 AND (l.ID<=@classes OR k.ID=1);
SET IDENTITY_INSERT dbo.CVHT_GV OFF;
SET IDENTITY_INSERT dbo.PhanCongLop ON;
INSERT dbo.PhanCongLop(ID,LopID,KeHoachID,HoSoSVID,MaChucVu,NgayGan)
SELECT a.ID,a.LopID,a.KeHoachID,MIN(s.ID),'LT',a.NgayGan
FROM dbo.CVHT_GV a JOIN dbo.HoSoSV s ON a.LopID=IIF(a.KeHoachID=1 AND s.ID=6,401,s.LopID)
GROUP BY a.ID,a.LopID,a.KeHoachID,a.NgayGan;
SET IDENTITY_INSERT dbo.PhanCongLop OFF;
SET IDENTITY_INSERT dbo.GhepLopSinhHoat ON;
INSERT dbo.GhepLopSinhHoat(ID,KeHoachID,LopGocID,LopNhanID)
VALUES (1,1,2,401);
SET IDENTITY_INSERT dbo.GhepLopSinhHoat OFF;
SET IDENTITY_INSERT dbo.PhanLopRenLuyen ON;
INSERT dbo.PhanLopRenLuyen(ID,KeHoachID,HoSoSVID,LopRenLuyenID)
VALUES (1,1,6,401);
SET IDENTITY_INSERT dbo.PhanLopRenLuyen OFF;

SET IDENTITY_INSERT dbo.HocPhan ON;
INSERT dbo.HocPhan(ID,MaHP,TenHP,SoTC,LoaiHP,CapDT,HPao,DATN)
SELECT value,CONCAT('S3HP',value),CONCAT(N'Học phần ',value),3,'BB','DH','0','0'
FROM GENERATE_SERIES(1,15);
SET IDENTITY_INSERT dbo.HocPhan OFF;
SET IDENTITY_INSERT dbo.KhungCT ON;
INSERT dbo.KhungCT(ID,MaKhung,HocPhanID,HocKy,TuChon)
SELECT n.ID*100+h.ID,CONCAT('S3CT',n.ID),h.ID,1+(h.ID-1)/5,'0'
FROM dbo.Nganh n CROSS JOIN dbo.HocPhan h;
SET IDENTITY_INSERT dbo.KhungCT OFF;
SET IDENTITY_INSERT dbo.HocVu ON;
INSERT dbo.HocVu(ID,HoSoSVID,KeHoachID,NganhID,NamHoc,HK,HPDangKy,HPBatBuoc,DiemTBHT10,DiemTBHB,DiemRL,IDCodeHoc,KLDK,SoTCHocLai,KLHL,HPTichLuy,ThoiHoc,NgungHoc,DungHoc)
SELECT s.ID*10+k.ID,s.ID,k.ID,s.NganhID,k.NamHoc,IIF(k.ID=2,'2','1'),5,5,score,score,
       CASE WHEN k.ID=3 THEN NULL WHEN k.ID=1 THEN '80' WHEN s.ID=1 THEN '90' WHEN s.ID IN (3,5) THEN '65' WHEN s.ID=4 THEN '64' ELSE '80' END,
       k.MaKH,15,0,0,IIF(k.ID=1,5,10),'0','0','0'
FROM dbo.HoSoSV s JOIN dbo.KeHoach k ON s.ID<=5 OR k.ID<3
CROSS APPLY (VALUES(CASE WHEN k.ID=3 THEN NULL WHEN k.ID=1 THEN 8 WHEN s.ID=1 THEN 9 WHEN s.ID BETWEEN 3 AND 5 THEN 7 ELSE 8 END)) marks(score);
SET IDENTITY_INSERT dbo.HocVu OFF;
SET IDENTITY_INSERT dbo.DiemKyHoc ON;
INSERT dbo.DiemKyHoc(ID,KeHoachID,HoSoSVID,HocPhanID,Diem,HocLai,IsChecked)
SELECT v.ID*10+value,v.KeHoachID,v.HoSoSVID,(v.KeHoachID-1)*5+value,
       CASE WHEN v.KeHoachID=2 AND v.HoSoSVID IN (3,4) THEN CHOOSE(value,5,7,7,8,8)
            WHEN v.KeHoachID=2 AND v.HoSoSVID=5 THEN CHOOSE(value,4,7,8,8,8)
            ELSE v.DiemTBHB END,'0','1'
FROM dbo.HocVu v CROSS JOIN GENERATE_SERIES(1,5) WHERE v.KeHoachID<=2;
SET IDENTITY_INSERT dbo.DiemKyHoc OFF;
INSERT dbo.HocPhiNop(ID,HoSoSVID,KeHoachID,MaHS,IDCode,HocPhiNop)
SELECT v.ID*10+value,s.ID,v.KeHoachID,s.MaHS,v.IDCodeHoc,IIF(v.KeHoachID=2,3000000,6000000)
FROM dbo.HocVu v JOIN dbo.HoSoSV s ON s.ID=v.HoSoSVID CROSS JOIN GENERATE_SERIES(1,2)
WHERE (value=1 OR v.KeHoachID=2) AND NOT (s.ID=6 AND v.KeHoachID=2);
SET IDENTITY_INSERT dbo.HocPhiCanNop ON;
INSERT dbo.HocPhiCanNop(ID,IDGoc,HoSoSVID,KeHoachID,MaHS,IDCode,Dot,HienThi,SoTien,TepNguon)
SELECT v.ID,v.ID,s.ID,v.KeHoachID,s.MaHS,v.IDCodeHoc,1,1,6000000,'S3-synthetic'
FROM dbo.HocVu v JOIN dbo.HoSoSV s ON s.ID=v.HoSoSVID;
SET IDENTITY_INSERT dbo.HocPhiCanNop OFF;

SET IDENTITY_INSERT dbo.PhongHoc ON;
INSERT dbo.PhongHoc(ID,SoPhong,MaGD,NoUse,[Lock])
VALUES (1,'S3R01','S3',0,0),(2,'S3R02','S3',0,0);
SET IDENTITY_INSERT dbo.PhongHoc OFF;
SET IDENTITY_INSERT dbo.LopHocPhan ON;
INSERT dbo.LopHocPhan(ID,MaLopHP,TenLopHP,KeHoachID,HoSoCanBoID,HocPhanID)
VALUES (1,'2610S3HP1101',N'Lớp học phần mẫu',3,14,11);
SET IDENTITY_INSERT dbo.LopHocPhan OFF;
SET IDENTITY_INSERT dbo.LichSuDungPhong ON;
INSERT dbo.LichSuDungPhong(ID,MalopHP,Phong,Ngay,TietDau,TietCuoi,KoShow,HocOnline,NgayLe,LichThi)
VALUES (1,'2610S3HP1101','S3R01','20260914',1,3,0,0,0,0);
SET IDENTITY_INSERT dbo.LichSuDungPhong OFF;
SET IDENTITY_INSERT dbo.KhoaPhong ON;
INSERT dbo.KhoaPhong(ID,PhieuKhoa,TuNgay,DenNgay,KhoaT7,KhoaCN)
VALUES (1,'S3LOCK01','20260915','20260915',0,0);
SET IDENTITY_INSERT dbo.KhoaPhong OFF;
SET IDENTITY_INSERT dbo.KhoaPhongChiTiet ON;
INSERT dbo.KhoaPhongChiTiet(ID,PhieuCT,TuNgayCT,DenNgayCT,Phong,Sang,Chieu,Toi)
VALUES (1,'S3LOCK01','20260915','20260915','S3R01',1,0,0);
SET IDENTITY_INSERT dbo.KhoaPhongChiTiet OFF;

IF (SELECT COUNT(*) FROM dbo.HoSoSV)<>@n
 OR (SELECT COUNT(DISTINCT LopID) FROM dbo.HoSoSV)<>@classes
 OR (SELECT COUNT(*) FROM dbo.HocVu)<>2*@n+5
 OR (SELECT COUNT(*) FROM dbo.DiemKyHoc)<>10*@n
 OR (SELECT COUNT(*) FROM dbo.HocPhiNop)<>3*@n+3
 OR (SELECT COUNT(*) FROM dbo.HocPhiCanNop)<>2*@n+5
 OR (SELECT COUNT(*) FROM dbo.PhanCongLop WHERE KeHoachID=3 AND LopID=1 AND HoSoSVID=1)<>1
 OR EXISTS (SELECT v.ID FROM dbo.HocVu v JOIN dbo.DiemKyHoc d ON d.HoSoSVID=v.HoSoSVID AND d.KeHoachID=v.KeHoachID
            GROUP BY v.ID,v.DiemTBHB HAVING COUNT(*)<>5 OR AVG(d.Diem)<>v.DiemTBHB)
    THROW 52703,'Synthetic cardinality or academic invariants failed.',1;
COMMIT TRANSACTION;
SELECT @scale AS fixture_scale,@n AS students,@classes AS regular_classes,CHANGE_TRACKING_CURRENT_VERSION() AS ct_version;

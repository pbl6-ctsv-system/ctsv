-- Synthetic fixtures only. Use sqlcmd -b -d sis_demo inside D2 Integration.
SET NOCOUNT ON;
SET XACT_ABORT ON;
IF DB_NAME() <> N'sis_demo'
   OR ORIGINAL_LOGIN() NOT IN (N'sis_migrate',N'sa')
   OR (ISNULL(IS_MEMBER(N'db_owner'),0) <> 1 AND ISNULL(IS_SRVROLEMEMBER(N'sysadmin'),0) <> 1)
   OR ISNULL(CONVERT(sysname,SERVERPROPERTY('MachineName')),N'') <> N'sqlserver'
   OR ISNULL(CONVERT(sysname,SERVERPROPERTY('ServerName')),N'') <> N'sqlserver'
   OR SERVERPROPERTY('InstanceName') IS NOT NULL OR @@SERVICENAME <> N'MSSQLSERVER'
   OR @@VERSION NOT LIKE '%Linux%'
   OR NOT EXISTS (SELECT 1 FROM sys.extended_properties WHERE class=0 AND name=N'D2Synthetic' AND CONVERT(sysname,value)=DB_NAME())
   OR NOT EXISTS (SELECT 1 FROM dbo.flyway_schema_history WHERE version='10' AND success=1)
   OR CHANGE_TRACKING_CURRENT_VERSION() IS NULL OR (SELECT COUNT(*) FROM sys.change_tracking_tables) <> 27
   OR EXISTS (SELECT 1 FROM sys.foreign_keys WHERE is_disabled=1 OR is_not_trusted=1)
   OR NOT EXISTS (SELECT 1 FROM dbo.DanToc WHERE DanTocID=1 AND MaDanToc=N'D2-SIMULATED-001')
    THROW 52410, 'Expected D2 Integration SIS with V10, fixture and valid FK/CT state.', 1;

BEGIN TRANSACTION;
DECLARE @before bigint = CHANGE_TRACKING_CURRENT_VERSION();
-- Insert the whole set once. Never merge with an unknown or partially populated SIS.
DECLARE @fresh bit = CASE WHEN EXISTS (SELECT 1 FROM dbo.QuocTich WITH (UPDLOCK,HOLDLOCK)) THEN 0 ELSE 1 END;
IF @fresh=1
BEGIN
    IF EXISTS (SELECT 1 FROM dbo.DonVi)
       OR EXISTS (SELECT 1 FROM dbo.DiaPhuong)
       OR EXISTS (SELECT 1 FROM dbo.KeHoach)
       OR EXISTS (SELECT 1 FROM dbo.KhoaHoc)
       OR EXISTS (SELECT 1 FROM dbo.NganhQG)
       OR EXISTS (SELECT 1 FROM dbo.Nganh)
       OR EXISTS (SELECT 1 FROM dbo.Lop)
       OR EXISTS (SELECT 1 FROM dbo.HoSoSV)
       OR EXISTS (SELECT 1 FROM dbo.HocVu)
       OR EXISTS (SELECT 1 FROM dbo.HoSoCanBo)
       OR EXISTS (SELECT 1 FROM dbo.CVHT_GV)
       OR EXISTS (SELECT 1 FROM dbo.PhanCongLop)
       OR EXISTS (SELECT 1 FROM dbo.HocPhan)
       OR EXISTS (SELECT 1 FROM dbo.KhungCT)
       OR EXISTS (SELECT 1 FROM dbo.DiemKyHoc)
       OR EXISTS (SELECT 1 FROM dbo.TieuThuc)
       OR EXISTS (SELECT 1 FROM dbo.PhongHoc)
       OR EXISTS (SELECT 1 FROM dbo.LopHocPhan)
       OR EXISTS (SELECT 1 FROM dbo.LichSuDungPhong)
       OR EXISTS (SELECT 1 FROM dbo.KhoaPhong)
       OR EXISTS (SELECT 1 FROM dbo.KhoaPhongChiTiet)
       OR EXISTS (SELECT 1 FROM dbo.PhanLopRenLuyen)
       OR EXISTS (SELECT 1 FROM dbo.GhepLopSinhHoat)
       OR EXISTS (SELECT 1 FROM dbo.HocPhiNop)
       OR EXISTS (SELECT 1 FROM dbo.HocPhiCanNop)
        THROW 52411, 'Unexpected SIS rows before seed.', 1;

    SET IDENTITY_INSERT dbo.DonVi ON;
    INSERT dbo.DonVi(ID,MaDV,TenDV,MaBP,dang_hoat_dong)
    VALUES (4101,N'D4DV01',N'D4 Faculty A',N'199',1),
           (4102,N'D4DV02',N'D4 Faculty B',N'199',1),
           (4103,N'120',N'D4 Student Affairs',N'100',1);
    SET IDENTITY_INSERT dbo.DonVi OFF;

    SET IDENTITY_INSERT dbo.QuocTich ON;
    INSERT dbo.QuocTich(QuocTichID,MaQuocTich,TenQuocTich)
    VALUES (4101,N'D4QT01',N'D4 Nation A');
    SET IDENTITY_INSERT dbo.QuocTich OFF;

    SET IDENTITY_INSERT dbo.DiaPhuong ON;
    INSERT dbo.DiaPhuong(DiaPhuongID,MaDP,TenDP)
    VALUES (4101,N'D4DP01',N'D4 Locality');
    SET IDENTITY_INSERT dbo.DiaPhuong OFF;

    SET IDENTITY_INSERT dbo.KeHoach ON;
    INSERT dbo.KeHoach(ID,MaKH,TenKH,NamHoc,NgayDau,SoTuan)
    VALUES (4101,N'2610',N'D4 Semester 1',N'2026-2027',N'2026-09-01',18);
    SET IDENTITY_INSERT dbo.KeHoach OFF;

    SET IDENTITY_INSERT dbo.KhoaHoc ON;
    INSERT dbo.KhoaHoc(ID,MaKH,NamTuyenSinh)
    VALUES (4101,N'D4K26',2026);
    SET IDENTITY_INSERT dbo.KhoaHoc OFF;

    SET IDENTITY_INSERT dbo.NganhQG ON;
    INSERT dbo.NganhQG(ID,MaNganhQG,TenNganhQG,CapDT)
    VALUES (4101,N'D4QG01',N'D4 National Major',N'DH');
    SET IDENTITY_INSERT dbo.NganhQG OFF;

    SET IDENTITY_INSERT dbo.Nganh ON;
    INSERT dbo.Nganh(ID,MaNganh,TenNganh,NganhQGID,KhoaQLID,KyBDauID,SoTinChi,SoHK,InUse)
    VALUES (4101,N'D4N01',N'D4 Program A',4101,4101,4101,120,8,N'1'),
           (4102,N'D4N02',N'D4 Program B',4101,4102,4101,120,8,N'1');
    SET IDENTITY_INSERT dbo.Nganh OFF;

    SET IDENTITY_INSERT dbo.Lop ON;
    INSERT dbo.Lop(ID,MaLop,TenLop,NganhID,KhoaQLID,KhoaHocID,MaKhung)
    VALUES (4101,N'D4LOP01',N'D4 Class A',4101,4101,4101,N'D4K01'),
           (4102,N'D4LOP02',N'D4 Class B',4102,4102,4101,N'D4K02');
    SET IDENTITY_INSERT dbo.Lop OFF;

    SET IDENTITY_INSERT dbo.HoSoSV ON;
    INSERT dbo.HoSoSV(ID,MaSV,MaHS,HoTen,LopID,KhoaQLID,KhoaHocID,NganhID,NoiSinhID,DanTocID,QuocTichID,HocKyBDID,HocKyApDungID,Email)
    VALUES (4101,N'D4SV01',N'D4HS01',N'D4 Student A',4101,4101,4101,4101,4101,1,4101,4101,4101,N'd4sv01@demo.invalid'),
           (4102,N'D4SV02',N'D4HS02',N'D4 Student B',4102,4102,4101,4102,4101,1,4101,4101,4101,N'd4sv02@demo.invalid');
    SET IDENTITY_INSERT dbo.HoSoSV OFF;

    SET IDENTITY_INSERT dbo.HocVu ON;
    INSERT dbo.HocVu(ID,HoSoSVID,KeHoachID,NganhID,NamHoc,HK,DiemTBHT10,IDCodeHoc)
    VALUES (4101,4101,4101,4101,N'2026-2027',N'1',8,N'2610'),
           (4102,4102,4101,4102,N'2026-2027',N'1',7,N'2610');
    SET IDENTITY_INSERT dbo.HocVu OFF;

    SET IDENTITY_INSERT dbo.HoSoCanBo ON;
    INSERT dbo.HoSoCanBo(ID,MaHS,DonViID,HoTen,MaChucVu,Email,HuuTri,HetHL,MaBP)
    VALUES (4101,N'D4CB01',4101,N'D4 Advisor A',N'GV',N'd4cb01@demo.invalid',N'0',N'0',N'199'),
           (4102,N'D4CB02',4102,N'D4 Advisor B',N'GV',N'd4cb02@demo.invalid',N'0',N'0',N'199'),
           (4103,N'D4CB03',4103,N'D4 Staff C',N'CV1204',N'd4cb03@demo.invalid',N'0',N'0',N'100');
    SET IDENTITY_INSERT dbo.HoSoCanBo OFF;

    SET IDENTITY_INSERT dbo.CVHT_GV ON;
    INSERT dbo.CVHT_GV(ID,LopID,KeHoachID,HoSoCanBoID,NgayGan)
    VALUES (4101,4101,4101,4101,'2026-09-01T00:00:00+00:00'),
           (4102,4102,4101,4102,'2026-09-01T00:00:00+00:00');
    SET IDENTITY_INSERT dbo.CVHT_GV OFF;

    SET IDENTITY_INSERT dbo.PhanCongLop ON;
    INSERT dbo.PhanCongLop(ID,LopID,KeHoachID,HoSoSVID,MaChucVu,NgayGan)
    VALUES (4101,4101,4101,4101,N'LT','2026-09-01T00:00:00+00:00'),
           (4102,4102,4101,4102,N'LT','2026-09-01T00:00:00+00:00');
    SET IDENTITY_INSERT dbo.PhanCongLop OFF;

    SET IDENTITY_INSERT dbo.HocPhan ON;
    INSERT dbo.HocPhan(ID,MaHP,TenHP,SoTC)
    VALUES (4101,N'D4HP01',N'D4 Course',3);
    SET IDENTITY_INSERT dbo.HocPhan OFF;

    SET IDENTITY_INSERT dbo.KhungCT ON;
    INSERT dbo.KhungCT(ID,MaKhung,HocPhanID,HocKy)
    VALUES (4101,N'D4K01',4101,1);
    SET IDENTITY_INSERT dbo.KhungCT OFF;

    SET IDENTITY_INSERT dbo.DiemKyHoc ON;
    INSERT dbo.DiemKyHoc(ID,KeHoachID,HoSoSVID,HocPhanID,Diem)
    VALUES (4101,4101,4101,4101,8);
    SET IDENTITY_INSERT dbo.DiemKyHoc OFF;

    SET IDENTITY_INSERT dbo.TieuThuc ON;
    INSERT dbo.TieuThuc(ID,Ma,Ten,GiaTri)
    VALUES (4101,N'D4TT01',N'D4 Reference',N'1');
    SET IDENTITY_INSERT dbo.TieuThuc OFF;

    SET IDENTITY_INSERT dbo.PhongHoc ON;
    INSERT dbo.PhongHoc(ID,SoPhong,MaGD,NoUse,[Lock])
    VALUES (4101,'D4R01','D4',0,0);
    SET IDENTITY_INSERT dbo.PhongHoc OFF;

    SET IDENTITY_INSERT dbo.LopHocPhan ON;
    INSERT dbo.LopHocPhan(ID,MaLopHP,TenLopHP,KeHoachID,HoSoCanBoID,HocPhanID)
    VALUES (4101,'2610D4HP0101',N'D4 Section',4101,4101,4101);
    SET IDENTITY_INSERT dbo.LopHocPhan OFF;

    SET IDENTITY_INSERT dbo.LichSuDungPhong ON;
    INSERT dbo.LichSuDungPhong(ID,MalopHP,Phong,Ngay,TietDau,TietCuoi,KoShow,HocOnline,NgayLe,LichThi)
    VALUES (4101,'2610D4HP0101','D4R01','20260914',1,3,0,0,0,0);
    SET IDENTITY_INSERT dbo.LichSuDungPhong OFF;

    SET IDENTITY_INSERT dbo.KhoaPhong ON;
    INSERT dbo.KhoaPhong(ID,PhieuKhoa,TuNgay,DenNgay,KhoaT7,KhoaCN)
    VALUES (4101,'D4LOCK01','20260915','20260915',0,0);
    SET IDENTITY_INSERT dbo.KhoaPhong OFF;

    SET IDENTITY_INSERT dbo.KhoaPhongChiTiet ON;
    INSERT dbo.KhoaPhongChiTiet(ID,PhieuCT,TuNgayCT,DenNgayCT,Phong,Sang,Chieu,Toi)
    VALUES (4101,'D4LOCK01','20260915','20260915','D4R01',1,0,0);
    SET IDENTITY_INSERT dbo.KhoaPhongChiTiet OFF;

    SET IDENTITY_INSERT dbo.PhanLopRenLuyen ON;
    INSERT dbo.PhanLopRenLuyen(ID,KeHoachID,HoSoSVID,LopRenLuyenID)
    VALUES (4101,4101,4101,4101),
           (4102,4101,4102,4102);
    SET IDENTITY_INSERT dbo.PhanLopRenLuyen OFF;

    SET IDENTITY_INSERT dbo.GhepLopSinhHoat ON;
    INSERT dbo.GhepLopSinhHoat(ID,KeHoachID,LopGocID,LopNhanID)
    VALUES (4101,4101,4102,4101);
    SET IDENTITY_INSERT dbo.GhepLopSinhHoat OFF;

    INSERT dbo.HocPhiNop(ID,HoSoSVID,KeHoachID,MaHS,IDCode,HocPhiNop)
    VALUES (4101,4101,4101,N'D4HS01',N'2610',1200000);

    SET IDENTITY_INSERT dbo.HocPhiCanNop ON;
    INSERT dbo.HocPhiCanNop(ID,IDGoc,HoSoSVID,KeHoachID,MaHS,IDCode,Dot,HienThi,SoTien,TepNguon)
    VALUES (4101,4101,4101,4101,N'D4HS01',N'2610',1,1,1500000,N'D4-synthetic');
    SET IDENTITY_INSERT dbo.HocPhiCanNop OFF;
END;

DECLARE @counts table (table_name sysname, expected_rows int, actual_rows int, matching_ids int);
INSERT @counts
SELECT 'DanToc', 1, COUNT(*), COUNT(CASE WHEN DanTocID=1 THEN 1 END) FROM dbo.DanToc
UNION ALL SELECT 'DonVi', 3, COUNT(*), COUNT(CASE WHEN ID IN (4101,4102,4103) THEN 1 END) FROM dbo.DonVi
UNION ALL SELECT 'QuocTich', 1, COUNT(*), COUNT(CASE WHEN QuocTichID IN (4101) THEN 1 END) FROM dbo.QuocTich
UNION ALL SELECT 'DiaPhuong', 1, COUNT(*), COUNT(CASE WHEN DiaPhuongID IN (4101) THEN 1 END) FROM dbo.DiaPhuong
UNION ALL SELECT 'KeHoach', 1, COUNT(*), COUNT(CASE WHEN ID IN (4101) THEN 1 END) FROM dbo.KeHoach
UNION ALL SELECT 'KhoaHoc', 1, COUNT(*), COUNT(CASE WHEN ID IN (4101) THEN 1 END) FROM dbo.KhoaHoc
UNION ALL SELECT 'NganhQG', 1, COUNT(*), COUNT(CASE WHEN ID IN (4101) THEN 1 END) FROM dbo.NganhQG
UNION ALL SELECT 'Nganh', 2, COUNT(*), COUNT(CASE WHEN ID IN (4101,4102) THEN 1 END) FROM dbo.Nganh
UNION ALL SELECT 'Lop', 2, COUNT(*), COUNT(CASE WHEN ID IN (4101,4102) THEN 1 END) FROM dbo.Lop
UNION ALL SELECT 'HoSoSV', 2, COUNT(*), COUNT(CASE WHEN ID IN (4101,4102) THEN 1 END) FROM dbo.HoSoSV
UNION ALL SELECT 'HocVu', 2, COUNT(*), COUNT(CASE WHEN ID IN (4101,4102) THEN 1 END) FROM dbo.HocVu
UNION ALL SELECT 'HoSoCanBo', 3, COUNT(*), COUNT(CASE WHEN ID IN (4101,4102,4103) THEN 1 END) FROM dbo.HoSoCanBo
UNION ALL SELECT 'CVHT_GV', 2, COUNT(*), COUNT(CASE WHEN ID IN (4101,4102) THEN 1 END) FROM dbo.CVHT_GV
UNION ALL SELECT 'PhanCongLop', 2, COUNT(*), COUNT(CASE WHEN ID IN (4101,4102) THEN 1 END) FROM dbo.PhanCongLop
UNION ALL SELECT 'HocPhan', 1, COUNT(*), COUNT(CASE WHEN ID IN (4101) THEN 1 END) FROM dbo.HocPhan
UNION ALL SELECT 'KhungCT', 1, COUNT(*), COUNT(CASE WHEN ID IN (4101) THEN 1 END) FROM dbo.KhungCT
UNION ALL SELECT 'DiemKyHoc', 1, COUNT(*), COUNT(CASE WHEN ID IN (4101) THEN 1 END) FROM dbo.DiemKyHoc
UNION ALL SELECT 'TieuThuc', 1, COUNT(*), COUNT(CASE WHEN ID IN (4101) THEN 1 END) FROM dbo.TieuThuc
UNION ALL SELECT 'PhongHoc', 1, COUNT(*), COUNT(CASE WHEN ID IN (4101) THEN 1 END) FROM dbo.PhongHoc
UNION ALL SELECT 'LopHocPhan', 1, COUNT(*), COUNT(CASE WHEN ID IN (4101) THEN 1 END) FROM dbo.LopHocPhan
UNION ALL SELECT 'LichSuDungPhong', 1, COUNT(*), COUNT(CASE WHEN ID IN (4101) THEN 1 END) FROM dbo.LichSuDungPhong
UNION ALL SELECT 'KhoaPhong', 1, COUNT(*), COUNT(CASE WHEN ID IN (4101) THEN 1 END) FROM dbo.KhoaPhong
UNION ALL SELECT 'KhoaPhongChiTiet', 1, COUNT(*), COUNT(CASE WHEN ID IN (4101) THEN 1 END) FROM dbo.KhoaPhongChiTiet
UNION ALL SELECT 'PhanLopRenLuyen', 2, COUNT(*), COUNT(CASE WHEN ID IN (4101,4102) THEN 1 END) FROM dbo.PhanLopRenLuyen
UNION ALL SELECT 'GhepLopSinhHoat', 1, COUNT(*), COUNT(CASE WHEN ID IN (4101) THEN 1 END) FROM dbo.GhepLopSinhHoat
UNION ALL SELECT 'HocPhiNop', 1, COUNT(*), COUNT(CASE WHEN ID IN (4101) THEN 1 END) FROM dbo.HocPhiNop
UNION ALL SELECT 'HocPhiCanNop', 1, COUNT(*), COUNT(CASE WHEN ID IN (4101) THEN 1 END) FROM dbo.HocPhiCanNop;
IF EXISTS (SELECT 1 FROM @counts WHERE expected_rows<>actual_rows OR expected_rows<>matching_ids)
   OR NOT EXISTS (SELECT 1 FROM dbo.QuocTich WHERE QuocTichID=4101 AND MaQuocTich=N'D4QT01' AND TenQuocTich IN (N'D4 Nation A',N'D4 Nation B',N'D4 Nation C'))
   OR NOT EXISTS (SELECT 1 FROM dbo.HoSoSV WHERE ID=4101 AND MaSV=N'D4SV01' AND LopID=4101 AND KhoaQLID=4101)
   OR NOT EXISTS (SELECT 1 FROM dbo.HoSoSV WHERE ID=4102 AND MaSV=N'D4SV02' AND LopID=4102 AND KhoaQLID=4102)
    THROW 52412, 'Unexpected source fixture. Do not repair or overwrite.', 1;
COMMIT TRANSACTION;
SELECT table_name, actual_rows FROM @counts ORDER BY table_name;
SELECT @fresh AS inserted_set, SUM(actual_rows) AS total_rows, @before AS ct_before,
       CHANGE_TRACKING_CURRENT_VERSION() AS ct_after FROM @counts;

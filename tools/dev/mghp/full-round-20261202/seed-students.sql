-- Explicitly owner-authorized DEV identities only. No MGHP application/result is seeded.
SET NOCOUNT ON; SET XACT_ABORT ON;
IF DB_NAME()<>N'ctsv_dev' OR CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName'))<>N'DEV2022'
 OR NOT EXISTS(SELECT 1 FROM sys.extended_properties WHERE class=0 AND name=N'ctsv_dev_owner' AND CONVERT(nvarchar(128),value)=N'ctsv-local-dev-v1') THROW 51990,N'Wrong DEV target',1;
IF (SELECT MAX(TRY_CONVERT(int,version)) FROM dbo.flyway_schema_history WHERE success=1)<>55 THROW 51990,N'Expected V55',1;
IF EXISTS(SELECT 1 FROM dbo.TaiKhoan WHERE TenDangNhapChuanHoa LIKE N'sv.2612.%') THROW 51990,N'Identities already exist; inspect, do not overwrite',1;
DECLARE @template uniqueidentifier=(SELECT ID FROM dbo.TaiKhoan WHERE TenDangNhapChuanHoa=N'dev.sinhvien');
DECLARE @oldUser bigint=(SELECT nguoi_dung_id FROM dbo.dinh_danh_dang_nhap WHERE ma_chu_the_dang_nhap=CONVERT(nvarchar(36),@template) AND ma_nha_cung_cap=N'https://127.0.0.1:8443');
IF @oldUser IS NULL OR NOT EXISTS(SELECT 1 FROM dbo.TaiKhoan WHERE ID=@template AND MatKhauHash LIKE '$argon2id$%') THROW 51990,N'Missing student template',1;
BEGIN TRY
BEGIN TRANSACTION;
DECLARE @term bigint,@unit bigint,@cohort bigint,@class bigint,@place bigint,@kinh bigint,@bana bigint,@brau bigint;
INSERT dbo.hoc_ky(ma,ten,so_thu_tu,nam_hoc_nguon,ngay_bat_dau,ngay_ket_thuc,trang_thai_xac_minh_moc,can_cu_xac_minh_moc)
 SELECT N'FR20261202-HK1',N'Học kỳ I',COALESCE(MAX(so_thu_tu),0)+1,N'2026-2027','20260901','20270131',N'verified',N'Lịch học kỳ dùng cho kiểm thử hành trình ngày 02/12/2026' FROM dbo.hoc_ky; SET @term=SCOPE_IDENTITY();
INSERT dbo.don_vi(ma,ten) VALUES(N'FR20261202-CNTT',N'Khoa Công nghệ thông tin'); SET @unit=SCOPE_IDENTITY();
INSERT dbo.khoa_hoc(ma,nam_tuyen_sinh_nguon) VALUES(N'2023',2023); SET @cohort=SCOPE_IDENTITY();
INSERT dbo.lop_sinh_hoat(ma,ten,khoa_hoc_id,khoa_quan_ly_id) VALUES(N'23T1',N'23T1',@cohort,@unit); SET @class=SCOPE_IDENTITY();
INSERT dbo.dia_phuong(ma,ten) VALUES(N'FR20261202-DN',N'Đà Nẵng'); SET @place=SCOPE_IDENTITY();
INSERT dbo.dan_toc(ma,ten) VALUES(N'FR20261202-KINH',N'Kinh'); SET @kinh=SCOPE_IDENTITY();
INSERT dbo.dan_toc(ma,ten) VALUES(N'FR20261202-BANA',N'Ba Na'); SET @bana=SCOPE_IDENTITY();
INSERT dbo.dan_toc(ma,ten) VALUES(N'FR20261202-BRAU',N'Brâu'); SET @brau=SCOPE_IDENTITY();
DECLARE @names TABLE(n int,name nvarchar(100),m int);
INSERT @names VALUES(1,N'Nguyễn Minh Anh',1),(2,N'Trần Hải Yến',2),(3,N'Lê Quốc Bảo',3),(4,N'Phạm Thu Hà',4),(5,N'Hoàng Đức Huy',5),(6,N'Võ Ngọc Lan',6),(7,N'Đặng Gia Phúc',7),(8,N'Bùi Khánh Linh',8),(9,N'Đỗ Tuấn Kiệt',9),(10,N'Hồ Thanh Thảo',2),(11,N'Ngô Quang Minh',4),(12,N'Dương Mai Phương',8),(13,N'Trương Anh Dũng',1),(14,N'Lý Bảo Ngọc',7),(15,N'Huỳnh Nhật Nam',9);
DECLARE @n int=1,@name nvarchar(100),@m int,@user bigint,@student bigint,@account uniqueidentifier,@suffix varchar(2),@login nvarchar(100),@code nvarchar(20);
WHILE @n<=15
BEGIN
 SELECT @name=name,@m=m FROM @names WHERE n=@n; SET @suffix=RIGHT('0'+CONVERT(varchar(2),@n),2); SET @login=N'sv.2612.'+@suffix; SET @code=N'1022301'+@suffix; SET @account=NEWID();
 INSERT dbo.TaiKhoan(ID,TenDangNhap,TenDangNhapChuanHoa,MatKhauHash) SELECT @account,@login,@login,MatKhauHash FROM dbo.TaiKhoan WHERE ID=@template;
 INSERT dbo.TaiKhoan_VaiTro(TaiKhoanID,VaiTroID) SELECT @account,VaiTroID FROM dbo.TaiKhoan_VaiTro WHERE TaiKhoanID=@template;
 INSERT dbo.nguoi_dung(dia_chi_email,ho_ten,so_dien_thoai,dang_hoat_dong) VALUES(@login+N'@example.invalid',@name,N'09000000'+@suffix,1); SET @user=SCOPE_IDENTITY();
 INSERT dbo.dinh_danh_dang_nhap(nguoi_dung_id,ma_nha_cung_cap,ma_chu_the_dang_nhap,thoi_diem_xac_minh) VALUES(@user,N'https://127.0.0.1:8443',LOWER(CONVERT(nvarchar(36),@account)),SYSDATETIMEOFFSET());
 INSERT dbo.phan_quyen_nguoi_dung(nguoi_dung_id,vai_tro_id,ma_phan_he,don_vi_id,bao_gom_don_vi_con,hieu_luc_tu,hieu_luc_den,nguoi_cap_quyen_id)
 SELECT @user,vai_tro_id,ma_phan_he,don_vi_id,bao_gom_don_vi_con,hieu_luc_tu,hieu_luc_den,nguoi_cap_quyen_id FROM dbo.phan_quyen_nguoi_dung WHERE nguoi_dung_id=@oldUser;
 INSERT dbo.sinh_vien(nguoi_dung_id,mssv,ho_ten,dia_chi_email,so_dien_thoai,ngay_sinh,gioi_tinh,noi_sinh_id,dan_toc_id,so_cccd,lop_hien_tai_id,khoa_quan_ly_hien_tai_id,khoa_hoc_hien_tai_id,dia_chi_thuong_tru)
 VALUES(@user,@code,@name,@login+N'@example.invalid',N'09000000'+@suffix,'20050315',CASE WHEN @n IN(1,2,4,6,8,10,12,14) THEN N'Nữ' ELSE N'Nam' END,@place,CASE WHEN @m=5 THEN @brau WHEN @m IN(4,6) THEN @bana ELSE @kinh END,N'0482050000'+@suffix,@class,@unit,@cohort,N'Đà Nẵng'); SET @student=SCOPE_IDENTITY();
 INSERT dbo.qua_trinh_theo_hoc(sinh_vien_id,khoa_hoc_id,hoc_ky_bat_dau_id,ma_qua_trinh_hoc,trang_thai_doi_chieu,thoi_diem_bat_dau) VALUES(@student,@cohort,@term,N'FR20261202-'+@suffix,N'verified','20230901');
 SET @n+=1;
END;
COMMIT;
SELECT(SELECT @term semesterId,@class classId,@cohort cohortId,@unit unitId,@kinh kinhId,@bana banaId,@brau brauId,(SELECT n.n,n.name,n.m,s.id studentId,p.id processId,a.TenDangNhap username,s.mssv studentCode FROM @names n JOIN dbo.TaiKhoan a ON a.TenDangNhapChuanHoa=N'sv.2612.'+RIGHT('0'+CONVERT(varchar(2),n.n),2) JOIN dbo.dinh_danh_dang_nhap d ON d.ma_chu_the_dang_nhap=CONVERT(nvarchar(36),a.ID) JOIN dbo.sinh_vien s ON s.nguoi_dung_id=d.nguoi_dung_id JOIN dbo.qua_trinh_theo_hoc p ON p.sinh_vien_id=s.id ORDER BY n.n FOR JSON PATH) students FOR JSON PATH,WITHOUT_ARRAY_WRAPPER);
END TRY BEGIN CATCH IF @@TRANCOUNT>0 ROLLBACK; THROW; END CATCH;

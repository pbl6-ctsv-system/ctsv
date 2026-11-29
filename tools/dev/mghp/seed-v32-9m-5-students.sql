/*
MGHP SYNTHETIC V32 - 1 dot cong khai / 9 dien M / 5 ho so DA NOP, CHUA XET.
Chay tren SQL Server 2022 bang SSMS (UTF-8) sau khi may nhan da setup/migrate den V32.
Khong dat file nay vao db/migration. Khong chay Flyway repair/clean/reset.

SSMS: mo file -> chon ctsv_dev -> Execute. Hoac:
sqlcmd -S localhost\DEV2022 -d ctsv_dev -E -C -b -f 65001 -i seed-v32-9m-5-students.sql

Dieu kien: ctsv_dev da setup, co dev.chuyenvien/dev.sinhvien va catalog M1-M9.
Neu con dot open/closed chua completed: DUNG, khong tu dong dong/xoa dot cu.
Chay lai se giu nguyen du lieu da tao, khong reset tien trinh nguoi dung.

PDF: dung chung file SYNTHETIC 'du lieu test.pdf' 35 trang, 1625263 bytes.
SHA256 b9bb871fa524482a1f61d48ba953c0ae5f776326df34292298cf7ce0d2bf5c46.
Bytes o Cloudinary authenticated, KHONG nam trong SQL. May nhan can cau hinh
Cloudinary cloud 'zuyzlbuj' bang dev.ps1 storage va khoi dong lai backend.
Asset/public ID duoi day KHONG la token/secret. SQL khong upload PDF len cloud.
Khong xoa asset mau nay tren cloud neu van con cac may dang dung bo mau.
Neu may nhan dung cloud khac: upload file goc vao cloud do truoc, thay metadata
@Cloud/@Asset/@PublicId/@AssetVersion bang response that, giu SHA256/size dung bytes.

1 SV lien ket tai khoan dev.sinhvien; 4 SV moi chi co identity CTSV, KHONG tao
tai khoan/mat khau Auth. CV xem/xu ly duoc ca 5 ho so. Khong sao chep credential.
Moi ho so co 2 giay to, cung tham chieu PDF mau (co y, khong phai giay that).
Chinh sach la phien ban SYNTHETIC rieng, checklist gon de thuc hanh; khong thay
phien ban chinh sach da co/khong la bo ho so can cu phap ly de dung that.
Khong co danh gia, duyet V1/V2, chot online, dong xet, QD, ky so, cong bo/P12.
*/
USE [ctsv_dev];
SET NOCOUNT ON;
SET XACT_ABORT ON;

IF DB_NAME()<>N'ctsv_dev' THROW 51990,N'Chỉ chạy trên ctsv_dev.',1;
IF NOT EXISTS(SELECT 1 FROM sys.extended_properties WHERE class=0 AND name=N'ctsv_dev_owner' AND CONVERT(nvarchar(128),value)=N'ctsv-local-dev-v1')
 THROW 51990,N'Thiếu marker DEV. Chạy setup trên máy nhận trước, không bỏ guard.',1;
IF OBJECT_ID(N'dbo.flyway_schema_history') IS NULL THROW 51990,N'Chưa có Flyway history.',1;
IF (SELECT MAX(TRY_CONVERT(int,version)) FROM dbo.flyway_schema_history WHERE success=1)<>32
 OR EXISTS(SELECT 1 FROM dbo.flyway_schema_history WHERE success=0)
 THROW 51990,N'File này dành cho schema V32, history phải thành công. Không tự repair.',1;

DECLARE @Run nvarchar(128)=N'MGHP-SHARE-V32-20261126';
DECLARE @Now datetimeoffset(7)=TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00');
DECLARE @Opens datetimeoffset(7)=DATEADD(day,-1,@Now),@Deadline datetimeoffset(7)=DATEADD(day,30,@Now),@Review datetimeoffset(7)=DATEADD(day,45,@Now);
DECLARE @Start date=DATEFROMPARTS(YEAR(@Now),MONTH(@Now),1),@End date=EOMONTH(DATEADD(month,5,@Now));
DECLARE @Cloud nvarchar(128)=N'zuyzlbuj',@Asset nvarchar(128)=N'13f2a404b6a4665cd91163fb16e40bb8';
DECLARE @PublicId varchar(128)='ctsv-mghp-10f00506-f147-498c-aa63-be3c3f13b062.pdf',@AssetVersion bigint=1795587910;
DECLARE @PdfHash varchar(64)='b9bb871fa524482a1f61d48ba953c0ae5f776326df34292298cf7ce0d2bf5c46';
DECLARE @File bigint,@Actor bigint,@DevStudent bigint,@Round bigint,@Term bigint,@Unit bigint,@Class bigint,@Cohort bigint,@Ethnic bigint,@Place bigint,@Audit bigint;

BEGIN TRY
 BEGIN TRANSACTION;
 -- Begin physical SQL transaction before taking the same MGHP application lock as the app.
 SELECT @Actor=MIN(id) FROM dbo.mghp_chinh_sach;
 DECLARE @Lock int;
 EXEC @Lock=sys.sp_getapplock @Resource=N'ctsv.mghp.configuration',@LockMode='Exclusive',@LockOwner='Transaction',@LockTimeout=5000;
 IF @Lock<0 THROW 51990,N'Có tác vụ MGHP đang chạy. Thử lại sau.',1;

 SELECT @Round=id FROM dbo.mghp_dot_xet WHERE ma_dot_xet=@Run;
 IF @Round IS NOT NULL
 BEGIN
  IF (SELECT COUNT(*) FROM dbo.mghp_ho_so WHERE dot_xet_id=@Round AND ma_ho_so LIKE @Run+N'-%')<>5
   OR (SELECT COUNT(*) FROM dbo.mghp_chinh_sach_dot_xet WHERE dot_xet_id=@Round)<>9
   THROW 51990,N'Bộ mẫu đã tồn tại nhưng thiếu dữ liệu. Kiểm tra, không ghi đè.',1;
  COMMIT;
  SELECT N'Đã có bộ mẫu; giữ nguyên mọi thao tác đã làm, không tạo trùng.' message,@Round roundId;
  RETURN;
 END;
 IF EXISTS(SELECT 1 FROM dbo.mghp_dot_xet WHERE trang_thai IN(N'open',N'closed'))
  THROW 51990,N'Còn đợt đã công khai chưa completed. Không tạo đợt song song; không sửa/xóa dữ liệu cũ.',1;
 IF (SELECT COUNT(DISTINCT ma) FROM dbo.mghp_chinh_sach WHERE ma IN(N'M1',N'M2',N'M3',N'M4',N'M5',N'M6',N'M7',N'M8',N'M9'))<>9
  THROW 51990,N'Thiếu catalog M1-M9 từ V8.',1;

 SET @Actor=NULL;
 SELECT @Actor=n.id FROM dbo.nguoi_dung n JOIN dbo.dinh_danh_dang_nhap d ON d.nguoi_dung_id=n.id
 JOIN dbo.TaiKhoan a ON CONVERT(nvarchar(36),a.ID)=d.ma_chu_the_dang_nhap
 WHERE a.TenDangNhapChuanHoa=N'dev.chuyenvien';
 SELECT @DevStudent=s.id FROM dbo.sinh_vien s JOIN dbo.dinh_danh_dang_nhap d ON d.nguoi_dung_id=s.nguoi_dung_id
 JOIN dbo.TaiKhoan a ON CONVERT(nvarchar(36),a.ID)=d.ma_chu_the_dang_nhap
 WHERE a.TenDangNhapChuanHoa=N'dev.sinhvien' AND s.thoi_diem_xoa IS NULL;
 IF @Actor IS NULL OR @DevStudent IS NULL THROW 51990,N'Thiếu tài khoản DEV chuyên viên/sinh viên. Chạy dev.ps1 setup trước.',1;
 IF NOT EXISTS(SELECT 1 FROM dbo.phan_quyen_nguoi_dung p JOIN dbo.vai_tro v ON v.id=p.vai_tro_id WHERE p.nguoi_dung_id=@Actor AND v.ma=N'mghp_chuyen_vien' AND p.ma_phan_he=N'MGHP')
  THROW 51990,N'dev.chuyenvien chưa có quyền MGHP.',1;
 IF EXISTS(SELECT 1 FROM dbo.hoc_ky WHERE ma=@Run) OR EXISTS(SELECT 1 FROM dbo.sinh_vien WHERE mssv LIKE N'SHARE32-%')
  THROW 51990,N'Trùng mã fixture mà không có đợt tương ứng. Kiểm tra trước khi thử lại.',1;

 INSERT dbo.hoc_ky(ma,ten,so_thu_tu,ngay_bat_dau,ngay_ket_thuc,trang_thai_xac_minh_moc,can_cu_xac_minh_moc)
 SELECT @Run,N'Học kỳ thực hành MGHP V32 — SYNTHETIC',COALESCE(MAX(so_thu_tu),0)+1,@Start,@End,N'verified',N'SYNTHETIC, lịch tương đối theo ngày nạp dữ liệu' FROM dbo.hoc_ky;
 SET @Term=SCOPE_IDENTITY();
 INSERT dbo.don_vi(ma,ten) VALUES(@Run,N'Khoa thực hành MGHP — SYNTHETIC');SET @Unit=SCOPE_IDENTITY();
 INSERT dbo.khoa_hoc(ma) VALUES(@Run);SET @Cohort=SCOPE_IDENTITY();
 INSERT dbo.lop_sinh_hoat(ma,ten,khoa_hoc_id,khoa_quan_ly_id) VALUES(@Run,N'Lớp thực hành MGHP',@Cohort,@Unit);SET @Class=SCOPE_IDENTITY();
 INSERT dbo.dan_toc(ma,ten) VALUES(@Run,N'Dân tộc mẫu — SYNTHETIC');SET @Ethnic=SCOPE_IDENTITY();
 INSERT dbo.dia_phuong(ma,ten) VALUES(@Run,N'Đà Nẵng — SYNTHETIC');SET @Place=SCOPE_IDENTITY();

 -- Import the metadata of one existing real PDF asset. Never put PDF bytes or credentials in SQL.
 SELECT @File=id FROM dbo.tep_dinh_kem WHERE ten_cloud=@Cloud AND ma_tai_nguyen=@Asset;
 IF @File IS NOT NULL AND NOT EXISTS(SELECT 1 FROM dbo.tep_dinh_kem WHERE id=@File AND sha256=@PdfHash AND kich_thuoc_tep=1625263 AND kieu_noi_dung=N'application/pdf' AND kieu_phan_phoi=N'authenticated' AND loai_tai_nguyen=N'raw' AND trang_thai_luu_tru=N'available' AND thoi_diem_xoa IS NULL)
  THROW 51990,N'Asset mẫu đã có nhưng metadata/hash không khớp. Không ghi đè.',1;
 IF @File IS NULL
 BEGIN
  IF EXISTS(SELECT 1 FROM dbo.luot_tai_tep WHERE ma_cong_khai=@PublicId)
   THROW 51990,N'Public ID đã có trong upload ledger. Kiểm tra, không tạo trùng.',1;
  INSERT dbo.tep_dinh_kem(ten_cloud,ma_tai_nguyen,ma_cong_khai,loai_tai_nguyen,kieu_phan_phoi,phien_ban_luu_tru,dinh_dang_tep,ten_tep,kieu_noi_dung,kich_thuoc_tep,sha256,trang_thai_luu_tru,nguoi_so_huu_id,nguoi_tai_len_id,thoi_diem_tai_len)
  VALUES(@Cloud,@Asset,@PublicId,N'raw',N'authenticated',@AssetVersion,N'pdf',N'du lieu test.pdf',N'application/pdf',1625263,@PdfHash,N'available',@Actor,@Actor,@Now);
  SET @File=SCOPE_IDENTITY();
  INSERT dbo.luot_tai_tep(id,nguoi_dung_id,ten_cloud,ma_cong_khai,loai_tep,kich_thuoc,sha256,trang_thai,tep_id,ma_tai_nguyen,doi_soat_sau)
  VALUES(NEWID(),@Actor,@Cloud,@PublicId,'evidence',1625263,@PdfHash,'committed',@File,@Asset,@Now);
 END;

 INSERT dbo.mghp_dot_xet(ma_dot_xet,hoc_ky_id,ten,mo_ta,thoi_diem_mo,han_nop,han_ra_soat,trang_thai,nguoi_tao_id,thoi_diem_tao,thoi_diem_cap_nhat,cho_phep_truy_linh,che_do_truy_linh,cach_xet_thay_doi_giua_ky)
 VALUES(@Run,@Term,N'Thực hành tiếp nhận MGHP · 9 diện M · 5 hồ sơ — SYNTHETIC',N'Bộ chia sẻ V32, chưa xét; cùng PDF mẫu cho mọi giấy. Không dùng dữ liệu giả để kết luận pháp lý.',@Opens,@Deadline,@Review,N'draft',@Actor,@Opens,@Now,1,N'theo_phap_luat',N'khoang_ngay_chuyen_vien_xac_nhan');
 SET @Round=SCOPE_IDENTITY();

 DECLARE @Policies TABLE(code nvarchar(8),parent bigint,versionId bigint,applicationRequirement bigint,evidenceRequirement bigint);
 DECLARE @M int=1,@Code nvarchar(8),@Parent bigint,@Version bigint,@Revision int,@Group bigint,@ApplicationRequirement bigint,@EvidenceRequirement bigint,@Rate decimal(12,9),@PolicyName nvarchar(512);
 WHILE @M<=9
 BEGIN
  SET @Code=N'M'+CONVERT(nvarchar(1),@M);
  SELECT @Parent=id,@PolicyName=ten FROM dbo.mghp_chinh_sach WHERE ma=@Code;
  SET @Rate=CASE WHEN @M<=5 THEN 1 WHEN @M=6 THEN 0.7 WHEN @M IN(7,8) THEN 0.5 ELSE 0.25 END;
  SELECT @Revision=COALESCE(MAX(phien_ban),0)+1 FROM dbo.mghp_phien_ban_chinh_sach WHERE chinh_sach_id=@Parent;
  INSERT dbo.mghp_phien_ban_chinh_sach(chinh_sach_id,phien_ban,ten_tai_thoi_diem_chot,ty_le_giam,ma_pham_vi,ngay_bat_dau_hieu_luc,can_cu_phap_ly,phien_ban_quy_tac_xet,uu_tien_khi_cung_muc,trang_thai,nguoi_tao_id,thoi_diem_tao,tinh_trang_xac_nhan_quy_tac)
  VALUES(@Parent,@Revision,N'[SYNTHETIC SHARE-V32] '+@PolicyName,@Rate,N'hoc_phi_chuong_trinh_chinh',@Start,N'SYNTHETIC chỉ để thực hành, không phải chứng cứ pháp luật',@Run,1,N'draft',@Actor,@Now,N'da_doi_chieu_nguon');
  SET @Version=SCOPE_IDENTITY();
  INSERT dbo.mghp_nhom_yeu_cau_giay_to(phien_ban_chinh_sach_id,ma,ten,so_yeu_cau_toi_thieu_dat,thu_tu_hien_thi)
  VALUES(@Version,N'DON',N'Đơn đề nghị MGHP',1,1);SET @Group=SCOPE_IDENTITY();
  INSERT dbo.mghp_giay_to_bat_buoc(nhom_id,ma,ten,loai_giay_to,chu_the_minh_chung,can_doi_chieu_ban_giay,thu_tu_hien_thi)
  VALUES(@Group,N'DON',N'Đơn đề nghị MGHP — PDF mẫu',N'don_de_nghi',N'sinh_vien',1,1);SET @ApplicationRequirement=SCOPE_IDENTITY();
  INSERT dbo.mghp_nhom_yeu_cau_giay_to(phien_ban_chinh_sach_id,ma,ten,so_yeu_cau_toi_thieu_dat,thu_tu_hien_thi)
  VALUES(@Version,N'CAN_CU',N'Căn cứ diện '+@Code+N' — SYNTHETIC',1,2);SET @Group=SCOPE_IDENTITY();
  INSERT dbo.mghp_giay_to_bat_buoc(nhom_id,ma,ten,loai_giay_to,chu_the_minh_chung,can_doi_chieu_ban_giay,huong_dan_kiem_tra,thu_tu_hien_thi)
  VALUES(@Group,N'CAN_CU',N'Giấy xác nhận diện '+@Code+N' — PDF mẫu',N'xac_nhan',N'sinh_vien',1,N'PDF thực hành, không tự đánh dấu đạt; chuyên viên tự kiểm tra.',2);SET @EvidenceRequirement=SCOPE_IDENTITY();
  INSERT dbo.mghp_tieu_chi_chinh_sach(phien_ban_chinh_sach_id,ma,ten,bat_buoc,co_dieu_kien_ap_dung,thu_tu_hien_thi)
  VALUES(@Version,N'DOI_CHIEU',N'Đối chiếu hồ sơ và căn cứ diện '+@Code+N' — SYNTHETIC',1,0,1);
  UPDATE dbo.mghp_phien_ban_chinh_sach SET trang_thai=N'locked',thoi_diem_khoa=@Now WHERE id=@Version;
  INSERT @Policies VALUES(@Code,@Parent,@Version,@ApplicationRequirement,@EvidenceRequirement);
  INSERT dbo.mghp_chinh_sach_dot_xet(dot_xet_id,phien_ban_chinh_sach_id,tep_mau_don_id,thu_tu_hien_thi) VALUES(@Round,@Version,@File,@M);
  SET @M+=1;
 END;
 UPDATE dbo.mghp_dot_xet SET trang_thai=N'open',nguoi_khoa_cau_hinh_id=@Actor,thoi_diem_khoa_cau_hinh=@Opens WHERE id=@Round;

 DECLARE @People TABLE(n int,name nvarchar(512),m nvarchar(8));
 INSERT @People VALUES(1,N'Sinh viên DEV giả lập',N'M2'),(2,N'Nguyễn Minh Anh — SYNTHETIC',N'M1'),(3,N'Trần Hải Yến — SYNTHETIC',N'M6'),(4,N'Lê Quốc Bảo — SYNTHETIC',N'M8'),(5,N'Phạm Thu Hà — SYNTHETIC',N'M9');
 DECLARE @N int=1,@Name nvarchar(512),@Mssv nvarchar(64),@User bigint,@Student bigint,@Process bigint,@Application bigint,@Submission bigint,@Document bigint,@Req bigint,@R int;
 WHILE @N<=5
 BEGIN
  SELECT @Name=name,@Code=m FROM @People WHERE n=@N;
  IF @N=1
   SELECT @Student=id,@User=nguoi_dung_id,@Mssv=mssv,@Name=COALESCE(ho_ten,@Name) FROM dbo.sinh_vien WHERE id=@DevStudent;
  ELSE
  BEGIN
   SET @Mssv=N'SHARE32-00'+CONVERT(nvarchar(1),@N);
   INSERT dbo.nguoi_dung(dia_chi_email,ho_ten,dang_hoat_dong) VALUES(N'share32-'+CONVERT(nvarchar(1),@N)+N'@example.invalid',@Name,1);SET @User=SCOPE_IDENTITY();
   INSERT dbo.sinh_vien(nguoi_dung_id,mssv,ho_ten,so_cccd,ngay_sinh,gioi_tinh,noi_sinh_id,dan_toc_id,lop_hien_tai_id,khoa_quan_ly_hien_tai_id,khoa_hoc_hien_tai_id,so_dien_thoai)
   VALUES(@User,@Mssv,@Name,N'00000000000'+CONVERT(nvarchar(1),@N),'20050101',N'NAM',@Place,@Ethnic,@Class,@Unit,@Cohort,N'090000000'+CONVERT(nvarchar(1),@N));SET @Student=SCOPE_IDENTITY();
  END;
  SELECT @Parent=parent,@Version=versionId,@ApplicationRequirement=applicationRequirement,@EvidenceRequirement=evidenceRequirement FROM @Policies WHERE code=@Code;
  INSERT dbo.qua_trinh_theo_hoc(sinh_vien_id,khoa_hoc_id,hoc_ky_bat_dau_id,ma_qua_trinh_hoc,trang_thai_doi_chieu,thoi_diem_bat_dau)
  VALUES(@Student,@Cohort,@Term,@Run+N'-QT-'+CONVERT(nvarchar(1),@N),N'verified',@Start);SET @Process=SCOPE_IDENTITY();
  INSERT dbo.mghp_ho_so(ma_ho_so,dot_xet_id,sinh_vien_id,qua_trinh_hoc_id,chinh_sach_id,phien_ban_chinh_sach_id,trang_thai,thoi_diem_nop,thoi_diem_tao,thoi_diem_cap_nhat)
  VALUES(@Run+N'-HS-'+CONVERT(nvarchar(1),@N),@Round,@Student,@Process,@Parent,@Version,N'submitted',DATEADD(minute,-10+@N,@Now),@Now,@Now);SET @Application=SCOPE_IDENTITY();
  INSERT dbo.mghp_phien_ban_ho_so(ho_so_id,lan_sua_doi,nguoi_nop_id,thoi_diem_nop,loai_lan_nop,dot_tiep_nhan_id,phien_ban_chinh_sach_ke_khai_id,ma_thao_tac_nop,ho_ten_khai_bao,so_cccd_khai_bao,ngay_sinh_khai_bao,noi_sinh_khai_bao,gioi_tinh_khai_bao,dan_toc_khai_bao_id,lop_khai_bao_id,mssv_khai_bao,khoa_hoc_khai_bao_id,khoa_quan_ly_khai_bao_id,dia_chi_thuong_tru_khai_bao,so_dien_thoai_khai_bao,cam_ket_khai_dung)
  SELECT @Application,1,@User,DATEADD(minute,-10+@N,@Now),N'initial',@Round,@Version,NEWID(),@Name,COALESCE(s.so_cccd,N'000000000000'),COALESCE(s.ngay_sinh,CONVERT(date,'20050101')),COALESCE(p.ten,N'Đà Nẵng — SYNTHETIC'),COALESCE(s.gioi_tinh,N'NAM'),COALESCE(s.dan_toc_id,@Ethnic),COALESCE(s.lop_hien_tai_id,@Class),@Mssv,COALESCE(s.khoa_hoc_hien_tai_id,@Cohort),COALESCE(s.khoa_quan_ly_hien_tai_id,@Unit),N'Địa chỉ mẫu — SYNTHETIC',COALESCE(s.so_dien_thoai,N'0900000000'),1
  FROM dbo.sinh_vien s LEFT JOIN dbo.dia_phuong p ON p.id=s.noi_sinh_id WHERE s.id=@Student;SET @Submission=SCOPE_IDENTITY();
  INSERT dbo.mghp_hoc_ky_de_nghi(phien_ban_ho_so_id,hoc_ky_id,phien_ban_chinh_sach_id) VALUES(@Submission,@Term,@Version);
  SET @R=1;
  WHILE @R<=2
  BEGIN
   SET @Req=CASE WHEN @R=1 THEN @ApplicationRequirement ELSE @EvidenceRequirement END;
   INSERT dbo.mghp_giay_to_ho_so(phien_ban_ho_so_id,giay_to_bat_buoc_id,nguoi_nop_id,thoi_diem_nop,thoi_diem_tao,ngay_cap,ngay_bat_dau_hieu_luc,ngay_het_han,thoi_gian_chung_minh_tu,thoi_gian_chung_minh_den,ghi_chu)
   VALUES(@Submission,@Req,@User,@Now,@Now,@Start,@Start,@End,@Start,@End,N'SYNTHETIC dùng chung du lieu test.pdf; chưa được chuyên viên kiểm tra.');SET @Document=SCOPE_IDENTITY();
   INSERT dbo.mghp_tep_minh_chung(giay_to_ho_so_id,tep_dinh_kem_id) VALUES(@Document,@File);
   SET @R+=1;
  END;
  INSERT dbo.nhat_ky_thao_tac(su_kien_id,loai_chu_the_thao_tac,nguoi_dung_id,hanh_dong,loai_doi_tuong,doi_tuong_id,ly_do,thoi_diem_tao)
  VALUES(NEWID(),N'user',@Actor,N'DEV_SYNTHETIC_SEED',N'mghp_ho_so',CONVERT(nvarchar(128),@Application),N'Nhập fixture V32 chia sẻ, không phải thao tác nộp HTTP thật.',@Now);
  SET @N+=1;
 END;

 INSERT dbo.nhat_ky_thao_tac(su_kien_id,loai_chu_the_thao_tac,nguoi_dung_id,hanh_dong,loai_doi_tuong,doi_tuong_id,ly_do,thoi_diem_tao)
 VALUES(NEWID(),N'user',@Actor,N'DEV_SYNTHETIC_SEED',N'mghp_dot_xet',CONVERT(nvarchar(128),@Round),N'Khởi tạo đợt SYNTHETIC đang nhận, 9M/5 hồ sơ chưa xét; mọi planned time mới để trống.',@Now);SET @Audit=SCOPE_IDENTITY();
 INSERT dbo.mghp_lich_su_lich_trinh(dot_xet_id,lan_thay_doi,loai_thay_doi,ly_do,nguoi_thao_tac_id,nhat_ky_thao_tac_id,thoi_diem_ghi_nhan,thoi_diem_mo,han_nop,han_ra_soat)
 VALUES(@Round,0,N'CREATE',N'SYNTHETIC V32 chia sẻ',@Actor,@Audit,@Now,@Opens,@Deadline,@Review);
 INSERT dbo.thong_bao(ma_phan_he,tieu_de,noi_dung,loai_doi_tuong,doi_tuong_id,trang_thai,nguoi_tao_id,thoi_diem_cong_bo,thoi_diem_tao)
 VALUES(N'MGHP',N'Đợt thực hành MGHP 9M — SYNTHETIC',N'Đang tiếp nhận; 5 hồ sơ đã nộp chưa xét.',N'mghp_dot_xet',CONVERT(nvarchar(128),@Round),N'published',@Actor,@Now,@Now);
 UPDATE dbo.mghp_dot_xet SET thong_bao_dot_xet_id=SCOPE_IDENTITY() WHERE id=@Round;

 IF (SELECT COUNT(*) FROM dbo.mghp_ho_so WHERE dot_xet_id=@Round AND trang_thai=N'submitted')<>5
  OR (SELECT COUNT(*) FROM dbo.mghp_chinh_sach_dot_xet WHERE dot_xet_id=@Round)<>9
  OR EXISTS(SELECT 1 FROM dbo.mghp_danh_gia_dieu_kien WHERE dot_xet_id=@Round)
  THROW 51990,N'Không đạt điều kiện bộ mẫu 9M/5 hồ sơ chưa xét. Rollback toàn bộ.',1;
 COMMIT TRANSACTION;
 SELECT @Run code,@Round roundId,@Term semesterId,N'open' status,@Deadline submissionDeadlineUtc,@File sharedPdfId;
 SELECT h.ma_ho_so,s.mssv,s.ho_ten,c.ma dien_M,h.trang_thai FROM dbo.mghp_ho_so h JOIN dbo.sinh_vien s ON s.id=h.sinh_vien_id JOIN dbo.mghp_chinh_sach c ON c.id=h.chinh_sach_id WHERE h.dot_xet_id=@Round ORDER BY h.id;
 PRINT N'Đã nạp 1 đợt open, 9M, 5 hồ sơ submitted và 10 giấy đính kèm. Chưa duyệt/chốt/đánh giá.';
 PRINT N'PDF mở được khi backend máy nhận có quyền cloud zuyzlbuj. SQL không chứng minh tích hợp Cloudinary đã chạy.';
END TRY
BEGIN CATCH
 IF XACT_STATE()<>0 ROLLBACK TRANSACTION;
 THROW;
END CATCH;

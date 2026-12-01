-- SYNTHETIC DR historical source precondition, not a P11/CA/publication acceptance fixture.
-- Creates only marked rows; the owner-selected target30054 and all existing rows remain unchanged.
SET NOCOUNT ON;SET XACT_ABORT ON;SET QUOTED_IDENTIFIER ON;SET ANSI_NULLS ON;SET ANSI_WARNINGS ON;SET ARITHABORT ON;SET CONCAT_NULL_YIELDS_NULL ON;SET NUMERIC_ROUNDABORT OFF;
IF DB_NAME()<>N'ctsv_dev' OR CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName'))<>N'DEV2022' THROW 51990,N'Wrong DR DEV target',1;
IF NOT EXISTS(SELECT 1 FROM sys.extended_properties WHERE class=0 AND name=N'ctsv_dev_owner' AND CONVERT(nvarchar(128),value)=N'ctsv-local-dev-v1') THROW 51990,N'DEV marker mismatch',1;
IF NOT EXISTS(SELECT 1 FROM dbo.flyway_schema_history WHERE version=N'55' AND success=1) THROW 51990,N'Expected DR55',1;
IF EXISTS(SELECT 1 FROM dbo.mghp_dot_xet WHERE ma_dot_xet=N'DRDEV-20261201-ORIGIN') BEGIN SELECT id sourceRoundId FROM dbo.mghp_dot_xet WHERE ma_dot_xet=N'DRDEV-20261201-ORIGIN';RETURN;END;
DECLARE @target bigint=30054,@semester bigint,@student bigint,@owner bigint,@actor bigint,@base bigint,@cohort bigint,@parent bigint,@file bigint,@policy bigint=10013,@requirement bigint=10020;
SELECT @semester=hoc_ky_id FROM dbo.mghp_dot_xet WHERE id=@target AND ma_dot_xet=N'CK28-DEV-20261128' AND trang_thai=N'open' AND thoi_diem_chot_online IS NULL AND han_nop>SYSUTCDATETIME();
SELECT @student=id,@owner=nguoi_dung_id FROM dbo.sinh_vien WHERE mssv=N'DEV-SV-001';
SELECT @actor=d.nguoi_dung_id FROM dbo.dinh_danh_dang_nhap d JOIN dbo.TaiKhoan t ON d.ma_chu_the_dang_nhap=CONVERT(nvarchar(36),t.ID) WHERE t.TenDangNhapChuanHoa=N'dev.chuyenvien';
SELECT TOP(1) @base=s.id,@cohort=s.khoa_hoc_khai_bao_id FROM dbo.mghp_phien_ban_ho_so s JOIN dbo.mghp_ho_so h ON h.id=s.ho_so_id WHERE h.sinh_vien_id=@student ORDER BY s.id DESC;
SELECT @parent=chinh_sach_id FROM dbo.mghp_phien_ban_chinh_sach WHERE id=@policy AND trang_thai=N'locked';
SELECT TOP(1) @file=t.id FROM dbo.tep_dinh_kem t WHERE t.nguoi_so_huu_id=@owner AND t.trang_thai_luu_tru=N'available' AND t.ma_cong_khai IS NOT NULL AND t.ten_tep=N'bien_ban_hop_xet_MGHP_du_lieu_gia_lap.pdf' ORDER BY t.id DESC;
IF @semester IS NULL OR @student IS NULL OR @owner IS NULL OR @actor IS NULL OR @base IS NULL OR @parent IS NULL OR @file IS NULL OR NOT EXISTS(SELECT 1 FROM dbo.mghp_chinh_sach_dot_xet WHERE dot_xet_id=@target AND phien_ban_chinh_sach_id=@policy) THROW 51990,N'DR fixture preconditions missing',1;
BEGIN TRAN;
INSERT dbo.mghp_dot_xet(ma_dot_xet,ten,hoc_ky_id,trang_thai,nguoi_tao_id,thoi_diem_mo,han_nop,han_ra_soat,cho_phep_truy_linh,che_do_truy_linh,cach_xet_thay_doi_giua_ky)
 VALUES(N'DRDEV-20261201-ORIGIN',N'SYNTHETIC DR · Hội đồng dời xét',@semester,N'draft',@actor,DATEADD(day,-7,SYSUTCDATETIME()),DATEADD(day,-2,SYSUTCDATETIME()),DATEADD(day,7,SYSUTCDATETIME()),1,N'theo_phap_luat',N'khoang_ngay_chuyen_vien_xac_nhan');
DECLARE @round bigint=SCOPE_IDENTITY();
INSERT dbo.mghp_chinh_sach_dot_xet(dot_xet_id,phien_ban_chinh_sach_id) VALUES(@round,@policy);
DECLARE @n int=1;
WHILE @n<=2 BEGIN
 DECLARE @code nvarchar(128)=CONCAT(N'DRDEV-20261201-',@n);
 INSERT dbo.qua_trinh_theo_hoc(sinh_vien_id,khoa_hoc_id,hoc_ky_bat_dau_id,ma_qua_trinh_hoc,trang_thai_doi_chieu,thoi_diem_bat_dau) VALUES(@student,@cohort,@semester,@code,N'verified','20260901');
 DECLARE @process bigint=SCOPE_IDENTITY();
 INSERT dbo.mghp_ho_so(ma_ho_so,dot_xet_id,sinh_vien_id,qua_trinh_hoc_id,chinh_sach_id,phien_ban_chinh_sach_id,trang_thai) VALUES(@code,@round,@student,@process,@parent,@policy,N'approved');
 DECLARE @root bigint=SCOPE_IDENTITY();
 INSERT dbo.mghp_phien_ban_ho_so(ho_so_id,lan_sua_doi,nguoi_nop_id,thoi_diem_nop,loai_lan_nop,dot_tiep_nhan_id,phien_ban_chinh_sach_ke_khai_id,ma_thao_tac_nop,ho_ten_khai_bao,mssv_khai_bao,so_cccd_khai_bao,ngay_sinh_khai_bao,noi_sinh_khai_bao,gioi_tinh_khai_bao,dan_toc_khai_bao_id,lop_khai_bao_id,khoa_hoc_khai_bao_id,khoa_quan_ly_khai_bao_id,dia_chi_thuong_tru_khai_bao,so_dien_thoai_khai_bao)
 SELECT @root,1,@owner,DATEADD(day,-3,SYSUTCDATETIME()),N'initial',@round,@policy,NEWID(),CONCAT(N'SYNTHETIC DR — hồ sơ ',@n),mssv_khai_bao,so_cccd_khai_bao,ngay_sinh_khai_bao,noi_sinh_khai_bao,gioi_tinh_khai_bao,dan_toc_khai_bao_id,lop_khai_bao_id,@cohort,khoa_quan_ly_khai_bao_id,dia_chi_thuong_tru_khai_bao,so_dien_thoai_khai_bao FROM dbo.mghp_phien_ban_ho_so WHERE id=@base;
 DECLARE @submission bigint=SCOPE_IDENTITY();
 INSERT dbo.mghp_hoc_ky_de_nghi(phien_ban_ho_so_id,hoc_ky_id,phien_ban_chinh_sach_id) VALUES(@submission,@semester,@policy);
 INSERT dbo.mghp_giay_to_ho_so(phien_ban_ho_so_id,giay_to_bat_buoc_id,nguoi_nop_id) VALUES(@submission,@requirement,@owner);
 DECLARE @doc bigint=SCOPE_IDENTITY();
 INSERT dbo.mghp_tep_minh_chung(giay_to_ho_so_id,tep_dinh_kem_id) VALUES(@doc,@file);
 INSERT dbo.mghp_ket_qua_kiem_tra_giay_to(giay_to_ho_so_id,loai_kiem_tra,ket_qua,nguoi_thuc_hien_id,thoi_diem_thao_tac,ghi_chu)
 SELECT @doc,k.kind,k.result,@actor,SYSUTCDATETIME(),N'SYNTHETIC historical V1/V2 precondition' FROM(VALUES(N'form',N'pass'),(N'content',N'pass'),(N'validity',N'pass'),(N'subject',N'pass'),(N'hard_copy',N'received')) k(kind,result);
 INSERT dbo.mghp_checklist_online(ho_so_id,phien_ban_ho_so_id,phien_ban_chinh_sach_id,ma_dien,phien_ban_dinh_nghia,noi_dung_snapshot,muc_da_xac_nhan,trang_thai,nguoi_xac_nhan_id,thoi_diem_xac_nhan)
 VALUES(@root,@submission,@policy,N'M2',N'mghp-online-20261128-v1',N'[{"key":"M2.1","label":"Có xác nhận khuyết tật hợp lệ, thuộc đúng sinh viên.","notes":[]},{"key":"M2.2","label":"Tình trạng được xác nhận còn phù hợp trong thời gian xét.","notes":[]}]',N'["M2.1","M2.2"]',N'approved',@actor,SYSUTCDATETIME());
 DECLARE @checklist bigint=SCOPE_IDENTITY();
 INSERT dbo.mghp_danh_gia_dieu_kien(sinh_vien_id,qua_trinh_hoc_id,hoc_ky_ap_dung_id,phien_ban_chinh_sach_id,ho_so_nguon_id,phien_ban_ho_so_nguon_id,so_phien_ban_danh_gia,ma_pham_vi,ket_qua,dot_xet_id,trang_thai_xu_ly,la_ban_hien_hanh,checklist_online_id,can_cu_xet_thoi_gian)
 VALUES(@student,@process,@semester,@policy,@root,@submission,1,N'hoc_phi_chuong_trinh_chinh',N'dat',@round,N'draft',0,@checklist,N'SYNTHETIC căn cứ trọn học kỳ');
 DECLARE @evaluation bigint=SCOPE_IDENTITY();
 INSERT dbo.mghp_can_cu_danh_gia(danh_gia_dieu_kien_id,giay_to_ho_so_id,ngay_ap_dung_tu,ngay_ap_dung_den,ket_qua_su_dung,nguoi_xac_nhan_id,thoi_diem_xac_nhan) VALUES(@evaluation,@doc,'20260901','20270131',N'dat',@actor,SYSUTCDATETIME());
 INSERT dbo.mghp_khoang_du_dieu_kien(danh_gia_dieu_kien_id,ngay_bat_dau,ngay_ket_thuc,can_cu_thoi_gian,nguoi_xac_nhan_id,thoi_diem_xac_nhan) VALUES(@evaluation,'20260901','20270131',N'SYNTHETIC trọn kỳ',@actor,SYSUTCDATETIME());
 UPDATE dbo.mghp_danh_gia_dieu_kien SET trang_thai_xu_ly=N'confirmed',la_ban_hien_hanh=1,nguoi_danh_gia_id=@actor,thoi_diem_danh_gia=SYSUTCDATETIME() WHERE id=@evaluation;
 SET @n=@n+1;
END;
UPDATE dbo.mghp_dot_xet SET trang_thai=N'closed' WHERE id=@round;
COMMIT;
SELECT @round sourceRoundId,@target targetRoundId;

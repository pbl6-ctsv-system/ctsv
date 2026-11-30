-- SYNTHETIC historical publication precondition for EL browser journeys.
-- No CA call/signature is invented; this fixture is not evidence for P10/P11/P12 acceptance.
-- Append-only and guarded; never changes an existing application, student, policy revision or publication.
SET NOCOUNT ON;SET XACT_ABORT ON;SET QUOTED_IDENTIFIER ON;SET ANSI_NULLS ON;SET ANSI_WARNINGS ON;SET ARITHABORT ON;SET CONCAT_NULL_YIELDS_NULL ON;SET NUMERIC_ROUNDABORT OFF;
IF DB_NAME()<>N'ctsv_dev' OR CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName'))<>N'DEV2022' THROW 51990,N'Wrong DEV target',1;
IF NOT EXISTS(SELECT 1 FROM sys.extended_properties WHERE class=0 AND name=N'ctsv_dev_owner' AND CONVERT(nvarchar(128),value)=N'ctsv-local-dev-v1') THROW 51990,N'DEV marker mismatch',1;
IF NOT EXISTS(SELECT 1 FROM dbo.flyway_schema_history WHERE version=N'52' AND script=N'V52__mghp_evidence_published_origin.sql' AND success=1) THROW 51990,N'EL V52 required',1;
IF EXISTS(SELECT 1 FROM dbo.mghp_ho_so WHERE ma_ho_so=N'ELDEV-20261130-APP') BEGIN
 SELECT h.id applicationId,h.phien_ban_chinh_sach_id policyVersionId,k.id semesterId FROM dbo.mghp_ho_so h CROSS JOIN dbo.hoc_ky k WHERE h.ma_ho_so=N'ELDEV-20261130-APP' AND k.ma=N'ELDEV-2027-HK2';RETURN;
END;
BEGIN TRAN;
DECLARE @student bigint,@owner bigint,@actor bigint,@process bigint,@base bigint,@parent bigint,@oldTerm bigint;
SELECT @student=s.id,@owner=s.nguoi_dung_id FROM dbo.sinh_vien s WHERE s.mssv=N'DEV-SV-001';
SELECT @actor=d.nguoi_dung_id FROM dbo.dinh_danh_dang_nhap d JOIN dbo.TaiKhoan t ON d.ma_chu_the_dang_nhap=CONVERT(nvarchar(36),t.ID) WHERE t.TenDangNhapChuanHoa=N'dev.chuyenvien';
SELECT TOP(1) @process=h.qua_trinh_hoc_id,@base=v.id,@parent=h.chinh_sach_id,@oldTerm=round.hoc_ky_id FROM dbo.mghp_ho_so h JOIN dbo.mghp_phien_ban_ho_so v ON v.ho_so_id=h.id JOIN dbo.mghp_dot_xet round ON round.id=h.dot_xet_id JOIN dbo.mghp_chinh_sach p ON p.id=h.chinh_sach_id WHERE h.sinh_vien_id=@student AND p.ma=N'M2' ORDER BY v.id DESC;
IF @student IS NULL OR @owner IS NULL OR @actor IS NULL OR @process IS NULL OR @base IS NULL THROW 51990,N'Existing SYNTHETIC DEV identity/base required',1;
INSERT dbo.hoc_ky(ma,ten,nam_hoc_nguon,ngay_bat_dau,ngay_ket_thuc,trang_thai_xac_minh_moc,can_cu_xac_minh_moc) VALUES(N'ELDEV-2027-HK2',N'Học kỳ II · Thực hành minh chứng EL',N'2026-2027','20270201','20270630',N'verified',N'SYNTHETIC EL browser fixture');
DECLARE @term bigint=SCOPE_IDENTITY();
INSERT dbo.hoc_ky(ma,ten,nam_hoc_nguon,ngay_bat_dau,ngay_ket_thuc,trang_thai_xac_minh_moc,can_cu_xac_minh_moc) VALUES(N'ELDEV-2027-HK3',N'Học kỳ tiếp theo · Thực hành minh chứng EL',N'2027-2028','20270901','20280131',N'verified',N'SYNTHETIC EL browser fixture');
DECLARE @physical int=(SELECT COALESCE(MAX(phien_ban),0)+1 FROM dbo.mghp_phien_ban_chinh_sach WITH(UPDLOCK,HOLDLOCK) WHERE chinh_sach_id=@parent);
INSERT dbo.mghp_phien_ban_chinh_sach(chinh_sach_id,phien_ban,ten_tai_thoi_diem_chot,ty_le_giam,ma_pham_vi,ngay_bat_dau_hieu_luc,trang_thai,tinh_trang_xac_nhan_quy_tac,phien_ban_quy_tac_xet,che_do_cap_nhat_minh_chung,can_cu_phap_ly)
 VALUES(@parent,@physical,N'SYNTHETIC EL · Sinh viên khuyết tật',1,N'hoc_phi_chuong_trinh_chinh','20260101',N'draft',N'da_doi_chieu_nguon',N'EL-SYNTHETIC-1',N'mot_lan_cap_nhat_khi_thay_doi',N'Dữ liệu mô phỏng nghiệp vụ cho kiểm EL, không là văn bản công nhận thực tế');
DECLARE @policy bigint=SCOPE_IDENTITY();
INSERT dbo.mghp_nhom_yeu_cau_giay_to(phien_ban_chinh_sach_id,ma,ten,so_yeu_cau_toi_thieu_dat,thu_tu_hien_thi) VALUES(@policy,N'EL-DEMO',N'Minh chứng thực hành',1,1);
DECLARE @group bigint=SCOPE_IDENTITY();
INSERT dbo.mghp_giay_to_bat_buoc(nhom_id,ma,ten,chu_the_minh_chung,can_doi_chieu_ban_giay,quy_tac_minh_chung,thu_tu_hien_thi)
 VALUES(@group,N'EL-X',N'Giấy X · Xác nhận điều kiện',N'sinh_vien',0,N'{"initialRequired":true,"eachSemester":false,"eachAcademicYear":false,"trackActualExpiry":true,"onConditionChange":true,"allowManual":true,"requireFullPeriod":true}',1),
 (@group,N'EL-Y',N'Giấy Y · Cần đối chiếu bản cứng',N'sinh_vien',1,N'{"initialRequired":true,"eachSemester":false,"eachAcademicYear":false,"trackActualExpiry":false,"onConditionChange":true,"allowManual":true,"requireFullPeriod":true}',2),
 (@group,N'EL-Z',N'Giấy Z · Cập nhật theo học kỳ',N'sinh_vien',0,N'{"initialRequired":true,"eachSemester":true,"eachAcademicYear":false,"trackActualExpiry":false,"onConditionChange":true,"allowManual":true,"requireFullPeriod":true}',3);
UPDATE dbo.mghp_phien_ban_chinh_sach SET trang_thai=N'locked',thoi_diem_khoa=SYSUTCDATETIME() WHERE id=@policy;
INSERT dbo.mghp_dot_xet(ma_dot_xet,ten,hoc_ky_id,trang_thai,nguoi_tao_id) VALUES(N'ELDEV-20261130-ORIGIN',N'SYNTHETIC EL · Hồ sơ gốc đã công bố',@oldTerm,N'draft',@actor);
DECLARE @round bigint=SCOPE_IDENTITY();
INSERT dbo.mghp_chinh_sach_dot_xet(dot_xet_id,phien_ban_chinh_sach_id) VALUES(@round,@policy);
INSERT dbo.mghp_ho_so(ma_ho_so,dot_xet_id,sinh_vien_id,qua_trinh_hoc_id,chinh_sach_id,phien_ban_chinh_sach_id,trang_thai) VALUES(N'ELDEV-20261130-APP',@round,@student,@process,@parent,@policy,N'approved');
DECLARE @root bigint=SCOPE_IDENTITY();
INSERT dbo.mghp_phien_ban_ho_so(ho_so_id,lan_sua_doi,nguoi_nop_id,thoi_diem_nop,loai_lan_nop,dot_tiep_nhan_id,phien_ban_chinh_sach_ke_khai_id,ma_thao_tac_nop,ho_ten_khai_bao,mssv_khai_bao,so_cccd_khai_bao,ngay_sinh_khai_bao,noi_sinh_khai_bao,gioi_tinh_khai_bao,dan_toc_khai_bao_id,lop_khai_bao_id,khoa_hoc_khai_bao_id,khoa_quan_ly_khai_bao_id,dia_chi_thuong_tru_khai_bao,so_dien_thoai_khai_bao)
 SELECT @root,1,@owner,SYSUTCDATETIME(),N'initial',@round,@policy,NEWID(),N'SYNTHETIC EL — kiểm thử cập nhật giấy',mssv_khai_bao,so_cccd_khai_bao,ngay_sinh_khai_bao,noi_sinh_khai_bao,gioi_tinh_khai_bao,dan_toc_khai_bao_id,lop_khai_bao_id,khoa_hoc_khai_bao_id,khoa_quan_ly_khai_bao_id,dia_chi_thuong_tru_khai_bao,so_dien_thoai_khai_bao FROM dbo.mghp_phien_ban_ho_so WHERE id=@base;
DECLARE @submission bigint=SCOPE_IDENTITY();
INSERT dbo.mghp_hoc_ky_de_nghi(phien_ban_ho_so_id,hoc_ky_id,phien_ban_chinh_sach_id) VALUES(@submission,@oldTerm,@policy);
INSERT dbo.mghp_danh_gia_dieu_kien(sinh_vien_id,qua_trinh_hoc_id,hoc_ky_ap_dung_id,phien_ban_chinh_sach_id,phien_ban_ho_so_nguon_id,ho_so_nguon_id,so_phien_ban_danh_gia,ma_pham_vi,ket_qua,dot_xet_id,trang_thai_xu_ly,la_ban_hien_hanh) VALUES(@student,@process,@oldTerm,@policy,@submission,@root,1,N'hoc_phi_chuong_trinh_chinh',N'dat',@round,N'confirmed',1);
DECLARE @evaluation bigint=SCOPE_IDENTITY();
INSERT dbo.mghp_quyet_dinh(dot_xet_id,ma_qd,loai_qd,nguoi_tao_id) VALUES(@round,N'ELDEV-20261130-QD',N'initial',@actor);
DECLARE @decision bigint=SCOPE_IDENTITY();
INSERT dbo.mghp_phien_ban_qd(quyet_dinh_id,lan_sua_doi,trang_thai,giai_doan,nguoi_tao_id) VALUES(@decision,1,N'locked',N'after_meeting',@actor);
DECLARE @version bigint=SCOPE_IDENTITY();
INSERT dbo.mghp_dong_qd(phien_ban_qd_id,sinh_vien_id,qua_trinh_hoc_id,hoc_ky_ap_dung_id,phien_ban_chinh_sach_id,danh_gia_dieu_kien_id,ma_pham_vi,loai_thao_tac,ty_le_giam,phien_ban_ho_so_nguon_id) VALUES(@version,@student,@process,@oldTerm,@policy,@evaluation,N'hoc_phi_chuong_trinh_chinh',N'apply',1,@submission);
DECLARE @line bigint=SCOPE_IDENTITY();
INSERT dbo.mghp_cong_bo(phien_ban_qd_id,ma_cong_bo,nguoi_cong_bo_id,thoi_diem_cong_bo) VALUES(@version,N'ELDEV-20261130-PUB',@actor,SYSUTCDATETIME());
INSERT dbo.mghp_ket_qua_hoc_ky(ma_ket_qua_huong,lan_sua_doi,sinh_vien_id,qua_trinh_hoc_id,hoc_ky_id,ma_pham_vi,dong_qd_id,danh_gia_dieu_kien_id,loai_thao_tac,la_ban_hien_hanh,trang_thai,ty_le_giam,ngay_huong_tu,ngay_huong_den) VALUES(N'ELDEV-20261130-RESULT',1,@student,@process,@oldTerm,N'hoc_phi_chuong_trinh_chinh',@line,@evaluation,N'apply',1,N'published',1,'20260901','20270131');
UPDATE dbo.mghp_dot_xet SET trang_thai=N'completed' WHERE id=@round;
COMMIT;
SELECT @root applicationId,@policy policyVersionId,@term semesterId;

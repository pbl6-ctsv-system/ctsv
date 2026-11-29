-- Read/report fixture only. Does not certify P10/P11/P12 workflow or create signatures/PDFs.
-- Append-only, idempotent; reuses an existing SYNTHETIC P10 student/process, never adds a process to dev.sinhvien.
SET NOCOUNT ON; SET XACT_ABORT ON; SET QUOTED_IDENTIFIER ON; SET ANSI_NULLS ON; SET ANSI_WARNINGS ON; SET ARITHABORT ON; SET CONCAT_NULL_YIELDS_NULL ON; SET NUMERIC_ROUNDABORT OFF;
IF DB_NAME()<>N'ctsv_dev' OR CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName'))<>N'DEV2022' THROW 51990,N'Wrong DEV target',1;
IF NOT EXISTS(SELECT 1 FROM sys.extended_properties WHERE class=0 AND name=N'ctsv_dev_owner' AND CONVERT(nvarchar(128),value)=N'ctsv-local-dev-v1') THROW 51990,N'DEV marker mismatch',1;
IF EXISTS(SELECT 1 FROM dbo.mghp_dot_xet WHERE ma_dot_xet=N'P14DX-DEV-20261129') BEGIN
 SELECT d.id roundId,a.id applicationId,n.id notificationId FROM dbo.mghp_dot_xet d
 LEFT JOIN dbo.mghp_ho_so a ON a.dot_xet_id=d.id AND a.ma_ho_so=N'P14DX-DEV-20261129-APP'
 LEFT JOIN dbo.thong_bao n ON n.tieu_de=N'SYNTHETIC — kiểm tra đường đến kết quả'
 WHERE d.ma_dot_xet=N'P14DX-DEV-20261129'; RETURN;
END;
BEGIN TRAN;
DECLARE @semester bigint,@policy bigint,@parent bigint,@cv bigint,@student bigint,@process bigint,@studentUser bigint,@recipient bigint;
SELECT TOP(1) @semester=d.hoc_ky_id,@cv=d.nguoi_tao_id FROM dbo.mghp_dot_xet d WHERE d.ma_dot_xet=N'CK28-DEV-20261128';
SELECT TOP(1) @policy=l.phien_ban_chinh_sach_id,@parent=v.chinh_sach_id FROM dbo.mghp_chinh_sach_dot_xet l JOIN dbo.mghp_dot_xet d ON d.id=l.dot_xet_id JOIN dbo.mghp_phien_ban_chinh_sach v ON v.id=l.phien_ban_chinh_sach_id JOIN dbo.mghp_chinh_sach p ON p.id=v.chinh_sach_id WHERE d.ma_dot_xet=N'CK28-DEV-20261128' AND p.ma=N'M2';
SELECT @student=id,@studentUser=nguoi_dung_id FROM dbo.sinh_vien WHERE mssv=N'DEV-P10-001';
SELECT TOP(1) @process=id FROM dbo.qua_trinh_theo_hoc WHERE sinh_vien_id=@student ORDER BY id;
SELECT @recipient=nguoi_dung_id FROM dbo.sinh_vien WHERE mssv=N'DEV-SV-001';
IF @semester IS NULL OR @policy IS NULL OR @cv IS NULL OR @process IS NULL OR @recipient IS NULL THROW 51990,N'Expected owned SYNTHETIC sources unavailable',1;
IF EXISTS(SELECT 1 FROM dbo.mghp_ket_qua_hoc_ky WHERE qua_trinh_hoc_id=@process AND hoc_ky_id=@semester AND ma_pham_vi=N'hoc_phi_chuong_trinh_chinh' AND la_ban_hien_hanh=1) THROW 51990,N'Existing result protected',1;
INSERT dbo.mghp_dot_xet(ma_dot_xet,ten,hoc_ky_id,trang_thai,nguoi_tao_id,thoi_diem_tao) VALUES(N'P14DX-DEV-20261129',N'SYNTHETIC — đọc báo cáo và hồ sơ lưu trữ P14',@semester,N'draft',@cv,SYSUTCDATETIME());
DECLARE @round bigint=SCOPE_IDENTITY();
INSERT dbo.mghp_chinh_sach_dot_xet(dot_xet_id,phien_ban_chinh_sach_id) VALUES(@round,@policy);
INSERT dbo.mghp_ho_so(ma_ho_so,dot_xet_id,sinh_vien_id,qua_trinh_hoc_id,chinh_sach_id,phien_ban_chinh_sach_id,trang_thai) VALUES(N'P14DX-DEV-20261129-APP',@round,@student,@process,@parent,@policy,N'approved');
DECLARE @app bigint=SCOPE_IDENTITY();
INSERT dbo.mghp_phien_ban_ho_so(ho_so_id,lan_sua_doi,nguoi_nop_id,thoi_diem_nop,loai_lan_nop,dot_tiep_nhan_id,phien_ban_chinh_sach_ke_khai_id,ma_thao_tac_nop,ho_ten_khai_bao,mssv_khai_bao,so_cccd_khai_bao,ngay_sinh_khai_bao,noi_sinh_khai_bao,gioi_tinh_khai_bao,dan_toc_khai_bao_id,lop_khai_bao_id,khoa_hoc_khai_bao_id,khoa_quan_ly_khai_bao_id,dia_chi_thuong_tru_khai_bao,so_dien_thoai_khai_bao)
 SELECT @app,1,COALESCE(@studentUser,@cv),SYSUTCDATETIME(),N'initial',@round,@policy,NEWID(),s.ho_ten,s.mssv,N'000000000000','20050101',N'SYNTHETIC',N'NAM',sample.dan_toc_khai_bao_id,sample.lop_khai_bao_id,sample.khoa_hoc_khai_bao_id,sample.khoa_quan_ly_khai_bao_id,N'SYNTHETIC',N'0900000000' FROM dbo.sinh_vien s CROSS APPLY(SELECT TOP(1) v.* FROM dbo.mghp_phien_ban_ho_so v JOIN dbo.mghp_ho_so a ON a.id=v.ho_so_id JOIN dbo.mghp_dot_xet d ON d.id=a.dot_xet_id WHERE d.ma_dot_xet=N'CK28-DEV-20261128' ORDER BY v.id) sample WHERE s.id=@student;
DECLARE @submission bigint=SCOPE_IDENTITY();
INSERT dbo.mghp_danh_gia_dieu_kien(sinh_vien_id,qua_trinh_hoc_id,hoc_ky_ap_dung_id,phien_ban_chinh_sach_id,phien_ban_ho_so_nguon_id,ho_so_nguon_id,so_phien_ban_danh_gia,ma_pham_vi,ket_qua,dot_xet_id,trang_thai_xu_ly,la_ban_hien_hanh)
 VALUES(@student,@process,@semester,@policy,@submission,@app,1,N'hoc_phi_chuong_trinh_chinh',N'dat',@round,N'draft',0);
DECLARE @evaluation bigint=SCOPE_IDENTITY();
INSERT dbo.mghp_khoang_du_dieu_kien(danh_gia_dieu_kien_id,ngay_bat_dau,ngay_ket_thuc) VALUES(@evaluation,'20260901','20261031');
DECLARE @period bigint=SCOPE_IDENTITY();
UPDATE dbo.mghp_danh_gia_dieu_kien SET trang_thai_xu_ly=N'confirmed',la_ban_hien_hanh=1,nguoi_danh_gia_id=@cv,thoi_diem_danh_gia=SYSUTCDATETIME() WHERE id=@evaluation;
INSERT dbo.mghp_quyet_dinh(dot_xet_id,ma_qd,loai_qd,nguoi_tao_id) VALUES(@round,N'P14DX-DEV-20261129-QD',N'initial',@cv);
DECLARE @decision bigint=SCOPE_IDENTITY();
INSERT dbo.mghp_phien_ban_qd(quyet_dinh_id,lan_sua_doi,trang_thai,giai_doan,sha256_tap_du_lieu,so_dong,nguoi_tao_id) VALUES(@decision,1,N'locked',N'after_meeting',REPLICATE('a',64),1,@cv);
DECLARE @version bigint=SCOPE_IDENTITY();
INSERT dbo.mghp_ung_vien_phien_ban_qd(phien_ban_qd_id,danh_gia_dieu_kien_id,qua_trinh_hoc_id,hoc_ky_id,ma_pham_vi,ty_le_giam_luc_chot,ngay_du_dieu_kien_tu,ngay_du_dieu_kien_den,trang_thai_lua_chon,khoang_du_dieu_kien_id)
 VALUES(@version,@evaluation,@process,@semester,N'hoc_phi_chuong_trinh_chinh',1,'20260901','20261031',N'fully_selected',@period);
DECLARE @candidate bigint=SCOPE_IDENTITY();
INSERT dbo.mghp_dong_qd(phien_ban_qd_id,sinh_vien_id,qua_trinh_hoc_id,hoc_ky_ap_dung_id,phien_ban_chinh_sach_id,danh_gia_dieu_kien_id,ma_pham_vi,loai_thao_tac,ty_le_giam,phien_ban_ho_so_nguon_id,ung_vien_id)
 VALUES(@version,@student,@process,@semester,@policy,@evaluation,N'hoc_phi_chuong_trinh_chinh',N'apply',1,@submission,@candidate);
DECLARE @line bigint=SCOPE_IDENTITY();
INSERT dbo.mghp_cong_bo(phien_ban_qd_id,ma_cong_bo,nguoi_cong_bo_id,thoi_diem_cong_bo,sha256_tap_du_lieu) VALUES(@version,N'P14DX-DEV-20261129-CB',@cv,SYSUTCDATETIME(),REPLICATE('a',64));
DECLARE @publication bigint=SCOPE_IDENTITY();
INSERT dbo.mghp_ket_qua_hoc_ky(ma_ket_qua_huong,lan_sua_doi,sinh_vien_id,qua_trinh_hoc_id,hoc_ky_id,ma_pham_vi,dong_qd_id,danh_gia_dieu_kien_id,loai_thao_tac,la_ban_hien_hanh,trang_thai,ty_le_giam,ngay_huong_tu,ngay_huong_den)
 VALUES(N'P14DX-DEV-20261129-KQ',1,@student,@process,@semester,N'hoc_phi_chuong_trinh_chinh',@line,@evaluation,N'apply',1,N'published',1,'20260901','20261031');
-- Legacy-read fixture: no invented actual completion or signature evidence.
UPDATE dbo.mghp_dot_xet SET trang_thai=N'completed' WHERE id=@round;
INSERT dbo.thong_bao(ma_phan_he,tieu_de,noi_dung,nhom_phan_loai,loai_doi_tuong,doi_tuong_id,url_thao_tac,trang_thai,thoi_diem_cong_bo,thoi_diem_tao)
 VALUES(N'MGHP',N'SYNTHETIC — kiểm tra đường đến kết quả',N'Thông báo kiểm thử điều hướng. Không tạo quyền hưởng cho tài khoản đang đọc; trang đích vẫn chỉ hiển thị kết quả của chính bạn.',N'publication',N'mghp_cong_bo',CONVERT(nvarchar(128),@publication),N'/mghp/ket-qua-cua-toi',N'published',SYSUTCDATETIME(),SYSUTCDATETIME());
DECLARE @notice bigint=SCOPE_IDENTITY();
INSERT dbo.nguoi_nhan_thong_bao(thong_bao_id,nguoi_dung_id,thoi_diem_tao) VALUES(@notice,@recipient,SYSUTCDATETIME());
COMMIT;
SELECT @round roundId,@app applicationId,@notice notificationId;

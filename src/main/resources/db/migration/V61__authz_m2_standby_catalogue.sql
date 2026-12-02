-- migrationBatch: AUTHZ-M2 / Standby Catalogue.
-- Approved legacy conversion set = EMPTY. No accounts, grants or DEV personas.
-- Enforcement and initial administrator provisioning belong to later tasks.
SET NOCOUNT ON;
SET XACT_ABORT ON;

DECLARE @version bigint;
SELECT @version=catalog_version FROM dbo.authz_catalog_meta WITH(UPDLOCK,HOLDLOCK) WHERE id=1;
IF @version IS NULL OR @version<>0 THROW 56101,N'Unexpected AUTHZ catalogue revision before M2.',1;

INSERT dbo.vai_tro(ma,ten,cach_gan,pham_vi_mac_dinh,la_vai_tro_bao_ve,dang_hoat_dong) VALUES
 (N'admin_ctsv',N'Quản trị CTSV',N'GAN_TRUC_TIEP',N'TOAN_TRUONG',1,1),
 (N'pho_hieu_truong',N'Phó Hiệu trưởng',N'GAN_TRUC_TIEP',N'TOAN_TRUONG',0,1),
 (N'pho_truong_phong',N'Phó Trưởng phòng',N'GAN_TRUC_TIEP',N'TOAN_TRUONG',0,1),
 (N'cv_ctsv',N'Chuyên viên CTSV',N'GAN_TRUC_TIEP',N'TOAN_TRUONG',0,1),
 (N'khoa',N'Đại diện Khoa',N'SUY_DIEN_DONG',N'DON_VI',0,1),
 (N'gvcn',N'Giáo viên chủ nhiệm',N'SUY_DIEN_DONG',N'LOP',0,1),
 (N'lop_truong',N'Lớp trưởng',N'SUY_DIEN_DONG',N'LOP',0,1),
 (N'sinh_vien',N'Sinh viên',N'SUY_DIEN_DONG',N'CA_NHAN',0,1);

INSERT dbo.quyen(ma,ma_phan_he,chi_doc,la_quyen_bao_ve,dang_hoat_dong) VALUES
 (N'ctsv.roles.manage',N'CTSV',0,1,1),
 (N'ctsv.sync.manage',N'CTSV',0,0,1),
 (N'ctsv.student.read',N'CTSV',1,0,1),
 (N'ctsv.foundation.verify',N'CTSV',1,0,1),
 (N'ctsv.files.uploadDocument',N'CTSV',0,0,1),
 (N'ctsv.files.uploadEvidence',N'CTSV',0,0,1),
 (N'drl.config.manage',N'DRL',0,0,1),
 (N'drl.round.manage',N'DRL',0,0,1),
 (N'drl.round.read',N'DRL',1,0,1),
 (N'drl.record.review',N'DRL',0,0,1),
 (N'drl.record.adjust',N'DRL',0,0,1),
 (N'drl.signing.reconcile',N'DRL',0,0,1),
 (N'drl.approval.read',N'DRL',1,0,1),
 (N'drl.round.approve',N'DRL',0,0,1),
 (N'drl.unit.read',N'DRL',1,0,1),
 (N'drl.unit.manage',N'DRL',0,0,1),
 (N'drl.signing.sign',N'DRL',0,0,1),
 (N'drl.class.read',N'DRL',1,0,1),
 (N'drl.class.manage',N'DRL',0,0,1),
 (N'drl.self.read',N'DRL',1,0,1),
 (N'drl.self.interact',N'DRL',0,0,1);

DECLARE @bindings TABLE(role_code nvarchar(128),module_code nvarchar(30),permission_code nvarchar(100),scope_code nvarchar(30),mandatory bit,denied bit);
INSERT @bindings VALUES
 (N'admin_ctsv',N'CTSV',N'ctsv.roles.manage',N'TOAN_TRUONG',1,0),
 (N'admin_ctsv',N'CTSV',N'ctsv.sync.manage',N'TOAN_TRUONG',0,0),
 (N'admin_ctsv',N'CTSV',N'ctsv.student.read',N'TOAN_TRUONG',0,0),
 (N'admin_ctsv',N'CTSV',N'ctsv.foundation.verify',N'TOAN_TRUONG',0,0),
 (N'cv_ctsv',N'DRL',N'drl.config.manage',N'TOAN_TRUONG',0,0),
 (N'cv_ctsv',N'DRL',N'drl.round.manage',N'TOAN_TRUONG',0,0),
 (N'cv_ctsv',N'DRL',N'drl.round.read',N'TOAN_TRUONG',0,0),
 (N'cv_ctsv',N'DRL',N'drl.record.review',N'TOAN_TRUONG',0,0),
 (N'cv_ctsv',N'DRL',N'drl.record.adjust',N'TOAN_TRUONG',0,0),
 (N'cv_ctsv',N'DRL',N'drl.signing.reconcile',N'TOAN_TRUONG',0,1),
 (N'cv_ctsv',N'DRL',N'ctsv.student.read',N'TOAN_TRUONG',0,0),
 (N'cv_ctsv',N'DRL',N'ctsv.foundation.verify',N'TOAN_TRUONG',0,0),
 (N'cv_ctsv',N'DRL',N'ctsv.files.uploadDocument',N'TOAN_TRUONG',0,0),
 (N'pho_truong_phong',N'DRL',N'drl.round.read',N'TOAN_TRUONG',0,0),
 (N'pho_truong_phong',N'DRL',N'drl.approval.read',N'TOAN_TRUONG',0,0),
 (N'pho_truong_phong',N'DRL',N'drl.round.approve',N'TOAN_TRUONG',0,0),
 (N'khoa',N'DRL',N'drl.unit.read',N'DON_VI',0,0),
 (N'khoa',N'DRL',N'drl.unit.manage',N'DON_VI',0,0),
 (N'khoa',N'DRL',N'drl.signing.sign',N'DON_VI',0,0),
 (N'gvcn',N'DRL',N'drl.class.read',N'LOP',0,0),
 (N'gvcn',N'DRL',N'drl.signing.sign',N'LOP',0,0),
 (N'lop_truong',N'DRL',N'drl.class.read',N'LOP',0,0),
 (N'lop_truong',N'DRL',N'drl.class.manage',N'LOP',0,0),
 (N'lop_truong',N'DRL',N'drl.signing.sign',N'LOP',0,0),
 (N'sinh_vien',N'DRL',N'drl.self.read',N'CA_NHAN',0,0),
 (N'sinh_vien',N'DRL',N'drl.self.interact',N'CA_NHAN',0,0);

INSERT dbo.vai_tro_tran_quyen(vai_tro_id,quyen_id,ma_phan_he_ap_dung,pham_vi_yeu_cau,la_bat_buoc,mac_dinh_chan)
SELECT r.id,p.id,b.module_code,b.scope_code,b.mandatory,b.denied
FROM @bindings b JOIN dbo.vai_tro r ON r.ma=b.role_code JOIN dbo.quyen p ON p.ma=b.permission_code;
IF @@ROWCOUNT<>26 THROW 56102,N'Incomplete approved AUTHZ ceiling seed.',1;

-- defaultDenied remains in the template; per-grant DENY is written atomically
-- by commands/provisioning later. Removing it here would hide that requirement.
INSERT dbo.vai_tro_quyen(vai_tro_id,quyen_id,ma_phan_he_ap_dung,pham_vi_yeu_cau)
SELECT r.id,p.id,b.module_code,b.scope_code FROM @bindings b
JOIN dbo.vai_tro r ON r.ma=b.role_code JOIN dbo.quyen p ON p.ma=b.permission_code;
IF @@ROWCOUNT<>26 THROW 56103,N'Incomplete approved AUTHZ template seed.',1;

UPDATE dbo.authz_catalog_meta SET catalog_version=catalog_version+1,updated_at=SYSUTCDATETIME() WHERE id=1;

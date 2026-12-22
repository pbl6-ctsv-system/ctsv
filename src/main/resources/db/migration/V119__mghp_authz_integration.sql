-- MGHP cutover catalogue. Team L0/L1/L2 kernel and all applied migrations remain unchanged.
-- Owner 14/12: technical signing support belongs to admin_ctsv/CTSV, not MGHP business access.
-- No user/account/grant conversion or business/file/publication mutation in this migration.
SET NOCOUNT ON;
SET XACT_ABORT ON;

DECLARE @lock int, @version bigint;
IF @@TRANCOUNT = 0 THROW 59801,N'MGHP AUTHZ catalogue requires a physical transaction.',1;
EXEC @lock=sys.sp_getapplock @Resource=N'ctsv:authz:admin-ctsv-guard',
    @LockMode=N'Exclusive',@LockOwner=N'Transaction',@LockTimeout=5000;
IF @lock IS NULL OR @lock<0 THROW 59802,N'MGHP AUTHZ catalogue gate unavailable.',1;
SELECT @version=catalog_version FROM dbo.authz_catalog_meta WITH(UPDLOCK,HOLDLOCK) WHERE id=1;
IF @version IS NULL THROW 59803,N'MGHP AUTHZ catalogue metadata missing.',1;

DECLARE @permissions TABLE(ma nvarchar(100) PRIMARY KEY,chi_doc bit NOT NULL);
INSERT @permissions VALUES
 (N'mghp.config.read',1),(N'mghp.config.manage',0),
 (N'mghp.round.read',1),(N'mghp.round.manage',0),
 (N'mghp.record.read',1),(N'mghp.record.review',0),(N'mghp.record.adjust',0),
 (N'mghp.benefit.read',1),(N'mghp.benefit.review',0),
 (N'mghp.decision.read',1),(N'mghp.decision.manage',0),(N'mghp.decision.publish',0),
 (N'mghp.report.read',1),(N'mghp.report.summary',1),(N'mghp.report.export',1),
 (N'mghp.backpay.read',1),(N'mghp.backpay.manage',0),
 (N'mghp.signing.read',1),(N'mghp.signing.all.read',1),(N'mghp.signing.prepare',0),
 (N'mghp.signing.sign',0),(N'mghp.signing.reconcile',0),
 (N'mghp.signing.minutes.sign',0),(N'mghp.signing.decision.sign',0),(N'mghp.signing.final.sign',0),
 (N'mghp.notification.read',1),(N'mghp.self.read',1),(N'mghp.self.interact',0);

IF EXISTS(SELECT 1 FROM @permissions p JOIN dbo.quyen q ON q.ma=p.ma
 WHERE q.ma_phan_he<>N'MGHP' OR q.chi_doc<>p.chi_doc OR q.la_quyen_bao_ve<>0
 OR q.ma COLLATE Latin1_General_100_BIN2<>p.ma COLLATE Latin1_General_100_BIN2)
 THROW 59804,N'MGHP permission conflicts with an existing catalogue entry.',1;
INSERT dbo.quyen(ma,ma_phan_he,chi_doc,la_quyen_bao_ve,dang_hoat_dong)
 SELECT p.ma,N'MGHP',p.chi_doc,0,1 FROM @permissions p
 WHERE NOT EXISTS(SELECT 1 FROM dbo.quyen q WHERE q.ma=p.ma);

IF EXISTS(SELECT 1 FROM dbo.quyen WHERE ma=N'ctsv.signing.support'
 AND (ma_phan_he<>N'CTSV' OR chi_doc<>0 OR la_quyen_bao_ve<>0))
 THROW 59805,N'CTSV signing support permission conflicts with the catalogue.',1;
IF NOT EXISTS(SELECT 1 FROM dbo.quyen WHERE ma=N'ctsv.signing.support')
 INSERT dbo.quyen(ma,ma_phan_he,chi_doc,la_quyen_bao_ve,dang_hoat_dong)
 VALUES(N'ctsv.signing.support',N'CTSV',0,0,1);
-- Existing kill switches are intentionally not re-enabled by a catalogue rollout.
IF (SELECT COUNT(*) FROM dbo.quyen WHERE ma IN(N'ctsv.files.uploadDocument',N'ctsv.files.uploadEvidence') AND ma_phan_he=N'CTSV')<>2
 THROW 59806,N'Shared file permissions are required.',1;

DECLARE @roles TABLE(ma nvarchar(128) PRIMARY KEY,scope nvarchar(32),assignment nvarchar(32));
INSERT @roles VALUES
 (N'cv_ctsv',N'TOAN_TRUONG',N'GAN_TRUC_TIEP'),
 (N'pho_truong_phong',N'TOAN_TRUONG',N'GAN_TRUC_TIEP'),
 (N'pho_hieu_truong',N'TOAN_TRUONG',N'GAN_TRUC_TIEP'),
 (N'sinh_vien',N'CA_NHAN',N'SUY_DIEN_DONG'),
 (N'admin_ctsv',N'TOAN_TRUONG',N'GAN_TRUC_TIEP');
IF EXISTS(SELECT 1 FROM @roles expected WHERE NOT EXISTS(
 SELECT 1 FROM dbo.vai_tro actual WHERE actual.ma COLLATE Latin1_General_100_BIN2=expected.ma COLLATE Latin1_General_100_BIN2
 AND actual.pham_vi_mac_dinh=expected.scope AND actual.cach_gan=expected.assignment))
 THROW 59807,N'Canonical role metadata missing; do not create legacy substitutes.',1;

DECLARE @matrix TABLE(role_code nvarchar(128),permission_code nvarchar(100),module_code nvarchar(32),
 PRIMARY KEY(role_code,permission_code,module_code));
-- CV retains implemented MGHP operations, but cannot take the PP/PHT signature step.
INSERT @matrix SELECT N'cv_ctsv',ma,N'MGHP' FROM @permissions
 WHERE ma NOT IN(N'mghp.self.read',N'mghp.self.interact',N'mghp.signing.decision.sign',N'mghp.signing.final.sign');
INSERT @matrix VALUES(N'cv_ctsv',N'ctsv.files.uploadDocument',N'MGHP');

-- Leadership reads assigned signing documents and published summaries, not all intake records.
INSERT @matrix SELECT r.ma,p.ma,N'MGHP' FROM @roles r CROSS JOIN
 (VALUES(N'mghp.signing.read'),(N'mghp.signing.sign'),(N'mghp.report.summary'),(N'mghp.notification.read')) p(ma)
 WHERE r.ma IN(N'pho_truong_phong',N'pho_hieu_truong');
INSERT @matrix VALUES
 (N'pho_truong_phong',N'mghp.signing.decision.sign',N'MGHP'),
 (N'pho_hieu_truong',N'mghp.signing.final.sign',N'MGHP'),
 (N'sinh_vien',N'mghp.self.read',N'MGHP'),
 (N'sinh_vien',N'mghp.self.interact',N'MGHP'),
 (N'sinh_vien',N'ctsv.files.uploadEvidence',N'MGHP'),
 (N'admin_ctsv',N'ctsv.signing.support',N'CTSV');

INSERT dbo.vai_tro_tran_quyen(vai_tro_id,quyen_id,ma_phan_he_ap_dung,pham_vi_yeu_cau,la_bat_buoc)
 SELECT r.id,q.id,m.module_code,r.pham_vi_mac_dinh,0 FROM @matrix m
 JOIN dbo.vai_tro r ON r.ma=m.role_code JOIN dbo.quyen q ON q.ma=m.permission_code
 WHERE NOT EXISTS(SELECT 1 FROM dbo.vai_tro_tran_quyen c
 WHERE c.vai_tro_id=r.id AND c.quyen_id=q.id AND c.ma_phan_he_ap_dung=m.module_code);
INSERT dbo.vai_tro_quyen(vai_tro_id,quyen_id,ma_phan_he_ap_dung,pham_vi_yeu_cau)
 SELECT r.id,q.id,m.module_code,r.pham_vi_mac_dinh FROM @matrix m
 JOIN dbo.vai_tro r ON r.ma=m.role_code JOIN dbo.quyen q ON q.ma=m.permission_code
 WHERE NOT EXISTS(SELECT 1 FROM dbo.vai_tro_quyen t
 WHERE t.vai_tro_id=r.id AND t.quyen_id=q.id AND t.ma_phan_he_ap_dung=m.module_code);

UPDATE dbo.authz_catalog_meta SET catalog_version=catalog_version+1,updated_at=SYSUTCDATETIME() WHERE id=1;

-- HBAZ-01: catalogue for existing KKHT handlers only. No account/grant conversion.
SET NOCOUNT ON;
SET XACT_ABORT ON;
DECLARE @version bigint,@lock int,@cv bigint;
SELECT @version=catalog_version FROM dbo.authz_catalog_meta WHERE id=1;
IF @@TRANCOUNT=0 OR @version IS NULL THROW 58301,N'HBAZ requires a physical catalogue transaction.',1;
EXEC @lock=sys.sp_getapplock @Resource=N'ctsv:authz:admin-ctsv-guard',
    @LockMode=N'Exclusive',@LockOwner=N'Transaction',@LockTimeout=5000;
IF @lock IS NULL OR @lock<0 THROW 58302,N'HBAZ catalogue gate unavailable.',1;
SELECT @version=catalog_version FROM dbo.authz_catalog_meta WITH(UPDLOCK,HOLDLOCK) WHERE id=1;
SELECT @cv=id FROM dbo.vai_tro WHERE ma=N'cv_ctsv' AND cach_gan=N'GAN_TRUC_TIEP' AND pham_vi_mac_dinh=N'TOAN_TRUONG';
IF @cv IS NULL THROW 58303,N'Canonical CV role missing; do not create a legacy substitute.',1;

DECLARE @permissions TABLE(ma nvarchar(100) PRIMARY KEY,chi_doc bit);
INSERT @permissions VALUES
 (N'hocbong.kkht.round.read',1),
 (N'hocbong.kkht.config.manage',0),
 (N'hocbong.kkht.round.manage',0);
IF EXISTS(SELECT 1 FROM @permissions p JOIN dbo.quyen q ON q.ma=p.ma
          WHERE q.ma_phan_he<>N'HOC_BONG' OR q.chi_doc<>p.chi_doc OR q.la_quyen_bao_ve<>0)
    THROW 58304,N'HBAZ permission conflicts with existing catalogue metadata.',1;
INSERT dbo.quyen(ma,ma_phan_he,chi_doc,la_quyen_bao_ve,dang_hoat_dong)
SELECT p.ma,N'HOC_BONG',p.chi_doc,0,1 FROM @permissions p
WHERE NOT EXISTS(SELECT 1 FROM dbo.quyen q WHERE q.ma=p.ma);
-- Existing kill-switches are never turned on by a catalogue rollout.
IF NOT EXISTS(SELECT 1 FROM dbo.quyen WHERE ma=N'ctsv.files.uploadDocument' AND ma_phan_he=N'CTSV')
    THROW 58305,N'Shared document-upload permission missing.',1;

DECLARE @enabled TABLE(id bigint PRIMARY KEY);
INSERT @enabled SELECT q.id FROM dbo.quyen q
WHERE q.ma IN(N'hocbong.kkht.round.read',N'hocbong.kkht.config.manage',N'hocbong.kkht.round.manage',N'ctsv.files.uploadDocument');
INSERT dbo.vai_tro_tran_quyen(vai_tro_id,quyen_id,ma_phan_he_ap_dung,pham_vi_yeu_cau,la_bat_buoc)
SELECT @cv,p.id,N'HOC_BONG',N'TOAN_TRUONG',0 FROM @enabled p
WHERE NOT EXISTS(SELECT 1 FROM dbo.vai_tro_tran_quyen c
 WHERE c.vai_tro_id=@cv AND c.quyen_id=p.id AND c.ma_phan_he_ap_dung=N'HOC_BONG');
INSERT dbo.vai_tro_quyen(vai_tro_id,quyen_id,ma_phan_he_ap_dung,pham_vi_yeu_cau)
SELECT @cv,p.id,N'HOC_BONG',N'TOAN_TRUONG' FROM @enabled p
WHERE NOT EXISTS(SELECT 1 FROM dbo.vai_tro_quyen t
 WHERE t.vai_tro_id=@cv AND t.quyen_id=p.id AND t.ma_phan_he_ap_dung=N'HOC_BONG');

-- PP/PHT Council/signing and student published-result handlers belong to T08/T09/T10.
-- In particular PHT is never given decision.confirm. No direct or dynamic user grants here.
UPDATE dbo.authz_catalog_meta SET catalog_version=catalog_version+1,updated_at=SYSUTCDATETIME() WHERE id=1;

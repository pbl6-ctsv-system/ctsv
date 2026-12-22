-- Council minutes only: exact confirmed review, CV -> PP -> PHT. No existing PDF/result is updated.
SET NOCOUNT ON;
SET XACT_ABORT ON;
DECLARE @lock int,@version bigint;
SELECT @version=catalog_version FROM dbo.authz_catalog_meta WHERE id=1;
EXEC @lock=sys.sp_getapplock @Resource=N'ctsv:authz:admin-ctsv-guard',@LockMode=N'Exclusive',@LockOwner=N'Transaction',@LockTimeout=5000;
IF @lock IS NULL OR @lock<0 OR @version IS NULL THROW 52121,'SIGNING_CATALOG_UNAVAILABLE',1;
SELECT @version=catalog_version FROM dbo.authz_catalog_meta WITH(UPDLOCK,HOLDLOCK) WHERE id=1;
IF (SELECT COUNT(*) FROM dbo.vai_tro WHERE ma IN(N'cv_ctsv',N'pho_truong_phong',N'pho_hieu_truong') AND cach_gan=N'GAN_TRUC_TIEP' AND pham_vi_mac_dinh=N'TOAN_TRUONG')<>3
 THROW 52121,'SIGNING_CANONICAL_ROLES_REQUIRED',1;
IF EXISTS(SELECT 1 FROM dbo.quyen WHERE ma=N'hocbong.kkht.signing.sign' AND(ma_phan_he<>N'HOC_BONG' OR chi_doc<>0 OR la_quyen_bao_ve<>0)) THROW 52121,'SIGNING_CATALOG_CONFLICT',1;
IF NOT EXISTS(SELECT 1 FROM dbo.quyen WHERE ma=N'hocbong.kkht.signing.sign')
 INSERT dbo.quyen(ma,ma_phan_he,chi_doc,la_quyen_bao_ve,dang_hoat_dong) VALUES(N'hocbong.kkht.signing.sign',N'HOC_BONG',0,0,1);
DECLARE @permission bigint=(SELECT id FROM dbo.quyen WHERE ma=N'hocbong.kkht.signing.sign');
INSERT dbo.vai_tro_tran_quyen(vai_tro_id,quyen_id,ma_phan_he_ap_dung,pham_vi_yeu_cau,la_bat_buoc)
 SELECT r.id,@permission,N'HOC_BONG',N'TOAN_TRUONG',0 FROM dbo.vai_tro r
 WHERE r.ma IN(N'cv_ctsv',N'pho_truong_phong',N'pho_hieu_truong') AND NOT EXISTS(
  SELECT 1 FROM dbo.vai_tro_tran_quyen c WHERE c.vai_tro_id=r.id AND c.quyen_id=@permission AND c.ma_phan_he_ap_dung=N'HOC_BONG');
INSERT dbo.vai_tro_quyen(vai_tro_id,quyen_id,ma_phan_he_ap_dung,pham_vi_yeu_cau)
 SELECT r.id,@permission,N'HOC_BONG',N'TOAN_TRUONG' FROM dbo.vai_tro r
 WHERE r.ma IN(N'cv_ctsv',N'pho_truong_phong',N'pho_hieu_truong') AND NOT EXISTS(
  SELECT 1 FROM dbo.vai_tro_quyen c WHERE c.vai_tro_id=r.id AND c.quyen_id=@permission AND c.ma_phan_he_ap_dung=N'HOC_BONG');
-- Catalogue/template only. Existing user permission selections and Auth emails are preserved.
UPDATE dbo.authz_catalog_meta SET catalog_version=catalog_version+1,updated_at=SYSUTCDATETIME() WHERE id=1;

CREATE TABLE dbo.hb_ky_bien_ban(
 id bigint IDENTITY PRIMARY KEY,
 kiem_tra_id bigint NOT NULL REFERENCES dbo.hb_kiem_tra_ket_qua(id),
 category_id uniqueidentifier NOT NULL,
 che_do varchar(8) COLLATE Latin1_General_100_BIN2 NOT NULL CONSTRAINT CK_hb_ky_bb_mode CHECK(che_do='TEST'),
 nguoi_tao_id bigint NOT NULL REFERENCES dbo.nguoi_dung(id),
 ma_lenh_tao uniqueidentifier NOT NULL,
 tao_luc datetimeoffset(7) NOT NULL,
 cap_nhat_luc datetimeoffset(7) NOT NULL,
 phien_ban_ky_thuat rowversion NOT NULL,
 CONSTRAINT UQ_hb_ky_bb_review UNIQUE(kiem_tra_id),
 CONSTRAINT UQ_hb_ky_bb_command UNIQUE(nguoi_tao_id,ma_lenh_tao)
);
CREATE TABLE dbo.hb_buoc_ky_bien_ban(
 id bigint IDENTITY PRIMARY KEY,
 yeu_cau_id bigint NOT NULL REFERENCES dbo.hb_ky_bien_ban(id),
 thu_tu int NOT NULL CONSTRAINT CK_hb_buoc_bb_order CHECK(thu_tu BETWEEN 1 AND 3),
 vai_tro varchar(32) COLLATE Latin1_General_100_BIN2 NOT NULL,
 email_ca varchar(254) COLLATE Latin1_General_100_BIN2 NOT NULL,
 trang_thai varchar(24) COLLATE Latin1_General_100_BIN2 NOT NULL,
 nguoi_ky_id bigint NULL REFERENCES dbo.nguoi_dung(id),
 vai_tro_id bigint NULL REFERENCES dbo.vai_tro(id),
 account_issuer nvarchar(512) NULL,
 account_id uniqueidentifier NULL,
 token_version bigint NULL,
 ma_lenh_ky uniqueidentifier NULL,
 bam_lenh_ky binary(32) NULL,
 operation_id uniqueidentifier NULL,
 vung_ky_json nvarchar(1000) NULL,
 tep_dau_vao_id bigint NULL REFERENCES dbo.tep_dinh_kem(id),
 bam_dau_vao varchar(64) COLLATE Latin1_General_100_BIN2 NULL,
 chung_thu_id uniqueidentifier NULL,
 ca_user_id uniqueidentifier NULL,
 serial_ca nvarchar(1000) NULL,
 ten_ca nvarchar(512) NULL,
 document_ca_id uniqueidentifier NULL,
 receipt_ca_id uniqueidentifier NULL,
 bien_nhan_json nvarchar(max) NULL,
 tep_dau_ra_id bigint NULL REFERENCES dbo.tep_dinh_kem(id),
 bam_dau_ra varchar(64) COLLATE Latin1_General_100_BIN2 NULL,
 ky_luc datetimeoffset(7) NULL,
 ma_loi varchar(100) NULL,
 lease_id uniqueidentifier NULL,
 lease_den datetimeoffset(7) NULL,
 tao_luc datetimeoffset(7) NOT NULL,
 cap_nhat_luc datetimeoffset(7) NOT NULL,
 CONSTRAINT UQ_hb_buoc_bb_order UNIQUE(yeu_cau_id,thu_tu),
 CONSTRAINT CK_hb_buoc_bb_role CHECK((thu_tu=1 AND vai_tro='cv_ctsv') OR(thu_tu=2 AND vai_tro='pho_truong_phong') OR(thu_tu=3 AND vai_tro='pho_hieu_truong')),
 CONSTRAINT CK_hb_buoc_bb_state CHECK(trang_thai IN('waiting','queued','upload_intent','uploaded','sign_intent','receipt','completed','unknown')),
 CONSTRAINT CK_hb_buoc_bb_geometry CHECK(vung_ky_json IS NULL OR ISJSON(vung_ky_json)=1),
 CONSTRAINT CK_hb_buoc_bb_receipt CHECK(bien_nhan_json IS NULL OR ISJSON(bien_nhan_json)=1),
 CONSTRAINT CK_hb_buoc_bb_bound CHECK(trang_thai='waiting' OR(nguoi_ky_id IS NOT NULL AND vai_tro_id IS NOT NULL AND account_issuer IS NOT NULL AND account_id IS NOT NULL AND token_version IS NOT NULL AND ma_lenh_ky IS NOT NULL AND bam_lenh_ky IS NOT NULL AND operation_id IS NOT NULL AND vung_ky_json IS NOT NULL AND tep_dau_vao_id IS NOT NULL AND bam_dau_vao IS NOT NULL)),
 CONSTRAINT CK_hb_buoc_bb_complete CHECK(trang_thai<>'completed' OR(tep_dau_ra_id IS NOT NULL AND bam_dau_ra IS NOT NULL AND bien_nhan_json IS NOT NULL AND receipt_ca_id IS NOT NULL AND chung_thu_id IS NOT NULL AND ky_luc IS NOT NULL))
);
CREATE UNIQUE INDEX UX_hb_buoc_bb_command ON dbo.hb_buoc_ky_bien_ban(nguoi_ky_id,ma_lenh_ky) WHERE ma_lenh_ky IS NOT NULL;
CREATE UNIQUE INDEX UX_hb_buoc_bb_operation ON dbo.hb_buoc_ky_bien_ban(operation_id) WHERE operation_id IS NOT NULL;
CREATE UNIQUE INDEX UX_hb_buoc_bb_receipt ON dbo.hb_buoc_ky_bien_ban(receipt_ca_id) WHERE receipt_ca_id IS NOT NULL;
CREATE INDEX IX_hb_buoc_bb_due ON dbo.hb_buoc_ky_bien_ban(trang_thai,lease_den) INCLUDE(yeu_cau_id,ma_loi);
GO
CREATE TRIGGER dbo.tr_hb_ky_bb_immutable ON dbo.hb_ky_bien_ban AFTER INSERT,UPDATE,DELETE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM deleted d LEFT JOIN inserted i ON i.id=d.id WHERE i.id IS NULL OR EXISTS(
  SELECT i.kiem_tra_id,i.category_id,i.che_do,i.nguoi_tao_id,i.ma_lenh_tao,i.tao_luc EXCEPT SELECT d.kiem_tra_id,d.category_id,d.che_do,d.nguoi_tao_id,d.ma_lenh_tao,d.tao_luc)) THROW 52121,'SIGNING_BINDING_IMMUTABLE',1;
 IF EXISTS(SELECT 1 FROM inserted i JOIN dbo.hb_kiem_tra_ket_qua r ON r.id=i.kiem_tra_id WHERE r.trang_thai<>'confirmed' OR r.nguoi_gui_id<>i.nguoi_tao_id) THROW 52121,'SIGNING_CONFIRMED_REVIEW_REQUIRED',1;
END;
GO
CREATE TRIGGER dbo.tr_hb_buoc_bb_immutable ON dbo.hb_buoc_ky_bien_ban AFTER UPDATE,DELETE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM deleted d LEFT JOIN inserted i ON i.id=d.id WHERE i.id IS NULL OR d.trang_thai='completed' OR i.yeu_cau_id<>d.yeu_cau_id OR i.thu_tu<>d.thu_tu OR i.vai_tro<>d.vai_tro OR i.email_ca<>d.email_ca
  OR(d.ma_lenh_ky IS NOT NULL AND EXISTS(SELECT i.nguoi_ky_id,i.vai_tro_id,i.account_issuer,i.account_id,i.token_version,i.ma_lenh_ky,i.bam_lenh_ky,i.operation_id,i.vung_ky_json,i.tep_dau_vao_id,i.bam_dau_vao
   EXCEPT SELECT d.nguoi_ky_id,d.vai_tro_id,d.account_issuer,d.account_id,d.token_version,d.ma_lenh_ky,d.bam_lenh_ky,d.operation_id,d.vung_ky_json,d.tep_dau_vao_id,d.bam_dau_vao))
  OR(d.bien_nhan_json IS NOT NULL AND EXISTS(SELECT i.bien_nhan_json,i.receipt_ca_id EXCEPT SELECT d.bien_nhan_json,d.receipt_ca_id))) THROW 52121,'SIGNING_STEP_IMMUTABLE',1;
 IF EXISTS(SELECT 1 FROM inserted i JOIN dbo.hb_buoc_ky_bien_ban p ON p.yeu_cau_id=i.yeu_cau_id AND p.thu_tu<i.thu_tu WHERE i.trang_thai<>'waiting' AND p.trang_thai<>'completed') THROW 52121,'SIGNING_PREVIOUS_STEP_REQUIRED',1;
END;
GO

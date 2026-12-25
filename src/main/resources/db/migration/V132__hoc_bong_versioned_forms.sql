-- T11.1: one versioned-form table; reuse the scholarship audit for command receipts.
SET NOCOUNT ON;
SET XACT_ABORT ON;
SET ANSI_NULLS ON;
SET ANSI_PADDING ON;
SET ANSI_WARNINGS ON;
SET ARITHABORT ON;
SET CONCAT_NULL_YIELDS_NULL ON;
SET QUOTED_IDENTIFIER ON;
SET NUMERIC_ROUNDABORT OFF;

DECLARE @catalog bigint, @lock int;
EXEC @lock=sys.sp_getapplock @Resource=N'ctsv:authz:admin-ctsv-guard',
    @LockMode=N'Exclusive',@LockOwner=N'Transaction',@LockTimeout=5000;
IF @lock<0 THROW 52132,'HB_FORM_CATALOG_UNAVAILABLE',1;
SELECT @catalog=catalog_version FROM dbo.authz_catalog_meta WITH(UPDLOCK,HOLDLOCK) WHERE id=1;
IF @catalog IS NULL THROW 52132,'HB_FORM_CATALOG_UNAVAILABLE',1;
IF EXISTS(SELECT 1 FROM dbo.quyen
    WHERE ma IN(N'hocbong.taitro.notice.manage',N'hocbong.duhoc.notice.manage')
      AND (ma_phan_he<>N'HOC_BONG' OR la_quyen_bao_ve<>0 OR chi_doc<>0))
    THROW 52132,'HB_FORM_CATALOG_CONFLICT',1;
INSERT dbo.quyen(ma,ma_phan_he,chi_doc,la_quyen_bao_ve,dang_hoat_dong)
SELECT v.ma,N'HOC_BONG',0,0,1
FROM (VALUES(N'hocbong.taitro.notice.manage'),(N'hocbong.duhoc.notice.manage'))v(ma)
WHERE NOT EXISTS(SELECT 1 FROM dbo.quyen q WHERE q.ma=v.ma);
INSERT dbo.vai_tro_tran_quyen(vai_tro_id,quyen_id,ma_phan_he_ap_dung,pham_vi_yeu_cau,la_bat_buoc)
SELECT r.id,q.id,N'HOC_BONG',N'TOAN_TRUONG',0
FROM dbo.vai_tro r CROSS JOIN dbo.quyen q
WHERE r.ma=N'cv_ctsv' AND q.ma IN(N'hocbong.taitro.notice.manage',N'hocbong.duhoc.notice.manage')
AND NOT EXISTS(SELECT 1 FROM dbo.vai_tro_tran_quyen c
    WHERE c.vai_tro_id=r.id AND c.quyen_id=q.id AND c.ma_phan_he_ap_dung=N'HOC_BONG');
INSERT dbo.vai_tro_quyen(vai_tro_id,quyen_id,ma_phan_he_ap_dung,pham_vi_yeu_cau)
SELECT r.id,q.id,N'HOC_BONG',N'TOAN_TRUONG'
FROM dbo.vai_tro r CROSS JOIN dbo.quyen q
WHERE r.ma=N'cv_ctsv' AND q.ma IN(N'hocbong.taitro.notice.manage',N'hocbong.duhoc.notice.manage')
AND NOT EXISTS(SELECT 1 FROM dbo.vai_tro_quyen c
    WHERE c.vai_tro_id=r.id AND c.quyen_id=q.id AND c.ma_phan_he_ap_dung=N'HOC_BONG');
-- Existing users' selected grants are not changed by publishing a capability.
UPDATE dbo.authz_catalog_meta SET catalog_version=catalog_version+1,updated_at=SYSUTCDATETIME() WHERE id=1;
GO

CREATE TABLE dbo.hb_form_phien_ban (
    id bigint IDENTITY(1,1) NOT NULL CONSTRAINT pk_hb_form_phien_ban PRIMARY KEY,
    ma_form varchar(64) COLLATE Latin1_General_100_BIN2 NOT NULL,
    loai_form varchar(32) NOT NULL,
    ten nvarchar(200) NOT NULL,
    phien_ban int NOT NULL,
    phien_cha_id bigint NULL,
    trang_thai varchar(16) NOT NULL,
    dinh_nghia_truong_json nvarchar(max) NOT NULL,
    quy_tac_kiem_tra_json nvarchar(max) NOT NULL,
    nguoi_tao_id bigint NOT NULL,
    tao_luc datetimeoffset(7) NOT NULL,
    sua_luc datetimeoffset(7) NOT NULL,
    nguoi_phat_hanh_id bigint NULL,
    phat_hanh_luc datetimeoffset(7) NULL,
    rowversion rowversion NOT NULL,
    CONSTRAINT fk_hb_form_parent FOREIGN KEY(phien_cha_id) REFERENCES dbo.hb_form_phien_ban(id),
    CONSTRAINT fk_hb_form_creator FOREIGN KEY(nguoi_tao_id) REFERENCES dbo.nguoi_dung(id),
    CONSTRAINT fk_hb_form_releaser FOREIGN KEY(nguoi_phat_hanh_id) REFERENCES dbo.nguoi_dung(id),
    CONSTRAINT uq_hb_form_code_version UNIQUE(ma_form,phien_ban),
    CONSTRAINT ck_hb_form_code CHECK(ma_form LIKE '[a-z]%' AND ma_form NOT LIKE '%[^a-z0-9_]%' AND LEN(ma_form) BETWEEN 1 AND 64),
    CONSTRAINT ck_hb_form_kind CHECK(loai_form IN('TAI_TRO_HO_SO','DU_HOC_THONG_BAO')),
    CONSTRAINT ck_hb_form_version CHECK(phien_ban>0 AND ((phien_ban=1 AND phien_cha_id IS NULL) OR (phien_ban>1 AND phien_cha_id IS NOT NULL))),
    CONSTRAINT ck_hb_form_name CHECK(LEN(LTRIM(RTRIM(ten)))>0),
    CONSTRAINT ck_hb_form_json CHECK(ISJSON(dinh_nghia_truong_json)=1 AND ISJSON(quy_tac_kiem_tra_json)=1),
    CONSTRAINT ck_hb_form_release CHECK(
        (trang_thai='NHAP' AND nguoi_phat_hanh_id IS NULL AND phat_hanh_luc IS NULL) OR
        (trang_thai='PHAT_HANH' AND nguoi_phat_hanh_id IS NOT NULL AND phat_hanh_luc IS NOT NULL)),
    CONSTRAINT ck_hb_form_time CHECK(sua_luc>=tao_luc AND (phat_hanh_luc IS NULL OR phat_hanh_luc>=tao_luc))
);
CREATE UNIQUE INDEX uq_hb_form_one_draft ON dbo.hb_form_phien_ban(ma_form) WHERE trang_thai='NHAP';
CREATE INDEX ix_hb_form_kind_code ON dbo.hb_form_phien_ban(loai_form,ma_form,phien_ban DESC);
CREATE UNIQUE INDEX uq_hb_form_command ON dbo.hb_nhat_ky(nguoi_dung_id,correlation_id)
    WHERE loai_doi_tuong=N'hb_form_phien_ban';
GO
CREATE TRIGGER dbo.tr_hb_form_immutable ON dbo.hb_form_phien_ban AFTER INSERT,UPDATE,DELETE AS
BEGIN
    SET NOCOUNT ON;
    IF EXISTS(SELECT 1 FROM deleted d LEFT JOIN inserted i ON i.id=d.id
        WHERE i.id IS NULL OR d.trang_thai='PHAT_HANH' OR EXISTS(
            SELECT i.ma_form,i.loai_form,i.phien_ban,i.phien_cha_id,i.nguoi_tao_id,i.tao_luc
            EXCEPT SELECT d.ma_form,d.loai_form,d.phien_ban,d.phien_cha_id,d.nguoi_tao_id,d.tao_luc))
        THROW 52132,'HB_FORM_IMMUTABLE',1;
    IF EXISTS(SELECT 1 FROM inserted i LEFT JOIN deleted d ON d.id=i.id
        WHERE (d.id IS NULL AND i.trang_thai<>'NHAP') OR
        (i.phien_cha_id IS NOT NULL AND NOT EXISTS(SELECT 1 FROM dbo.hb_form_phien_ban p
            WHERE p.id=i.phien_cha_id AND p.ma_form=i.ma_form AND p.loai_form=i.loai_form
              AND p.trang_thai='PHAT_HANH' AND p.phien_ban<i.phien_ban)))
        THROW 52132,'HB_FORM_PARENT_REQUIRED',1;
END;
GO
CREATE TRIGGER dbo.tr_hb_form_receipt_immutable ON dbo.hb_nhat_ky AFTER UPDATE,DELETE AS
BEGIN
    SET NOCOUNT ON;
    IF EXISTS(SELECT 1 FROM deleted WHERE loai_doi_tuong=N'hb_form_phien_ban')
        THROW 52132,'HB_FORM_RECEIPT_IMMUTABLE',1;
END;

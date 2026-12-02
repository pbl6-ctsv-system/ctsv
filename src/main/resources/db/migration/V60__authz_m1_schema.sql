-- migrationBatch: AUTHZ-M1. Additive schema only; catalogue belongs to AUTHZ-M2.
-- New writers must lock nguoi_dung UPDLOCK,HOLDLOCK in ascending ID order BEFORE
-- grant DML. These set-based AFTER guards are backstops, not a substitute for
-- that protocol or the cross-L0/L1 last-admin coordinator (AUTHZ-03).
SET NOCOUNT ON;
SET XACT_ABORT ON;
SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
SET ANSI_PADDING ON;
SET ANSI_WARNINGS ON;
SET CONCAT_NULL_YIELDS_NULL ON;
SET ARITHABORT ON;
SET NUMERIC_ROUNDABORT OFF;

-- No automatic adoption of a pre-existing canonical role with unknown provenance.
IF EXISTS (SELECT 1 FROM dbo.vai_tro WHERE ma IN
    (N'admin_ctsv',N'pho_hieu_truong',N'pho_truong_phong',N'cv_ctsv',N'khoa',N'gvcn',N'lop_truong',N'sinh_vien'))
    THROW 56059,N'AUTHZ-M1 canonical role collision; owner-reviewed provenance required.',1;

ALTER TABLE dbo.nguoi_dung ADD authz_version bigint NOT NULL
    CONSTRAINT DF_nguoi_dung_authz_version DEFAULT (0);
ALTER TABLE dbo.vai_tro ADD cach_gan nvarchar(30) NULL, pham_vi_mac_dinh nvarchar(30) NULL,
    la_vai_tro_bao_ve bit NOT NULL CONSTRAINT DF_vai_tro_bao_ve DEFAULT (0), rowversion rowversion NOT NULL;
ALTER TABLE dbo.phan_quyen_nguoi_dung ADD la_grant_chuan bit NOT NULL
    CONSTRAINT DF_pqnd_la_grant_chuan DEFAULT (0), rowversion rowversion NOT NULL;
GO
ALTER TABLE dbo.nguoi_dung ADD CONSTRAINT CK_nguoi_dung_authz_version CHECK (authz_version >= 0);
ALTER TABLE dbo.vai_tro ADD CONSTRAINT CK_vai_tro_authz_metadata CHECK (
    (cach_gan IS NULL OR cach_gan IN (N'GAN_TRUC_TIEP',N'SUY_DIEN_DONG')) AND
    (pham_vi_mac_dinh IS NULL OR pham_vi_mac_dinh IN (N'TOAN_TRUONG',N'DON_VI',N'LOP',N'CA_NHAN')) AND
    (la_vai_tro_bao_ve=0 OR (dang_hoat_dong IS NOT NULL AND dang_hoat_dong=1)) AND
    (ma<>N'admin_ctsv' OR la_vai_tro_bao_ve=1) AND
    (ma NOT IN (N'admin_ctsv',N'pho_hieu_truong',N'pho_truong_phong',N'cv_ctsv',N'khoa',N'gvcn',N'lop_truong',N'sinh_vien') OR
     (ten IS NOT NULL AND LEN(ten)<=150 AND dang_hoat_dong IS NOT NULL AND cach_gan IS NOT NULL AND pham_vi_mac_dinh IS NOT NULL AND
      ((ma IN (N'admin_ctsv',N'pho_hieu_truong',N'pho_truong_phong',N'cv_ctsv') AND cach_gan=N'GAN_TRUC_TIEP' AND pham_vi_mac_dinh=N'TOAN_TRUONG') OR
       (ma=N'khoa' AND cach_gan=N'SUY_DIEN_DONG' AND pham_vi_mac_dinh=N'DON_VI') OR
       (ma IN (N'gvcn',N'lop_truong') AND cach_gan=N'SUY_DIEN_DONG' AND pham_vi_mac_dinh=N'LOP') OR
       (ma=N'sinh_vien' AND cach_gan=N'SUY_DIEN_DONG' AND pham_vi_mac_dinh=N'CA_NHAN')))));

ALTER TABLE dbo.phan_quyen_nguoi_dung ADD CONSTRAINT CK_pqnd_canonical_shape CHECK (
    la_grant_chuan=0 OR (ma_phan_he IS NOT NULL AND ma_phan_he IN (N'CTSV',N'MGHP',N'HOC_BONG',N'SHCN',N'DRL')
      AND hieu_luc_tu IS NOT NULL AND nguoi_cap_quyen_id IS NOT NULL AND thoi_diem_tao IS NOT NULL
      AND don_vi_id IS NULL AND bao_gom_don_vi_con IS NOT NULL AND bao_gom_don_vi_con=0));

CREATE TABLE dbo.quyen (
    id bigint IDENTITY NOT NULL CONSTRAINT PK_quyen PRIMARY KEY,
    ma nvarchar(100) NOT NULL CONSTRAINT UQ_quyen_ma UNIQUE,
    ma_phan_he nvarchar(30) NOT NULL,
    chi_doc bit NOT NULL,
    la_quyen_bao_ve bit NOT NULL CONSTRAINT DF_quyen_bao_ve DEFAULT (0),
    dang_hoat_dong bit NOT NULL CONSTRAINT DF_quyen_hoat_dong DEFAULT (1),
    rowversion rowversion NOT NULL,
    CONSTRAINT CK_quyen_module CHECK (ma_phan_he IN (N'CTSV',N'MGHP',N'HOC_BONG',N'SHCN',N'DRL')),
    CONSTRAINT CK_quyen_protected CHECK ((la_quyen_bao_ve=0 OR dang_hoat_dong=1)
      AND (ma<>N'ctsv.roles.manage' OR (la_quyen_bao_ve=1 AND ma_phan_he=N'CTSV' AND chi_doc=0)))
);
CREATE TABLE dbo.vai_tro_tran_quyen (
    vai_tro_id bigint NOT NULL CONSTRAINT FK_vttq_role REFERENCES dbo.vai_tro(id),
    quyen_id bigint NOT NULL CONSTRAINT FK_vttq_permission REFERENCES dbo.quyen(id),
    ma_phan_he_ap_dung nvarchar(30) NOT NULL,
    pham_vi_yeu_cau nvarchar(30) NOT NULL,
    la_bat_buoc bit NOT NULL CONSTRAINT DF_vttq_mandatory DEFAULT (0),
    mac_dinh_chan bit NOT NULL CONSTRAINT DF_vttq_denied DEFAULT (0),
    CONSTRAINT PK_vai_tro_tran_quyen PRIMARY KEY (vai_tro_id,quyen_id,ma_phan_he_ap_dung),
    CONSTRAINT UQ_vttq_scope UNIQUE (vai_tro_id,quyen_id,ma_phan_he_ap_dung,pham_vi_yeu_cau),
    CONSTRAINT CK_vttq_module CHECK (ma_phan_he_ap_dung IN (N'CTSV',N'MGHP',N'HOC_BONG',N'SHCN',N'DRL')),
    CONSTRAINT CK_vttq_scope CHECK (pham_vi_yeu_cau IN (N'TOAN_TRUONG',N'DON_VI',N'LOP',N'CA_NHAN')),
    CONSTRAINT CK_vttq_default_mandatory CHECK (NOT (la_bat_buoc=1 AND mac_dinh_chan=1))
);
CREATE TABLE dbo.vai_tro_quyen (
    vai_tro_id bigint NOT NULL,
    quyen_id bigint NOT NULL,
    ma_phan_he_ap_dung nvarchar(30) NOT NULL,
    pham_vi_yeu_cau nvarchar(30) NOT NULL,
    CONSTRAINT PK_vai_tro_quyen PRIMARY KEY (vai_tro_id,quyen_id,ma_phan_he_ap_dung,pham_vi_yeu_cau),
    CONSTRAINT FK_vtq_ceiling FOREIGN KEY (vai_tro_id,quyen_id,ma_phan_he_ap_dung,pham_vi_yeu_cau)
        REFERENCES dbo.vai_tro_tran_quyen(vai_tro_id,quyen_id,ma_phan_he_ap_dung,pham_vi_yeu_cau)
);
CREATE TABLE dbo.phan_quyen_nguoi_dung_tu_choi (
    grant_id bigint NOT NULL CONSTRAINT FK_pqndtc_grant REFERENCES dbo.phan_quyen_nguoi_dung(id),
    quyen_id bigint NOT NULL CONSTRAINT FK_pqndtc_permission REFERENCES dbo.quyen(id),
    nguoi_tao_id bigint NOT NULL CONSTRAINT FK_pqndtc_actor REFERENCES dbo.nguoi_dung(id),
    tao_luc datetimeoffset(7) NOT NULL CONSTRAINT DF_pqndtc_time DEFAULT SYSUTCDATETIME(),
    CONSTRAINT PK_pqnd_tu_choi PRIMARY KEY CLUSTERED (grant_id,quyen_id)
);
CREATE TABLE dbo.authz_catalog_meta (
    id tinyint NOT NULL CONSTRAINT PK_authz_catalog_meta PRIMARY KEY,
    catalog_version bigint NOT NULL CONSTRAINT DF_authz_catalog_version DEFAULT (0),
    updated_at datetimeoffset(7) NOT NULL CONSTRAINT DF_authz_catalog_time DEFAULT SYSUTCDATETIME(),
    CONSTRAINT CK_authz_meta_singleton CHECK (id=1),
    CONSTRAINT CK_authz_meta_version CHECK (catalog_version>=0)
);
-- Technical coordination row, not a catalogue seed or an authorization grant.
INSERT dbo.authz_catalog_meta(id) VALUES (1);
CREATE TABLE dbo.nhat_ky_phan_quyen (
    id bigint IDENTITY NOT NULL CONSTRAINT PK_nhat_ky_phan_quyen PRIMARY KEY,
    actor_user_id bigint NOT NULL CONSTRAINT FK_nkpq_actor REFERENCES dbo.nguoi_dung(id),
    target_type nvarchar(40) NOT NULL,
    target_id nvarchar(100) NOT NULL,
    action nvarchar(50) NOT NULL,
    before_snapshot nvarchar(max) NULL,
    after_snapshot nvarchar(max) NULL,
    reason nvarchar(500) NOT NULL,
    correlation_id uniqueidentifier NOT NULL,
    created_at datetimeoffset(7) NOT NULL CONSTRAINT DF_nkpq_created DEFAULT SYSUTCDATETIME(),
    CONSTRAINT CK_nkpq_snapshot CHECK (before_snapshot IS NOT NULL OR after_snapshot IS NOT NULL)
);
CREATE TABLE dbo.authz_idempotency_receipt (
    id bigint IDENTITY NOT NULL CONSTRAINT PK_authz_receipt PRIMARY KEY,
    actor_user_id bigint NOT NULL CONSTRAINT FK_authz_receipt_actor REFERENCES dbo.nguoi_dung(id),
    http_method nvarchar(10) NOT NULL,
    path_template nvarchar(200) NOT NULL,
    idempotency_key uniqueidentifier NOT NULL,
    payload_hash char(64) NOT NULL,
    status nvarchar(20) NOT NULL,
    response_status int NULL,
    response_body nvarchar(max) NULL,
    created_at datetimeoffset(7) NOT NULL CONSTRAINT DF_authz_receipt_created DEFAULT SYSUTCDATETIME(),
    expires_at datetimeoffset(7) NOT NULL,
    CONSTRAINT UQ_authz_receipt_request UNIQUE(actor_user_id,http_method,path_template,idempotency_key),
    CONSTRAINT CK_authz_receipt_state CHECK ((status=N'IN_PROGRESS' AND response_status IS NULL AND response_body IS NULL)
      OR (status=N'COMPLETED' AND response_status IS NOT NULL AND response_status BETWEEN 200 AND 499 AND response_body IS NOT NULL)),
    CONSTRAINT CK_authz_receipt_retention CHECK (expires_at>=DATEADD(hour,24,created_at))
);

CREATE INDEX IX_pqnd_user_lookup ON dbo.phan_quyen_nguoi_dung(nguoi_dung_id,ma_phan_he,hieu_luc_tu,hieu_luc_den)
    INCLUDE(id,vai_tro_id,rowversion,la_grant_chuan);
CREATE UNIQUE INDEX UX_pqnd_user_module_indefinite ON dbo.phan_quyen_nguoi_dung(nguoi_dung_id,ma_phan_he)
    WHERE la_grant_chuan=1 AND hieu_luc_den IS NULL;
CREATE INDEX IX_pqnd_admin_ctsv_active ON dbo.phan_quyen_nguoi_dung(vai_tro_id,hieu_luc_tu,nguoi_dung_id)
    WHERE ma_phan_he=N'CTSV' AND hieu_luc_den IS NULL AND la_grant_chuan=1;
CREATE INDEX IX_nkpq_created ON dbo.nhat_ky_phan_quyen(created_at DESC,id DESC);
CREATE INDEX IX_nkpq_target ON dbo.nhat_ky_phan_quyen(target_type,target_id,created_at DESC);
CREATE INDEX IX_RLKhoaDot_Authz_DaiDien ON dbo.RLKhoaDot(DaiDienKhoaID,DotID DESC)
    INCLUDE(KhoaID) WHERE DaiDienKhoaID IS NOT NULL;
CREATE INDEX IX_RLLopDot_Authz_GVCN ON dbo.RLLopDot(GVCNID,KhoaDotID DESC)
    INCLUDE(LopID,LopTruongID) WHERE GVCNID IS NOT NULL;
CREATE INDEX IX_RLLopDot_Authz_LopTruong ON dbo.RLLopDot(LopTruongID,KhoaDotID DESC)
    INCLUDE(LopID,GVCNID) WHERE LopTruongID IS NOT NULL;
CREATE INDEX IX_RLDot_Authz_TrangThai ON dbo.RLDot(TrangThai,ID DESC);
GO
CREATE TRIGGER dbo.TR_pqnd_authz_guard ON dbo.phan_quyen_nguoi_dung AFTER INSERT,UPDATE AS
BEGIN
    SET NOCOUNT ON;
    IF EXISTS (SELECT 1 FROM inserted i JOIN deleted d ON d.id=i.id
      WHERE i.la_grant_chuan<>d.la_grant_chuan OR (d.la_grant_chuan=1 AND
        (i.nguoi_dung_id<>d.nguoi_dung_id OR i.vai_tro_id<>d.vai_tro_id OR
         CONVERT(varbinary(256),i.ma_phan_he)<>CONVERT(varbinary(256),d.ma_phan_he))))
        THROW 56060,N'Canonical marker and grant identity are immutable.',1;
    IF EXISTS (SELECT 1 FROM inserted i JOIN dbo.vai_tro r ON r.id=i.vai_tro_id
      WHERE i.la_grant_chuan=0 AND r.ma IN (N'admin_ctsv',N'pho_hieu_truong',N'pho_truong_phong',N'cv_ctsv'))
        THROW 56061,N'Canonical direct roles require an explicit canonical grant.',1;
    IF EXISTS (SELECT 1 FROM inserted i JOIN dbo.vai_tro r ON r.id=i.vai_tro_id WHERE i.la_grant_chuan=1 AND
      (r.cach_gan IS NULL OR r.cach_gan<>N'GAN_TRUC_TIEP' OR r.pham_vi_mac_dinh IS NULL OR r.pham_vi_mac_dinh<>N'TOAN_TRUONG' OR
       NOT ((r.ma=N'admin_ctsv' AND i.ma_phan_he=N'CTSV') OR
         (r.ma IN (N'pho_hieu_truong',N'pho_truong_phong',N'cv_ctsv') AND i.ma_phan_he IN (N'MGHP',N'HOC_BONG',N'SHCN',N'DRL')))))
        THROW 56062,N'Invalid canonical role/module.',1;
    IF EXISTS (SELECT 1 FROM inserted i JOIN dbo.vai_tro r ON r.id=i.vai_tro_id
      WHERE i.la_grant_chuan=1 AND r.ma<>N'admin_ctsv' AND NOT EXISTS
        (SELECT 1 FROM dbo.can_bo c WHERE c.nguoi_dung_id=i.nguoi_dung_id))
        THROW 56063,N'Business direct role requires staff identity.',1;
    IF EXISTS (SELECT 1 FROM inserted i JOIN dbo.phan_quyen_nguoi_dung p
      ON p.nguoi_dung_id=i.nguoi_dung_id AND p.ma_phan_he=i.ma_phan_he AND p.id<>i.id
      WHERE i.la_grant_chuan=1 AND p.la_grant_chuan=1
        AND (i.hieu_luc_den IS NULL OR i.hieu_luc_tu<i.hieu_luc_den)
        AND (p.hieu_luc_den IS NULL OR p.hieu_luc_tu<p.hieu_luc_den)
        AND (i.hieu_luc_den IS NULL OR p.hieu_luc_tu<i.hieu_luc_den)
        AND (p.hieu_luc_den IS NULL OR i.hieu_luc_tu<p.hieu_luc_den))
        THROW 56064,N'Canonical grant intervals overlap.',1;
END;
GO
CREATE TRIGGER dbo.TR_vai_tro_authz_guard ON dbo.vai_tro AFTER INSERT,UPDATE,DELETE AS
BEGIN
    SET NOCOUNT ON;
    -- Freeze canonical identity/assignment/scope, and metadata relied on by ceilings.
    IF EXISTS (SELECT 1 FROM deleted d LEFT JOIN inserted i ON i.id=d.id
      WHERE (d.ma IN (N'admin_ctsv',N'pho_hieu_truong',N'pho_truong_phong',N'cv_ctsv',N'khoa',N'gvcn',N'lop_truong',N'sinh_vien')
        OR d.la_vai_tro_bao_ve=1 OR EXISTS (SELECT 1 FROM dbo.vai_tro_tran_quyen c WHERE c.vai_tro_id=d.id))
        AND (i.id IS NULL OR EXISTS (SELECT CONVERT(varbinary(256),i.ma),i.cach_gan,i.pham_vi_mac_dinh,i.la_vai_tro_bao_ve
          EXCEPT SELECT CONVERT(varbinary(256),d.ma),d.cach_gan,d.pham_vi_mac_dinh,d.la_vai_tro_bao_ve)))
        THROW 56065,N'Role catalogue identity/assignment/scope is immutable.',1;
    IF EXISTS (SELECT 1 FROM inserted i WHERE i.la_vai_tro_bao_ve=1 AND i.ma<>N'admin_ctsv') OR
       EXISTS (SELECT 1 FROM inserted i JOIN dbo.phan_quyen_nguoi_dung g ON g.vai_tro_id=i.id
         WHERE i.ma IN (N'admin_ctsv',N'pho_hieu_truong',N'pho_truong_phong',N'cv_ctsv') AND g.la_grant_chuan=0)
        THROW 56065,N'Invalid role protection or legacy canonical-role adoption.',1;
END;
GO
CREATE TRIGGER dbo.TR_quyen_authz_guard ON dbo.quyen AFTER INSERT,UPDATE,DELETE AS
BEGIN
    SET NOCOUNT ON;
    IF EXISTS (SELECT 1 FROM deleted d LEFT JOIN inserted i ON i.id=d.id WHERE i.id IS NULL OR EXISTS
      (SELECT CONVERT(varbinary(200),i.ma),i.ma_phan_he,i.chi_doc,i.la_quyen_bao_ve
       EXCEPT SELECT CONVERT(varbinary(200),d.ma),d.ma_phan_he,d.chi_doc,d.la_quyen_bao_ve)) OR
       EXISTS (SELECT 1 FROM inserted WHERE la_quyen_bao_ve=1 AND ma<>N'ctsv.roles.manage')
        THROW 56065,N'Permission catalogue identity/namespace/read-only/protection is immutable.',1;
END;
GO
CREATE TRIGGER dbo.TR_vttq_authz_guard ON dbo.vai_tro_tran_quyen AFTER INSERT,UPDATE,DELETE AS
BEGIN
    SET NOCOUNT ON;
    -- Ceiling rows are static migration-owned data, including defaultDenied and mandatory.
    IF EXISTS (SELECT vai_tro_id,quyen_id,ma_phan_he_ap_dung,pham_vi_yeu_cau,la_bat_buoc,mac_dinh_chan FROM deleted
      EXCEPT SELECT vai_tro_id,quyen_id,ma_phan_he_ap_dung,pham_vi_yeu_cau,la_bat_buoc,mac_dinh_chan FROM inserted)
        THROW 56066,N'Ceiling catalogue metadata is immutable.',1;
    IF EXISTS (SELECT 1 FROM inserted i JOIN dbo.vai_tro r ON r.id=i.vai_tro_id JOIN dbo.quyen p ON p.id=i.quyen_id
      WHERE r.cach_gan IS NULL OR r.pham_vi_mac_dinh IS NULL OR r.pham_vi_mac_dinh<>i.pham_vi_yeu_cau
        OR (i.mac_dinh_chan=1 AND r.cach_gan<>N'GAN_TRUC_TIEP')
        OR (i.la_bat_buoc=1 AND NOT (r.ma=N'admin_ctsv' AND p.ma=N'ctsv.roles.manage'
          AND i.ma_phan_he_ap_dung=N'CTSV' AND i.pham_vi_yeu_cau=N'TOAN_TRUONG'))
        OR (r.ma=N'admin_ctsv' AND i.ma_phan_he_ap_dung<>N'CTSV')
        OR (r.ma<>N'admin_ctsv' AND i.ma_phan_he_ap_dung=N'CTSV'))
        THROW 56067,N'Invalid ceiling scope, module, mandatory or defaultDenied.',1;
END;
GO
CREATE TRIGGER dbo.TR_vtq_mandatory_guard ON dbo.vai_tro_quyen AFTER UPDATE,DELETE AS
BEGIN
    SET NOCOUNT ON;
    IF EXISTS (SELECT 1 FROM deleted d JOIN dbo.vai_tro_tran_quyen c
      ON c.vai_tro_id=d.vai_tro_id AND c.quyen_id=d.quyen_id AND c.ma_phan_he_ap_dung=d.ma_phan_he_ap_dung
      WHERE c.la_bat_buoc=1 AND NOT EXISTS (SELECT 1 FROM inserted i WHERE i.vai_tro_id=d.vai_tro_id
        AND i.quyen_id=d.quyen_id AND i.ma_phan_he_ap_dung=d.ma_phan_he_ap_dung AND i.pham_vi_yeu_cau=d.pham_vi_yeu_cau))
        THROW 56068,N'Mandatory template cannot be removed.',1;
END;
GO
CREATE TRIGGER dbo.TR_pqndtc_authz_guard ON dbo.phan_quyen_nguoi_dung_tu_choi AFTER INSERT,UPDATE AS
BEGIN
    SET NOCOUNT ON;
    IF EXISTS (SELECT 1 FROM inserted i JOIN dbo.phan_quyen_nguoi_dung g ON g.id=i.grant_id JOIN dbo.quyen p ON p.id=i.quyen_id
      WHERE g.la_grant_chuan<>1 OR p.la_quyen_bao_ve=1 OR NOT EXISTS
        (SELECT 1 FROM dbo.vai_tro_tran_quyen c WHERE c.vai_tro_id=g.vai_tro_id AND c.quyen_id=i.quyen_id AND c.ma_phan_he_ap_dung=g.ma_phan_he))
        THROW 56069,N'DENY requires exact canonical ceiling and an unprotected permission.',1;
END;
GO
CREATE TRIGGER dbo.TR_authz_meta_preserve ON dbo.authz_catalog_meta AFTER DELETE AS
BEGIN
    SET NOCOUNT ON;
    IF EXISTS (SELECT 1 FROM deleted) THROW 56070,N'Catalogue coordination row cannot be deleted.',1;
END;
GO
CREATE TRIGGER dbo.TR_nkpq_append_only ON dbo.nhat_ky_phan_quyen AFTER UPDATE,DELETE AS
BEGIN
    SET NOCOUNT ON;
    IF EXISTS (SELECT 1 FROM deleted) THROW 56071,N'Authorization audit is append-only.',1;
END;
GO

-- SHCN-P0-01: four new Phase 1 tables. Owner applies explicitly through Flyway.
-- Existing SHCN tables are refactored separately in V70/V71; no dbo DDL or seed data.
SET XACT_ABORT ON;
SET NOCOUNT ON;

-- Required session options for filtered indexes, including writes through child triggers.
SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
SET ANSI_PADDING ON;
SET ANSI_WARNINGS ON;
SET ARITHABORT ON;
SET CONCAT_NULL_YIELDS_NULL ON;
SET NUMERIC_ROUNDABORT OFF;

IF OBJECT_ID(N'shcn.shcn_danh_sach_phan_cong_khoa', N'U') IS NULL
    OR OBJECT_ID(N'shcn.shcn_phan_cong_gvcn_khoa', N'U') IS NULL
    OR OBJECT_ID(N'shcn.shcn_dot_sinh_hoat', N'U') IS NULL
    OR OBJECT_ID(N'shcn.shcn_doi_tuong_ap_dung', N'U') IS NULL
    THROW 52000, 'SHCN Phase 1 requires the faculty assignment, round and audience tables.', 1;

CREATE TABLE shcn.shcn_danh_sach_phan_cong_tong_hop (
    id bigint IDENTITY(1,1) NOT NULL,
    nam_hoc nvarchar(20) NOT NULL,
    ma_hoc_ky varchar(32) NULL,
    phien_ban int NOT NULL,
    ma_danh_sach_truoc bigint NULL,
    trang_thai varchar(40) NOT NULL,
    ma_nguoi_tong_hop varchar(128) NOT NULL,
    ma_nguoi_xac_nhan varchar(128) NULL,
    ngay_xac_nhan datetimeoffset(7) NULL,
    ly_do_tra_lai nvarchar(max) NULL,
    ma_ho_so_tai_lieu varchar(128) NULL,
    ngay_co_hieu_luc datetimeoffset(7) NULL,
    ghi_chu nvarchar(max) NULL,
    ngay_tao datetimeoffset(7) NOT NULL,
    ngay_cap_nhat datetimeoffset(7) NOT NULL,
    phien_ban_ghi rowversion NOT NULL,
    CONSTRAINT pk_shcn_pc_tong_hop PRIMARY KEY CLUSTERED(id),
    CONSTRAINT uq_shcn_pc_tong_hop_phien_ban UNIQUE(nam_hoc, phien_ban),
    CONSTRAINT fk_shcn_pc_tong_hop_truoc FOREIGN KEY(ma_danh_sach_truoc)
        REFERENCES shcn.shcn_danh_sach_phan_cong_tong_hop(id)
        ON DELETE NO ACTION ON UPDATE NO ACTION,
    CONSTRAINT ck_shcn_pc_tong_hop_phien_ban CHECK(phien_ban >= 1),
    CONSTRAINT ck_shcn_pc_tong_hop_truoc CHECK(
        ma_danh_sach_truoc IS NULL OR ma_danh_sach_truoc < id),
    CONSTRAINT ck_shcn_pc_tong_hop_trang_thai CHECK(trang_thai IN (
        'NHAP', 'CHO_PHO_PHONG_XAC_NHAN', 'BI_TRA_LAI',
        'CHO_BGH_KY', 'CO_HIEU_LUC', 'DA_THAY_THE')),
    CONSTRAINT ck_shcn_pc_tong_hop_tra_lai CHECK(
        trang_thai <> 'BI_TRA_LAI' OR (
            ma_nguoi_xac_nhan IS NOT NULL AND ngay_xac_nhan IS NOT NULL
            AND ly_do_tra_lai IS NOT NULL)),
    CONSTRAINT ck_shcn_pc_tong_hop_xac_nhan CHECK(
        trang_thai NOT IN ('CHO_BGH_KY', 'CO_HIEU_LUC', 'DA_THAY_THE') OR (
            ma_nguoi_xac_nhan IS NOT NULL AND ngay_xac_nhan IS NOT NULL)),
    CONSTRAINT ck_shcn_pc_tong_hop_hieu_luc CHECK(
        trang_thai NOT IN ('CO_HIEU_LUC', 'DA_THAY_THE') OR (
            ma_ho_so_tai_lieu IS NOT NULL AND ngay_co_hieu_luc IS NOT NULL))
);

CREATE UNIQUE NONCLUSTERED INDEX uq_shcn_pc_tong_hop_nhap
    ON shcn.shcn_danh_sach_phan_cong_tong_hop(nam_hoc)
    WHERE trang_thai = 'NHAP';

CREATE UNIQUE NONCLUSTERED INDEX uq_shcn_pc_tong_hop_hieu_luc
    ON shcn.shcn_danh_sach_phan_cong_tong_hop(nam_hoc)
    WHERE trang_thai = 'CO_HIEU_LUC';

CREATE TABLE shcn.shcn_tong_hop_nguon_khoa (
    id bigint IDENTITY(1,1) NOT NULL,
    ma_danh_sach_tong_hop bigint NOT NULL,
    ma_danh_sach_khoa bigint NOT NULL,
    ma_khoa varchar(32) NOT NULL,
    CONSTRAINT pk_shcn_tong_hop_nguon_khoa PRIMARY KEY CLUSTERED(id),
    CONSTRAINT uq_shcn_tong_hop_nguon_khoa_khoa UNIQUE(ma_danh_sach_tong_hop, ma_khoa),
    CONSTRAINT uq_shcn_tong_hop_nguon_khoa_danh_sach UNIQUE(ma_danh_sach_tong_hop, ma_danh_sach_khoa),
    CONSTRAINT fk_shcn_tong_hop_nguon_khoa_tong_hop FOREIGN KEY(ma_danh_sach_tong_hop)
        REFERENCES shcn.shcn_danh_sach_phan_cong_tong_hop(id)
        ON DELETE NO ACTION ON UPDATE NO ACTION,
    CONSTRAINT fk_shcn_tong_hop_nguon_khoa_danh_sach FOREIGN KEY(ma_danh_sach_khoa)
        REFERENCES shcn.shcn_danh_sach_phan_cong_khoa(id)
        ON DELETE NO ACTION ON UPDATE NO ACTION
);

CREATE TABLE shcn.shcn_lich_hop_lop (
    id bigint IDENTITY(1,1) NOT NULL,
    ma_dot bigint NOT NULL,
    ma_phan_cong_khoa bigint NOT NULL,
    ma_doi_tuong_ap_dung bigint NOT NULL,
    ma_lop varchar(32) NOT NULL,
    ma_giao_vien varchar(32) NOT NULL,
    ma_khoa varchar(32) NOT NULL,
    hinh_thuc varchar(16) NOT NULL,
    ngay_hop date NULL,
    tiet_dau smallint NULL,
    tiet_cuoi smallint NULL,
    ma_phong varchar(32) NULL,
    trang_thai_xep_lich varchar(40) NOT NULL,
    ma_yeu_cau_xep_lich varchar(128) NULL,
    ma_dat_phong varchar(128) NULL,
    loi_xep_lich nvarchar(max) NULL,
    ngay_tao datetimeoffset(7) NOT NULL,
    ngay_cap_nhat datetimeoffset(7) NOT NULL,
    phien_ban_ghi rowversion NOT NULL,
    CONSTRAINT pk_shcn_lich_hop_lop PRIMARY KEY CLUSTERED(id),
    CONSTRAINT uq_shcn_lich_hop_dot_lop UNIQUE(ma_dot, ma_lop),
    CONSTRAINT fk_shcn_lich_hop_dot FOREIGN KEY(ma_dot)
        REFERENCES shcn.shcn_dot_sinh_hoat(id)
        ON DELETE NO ACTION ON UPDATE NO ACTION,
    CONSTRAINT fk_shcn_lich_hop_phan_cong_khoa FOREIGN KEY(ma_phan_cong_khoa)
        REFERENCES shcn.shcn_phan_cong_gvcn_khoa(id)
        ON DELETE NO ACTION ON UPDATE NO ACTION,
    CONSTRAINT fk_shcn_lich_hop_doi_tuong FOREIGN KEY(ma_doi_tuong_ap_dung)
        REFERENCES shcn.shcn_doi_tuong_ap_dung(id)
        ON DELETE NO ACTION ON UPDATE NO ACTION,
    -- Explicit NULL checks prevent SQL UNKNOWN from admitting a half-filled period range.
    CONSTRAINT ck_shcn_lich_hop_tiet CHECK(
        (tiet_dau IS NULL AND tiet_cuoi IS NULL) OR (
            tiet_dau IS NOT NULL AND tiet_cuoi IS NOT NULL
            AND tiet_dau >= 1 AND tiet_cuoi >= tiet_dau)),
    CONSTRAINT ck_shcn_lich_hop_hinh_thuc CHECK(hinh_thuc IN ('OFFLINE', 'ONLINE')),
    CONSTRAINT ck_shcn_lich_hop_trang_thai CHECK(trang_thai_xep_lich IN (
        'CHUA_XEP_LICH', 'DANG_XEP_LICH', 'LOI_XEP_LICH', 'DA_XEP_LICH')),
    CONSTRAINT ck_shcn_lich_hop_da_xep CHECK(
        trang_thai_xep_lich <> 'DA_XEP_LICH' OR (
            ngay_hop IS NOT NULL AND tiet_dau IS NOT NULL AND tiet_cuoi IS NOT NULL)),
    CONSTRAINT ck_shcn_lich_hop_online CHECK(
        hinh_thuc <> 'ONLINE' OR (ma_phong IS NULL AND ma_dat_phong IS NULL)),
    CONSTRAINT ck_shcn_lich_hop_offline CHECK(
        NOT (hinh_thuc = 'OFFLINE' AND trang_thai_xep_lich = 'DA_XEP_LICH')
        OR ma_phong IS NOT NULL)
);

CREATE NONCLUSTERED INDEX ix_shcn_lich_hop_dot_khoa
    ON shcn.shcn_lich_hop_lop(ma_dot, ma_khoa);

CREATE NONCLUSTERED INDEX ix_shcn_lich_hop_dot_gv
    ON shcn.shcn_lich_hop_lop(ma_dot, ma_giao_vien);

CREATE NONCLUSTERED INDEX ix_shcn_lich_hop_phong_ngay_tiet
    ON shcn.shcn_lich_hop_lop(ma_phong, ngay_hop, tiet_dau, tiet_cuoi);

CREATE UNIQUE NONCLUSTERED INDEX uq_shcn_lich_hop_dat_phong
    ON shcn.shcn_lich_hop_lop(ma_dat_phong)
    WHERE ma_dat_phong IS NOT NULL;

CREATE TABLE shcn.shcn_lop_hoc_phan (
    id bigint IDENTITY(1,1) NOT NULL,
    ma_lop_hoc_phan varchar(128) NOT NULL,
    ma_hoc_ky varchar(32) NOT NULL,
    ten_lop_hoc_phan nvarchar(300) NULL,
    ma_giao_vien varchar(32) NULL,
    ngay_cap_nhat datetimeoffset(7) NOT NULL,
    CONSTRAINT pk_shcn_lop_hoc_phan PRIMARY KEY CLUSTERED(id),
    CONSTRAINT uq_shcn_lop_hoc_phan_ma UNIQUE(ma_lop_hoc_phan)
);

CREATE NONCLUSTERED INDEX ix_shcn_lop_hoc_phan_ky_gv
    ON shcn.shcn_lop_hoc_phan(ma_hoc_ky, ma_giao_vien);
GO

CREATE TRIGGER shcn.tr_shcn_pc_tong_hop_bao_ve
ON shcn.shcn_danh_sach_phan_cong_tong_hop AFTER UPDATE, DELETE AS
BEGIN
    SET NOCOUNT ON;

    IF EXISTS (
        SELECT 1 FROM deleted d LEFT JOIN inserted i ON i.id = d.id
        WHERE i.id IS NULL AND d.trang_thai <> 'NHAP'
    )
        THROW 52001, 'SHCN non-draft aggregate assignments cannot be deleted.', 1;

    -- EXCEPT is NULL-safe; binary conversion also detects case/trailing-space changes.
    IF EXISTS (
        SELECT 1 FROM deleted d JOIN inserted i ON i.id = d.id
        WHERE EXISTS (
            SELECT CONVERT(varbinary(max), i.nam_hoc), i.phien_ban,
                   i.ma_danh_sach_truoc, CONVERT(varbinary(max), i.ma_nguoi_tong_hop), i.ngay_tao
            EXCEPT
            SELECT CONVERT(varbinary(max), d.nam_hoc), d.phien_ban,
                   d.ma_danh_sach_truoc, CONVERT(varbinary(max), d.ma_nguoi_tong_hop), d.ngay_tao
        )
    )
        THROW 52002, 'SHCN aggregate assignment identity and provenance are immutable.', 1;

    -- Submission pins the semester, notes and document; approval/signing metadata may advance.
    IF EXISTS (
        SELECT 1 FROM deleted d JOIN inserted i ON i.id = d.id
        WHERE d.trang_thai <> 'NHAP' AND (
            i.trang_thai = 'NHAP' OR EXISTS (
                SELECT CONVERT(varbinary(max), i.ma_hoc_ky), CONVERT(varbinary(max), i.ghi_chu),
                       CONVERT(varbinary(max), i.ma_ho_so_tai_lieu)
                EXCEPT
                SELECT CONVERT(varbinary(max), d.ma_hoc_ky), CONVERT(varbinary(max), d.ghi_chu),
                       CONVERT(varbinary(max), d.ma_ho_so_tai_lieu)
            )
        )
    )
        THROW 52003, 'SHCN submitted aggregate assignment content cannot be edited or reopened.', 1;
END;
GO

CREATE TRIGGER shcn.tr_shcn_tong_hop_nguon_khoa_bao_ve
ON shcn.shcn_tong_hop_nguon_khoa AFTER INSERT, UPDATE, DELETE AS
BEGIN
    SET NOCOUNT ON;

    -- Lock and check both parents when an UPDATE moves a row between aggregates.
    IF EXISTS (
        SELECT 1 FROM shcn.shcn_danh_sach_phan_cong_tong_hop r WITH (UPDLOCK, HOLDLOCK)
        JOIN (
            SELECT ma_danh_sach_tong_hop FROM inserted
            UNION
            SELECT ma_danh_sach_tong_hop FROM deleted
        ) x ON x.ma_danh_sach_tong_hop = r.id
        WHERE r.trang_thai <> 'NHAP'
    )
        THROW 52004, 'SHCN aggregate faculty sources are writable only while the parent is draft.', 1;

    -- Every child mutation consumes the aggregate rowversion, including bulk SQL/JPA writes.
    UPDATE r SET ngay_cap_nhat = TODATETIMEOFFSET(SYSUTCDATETIME(), '+00:00')
    FROM shcn.shcn_danh_sach_phan_cong_tong_hop r
    JOIN (
        SELECT ma_danh_sach_tong_hop FROM inserted
        UNION
        SELECT ma_danh_sach_tong_hop FROM deleted
    ) x ON x.ma_danh_sach_tong_hop = r.id;
END;
GO

CREATE TRIGGER shcn.tr_shcn_lich_hop_lop_bao_ve
ON shcn.shcn_lich_hop_lop AFTER INSERT, UPDATE, DELETE AS
BEGIN
    SET NOCOUNT ON;

    -- Check old and new rounds so a closed schedule cannot be moved to an editable round.
    IF EXISTS (
        SELECT 1 FROM shcn.shcn_dot_sinh_hoat r WITH (UPDLOCK, HOLDLOCK)
        JOIN (
            SELECT ma_dot FROM inserted
            UNION
            SELECT ma_dot FROM deleted
        ) x ON x.ma_dot = r.id
        WHERE r.trang_thai NOT IN ('NHAP', 'BI_TRA_LAI')
    )
        THROW 52005, 'SHCN class schedules are writable only while the round is draft or returned.', 1;
END;
GO

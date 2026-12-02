-- MGHP backpay suggestions/confirmation only. No mutation of published results or payment records.
CREATE TABLE dbo.mghp_truy_linh_xac_nhan (
 id bigint IDENTITY(1,1) NOT NULL CONSTRAINT pk_mghp_tl_xn PRIMARY KEY,
 dot_xet_id bigint NOT NULL,
 sinh_vien_id bigint NOT NULL,
 ghi_chu nvarchar(2000) NULL,
 lan_sua_doi int NOT NULL,
 nguon_hash char(64) NOT NULL,
 lua_chon_hash char(64) NOT NULL,
 nguon_json nvarchar(max) NOT NULL,
 nguoi_xac_nhan_id bigint NOT NULL,
 thoi_diem_xac_nhan datetimeoffset(7) NOT NULL,
 phien_ban_ky_thuat rowversion NOT NULL,
 CONSTRAINT uq_mghp_tl_round_student UNIQUE(dot_xet_id,sinh_vien_id),
 CONSTRAINT uq_mghp_tl_xn_student UNIQUE(id,sinh_vien_id),
 CONSTRAINT fk_mghp_tl_round FOREIGN KEY(dot_xet_id) REFERENCES dbo.mghp_dot_xet(id),
 CONSTRAINT fk_mghp_tl_student FOREIGN KEY(sinh_vien_id) REFERENCES dbo.sinh_vien(id),
 CONSTRAINT fk_mghp_tl_actor FOREIGN KEY(nguoi_xac_nhan_id) REFERENCES dbo.nguoi_dung(id),
 CONSTRAINT ck_mghp_tl_revision CHECK(lan_sua_doi>0),
 CONSTRAINT ck_mghp_tl_source_json CHECK(ISJSON(nguon_json)=1)
);
CREATE TABLE dbo.mghp_truy_linh_ky (
 id bigint IDENTITY(1,1) NOT NULL CONSTRAINT pk_mghp_tl_ky PRIMARY KEY,
 xac_nhan_id bigint NOT NULL,
 sinh_vien_id bigint NOT NULL,
 hoc_ky_id bigint NOT NULL,
 hoc_phi_nguon_id bigint NOT NULL,
 hoc_phi_da_nop decimal(28,10) NOT NULL,
 ty_le_mghp decimal(12,9) NOT NULL,
 nguon_hash char(64) NOT NULL,
 du_lieu_json nvarchar(max) NOT NULL,
 CONSTRAINT uq_mghp_tl_student_period UNIQUE(sinh_vien_id,hoc_ky_id),
 CONSTRAINT fk_mghp_tl_ky_xn FOREIGN KEY(xac_nhan_id,sinh_vien_id) REFERENCES dbo.mghp_truy_linh_xac_nhan(id,sinh_vien_id),
 CONSTRAINT fk_mghp_tl_ky_semester FOREIGN KEY(hoc_ky_id) REFERENCES dbo.hoc_ky(id),
 CONSTRAINT fk_mghp_tl_ky_fee FOREIGN KEY(hoc_phi_nguon_id) REFERENCES dbo.hoc_phi_sinh_vien_ky(id),
 CONSTRAINT ck_mghp_tl_paid CHECK(hoc_phi_da_nop>0 AND ty_le_mghp=0),
 CONSTRAINT ck_mghp_tl_period_json CHECK(ISJSON(du_lieu_json)=1)
);
CREATE INDEX ix_mghp_tl_period_parent ON dbo.mghp_truy_linh_ky(xac_nhan_id);
CREATE TABLE dbo.mghp_truy_linh_lan_xuat (
 id bigint IDENTITY(1,1) NOT NULL CONSTRAINT pk_mghp_tl_export PRIMARY KEY,
 ma_lan_xuat nvarchar(64) NOT NULL CONSTRAINT uq_mghp_tl_export_code UNIQUE,
 ma_thao_tac uniqueidentifier NOT NULL CONSTRAINT uq_mghp_tl_export_operation UNIQUE,
 dot_xet_id bigint NOT NULL,
 nguoi_xuat_id bigint NOT NULL,
 thoi_diem_xuat datetimeoffset(7) NOT NULL,
 yeu_cau_hash char(64) NOT NULL,
 du_lieu_hash char(64) NOT NULL,
 du_lieu_json nvarchar(max) NOT NULL,
 CONSTRAINT fk_mghp_tl_export_round FOREIGN KEY(dot_xet_id) REFERENCES dbo.mghp_dot_xet(id),
 CONSTRAINT fk_mghp_tl_export_actor FOREIGN KEY(nguoi_xuat_id) REFERENCES dbo.nguoi_dung(id),
 CONSTRAINT ck_mghp_tl_export_json CHECK(ISJSON(du_lieu_json)=1)
);
CREATE INDEX ix_mghp_tl_export_round ON dbo.mghp_truy_linh_lan_xuat(dot_xet_id,id DESC);
GO
CREATE TRIGGER dbo.tr_mghp_tl_export_immutable ON dbo.mghp_truy_linh_lan_xuat AFTER UPDATE,DELETE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM deleted) THROW 51265,N'Backpay export snapshots are immutable.',1;
END;

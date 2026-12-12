-- NCTDT-01/02: HB-owned catalogue and current membership, no Foundation source updates.
SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
SET XACT_ABORT ON;
CREATE TABLE dbo.hb_nhom_ctdt (
 id bigint IDENTITY PRIMARY KEY,
 ten nvarchar(256) NOT NULL,
 khoa_hoc_id bigint NOT NULL REFERENCES dbo.khoa_hoc(id),
 nganh_quoc_gia_id bigint NOT NULL REFERENCES dbo.nganh_quoc_gia(id),
 phien_thanh_vien int NOT NULL CONSTRAINT df_hb_group_membership DEFAULT(1),
 da_xoa bit NOT NULL CONSTRAINT df_hb_group_deleted DEFAULT(0),
 khoa_thanh_vien_luc datetimeoffset(7) NULL,
 nguoi_tao_id bigint NOT NULL REFERENCES dbo.nguoi_dung(id),
 tao_luc datetimeoffset(7) NOT NULL,
 sua_luc datetimeoffset(7) NOT NULL,
 request_id uniqueidentifier NOT NULL,
 request_hash varchar(43) COLLATE Latin1_General_100_BIN2 NOT NULL,
 phien_ban_ky_thuat rowversion NOT NULL,
 CONSTRAINT uq_hb_group_receipt UNIQUE(nguoi_tao_id,request_id),
 CONSTRAINT ck_hb_group_values CHECK(phien_thanh_vien>0 AND LEN(TRIM(ten))>0 AND DATALENGTH(request_hash)=43
  AND request_hash NOT LIKE '%[^A-Za-z0-9_-]%' AND DATEPART(TZOFFSET,tao_luc)=0 AND DATEPART(TZOFFSET,sua_luc)=0
  AND(khoa_thanh_vien_luc IS NULL OR DATEPART(TZOFFSET,khoa_thanh_vien_luc)=0))
);
CREATE INDEX ix_hb_group_filter ON dbo.hb_nhom_ctdt(khoa_hoc_id,nganh_quoc_gia_id,da_xoa,id);
CREATE TABLE dbo.hb_nhom_ctdt_thanh_vien (
 chuong_trinh_dao_tao_id bigint NOT NULL CONSTRAINT pk_hb_group_member PRIMARY KEY REFERENCES dbo.chuong_trinh_dao_tao(id),
 nhom_ctdt_id bigint NOT NULL REFERENCES dbo.hb_nhom_ctdt(id)
);
CREATE INDEX ix_hb_group_members ON dbo.hb_nhom_ctdt_thanh_vien(nhom_ctdt_id,chuong_trinh_dao_tao_id);
-- Existing owner-loaded roots are preserved, unassigned. Never infer a new group or transfer money.
ALTER TABLE dbo.kkht_nhom_quy ADD nhom_ctdt_id bigint NULL REFERENCES dbo.hb_nhom_ctdt(id);
GO
ALTER TABLE dbo.kkht_nhom_quy DROP CONSTRAINT UQ_hb_quy_nhom_ky;
ALTER TABLE dbo.kkht_nhom_quy ALTER COLUMN nganh_noi_bo_id bigint NULL;
CREATE UNIQUE INDEX uq_hb_fund_configured_group ON dbo.kkht_nhom_quy(hoc_ky_id,nhom_ctdt_id) WHERE nhom_ctdt_id IS NOT NULL;
CREATE UNIQUE INDEX uq_hb_fund_unassigned_source ON dbo.kkht_nhom_quy(hoc_ky_id,khoa_hoc_id,nganh_noi_bo_id) WHERE nhom_ctdt_id IS NULL AND nganh_noi_bo_id IS NOT NULL;
ALTER TABLE dbo.kkht_nhom_quy WITH CHECK ADD CONSTRAINT ck_hb_fund_group_domain CHECK(
 (nhom_ctdt_id IS NULL AND nganh_noi_bo_id IS NOT NULL) OR(nhom_ctdt_id IS NOT NULL AND nganh_noi_bo_id IS NULL));
GO
CREATE TRIGGER dbo.tr_hb_group_configuration ON dbo.hb_nhom_ctdt AFTER INSERT,UPDATE,DELETE AS
BEGIN
 SET NOCOUNT ON;
 IF APPLOCK_MODE('public',N'hocbong:configured-groups:1','Transaction')<>'Exclusive' THROW 51987,'GROUP_FENCE_REQUIRED',1;
 IF EXISTS(SELECT 1 FROM deleted d LEFT JOIN inserted i ON i.id=d.id WHERE i.id IS NULL) THROW 51987,'GROUP_SOFT_DELETE_REQUIRED',1;
 IF EXISTS(SELECT 1 FROM inserted i JOIN deleted d ON d.id=i.id WHERE
  EXISTS(SELECT i.ten,i.khoa_hoc_id,i.nganh_quoc_gia_id,i.nguoi_tao_id,i.tao_luc,i.request_id,i.request_hash
    EXCEPT SELECT d.ten,d.khoa_hoc_id,d.nganh_quoc_gia_id,d.nguoi_tao_id,d.tao_luc,d.request_id,d.request_hash)
  OR d.da_xoa=1 OR (d.khoa_thanh_vien_luc IS NOT NULL AND
    (i.da_xoa<>d.da_xoa OR i.phien_thanh_vien<>d.phien_thanh_vien OR i.khoa_thanh_vien_luc IS NULL))
  OR i.phien_thanh_vien<d.phien_thanh_vien OR CONVERT(bigint,i.phien_thanh_vien)>CONVERT(bigint,d.phien_thanh_vien)+1
  OR(i.da_xoa<>d.da_xoa AND CONVERT(bigint,i.phien_thanh_vien)<>CONVERT(bigint,d.phien_thanh_vien)+1))
  THROW 51987,'GROUP_CONFIGURATION_IMMUTABLE_OR_LOCKED',1;
END;
GO
CREATE TRIGGER dbo.tr_hb_group_members ON dbo.hb_nhom_ctdt_thanh_vien AFTER INSERT,UPDATE,DELETE AS
BEGIN
 SET NOCOUNT ON;
 IF APPLOCK_MODE('public',N'hocbong:configured-groups:1','Transaction')<>'Exclusive' THROW 51987,'GROUP_FENCE_REQUIRED',1;
 IF EXISTS(SELECT 1 FROM deleted m JOIN dbo.hb_nhom_ctdt g WITH(UPDLOCK,HOLDLOCK) ON g.id=m.nhom_ctdt_id WHERE g.khoa_thanh_vien_luc IS NOT NULL)
  OR EXISTS(SELECT 1 FROM inserted m JOIN dbo.hb_nhom_ctdt g WITH(UPDLOCK,HOLDLOCK) ON g.id=m.nhom_ctdt_id WHERE g.khoa_thanh_vien_luc IS NOT NULL OR g.da_xoa=1)
  THROW 51987,'GROUP_MEMBERSHIP_LOCKED',1;
 IF EXISTS(SELECT 1 FROM inserted m JOIN dbo.hb_nhom_ctdt g ON g.id=m.nhom_ctdt_id
  JOIN dbo.khoa_hoc k ON k.id=g.khoa_hoc_id LEFT JOIN dbo.chuong_trinh_dao_tao c ON c.id=m.chuong_trinh_dao_tao_id
  LEFT JOIN dbo.nganh_quoc_gia n ON n.id=g.nganh_quoc_gia_id LEFT JOIN dbo.don_vi d ON d.id=n.don_vi_id
  LEFT JOIN dbo.hoc_ky h ON h.id=c.hoc_ky_bat_dau_id WHERE c.id IS NULL OR c.dang_hien_dien_nguon<>1 OR k.dang_hien_dien_nguon<>1
   OR c.nganh_quoc_gia_id IS NULL OR c.nganh_quoc_gia_id<>g.nganh_quoc_gia_id OR n.dang_hien_dien_nguon<>1 OR d.id IS NULL OR d.dang_hien_dien_nguon<>1
   OR k.nam_tuyen_sinh_nguon IS NULL OR LEN(TRIM(k.nam_tuyen_sinh_nguon))<>4 OR TRY_CONVERT(int,k.nam_tuyen_sinh_nguon) IS NULL OR TRY_CONVERT(int,k.nam_tuyen_sinh_nguon) NOT BETWEEN 1000 AND 9999
   OR c.bat_dau_nguon IS NULL OR LEN(TRIM(c.bat_dau_nguon))<>4 OR TRY_CONVERT(int,c.bat_dau_nguon) IS NULL OR TRY_CONVERT(int,c.bat_dau_nguon) NOT BETWEEN 1000 AND 9999
   OR TRY_CONVERT(int,k.nam_tuyen_sinh_nguon)<>TRY_CONVERT(int,c.bat_dau_nguon)
   OR h.id IS NULL OR h.dang_hien_dien_nguon<>1 OR h.ma IS NULL OR DATALENGTH(h.ma)<>8 OR h.ma COLLATE Latin1_General_100_BIN2 NOT LIKE '[0-9][0-9][12][012]'
   OR RIGHT(h.ma,2) NOT IN('10','20','21') OR TRY_CONVERT(int,LEFT(h.ma,2))<>TRY_CONVERT(int,c.bat_dau_nguon)%100)
  THROW 51987,'GROUP_SOURCE_INVALID',1;
END;

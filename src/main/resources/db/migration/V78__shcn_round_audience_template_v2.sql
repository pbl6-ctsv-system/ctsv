-- SHCN-CV-03. V71 in the task document is occupied; V1-V77 remain immutable.
-- FILE ONLY: owner must reconcile legacy rounds explicitly on an authorized test DB first.
SET XACT_ABORT ON;
SET NOCOUNT ON;
SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
SET ANSI_PADDING ON;
SET ANSI_WARNINGS ON;
SET ARITHABORT ON;
SET CONCAT_NULL_YIELDS_NULL ON;
SET NUMERIC_ROUNDABORT OFF;
-- No silent deletion or guessed assignment for historical rounds.
IF EXISTS(SELECT 1 FROM shcn.shcn_dot_sinh_hoat)
 THROW 51700, 'SHCN_LEGACY_ROUNDS_REQUIRE_RECONCILIATION: preserve existing rounds and decide assignment mapping before upgrading.', 1;
DROP TRIGGER shcn.tr_shcn_doi_tuong_bao_ve;
DROP TRIGGER shcn.tr_shcn_mau_bao_ve;
DROP TRIGGER shcn.tr_shcn_muc_bao_ve;
DROP TRIGGER shcn.tr_shcn_dot_bao_ve;
ALTER TABLE shcn.shcn_dot_sinh_hoat DROP CONSTRAINT ck_shcn_dot_ngay,ck_shcn_dot_tiet_json,ck_shcn_dot_lich_json,ck_shcn_dot_state,ck_shcn_dot_pc_state,ck_shcn_dot_lich_state,ck_shcn_dot_pc_version,ck_shcn_dot_lich_version;
ALTER TABLE shcn.shcn_dot_sinh_hoat DROP COLUMN khung_ngay_bat_dau,khung_ngay_ket_thuc,khung_tiet_cho_phep,han_chot_dang_ky_lich,ma_ho_so_duyet_dot,phien_ban_phan_cong_ap_dung,trang_thai_phan_cong,ma_ho_so_tai_lieu_phan_cong,trang_thai_lich_tong_hop,phien_ban_lich_tong_hop,lich_tong_hop_da_trinh,ma_ho_so_trinh_lich,ma_nguoi_cong_bo_lich,ngay_cong_bo_lich;
ALTER TABLE shcn.shcn_dot_sinh_hoat ADD ma_danh_sach_phan_cong_tong_hop bigint NOT NULL,
 tiet_uu_tien_dau smallint NOT NULL CONSTRAINT df_shcn_dot_tiet_dau DEFAULT 11,
 tiet_uu_tien_cuoi smallint NOT NULL CONSTRAINT df_shcn_dot_tiet_cuoi DEFAULT 12,
 ma_thong_bao_phat_hanh bigint NULL;
ALTER TABLE shcn.shcn_doi_tuong_ap_dung DROP CONSTRAINT ck_shcn_doi_tuong_loai,ck_shcn_doi_tuong_hinh_thuc,ck_shcn_doi_tuong_ngay,ck_shcn_doi_tuong_tiet;
ALTER TABLE shcn.shcn_doi_tuong_ap_dung DROP COLUMN khung_ngay_bat_dau,khung_ngay_ket_thuc,hinh_thuc_cho_phep,khung_tiet_cho_phep;
ALTER TABLE shcn.shcn_doi_tuong_ap_dung ADD hinh_thuc varchar(16) NOT NULL,tu_ngay date NOT NULL,den_ngay date NOT NULL;
UPDATE shcn.shcn_mau_bien_ban SET trang_thai='NHAP' WHERE trang_thai='HOP_LE';
ALTER TABLE shcn.shcn_mau_bien_ban DROP CONSTRAINT ck_shcn_mau_state;
ALTER TABLE shcn.shcn_mau_bien_ban ADD CONSTRAINT ck_shcn_mau_state CHECK(trang_thai IN('NHAP','DA_KHOA'));
GO
ALTER TABLE shcn.shcn_dot_sinh_hoat ADD
 CONSTRAINT fk_shcn_dot_pc_tong_hop FOREIGN KEY(ma_danh_sach_phan_cong_tong_hop) REFERENCES shcn.shcn_danh_sach_phan_cong_tong_hop(id),
 CONSTRAINT ck_shcn_dot_ten CHECK(LEN(LTRIM(RTRIM(ten_dot)))>0),
 CONSTRAINT ck_shcn_dot_tiet_uu_tien CHECK(tiet_uu_tien_dau>=1 AND tiet_uu_tien_cuoi>=tiet_uu_tien_dau AND tiet_uu_tien_cuoi<=16),
 CONSTRAINT ck_shcn_dot_state CHECK(trang_thai IN('NHAP','CHO_PHO_PHONG_DUYET_KY','BI_TRA_LAI','DA_DUYET_KY','DA_PHAT_HANH','DA_HUY')),
 CONSTRAINT ck_shcn_dot_phat_hanh CHECK(trang_thai<>'DA_PHAT_HANH' OR (ma_nguoi_phat_hanh IS NOT NULL AND ngay_phat_hanh IS NOT NULL)),
 CONSTRAINT ck_shcn_dot_huy CHECK(trang_thai<>'DA_HUY' OR (ma_nguoi_huy IS NOT NULL AND ngay_huy IS NOT NULL AND ly_do_huy IS NOT NULL AND LEN(LTRIM(RTRIM(ly_do_huy)))>0));
CREATE UNIQUE INDEX uq_shcn_dot_hoc_ky_dang_mo ON shcn.shcn_dot_sinh_hoat(ma_hoc_ky) WHERE trang_thai IN('NHAP','BI_TRA_LAI');
ALTER TABLE shcn.shcn_doi_tuong_ap_dung ADD
 CONSTRAINT ck_shcn_doi_tuong_loai CHECK(loai_doi_tuong IN('KHOA_HOC','LOP')),
 CONSTRAINT ck_shcn_doi_tuong_hinh_thuc CHECK(hinh_thuc IN('OFFLINE','ONLINE')),
 CONSTRAINT ck_shcn_doi_tuong_ngay CHECK(den_ngay>=tu_ngay);
GO
CREATE TRIGGER shcn.tr_shcn_dot_bao_ve ON shcn.shcn_dot_sinh_hoat AFTER UPDATE,DELETE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM deleted d LEFT JOIN inserted i ON i.id=d.id WHERE i.id IS NULL AND d.trang_thai<>'NHAP') THROW 51704,'SHCN only draft rounds can be deleted.',1;
 IF EXISTS(SELECT 1 FROM deleted d JOIN inserted i ON i.id=d.id WHERE EXISTS(
  SELECT CONVERT(varbinary(max),i.ma_nguoi_tao),i.ngay_tao,i.ma_danh_sach_phan_cong_tong_hop,CONVERT(varbinary(max),i.ma_hoc_ky)
  EXCEPT SELECT CONVERT(varbinary(max),d.ma_nguoi_tao),d.ngay_tao,d.ma_danh_sach_phan_cong_tong_hop,CONVERT(varbinary(max),d.ma_hoc_ky))) THROW 51701,'SHCN round provenance and pinned assignment are immutable.',1;
 IF EXISTS(SELECT 1 FROM deleted d JOIN inserted i ON i.id=d.id WHERE d.trang_thai NOT IN('NHAP','BI_TRA_LAI') AND EXISTS(
  SELECT CONVERT(varbinary(max),i.ten_dot),i.tiet_uu_tien_dau,i.tiet_uu_tien_cuoi
  EXCEPT SELECT CONVERT(varbinary(max),d.ten_dot),d.tiet_uu_tien_dau,d.tiet_uu_tien_cuoi)) THROW 51702,'SHCN round configuration is closed.',1;
END;
GO
CREATE TRIGGER shcn.tr_shcn_doi_tuong_bao_ve ON shcn.shcn_doi_tuong_ap_dung AFTER INSERT,UPDATE,DELETE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM shcn.shcn_dot_sinh_hoat d WITH(UPDLOCK,HOLDLOCK) JOIN(SELECT ma_dot FROM inserted UNION SELECT ma_dot FROM deleted) x ON x.ma_dot=d.id WHERE d.trang_thai NOT IN('NHAP','BI_TRA_LAI')) THROW 51901,'SHCN audience configuration is closed.',1;
END;
GO
CREATE TRIGGER shcn.tr_shcn_mau_bao_ve ON shcn.shcn_mau_bien_ban AFTER INSERT,UPDATE,DELETE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM deleted d JOIN inserted i ON i.id=d.id WHERE i.ma_dot<>d.ma_dot OR i.ngay_tao<>d.ngay_tao)
  THROW 51801,'Template provenance is immutable.',1;
 IF EXISTS(SELECT 1 FROM deleted WHERE trang_thai='DA_KHOA')
  THROW 51802,'Template is locked.',1;
 IF EXISTS(SELECT 1 FROM (SELECT ma_dot FROM inserted UNION SELECT ma_dot FROM deleted) x JOIN shcn.shcn_dot_sinh_hoat d WITH(HOLDLOCK) ON d.id=x.ma_dot
  WHERE d.trang_thai NOT IN('NHAP','BI_TRA_LAI'))
  THROW 51803,'Round configuration is closed.',1;
END;
GO
CREATE TRIGGER shcn.tr_shcn_muc_bao_ve ON shcn.shcn_muc_bien_ban AFTER INSERT,UPDATE,DELETE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM deleted d LEFT JOIN inserted i ON i.id=d.id WHERE d.la_muc_he_thong=1 AND i.id IS NULL AND NOT EXISTS(SELECT 1 FROM shcn.shcn_mau_bien_ban m JOIN shcn.shcn_dot_sinh_hoat r ON r.id=m.ma_dot WHERE m.id=d.ma_mau AND r.trang_thai='NHAP' AND TRY_CONVERT(bigint,SESSION_CONTEXT(N'shcn_deleting_draft_round_id'))=r.id))
  THROW 51804,'System sections cannot be deleted.',1;
 IF EXISTS(SELECT 1 FROM deleted d JOIN inserted i ON i.id=d.id WHERE i.ma_mau<>d.ma_mau OR i.ma_muc COLLATE Latin1_General_100_BIN2<>d.ma_muc COLLATE Latin1_General_100_BIN2 OR i.ngay_tao<>d.ngay_tao)
  THROW 51805,'Section provenance is immutable.',1;
 IF EXISTS(SELECT 1 FROM deleted d JOIN inserted i ON i.id=d.id WHERE d.la_muc_he_thong=1 AND EXISTS(
  SELECT CONVERT(varbinary(max),i.tieu_de),i.loai_muc,i.la_muc_he_thong,i.bat_buoc,CONVERT(varbinary(max),i.cau_hinh_truong)
  EXCEPT SELECT CONVERT(varbinary(max),d.tieu_de),d.loai_muc,d.la_muc_he_thong,d.bat_buoc,CONVERT(varbinary(max),d.cau_hinh_truong)))
  THROW 51806,'System section configuration is immutable.',1;
 IF EXISTS(SELECT 1 FROM (SELECT ma_mau FROM inserted UNION SELECT ma_mau FROM deleted) x
  JOIN shcn.shcn_mau_bien_ban m WITH(HOLDLOCK) ON m.id=x.ma_mau JOIN shcn.shcn_dot_sinh_hoat d WITH(HOLDLOCK) ON d.id=m.ma_dot
  WHERE m.trang_thai='DA_KHOA' OR d.trang_thai NOT IN('NHAP','BI_TRA_LAI'))
  THROW 51807,'Template or round is closed.',1;
END;
GO

-- SHCN-TK-01. Owner reserved V71; V70 belongs to the Phase 1 RBAC catalogue.
-- No automatic cleanup/backfill, and no dbo DDL (including the retired V33 signing index).
SET XACT_ABORT ON;
SET NOCOUNT ON;
SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
SET ANSI_PADDING ON;
SET ANSI_WARNINGS ON;
SET ARITHABORT ON;
SET CONCAT_NULL_YIELDS_NULL ON;
SET NUMERIC_ROUNDABORT OFF;

IF OBJECT_ID(N'shcn.shcn_danh_sach_phan_cong_khoa',N'U') IS NULL
    OR OBJECT_ID(N'shcn.shcn_phan_cong_gvcn_khoa',N'U') IS NULL
    OR OBJECT_ID(N'shcn.shcn_danh_sach_phan_cong_tong_hop',N'U') IS NULL
    OR OBJECT_ID(N'shcn.shcn_tong_hop_nguon_khoa',N'U') IS NULL
    THROW 52020,N'SHCN V71 requires the V14/V68 tables. Apply prerequisites separately.',1;

IF EXISTS (SELECT 1 FROM shcn.shcn_danh_sach_phan_cong_khoa
    WHERE trang_thai NOT IN ('NHAP','DA_GUI_CHUYEN_VIEN','DA_THAY_THE')
       OR (trang_thai='NHAP' AND ngay_gui_chuyen_vien IS NOT NULL)
       OR (trang_thai IN ('DA_GUI_CHUYEN_VIEN','DA_THAY_THE') AND ngay_gui_chuyen_vien IS NULL))
    THROW 52020,N'SHCN V71 stopped: legacy states/submission dates require owner-reviewed backup and cleanup. No data is changed automatically.',1;

IF EXISTS (SELECT 1 FROM shcn.shcn_danh_sach_phan_cong_khoa
    WHERE trang_thai IN ('NHAP','DA_GUI_CHUYEN_VIEN')
    GROUP BY ma_khoa,nam_hoc,trang_thai HAVING COUNT_BIG(*)>1)
    THROW 52021,N'SHCN V71 stopped: duplicate drafts or current faculty assignments require owner review.',1;

IF OBJECT_ID(N'shcn.shcn_lien_ket_van_ban_khoa',N'U') IS NOT NULL
    AND EXISTS (SELECT 1 FROM shcn.shcn_lien_ket_van_ban_khoa)
    THROW 52020,N'SHCN V71 stopped: archive/review legacy faculty document links before retiring their table. No automatic deletion.',1;

DROP TABLE IF EXISTS shcn.shcn_lien_ket_van_ban_khoa;
DROP TRIGGER IF EXISTS shcn.tr_shcn_danh_sach_khoa_bao_ve;

ALTER TABLE shcn.shcn_danh_sach_phan_cong_khoa
    DROP CONSTRAINT ck_shcn_danh_sach_khoa_trang_thai;
ALTER TABLE shcn.shcn_danh_sach_phan_cong_khoa
    DROP COLUMN ma_ho_so_tai_lieu,ly_do_huy;

-- Same-faculty inheritance is checked by the scoped service; ERD uses single-column FKs.
ALTER TABLE shcn.shcn_danh_sach_phan_cong_khoa DROP CONSTRAINT fk_shcn_danh_sach_khoa_truoc;
ALTER TABLE shcn.shcn_danh_sach_phan_cong_khoa WITH CHECK ADD
    CONSTRAINT fk_shcn_danh_sach_khoa_truoc FOREIGN KEY(ma_danh_sach_truoc)
        REFERENCES shcn.shcn_danh_sach_phan_cong_khoa(id) ON DELETE NO ACTION ON UPDATE NO ACTION,
    CONSTRAINT ck_shcn_danh_sach_khoa_trang_thai CHECK(trang_thai IN ('NHAP','DA_GUI_CHUYEN_VIEN','DA_THAY_THE')),
    CONSTRAINT ck_shcn_danh_sach_khoa_ngay_gui CHECK(
        (trang_thai='NHAP' AND ngay_gui_chuyen_vien IS NULL)
        OR (trang_thai IN ('DA_GUI_CHUYEN_VIEN','DA_THAY_THE') AND ngay_gui_chuyen_vien IS NOT NULL));

CREATE UNIQUE NONCLUSTERED INDEX uq_shcn_danh_sach_khoa_nhap
    ON shcn.shcn_danh_sach_phan_cong_khoa(ma_khoa,nam_hoc) WHERE trang_thai='NHAP';
CREATE UNIQUE NONCLUSTERED INDEX uq_shcn_danh_sach_khoa_hieu_luc
    ON shcn.shcn_danh_sach_phan_cong_khoa(ma_khoa,nam_hoc) WHERE trang_thai='DA_GUI_CHUYEN_VIEN';
GO

CREATE TRIGGER shcn.tr_shcn_danh_sach_khoa_bao_ve
ON shcn.shcn_danh_sach_phan_cong_khoa AFTER UPDATE,DELETE AS
BEGIN
    SET NOCOUNT ON;
    IF EXISTS (SELECT 1 FROM deleted d LEFT JOIN inserted i ON i.id=d.id
               WHERE i.id IS NULL AND d.trang_thai<>'NHAP')
        THROW 51201,'SHCN closed assignment content cannot be deleted.',1;

    IF EXISTS (SELECT 1 FROM deleted d JOIN inserted i ON i.id=d.id WHERE EXISTS (
        SELECT CONVERT(varbinary(max),i.ma_khoa),CONVERT(varbinary(max),i.nam_hoc),i.phien_ban,
               i.ma_danh_sach_truoc,CONVERT(varbinary(max),i.ma_nguoi_lap),i.ngay_tao
        EXCEPT
        SELECT CONVERT(varbinary(max),d.ma_khoa),CONVERT(varbinary(max),d.nam_hoc),d.phien_ban,
               d.ma_danh_sach_truoc,CONVERT(varbinary(max),d.ma_nguoi_lap),d.ngay_tao))
        THROW 51202,'SHCN assignment identity and provenance are immutable.',1;

    IF EXISTS (SELECT 1 FROM deleted d JOIN inserted i ON i.id=d.id
        WHERE (d.trang_thai='NHAP' AND i.trang_thai NOT IN ('NHAP','DA_GUI_CHUYEN_VIEN'))
           OR (d.trang_thai='DA_GUI_CHUYEN_VIEN' AND i.trang_thai NOT IN ('DA_GUI_CHUYEN_VIEN','DA_THAY_THE'))
           OR (d.trang_thai='DA_THAY_THE' AND i.trang_thai<>'DA_THAY_THE'))
        THROW 51203,'SHCN closed assignment cannot be edited or reopened.',1;

    IF EXISTS (SELECT 1 FROM deleted d JOIN inserted i ON i.id=d.id
        WHERE d.trang_thai='NHAP' AND i.trang_thai='DA_GUI_CHUYEN_VIEN'
          AND (i.hieu_luc_tu<>i.ngay_gui_chuyen_vien OR i.hieu_luc_den IS NOT NULL))
        THROW 51203,'SHCN submission must start its effective interval at the submission instant.',1;

    IF EXISTS (SELECT 1 FROM deleted d JOIN inserted i ON i.id=d.id
        WHERE d.trang_thai<>'NHAP' AND (EXISTS (
            SELECT i.hieu_luc_tu,i.ngay_gui_chuyen_vien,CONVERT(varbinary(max),i.ly_do_dieu_chinh)
            EXCEPT
            SELECT d.hieu_luc_tu,d.ngay_gui_chuyen_vien,CONVERT(varbinary(max),d.ly_do_dieu_chinh))
          OR (i.trang_thai=d.trang_thai AND EXISTS (SELECT i.hieu_luc_den EXCEPT SELECT d.hieu_luc_den))
          OR (d.trang_thai='DA_GUI_CHUYEN_VIEN' AND i.trang_thai='DA_THAY_THE' AND i.hieu_luc_den IS NULL)))
        THROW 51203,'SHCN closed assignment content cannot be edited or reopened.',1;
END;
GO

ALTER TRIGGER shcn.tr_shcn_phan_cong_khoa_bao_ve
ON shcn.shcn_phan_cong_gvcn_khoa AFTER INSERT,UPDATE,DELETE AS
BEGIN
    SET NOCOUNT ON;
    IF EXISTS (SELECT 1 FROM deleted d JOIN inserted i ON i.id=d.id
        WHERE d.ma_danh_sach_khoa<>i.ma_danh_sach_khoa
           OR CONVERT(varbinary(max),d.ma_lop)<>CONVERT(varbinary(max),i.ma_lop))
        THROW 51204,'SHCN assignment line identity cannot be moved.',1;
    IF EXISTS (SELECT 1 FROM shcn.shcn_danh_sach_phan_cong_khoa r WITH(UPDLOCK,HOLDLOCK)
        JOIN (SELECT ma_danh_sach_khoa FROM inserted UNION SELECT ma_danh_sach_khoa FROM deleted) x
          ON x.ma_danh_sach_khoa=r.id WHERE r.trang_thai<>'NHAP')
        THROW 51205,'SHCN assignment lines are writable only while draft.',1;
    UPDATE r SET ngay_cap_nhat=TODATETIMEOFFSET(SYSUTCDATETIME(),'+00:00')
    FROM shcn.shcn_danh_sach_phan_cong_khoa r
    JOIN (SELECT ma_danh_sach_khoa FROM inserted UNION SELECT ma_danh_sach_khoa FROM deleted) x
      ON x.ma_danh_sach_khoa=r.id;
END;
GO

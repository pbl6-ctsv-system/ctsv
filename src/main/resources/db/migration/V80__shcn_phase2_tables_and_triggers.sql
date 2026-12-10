-- SHCN-P2-01. No seed, RBAC, dbo DDL or changes to V1-V79.
SET XACT_ABORT ON;
SET NOCOUNT ON;
SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
SET ANSI_PADDING ON;
SET ANSI_WARNINGS ON;
SET ARITHABORT ON;
SET CONCAT_NULL_YIELDS_NULL ON;
SET NUMERIC_ROUNDABORT OFF;

IF OBJECT_ID(N'shcn.shcn_dot_sinh_hoat', N'U') IS NULL
 OR OBJECT_ID(N'shcn.shcn_mau_bien_ban', N'U') IS NULL
 OR OBJECT_ID(N'shcn.shcn_lich_hop_lop', N'U') IS NULL
    THROW 52100, 'SHCN Phase 1 round, template and schedule tables are required.', 1;
-- Preserve historical data rather than silently erasing cancellation provenance.
IF EXISTS(SELECT 1 FROM shcn.shcn_dot_sinh_hoat
          WHERE trang_thai='DA_HUY' OR ma_nguoi_huy IS NOT NULL
             OR ngay_huy IS NOT NULL OR ly_do_huy IS NOT NULL)
    THROW 52100, 'SHCN cancellation history requires explicit reconciliation before V80.', 1;

ALTER TABLE shcn.shcn_mau_bien_ban ADD cau_hinh_hanh_chinh nvarchar(max) NULL
    CONSTRAINT ck_shcn_mau_hanh_chinh CHECK(cau_hinh_hanh_chinh IS NULL OR ISJSON(cau_hinh_hanh_chinh)=1);
ALTER TABLE shcn.shcn_dot_sinh_hoat DROP CONSTRAINT ck_shcn_dot_huy, ck_shcn_dot_state;
ALTER TABLE shcn.shcn_dot_sinh_hoat DROP COLUMN ma_nguoi_huy, ngay_huy, ly_do_huy;
ALTER TABLE shcn.shcn_dot_sinh_hoat ADD CONSTRAINT ck_shcn_dot_state
    CHECK(trang_thai IN('NHAP','CHO_PHO_PHONG_DUYET_KY','BI_TRA_LAI','DA_DUYET_KY','DA_PHAT_HANH'));

CREATE TABLE shcn.shcn_thong_bao_dot (
    id bigint IDENTITY(1,1) NOT NULL,
    ma_dot bigint NOT NULL,
    phien_ban int NOT NULL,
    trang_thai varchar(40) NOT NULL,
    ma_ho_so_tai_lieu varchar(128) NULL,
    ma_nguoi_tao varchar(128) NOT NULL,
    ngay_trinh_ky datetimeoffset(7) NULL,
    ma_nguoi_duyet_ky varchar(128) NULL,
    ngay_duyet_ky datetimeoffset(7) NULL,
    ly_do_tra_lai nvarchar(max) NULL,
    ngay_tao datetimeoffset(7) NOT NULL,
    ngay_cap_nhat datetimeoffset(7) NOT NULL,
    phien_ban_ghi rowversion NOT NULL,
    CONSTRAINT pk_shcn_thong_bao_dot PRIMARY KEY CLUSTERED(id),
    CONSTRAINT fk_shcn_tb_dot FOREIGN KEY(ma_dot) REFERENCES shcn.shcn_dot_sinh_hoat(id) ON DELETE NO ACTION ON UPDATE NO ACTION,
    CONSTRAINT uq_shcn_tb_dot_phien_ban UNIQUE(ma_dot,phien_ban),
    CONSTRAINT ck_shcn_tb_dot_phien_ban CHECK(phien_ban>=1),
    CONSTRAINT ck_shcn_tb_dot_state CHECK(trang_thai IN('NHAP','CHO_PHO_PHONG_DUYET_KY','BI_TRA_LAI','DA_DUYET_KY','DA_THAY_THE')),
    CONSTRAINT ck_shcn_tb_dot_tai_lieu CHECK(trang_thai='NHAP' OR ma_ho_so_tai_lieu IS NOT NULL),
    CONSTRAINT ck_shcn_tb_dot_trinh CHECK(trang_thai<>'CHO_PHO_PHONG_DUYET_KY' OR ngay_trinh_ky IS NOT NULL),
    CONSTRAINT ck_shcn_tb_dot_tra_lai CHECK(trang_thai<>'BI_TRA_LAI' OR
        (ma_nguoi_duyet_ky IS NOT NULL AND ngay_duyet_ky IS NOT NULL AND ly_do_tra_lai IS NOT NULL AND LEN(LTRIM(RTRIM(ly_do_tra_lai)))>0)),
    CONSTRAINT ck_shcn_tb_dot_duyet CHECK(trang_thai<>'DA_DUYET_KY' OR (ma_nguoi_duyet_ky IS NOT NULL AND ngay_duyet_ky IS NOT NULL))
);
CREATE UNIQUE INDEX uq_shcn_tb_dot_nhap ON shcn.shcn_thong_bao_dot(ma_dot) WHERE trang_thai='NHAP';
CREATE UNIQUE INDEX uq_shcn_tb_dot_cho_ky ON shcn.shcn_thong_bao_dot(ma_dot) WHERE trang_thai='CHO_PHO_PHONG_DUYET_KY';
CREATE UNIQUE INDEX uq_shcn_tb_dot_da_duyet ON shcn.shcn_thong_bao_dot(ma_dot) WHERE trang_thai='DA_DUYET_KY';

CREATE TABLE shcn.shcn_bien_ban_lop (
    id bigint IDENTITY(1,1) NOT NULL,
    ma_dot bigint NOT NULL,
    ma_khoa varchar(32) NOT NULL,
    ma_lich_hop bigint NOT NULL,
    ma_mau bigint NOT NULL,
    tong_so_sv int NULL,
    so_sv_co_mat int NULL,
    so_sv_vang_mat int NULL,
    noi_dung nvarchar(max) NOT NULL,
    thong_tin_chot nvarchar(max) NOT NULL,
    ma_sinh_vien_lop_truong varchar(32) NULL,
    ma_giao_vien_ky varchar(32) NULL,
    trang_thai varchar(40) NOT NULL,
    ma_ho_so_tai_lieu varchar(128) NULL,
    ngay_tao datetimeoffset(7) NOT NULL,
    ngay_cap_nhat datetimeoffset(7) NOT NULL,
    phien_ban_ghi rowversion NOT NULL,
    CONSTRAINT pk_shcn_bien_ban_lop PRIMARY KEY CLUSTERED(id),
    CONSTRAINT fk_shcn_bb_dot FOREIGN KEY(ma_dot) REFERENCES shcn.shcn_dot_sinh_hoat(id) ON DELETE NO ACTION ON UPDATE NO ACTION,
    CONSTRAINT fk_shcn_bb_lich FOREIGN KEY(ma_lich_hop) REFERENCES shcn.shcn_lich_hop_lop(id) ON DELETE NO ACTION ON UPDATE NO ACTION,
    CONSTRAINT fk_shcn_bb_mau FOREIGN KEY(ma_mau) REFERENCES shcn.shcn_mau_bien_ban(id) ON DELETE NO ACTION ON UPDATE NO ACTION,
    CONSTRAINT uq_shcn_bb_lich UNIQUE(ma_lich_hop),
    CONSTRAINT ck_shcn_bb_json CHECK(ISJSON(noi_dung)=1 AND ISJSON(thong_tin_chot)=1),
    CONSTRAINT ck_shcn_bb_state CHECK(trang_thai IN('DANG_SOAN','CHO_LOP_TRUONG_KY','CHO_GVCN_KY','HOAN_TAT')),
    -- Explicit NOT NULL avoids SQL CHECK's UNKNOWN allowing partial attendance.
    CONSTRAINT ck_shcn_bb_diem_danh CHECK(
        (tong_so_sv IS NULL AND so_sv_co_mat IS NULL AND so_sv_vang_mat IS NULL) OR
        (tong_so_sv IS NOT NULL AND so_sv_co_mat IS NOT NULL AND so_sv_vang_mat IS NOT NULL
         AND tong_so_sv>=0 AND so_sv_co_mat>=0 AND so_sv_vang_mat>=0
         AND CONVERT(bigint,so_sv_co_mat)+so_sv_vang_mat=tong_so_sv)),
    CONSTRAINT ck_shcn_bb_trinh CHECK(trang_thai='DANG_SOAN' OR
        (tong_so_sv IS NOT NULL AND so_sv_co_mat IS NOT NULL AND so_sv_vang_mat IS NOT NULL
         AND ma_ho_so_tai_lieu IS NOT NULL AND ma_sinh_vien_lop_truong IS NOT NULL)),
    CONSTRAINT ck_shcn_bb_hoan_tat CHECK(trang_thai<>'HOAN_TAT' OR ma_giao_vien_ky IS NOT NULL)
);
CREATE INDEX ix_shcn_bb_dot_khoa_state ON shcn.shcn_bien_ban_lop(ma_dot,ma_khoa,trang_thai);

CREATE TABLE shcn.shcn_bao_cao_khoa (
    id bigint IDENTITY(1,1) NOT NULL,
    ma_dot bigint NOT NULL,
    ma_khoa varchar(32) NOT NULL,
    ma_thu_ky_khoa varchar(32) NOT NULL,
    ma_truong_khoa varchar(32) NULL,
    muc_i_tong_hop nvarchar(max) NOT NULL,
    muc_ii_noi_dung nvarchar(max) NOT NULL,
    trang_thai varchar(40) NOT NULL,
    ma_ho_so_tai_lieu varchar(128) NULL,
    ngay_gui_ctsv datetimeoffset(7) NULL,
    ngay_tao datetimeoffset(7) NOT NULL,
    ngay_cap_nhat datetimeoffset(7) NOT NULL,
    phien_ban_ghi rowversion NOT NULL,
    CONSTRAINT pk_shcn_bao_cao_khoa PRIMARY KEY CLUSTERED(id),
    CONSTRAINT fk_shcn_bc_dot FOREIGN KEY(ma_dot) REFERENCES shcn.shcn_dot_sinh_hoat(id) ON DELETE NO ACTION ON UPDATE NO ACTION,
    CONSTRAINT uq_shcn_bc_dot_khoa UNIQUE(ma_dot,ma_khoa),
    CONSTRAINT ck_shcn_bc_json CHECK(ISJSON(muc_i_tong_hop)=1 AND ISJSON(muc_ii_noi_dung)=1),
    CONSTRAINT ck_shcn_bc_state CHECK(trang_thai IN('DANG_SOAN','CHO_THU_KY_KHOA_KY','CHO_TRUONG_KHOA_KY','HOAN_TAT_DA_GUI_CTSV')),
    CONSTRAINT ck_shcn_bc_tai_lieu CHECK(trang_thai='DANG_SOAN' OR ma_ho_so_tai_lieu IS NOT NULL),
    CONSTRAINT ck_shcn_bc_hoan_tat CHECK(trang_thai<>'HOAN_TAT_DA_GUI_CTSV' OR
        (ma_truong_khoa IS NOT NULL AND ma_ho_so_tai_lieu IS NOT NULL AND ngay_gui_ctsv IS NOT NULL))
);

CREATE TABLE shcn.shcn_kien_nghi (
    id bigint IDENTITY(1,1) NOT NULL,
    ma_dot bigint NOT NULL,
    loai_ban_ghi varchar(40) NOT NULL,
    ma_bien_ban bigint NULL,
    ma_khoa varchar(32) NULL,
    noi_dung nvarchar(max) NOT NULL,
    loai_nguoi_de_xuat varchar(16) NULL,
    duoc_chon_gui_ctsv bit NULL,
    ma_kien_nghi_tong_hop bigint NULL,
    ds_ma_don_vi_lien_quan nvarchar(300) NULL,
    trang_thai_phan_loai varchar(40) NOT NULL,
    ma_nguoi_cap_nhat varchar(128) NOT NULL,
    ngay_tao datetimeoffset(7) NOT NULL,
    ngay_cap_nhat datetimeoffset(7) NOT NULL,
    phien_ban_ghi rowversion NOT NULL,
    CONSTRAINT pk_shcn_kien_nghi PRIMARY KEY CLUSTERED(id),
    CONSTRAINT fk_shcn_kn_dot FOREIGN KEY(ma_dot) REFERENCES shcn.shcn_dot_sinh_hoat(id) ON DELETE NO ACTION ON UPDATE NO ACTION,
    CONSTRAINT fk_shcn_kn_bb FOREIGN KEY(ma_bien_ban) REFERENCES shcn.shcn_bien_ban_lop(id) ON DELETE NO ACTION ON UPDATE NO ACTION,
    CONSTRAINT fk_shcn_kn_tong_hop FOREIGN KEY(ma_kien_nghi_tong_hop) REFERENCES shcn.shcn_kien_nghi(id) ON DELETE NO ACTION ON UPDATE NO ACTION,
    CONSTRAINT ck_shcn_kn_noi_dung CHECK(LEN(LTRIM(RTRIM(noi_dung)))>0),
    CONSTRAINT ck_shcn_kn_don_vi CHECK(ds_ma_don_vi_lien_quan IS NULL OR
        (ISJSON(ds_ma_don_vi_lien_quan)=1 AND LEFT(LTRIM(ds_ma_don_vi_lien_quan),1)='['
         AND ds_ma_don_vi_lien_quan<>'[]' AND JSON_PATH_EXISTS(ds_ma_don_vi_lien_quan,'$[0]')=1)),
    CONSTRAINT ck_shcn_kn_loai CHECK(loai_ban_ghi IN('GOC','TONG_HOP')),
    CONSTRAINT ck_shcn_kn_nguon CHECK(
        (loai_ban_ghi='GOC' AND ma_bien_ban IS NOT NULL AND ma_khoa IS NOT NULL
         AND loai_nguoi_de_xuat IS NOT NULL AND loai_nguoi_de_xuat IN('SINH_VIEN','GVCN') AND duoc_chon_gui_ctsv IS NOT NULL) OR
        (loai_ban_ghi='TONG_HOP' AND ma_bien_ban IS NULL AND ma_khoa IS NULL AND ma_kien_nghi_tong_hop IS NULL
         AND loai_nguoi_de_xuat IS NULL AND duoc_chon_gui_ctsv IS NULL AND trang_thai_phan_loai<>'DA_GOP')),
    CONSTRAINT ck_shcn_kn_phan_loai CHECK(
        (trang_thai_phan_loai='DA_GOP' AND loai_ban_ghi='GOC' AND ma_kien_nghi_tong_hop IS NOT NULL AND ds_ma_don_vi_lien_quan IS NULL) OR
        (trang_thai_phan_loai='DA_GAN_DON_VI' AND ds_ma_don_vi_lien_quan IS NOT NULL AND ma_kien_nghi_tong_hop IS NULL) OR
        (trang_thai_phan_loai='CHUA_PHAN_LOAI' AND ds_ma_don_vi_lien_quan IS NULL AND ma_kien_nghi_tong_hop IS NULL)),
    CONSTRAINT ck_shcn_kn_khong_tu_gop CHECK(ma_kien_nghi_tong_hop IS NULL OR ma_kien_nghi_tong_hop<>id)
);
CREATE INDEX ix_shcn_kn_dot_state ON shcn.shcn_kien_nghi(ma_dot,trang_thai_phan_loai);
CREATE INDEX ix_shcn_kn_dot_khoa_chon ON shcn.shcn_kien_nghi(ma_dot,ma_khoa,duoc_chon_gui_ctsv);
CREATE INDEX ix_shcn_kn_bb ON shcn.shcn_kien_nghi(ma_bien_ban);
CREATE INDEX ix_shcn_kn_tong_hop ON shcn.shcn_kien_nghi(ma_kien_nghi_tong_hop);
GO

ALTER TRIGGER shcn.tr_shcn_dot_bao_ve ON shcn.shcn_dot_sinh_hoat AFTER UPDATE,DELETE AS
BEGIN
    SET NOCOUNT ON;
    IF EXISTS(SELECT 1 FROM deleted WHERE trang_thai='DA_PHAT_HANH')
        THROW 51705, 'SHCN published rounds are immutable.', 1;
    IF EXISTS(SELECT 1 FROM deleted d LEFT JOIN inserted i ON i.id=d.id WHERE i.id IS NULL AND d.trang_thai<>'NHAP')
        THROW 51704, 'SHCN only draft rounds can be deleted.', 1;
    IF EXISTS(SELECT 1 FROM deleted d JOIN inserted i ON i.id=d.id WHERE EXISTS(
        SELECT CONVERT(varbinary(max),i.ma_nguoi_tao),i.ngay_tao,i.ma_danh_sach_phan_cong_tong_hop,CONVERT(varbinary(max),i.ma_hoc_ky)
        EXCEPT SELECT CONVERT(varbinary(max),d.ma_nguoi_tao),d.ngay_tao,d.ma_danh_sach_phan_cong_tong_hop,CONVERT(varbinary(max),d.ma_hoc_ky)))
        THROW 51701, 'SHCN round provenance and pinned assignment are immutable.', 1;
    IF EXISTS(SELECT 1 FROM deleted d JOIN inserted i ON i.id=d.id WHERE d.trang_thai NOT IN('NHAP','BI_TRA_LAI') AND EXISTS(
        SELECT CONVERT(varbinary(max),i.ten_dot),i.tiet_uu_tien_dau,i.tiet_uu_tien_cuoi
        EXCEPT SELECT CONVERT(varbinary(max),d.ten_dot),d.tiet_uu_tien_dau,d.tiet_uu_tien_cuoi))
        THROW 51702, 'SHCN round configuration is closed.', 1;
END;
GO

ALTER TRIGGER shcn.tr_shcn_mau_bao_ve ON shcn.shcn_mau_bien_ban AFTER INSERT,UPDATE,DELETE AS
BEGIN
    SET NOCOUNT ON;
    IF EXISTS(SELECT 1 FROM deleted d JOIN inserted i ON i.id=d.id WHERE i.ma_dot<>d.ma_dot OR i.ngay_tao<>d.ngay_tao)
        THROW 51801, 'Template provenance is immutable.', 1;
    IF EXISTS(SELECT 1 FROM deleted WHERE trang_thai='DA_KHOA')
        THROW 51802, 'Template is locked.', 1;
    -- FULL JOIN also protects INSERT/DELETE under a closed round. EXCEPT compares NULLs safely.
    IF EXISTS(SELECT 1 FROM deleted d FULL JOIN inserted i ON i.id=d.id
        JOIN shcn.shcn_dot_sinh_hoat r WITH(UPDLOCK,HOLDLOCK) ON r.id=COALESCE(d.ma_dot,i.ma_dot)
        WHERE r.trang_thai NOT IN('NHAP','BI_TRA_LAI') AND (
            d.id IS NULL OR i.id IS NULL OR r.trang_thai NOT IN('DA_DUYET_KY','DA_PHAT_HANH')
            OR EXISTS(SELECT CONVERT(varbinary(max),i.ten_mau) EXCEPT SELECT CONVERT(varbinary(max),d.ten_mau))
            OR (r.trang_thai='DA_PHAT_HANH' AND (i.trang_thai<>'DA_KHOA' OR EXISTS(
                SELECT CONVERT(varbinary(max),i.cau_hinh_hanh_chinh) EXCEPT SELECT CONVERT(varbinary(max),d.cau_hinh_hanh_chinh))))))
        THROW 51803, 'Round configuration is closed.', 1;
END;
GO

CREATE TRIGGER shcn.tr_shcn_thong_bao_dot_bao_ve ON shcn.shcn_thong_bao_dot AFTER UPDATE,DELETE AS
BEGIN
    SET NOCOUNT ON;
    IF EXISTS(SELECT 1 FROM deleted d LEFT JOIN inserted i ON i.id=d.id WHERE i.id IS NULL AND d.trang_thai<>'NHAP')
        THROW 52101, 'Only draft SHCN notices can be deleted.', 1;
    IF EXISTS(SELECT 1 FROM deleted d JOIN inserted i ON i.id=d.id WHERE EXISTS(
        SELECT i.ma_dot,i.phien_ban,CONVERT(varbinary(max),i.ma_nguoi_tao),i.ngay_tao
        EXCEPT SELECT d.ma_dot,d.phien_ban,CONVERT(varbinary(max),d.ma_nguoi_tao),d.ngay_tao))
        THROW 52102, 'SHCN notice provenance is immutable.', 1;
    IF EXISTS(SELECT 1 FROM deleted WHERE trang_thai IN('BI_TRA_LAI','DA_THAY_THE'))
        THROW 52103, 'Returned or replaced SHCN notices are immutable.', 1;
    IF EXISTS(SELECT 1 FROM deleted d JOIN inserted i ON i.id=d.id
        JOIN shcn.shcn_dot_sinh_hoat r WITH(UPDLOCK,HOLDLOCK) ON r.id=d.ma_dot
        WHERE d.trang_thai='DA_DUYET_KY' AND (i.trang_thai<>'DA_THAY_THE' OR r.trang_thai='DA_PHAT_HANH' OR EXISTS(
            SELECT CONVERT(varbinary(max),i.ma_ho_so_tai_lieu),i.ngay_trinh_ky,CONVERT(varbinary(max),i.ma_nguoi_duyet_ky),i.ngay_duyet_ky,CONVERT(varbinary(max),i.ly_do_tra_lai)
            EXCEPT SELECT CONVERT(varbinary(max),d.ma_ho_so_tai_lieu),d.ngay_trinh_ky,CONVERT(varbinary(max),d.ma_nguoi_duyet_ky),d.ngay_duyet_ky,CONVERT(varbinary(max),d.ly_do_tra_lai))))
        THROW 52104, 'An approved SHCN notice can only be replaced before publication.', 1;
END;
GO

CREATE TRIGGER shcn.tr_shcn_bien_ban_lop_bao_ve ON shcn.shcn_bien_ban_lop AFTER UPDATE,DELETE AS
BEGIN
    SET NOCOUNT ON;
    IF EXISTS(SELECT 1 FROM deleted WHERE trang_thai='HOAN_TAT')
        THROW 52105, 'Completed class minutes are immutable.', 1;
    IF EXISTS(SELECT 1 FROM deleted d LEFT JOIN inserted i ON i.id=d.id WHERE i.id IS NULL AND d.trang_thai<>'DANG_SOAN')
        THROW 52106, 'Only draft class minutes can be deleted.', 1;
    IF EXISTS(SELECT 1 FROM deleted d JOIN inserted i ON i.id=d.id WHERE EXISTS(
        SELECT i.ma_dot,CONVERT(varbinary(max),i.ma_khoa),i.ma_lich_hop,i.ma_mau,i.ngay_tao
        EXCEPT SELECT d.ma_dot,CONVERT(varbinary(max),d.ma_khoa),d.ma_lich_hop,d.ma_mau,d.ngay_tao))
        THROW 52107, 'Class minutes provenance is immutable.', 1;
    IF EXISTS(SELECT 1 FROM deleted d JOIN inserted i ON i.id=d.id WHERE d.trang_thai<>'DANG_SOAN' AND EXISTS(
        SELECT i.tong_so_sv,i.so_sv_co_mat,i.so_sv_vang_mat,CONVERT(varbinary(max),i.noi_dung),CONVERT(varbinary(max),i.thong_tin_chot)
        EXCEPT SELECT d.tong_so_sv,d.so_sv_co_mat,d.so_sv_vang_mat,CONVERT(varbinary(max),d.noi_dung),CONVERT(varbinary(max),d.thong_tin_chot)))
        THROW 52108, 'Submitted class minutes content is immutable.', 1;
END;
GO

CREATE TRIGGER shcn.tr_shcn_bao_cao_khoa_bao_ve ON shcn.shcn_bao_cao_khoa AFTER UPDATE,DELETE AS
BEGIN
    SET NOCOUNT ON;
    IF EXISTS(SELECT 1 FROM deleted WHERE trang_thai='HOAN_TAT_DA_GUI_CTSV')
        THROW 52109, 'Completed faculty reports are immutable.', 1;
    IF EXISTS(SELECT 1 FROM deleted d LEFT JOIN inserted i ON i.id=d.id WHERE i.id IS NULL AND d.trang_thai<>'DANG_SOAN')
        THROW 52110, 'Only draft faculty reports can be deleted.', 1;
    IF EXISTS(SELECT 1 FROM deleted d JOIN inserted i ON i.id=d.id WHERE EXISTS(
        SELECT i.ma_dot,CONVERT(varbinary(max),i.ma_khoa),i.ngay_tao
        EXCEPT SELECT d.ma_dot,CONVERT(varbinary(max),d.ma_khoa),d.ngay_tao))
        THROW 52111, 'Faculty report provenance is immutable.', 1;
    IF EXISTS(SELECT 1 FROM deleted d JOIN inserted i ON i.id=d.id WHERE d.trang_thai<>'DANG_SOAN' AND EXISTS(
        SELECT CONVERT(varbinary(max),i.muc_i_tong_hop),CONVERT(varbinary(max),i.muc_ii_noi_dung)
        EXCEPT SELECT CONVERT(varbinary(max),d.muc_i_tong_hop),CONVERT(varbinary(max),d.muc_ii_noi_dung)))
        THROW 52112, 'Submitted faculty report content is immutable.', 1;
END;
GO

CREATE TRIGGER shcn.tr_shcn_kien_nghi_bao_ve ON shcn.shcn_kien_nghi AFTER INSERT,UPDATE,DELETE AS
BEGIN
    SET NOCOUNT ON;
    IF EXISTS(SELECT 1 FROM deleted d JOIN inserted i ON i.id=d.id WHERE EXISTS(
        SELECT CONVERT(varbinary(max),i.loai_ban_ghi),i.ma_dot,i.ngay_tao
        EXCEPT SELECT CONVERT(varbinary(max),d.loai_ban_ghi),d.ma_dot,d.ngay_tao))
        THROW 52113, 'Recommendation kind, round and creation time are immutable.', 1;
    IF EXISTS(SELECT 1 FROM deleted d LEFT JOIN inserted i ON i.id=d.id
        JOIN shcn.shcn_bien_ban_lop b WITH(UPDLOCK,HOLDLOCK) ON b.id=d.ma_bien_ban
        WHERE d.loai_ban_ghi='GOC' AND b.trang_thai<>'DANG_SOAN' AND (i.id IS NULL OR EXISTS(
            SELECT CONVERT(varbinary(max),i.noi_dung),CONVERT(varbinary(max),i.loai_nguoi_de_xuat),i.ma_bien_ban,CONVERT(varbinary(max),i.ma_khoa),i.ma_dot
            EXCEPT SELECT CONVERT(varbinary(max),d.noi_dung),CONVERT(varbinary(max),d.loai_nguoi_de_xuat),d.ma_bien_ban,CONVERT(varbinary(max),d.ma_khoa),d.ma_dot)))
        THROW 52114, 'Submitted original recommendations cannot be edited or deleted.', 1;
    IF EXISTS(SELECT 1 FROM inserted i LEFT JOIN deleted d ON d.id=i.id
        JOIN shcn.shcn_bien_ban_lop b WITH(UPDLOCK,HOLDLOCK) ON b.id=i.ma_bien_ban
        WHERE i.loai_ban_ghi='GOC' AND (d.id IS NULL OR i.ma_bien_ban<>d.ma_bien_ban) AND b.trang_thai<>'DANG_SOAN')
        THROW 52114, 'Original recommendations can only be added to draft minutes.', 1;
    IF EXISTS(SELECT 1 FROM deleted d JOIN inserted i ON i.id=d.id
        WHERE d.loai_ban_ghi='GOC' AND i.duoc_chon_gui_ctsv<>d.duoc_chon_gui_ctsv
          AND NOT EXISTS(SELECT 1 FROM shcn.shcn_bao_cao_khoa r WITH(UPDLOCK,HOLDLOCK)
                         WHERE r.ma_dot=d.ma_dot AND r.ma_khoa=d.ma_khoa AND r.trang_thai='DANG_SOAN'))
        THROW 52115, 'Select recommendations only while the faculty report is draft.', 1;
    IF EXISTS(SELECT 1 FROM inserted i LEFT JOIN deleted d ON d.id=i.id
        WHERE i.loai_ban_ghi='GOC' AND (
            (d.id IS NULL AND i.trang_thai_phan_loai<>'CHUA_PHAN_LOAI') OR
            (d.id IS NOT NULL AND EXISTS(
                SELECT CONVERT(varbinary(max),i.ds_ma_don_vi_lien_quan),i.ma_kien_nghi_tong_hop,CONVERT(varbinary(max),i.trang_thai_phan_loai)
                EXCEPT SELECT CONVERT(varbinary(max),d.ds_ma_don_vi_lien_quan),d.ma_kien_nghi_tong_hop,CONVERT(varbinary(max),d.trang_thai_phan_loai))))
          AND (i.duoc_chon_gui_ctsv<>1 OR NOT EXISTS(
              SELECT 1 FROM shcn.shcn_bao_cao_khoa r WITH(UPDLOCK,HOLDLOCK)
              WHERE r.ma_dot=i.ma_dot AND r.ma_khoa=i.ma_khoa AND r.trang_thai='HOAN_TAT_DA_GUI_CTSV')))
        THROW 52116, 'Classify selected recommendations only after the faculty report is completed.', 1;
END;
GO

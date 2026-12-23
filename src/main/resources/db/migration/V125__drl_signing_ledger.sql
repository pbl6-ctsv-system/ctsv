-- DRL-112.7: one user command may own an upload and a separate signing call.
-- B5H's adapter identifies the prepared document, not the selected CA provider.
SET ANSI_NULLS ON;
SET ANSI_PADDING ON;
SET ANSI_WARNINGS ON;
SET ARITHABORT ON;
SET CONCAT_NULL_YIELDS_NULL ON;
SET QUOTED_IDENTIFIER ON;
SET NUMERIC_ROUNDABORT OFF;

IF EXISTS (
    SELECT 1 FROM dbo.yeu_cau_ky r
    LEFT JOIN dbo.phien_ban_van_ban p ON p.id = r.phien_ban_van_ban_id
    LEFT JOIN dbo.van_ban v ON v.id = p.van_ban_id
    WHERE r.phien_ban_adapter = N'ctsv-drl-b5h-v1'
      AND (v.ma_phan_he IS NULL OR v.ma_phan_he <> N'DRL')
)
    THROW 51721, 'DRL: signing request is not linked to a DRL document.', 1;

-- Unique index creation also rejects conflicting history without rewriting it.
CREATE UNIQUE INDEX UQ_DRL_YeuCauKy_PhienBan
    ON dbo.yeu_cau_ky(phien_ban_van_ban_id)
    WHERE phien_ban_adapter = N'ctsv-drl-b5h-v1' AND phien_ban_van_ban_id IS NOT NULL;

CREATE UNIQUE INDEX UQ_DRL_YeuCauKy_TaiLieuCA
    ON dbo.yeu_cau_ky(he_thong_cung_cap_id, van_ban_ben_ngoai_id)
    WHERE phien_ban_adapter = N'ctsv-drl-b5h-v1'
      AND he_thong_cung_cap_id IS NOT NULL AND van_ban_ben_ngoai_id IS NOT NULL;

CREATE TABLE dbo.RLLenhKy (
    ID bigint IDENTITY(1,1) NOT NULL CONSTRAINT PK_RLLenhKy PRIMARY KEY,
    YeuCauKyID bigint NOT NULL REFERENCES dbo.yeu_cau_ky(id),
    BuocKyID bigint NOT NULL REFERENCES dbo.buoc_ky(id),
    NguoiDungID bigint NOT NULL REFERENCES dbo.nguoi_dung(id),
    MaChongTrung uniqueidentifier NOT NULL,
    VanTay char(64) NOT NULL,
    TrangThai varchar(24) NOT NULL,
    GiaiDoan varchar(8) NOT NULL,
    PhienBan rowversion NOT NULL,
    BatDau datetimeoffset(7) NOT NULL,
    CapNhat datetimeoffset(7) NOT NULL,
    KetThuc datetimeoffset(7) NULL,
    EmailNguoiKy nvarchar(254) NOT NULL,
    HoTenCTSV nvarchar(512) NOT NULL,
    KiemTraChungThuID bigint NULL REFERENCES dbo.lan_kiem_tra_chung_thu(id),
    LanTaiLenID bigint NULL REFERENCES dbo.lan_goi_dich_vu_ky(id),
    LanKyID bigint NULL REFERENCES dbo.lan_goi_dich_vu_ky(id),
    MaDanhMuc varchar(32) NULL,
    DanhMucCAID uniqueidentifier NULL,
    TieuDeGui nvarchar(200) NULL,
    BienNhanKyID bigint NULL REFERENCES dbo.bien_nhan_ky(id),
    DuongDanBanKy nvarchar(2048) NULL,
    KetQuaTepID bigint NULL REFERENCES dbo.tep_ket_qua_ky(id),
    ThuTuBanKy tinyint NULL,
    SoLanTai int NOT NULL CONSTRAINT DF_RLLenhKy_SoLanTai DEFAULT 0,
    CoBatThuong bit NOT NULL CONSTRAINT DF_RLLenhKy_CoBatThuong DEFAULT 0,
    HttpGoc smallint NULL,
    KetQuaGoc varchar(64) NULL,

    CONSTRAINT UQ_RLLenhKy_MaChongTrung UNIQUE (NguoiDungID, MaChongTrung),
    CONSTRAINT CK_RLLenhKy_VanTay CHECK (
        LEN(VanTay) = 64 AND VanTay COLLATE Latin1_General_100_BIN2 NOT LIKE '%[^0-9a-f]%'),
    CONSTRAINT CK_RLLenhKy_ThoiGian CHECK (
        BatDau <= CapNhat AND (KetThuc IS NULL OR KetThuc BETWEEN BatDau AND CapNhat)),
    CONSTRAINT CK_RLLenhKy_TrangThai CHECK (
        (KetThuc IS NULL AND (
            (TrangThai = 'IN_PROGRESS' AND GiaiDoan IN ('CHECK','UPLOAD','SIGN'))
            OR (TrangThai = 'PENDING_RECONCILIATION' AND GiaiDoan IN ('UPLOAD','SIGN'))
            OR (TrangThai = 'PENDING_SAVE' AND GiaiDoan = 'SAVE')))
        OR (KetThuc IS NOT NULL AND (
            (TrangThai = 'FAILED' AND GiaiDoan IN ('CHECK','UPLOAD','SIGN'))
            OR (TrangThai = 'UPLOAD_RESOLVED' AND GiaiDoan = 'UPLOAD')
            OR (TrangThai = 'SIGNED' AND GiaiDoan = 'SAVE')))),
    CONSTRAINT CK_RLLenhKy_TaiLen CHECK (
        (LanTaiLenID IS NULL AND GiaiDoan <> 'UPLOAD'
            AND MaDanhMuc IS NULL AND DanhMucCAID IS NULL AND TieuDeGui IS NULL)
        OR (LanTaiLenID IS NOT NULL AND KiemTraChungThuID IS NOT NULL
            AND MaDanhMuc IS NOT NULL AND DanhMucCAID IS NOT NULL AND TieuDeGui IS NOT NULL)),
    CONSTRAINT CK_RLLenhKy_LanKy CHECK (
        (GiaiDoan IN ('CHECK','UPLOAD') AND LanKyID IS NULL)
        OR (GiaiDoan IN ('SIGN','SAVE') AND KiemTraChungThuID IS NOT NULL AND LanKyID IS NOT NULL
            AND (LanTaiLenID IS NULL OR LanKyID <> LanTaiLenID))),
    CONSTRAINT CK_RLLenhKy_BienNhan CHECK (
        (GiaiDoan = 'SAVE' AND BienNhanKyID IS NOT NULL AND SoLanTai >= 0)
        OR (GiaiDoan <> 'SAVE' AND BienNhanKyID IS NULL AND DuongDanBanKy IS NULL AND SoLanTai = 0)),
    CONSTRAINT CK_RLLenhKy_BanKy CHECK (
        (TrangThai = 'SIGNED' AND KetQuaTepID IS NOT NULL AND SoLanTai > 0
            AND ThuTuBanKy IS NOT NULL AND ThuTuBanKy BETWEEN 1 AND 3)
        OR (TrangThai <> 'SIGNED' AND KetQuaTepID IS NULL AND ThuTuBanKy IS NULL)),
    -- A recovered command keeps its original 202, even if the outcome is now SIGNED.
    CONSTRAINT CK_RLLenhKy_PhanHoi CHECK (
        (HttpGoc IS NULL AND KetQuaGoc IS NULL AND TrangThai IN ('IN_PROGRESS','PENDING_SAVE'))
        OR (HttpGoc IS NOT NULL AND KetQuaGoc IS NOT NULL AND (
            (HttpGoc = 200 AND KetQuaGoc = 'SIGNED' AND TrangThai = 'SIGNED')
            OR (HttpGoc = 202 AND KetQuaGoc = 'PENDING_RECONCILIATION' AND TrangThai <> 'IN_PROGRESS'
                AND GiaiDoan IN ('UPLOAD','SIGN','SAVE'))
            OR (HttpGoc = 202 AND KetQuaGoc = 'PENDING_SAVE' AND GiaiDoan = 'SAVE')
            OR (HttpGoc BETWEEN 400 AND 599 AND TrangThai = 'FAILED' AND LEN(KetQuaGoc) > 0))))
);

CREATE UNIQUE INDEX UQ_RLLenhKy_DangMo ON dbo.RLLenhKy(YeuCauKyID) WHERE KetThuc IS NULL;
CREATE UNIQUE INDEX UQ_RLLenhKy_DaKy ON dbo.RLLenhKy(BuocKyID) WHERE TrangThai = 'SIGNED';
CREATE UNIQUE INDEX UQ_RLLenhKy_ThuTu ON dbo.RLLenhKy(YeuCauKyID, ThuTuBanKy) WHERE ThuTuBanKy IS NOT NULL;
GO

-- V1 checked the whole database on every write. Check existing links once before
-- limiting both AFTER triggers to the keys supplied by the current statement.
IF EXISTS (
    SELECT 1
    FROM dbo.yeu_cau_ky AS s
    JOIN dbo.mghp_dot_gui_ke_toan AS a ON a.ban_tin_gui_id = s.ban_tin_gui_id
)
    THROW 51048, N'Outbox job cannot belong to both signing and accounting.', 1;
GO

-- Each writer already holds the exclusive key in its own filtered unique index.
-- A locking seek waits for a competing write, without reserving gaps for other jobs.
ALTER TRIGGER dbo.tr_yeu_cau_ky_outbox_xor
ON dbo.yeu_cau_ky
AFTER INSERT, UPDATE
AS
BEGIN
    SET NOCOUNT ON;
    IF NOT UPDATE(ban_tin_gui_id) RETURN;
    IF NOT EXISTS (SELECT 1 FROM inserted WHERE ban_tin_gui_id IS NOT NULL) RETURN;

    IF EXISTS (
        SELECT 1
        FROM inserted AS i
        JOIN dbo.mghp_dot_gui_ke_toan AS other WITH (READCOMMITTEDLOCK, FORCESEEK)
          ON other.ban_tin_gui_id = i.ban_tin_gui_id
        WHERE i.ban_tin_gui_id IS NOT NULL
    )
        THROW 51048, N'Outbox job cannot belong to both signing and accounting.', 1;
END;
GO

ALTER TRIGGER dbo.tr_mghp_dot_gui_ke_toan_outbox_xor
ON dbo.mghp_dot_gui_ke_toan
AFTER INSERT, UPDATE
AS
BEGIN
    SET NOCOUNT ON;
    IF NOT UPDATE(ban_tin_gui_id) RETURN;
    IF NOT EXISTS (SELECT 1 FROM inserted WHERE ban_tin_gui_id IS NOT NULL) RETURN;

    IF EXISTS (
        SELECT 1
        FROM inserted AS i
        JOIN dbo.yeu_cau_ky AS other WITH (READCOMMITTEDLOCK, FORCESEEK)
          ON other.ban_tin_gui_id = i.ban_tin_gui_id
        WHERE i.ban_tin_gui_id IS NOT NULL
    )
        THROW 51048, N'Outbox job cannot belong to both signing and accounting.', 1;
END;
GO

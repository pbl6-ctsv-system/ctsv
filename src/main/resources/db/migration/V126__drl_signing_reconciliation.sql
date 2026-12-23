-- DRL-113.7. One row per operator command, including the claim while I/O is in flight.
SET ANSI_NULLS ON;
SET ANSI_PADDING ON;
SET ANSI_WARNINGS ON;
SET ARITHABORT ON;
SET CONCAT_NULL_YIELDS_NULL ON;
SET QUOTED_IDENTIFIER ON;
SET NUMERIC_ROUNDABORT OFF;

CREATE TABLE dbo.RLDoiSoatKy (
    ID bigint IDENTITY PRIMARY KEY,
    LenhKyID bigint NOT NULL REFERENCES dbo.RLLenhKy(ID),
    LanGoiID bigint NOT NULL REFERENCES dbo.lan_goi_dich_vu_ky(id),
    NguoiXuLyID bigint NOT NULL REFERENCES dbo.nguoi_dung(id),
    MaChongTrung uniqueidentifier NOT NULL,
    VanTay binary(32) NOT NULL,
    PhienBanNhan binary(8) NOT NULL,
    PhienBanGiu binary(8) NOT NULL,
    GiaiDoan varchar(8) NOT NULL,
    HanhDong varchar(32) COLLATE Latin1_General_100_BIN2 NOT NULL,
    LyDo nvarchar(500) NOT NULL,
    MaCanCu varchar(100) COLLATE Latin1_General_100_BIN2 NULL,
    BatDau datetimeoffset(7) NOT NULL DEFAULT TODATETIMEOFFSET(SYSUTCDATETIME(), '+00:00'),
    NguonCanCu nvarchar(128) NULL,
    NguoiXacNhan nvarchar(128) NULL,
    ThoiDiemCanCu datetimeoffset(7) NULL,
    BienNhanKyID bigint NULL REFERENCES dbo.bien_nhan_ky(id),
    KetQua varchar(24) NULL,
    QuyetDinhLuc datetimeoffset(7) NULL,
    NhatKyID bigint NULL REFERENCES dbo.nhat_ky_thao_tac(id),

    CONSTRAINT UQ_RLDoiSoatKy_Khoa UNIQUE (NguoiXuLyID, MaChongTrung),
    CONSTRAINT UQ_RLDoiSoatKy_PhienBan UNIQUE (LenhKyID, PhienBanNhan),
    CONSTRAINT CK_RLDoiSoatKy_Lenh CHECK (
        PhienBanNhan <> PhienBanGiu AND DATALENGTH(TRIM(LyDo)) BETWEEN 10 AND 1000
        AND DATALENGTH(LyDo) = DATALENGTH(TRIM(LyDo))
        AND ((GiaiDoan='UPLOAD' AND HanhDong IN ('recordUploadedDocument','confirmNotExecuted'))
          OR (GiaiDoan='SIGN' AND HanhDong IN ('acceptSigningReceipt','confirmNotExecuted'))
          OR (GiaiDoan='SAVE' AND HanhDong='retrySave'))
        AND ((GiaiDoan='SAVE' AND MaCanCu IS NULL)
          OR (GiaiDoan<>'SAVE' AND MaCanCu IS NOT NULL AND LEN(MaCanCu)>0
              AND MaCanCu NOT LIKE '%[^A-Za-z0-9_-]%'))),
    CONSTRAINT CK_RLDoiSoatKy_KetQua CHECK (
        (QuyetDinhLuc IS NULL AND KetQua IS NULL AND NhatKyID IS NULL AND BienNhanKyID IS NULL
            AND NguonCanCu IS NULL AND NguoiXacNhan IS NULL AND ThoiDiemCanCu IS NULL)
        OR (QuyetDinhLuc IS NOT NULL AND QuyetDinhLuc>=BatDau AND NhatKyID IS NOT NULL
            AND NguonCanCu IS NOT NULL AND LEN(TRIM(NguonCanCu))>0 AND ThoiDiemCanCu IS NOT NULL
            AND KetQua IS NOT NULL AND (
                (HanhDong='confirmNotExecuted' AND KetQua='FAILED' AND BienNhanKyID IS NULL
                    AND NguoiXacNhan IS NOT NULL AND LEN(TRIM(NguoiXacNhan))>0)
                OR (HanhDong='recordUploadedDocument' AND KetQua='UPLOAD_RESOLVED' AND BienNhanKyID IS NULL)
                OR (HanhDong='acceptSigningReceipt' AND KetQua='PENDING_SAVE' AND BienNhanKyID IS NOT NULL)
                OR (HanhDong='retrySave' AND KetQua IN ('PENDING_SAVE','SIGNED') AND BienNhanKyID IS NOT NULL)
            )))
);

CREATE UNIQUE INDEX UQ_RLDoiSoatKy_DangXuLy ON dbo.RLDoiSoatKy(LenhKyID) WHERE QuyetDinhLuc IS NULL;
CREATE UNIQUE INDEX UQ_RLDoiSoatKy_NhatKy ON dbo.RLDoiSoatKy(NhatKyID) WHERE NhatKyID IS NOT NULL;

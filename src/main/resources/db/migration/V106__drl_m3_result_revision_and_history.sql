-- DRL-M3: round result revisions, roster receipts, adjustment history, covering indexes and 14-column result view.
SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;

CREATE TABLE dbo.RLDotPhienBanKetQua (
    DotID bigint NOT NULL CONSTRAINT PK_RLDotPhienBanKetQua PRIMARY KEY,
    PhienBanKetQua bigint NOT NULL CONSTRAINT DF_RLDotPhienBanKetQua DEFAULT 0,
    CONSTRAINT FK_RLDotPhienBanKetQua_Dot FOREIGN KEY (DotID) REFERENCES dbo.RLDot(ID),
    CONSTRAINT CK_RLDotPhienBanKetQua_KhongAm CHECK (PhienBanKetQua >= 0)
);

INSERT dbo.RLDotPhienBanKetQua (DotID)
SELECT ID FROM dbo.RLDot;

ALTER TABLE dbo.RLDot ADD PhienBanKetQuaCongBo bigint NULL;
GO

-- Existing published rounds have no recorded publication revision.
-- Keep the legacy rows intact; the same CHECK still applies to new writes.
IF EXISTS (SELECT 1 FROM dbo.RLDot WHERE TrangThai = 2)
    ALTER TABLE dbo.RLDot WITH NOCHECK ADD CONSTRAINT CK_RLDot_PhienBanKetQuaCongBo CHECK (
        (TrangThai <> 2 AND PhienBanKetQuaCongBo IS NULL)
        OR (TrangThai = 2 AND PhienBanKetQuaCongBo IS NOT NULL AND PhienBanKetQuaCongBo >= 0)
    );
ELSE
    ALTER TABLE dbo.RLDot WITH CHECK ADD CONSTRAINT CK_RLDot_PhienBanKetQuaCongBo CHECK (
        (TrangThai <> 2 AND PhienBanKetQuaCongBo IS NULL)
        OR (TrangThai = 2 AND PhienBanKetQuaCongBo IS NOT NULL AND PhienBanKetQuaCongBo >= 0)
    );

CREATE TABLE dbo.RLDanhSachXetBienNhan (
    NguoiDungID bigint NOT NULL REFERENCES dbo.nguoi_dung(id),
    DotID bigint NOT NULL REFERENCES dbo.RLDot(ID),
    ThaoTac varchar(24) COLLATE Latin1_General_100_BIN2 NOT NULL,
    MaChongTrung uniqueidentifier NOT NULL,
    MaBamYeuCau binary(32) NOT NULL,
    PhanHoi nvarchar(max) NOT NULL,
    SinhVienDaXacDinh nvarchar(max) NOT NULL,
    ThoiDiemTao datetimeoffset(7) NOT NULL CONSTRAINT DF_RLDanhSachXetBienNhan_ThoiDiemTao
        DEFAULT (TODATETIMEOFFSET(SYSUTCDATETIME(), '+00:00')),
    CONSTRAINT PK_RLDanhSachXetBienNhan PRIMARY KEY (NguoiDungID, DotID, ThaoTac, MaChongTrung),
    CONSTRAINT CK_RLDanhSachXetBienNhan_ThaoTac CHECK (ThaoTac = 'ADD_STUDENTS' AND DATALENGTH(ThaoTac) = 12),
    CONSTRAINT CK_RLDanhSachXetBienNhan_PhanHoi CHECK (ISJSON(PhanHoi, OBJECT) = 1),
    CONSTRAINT CK_RLDanhSachXetBienNhan_SinhVien CHECK (ISJSON(SinhVienDaXacDinh, ARRAY) = 1)
);

CREATE TABLE dbo.RLDieuChinhDiem (
    ID bigint IDENTITY(1,1) NOT NULL CONSTRAINT PK_RLDieuChinhDiem PRIMARY KEY,
    PhieuID bigint NOT NULL REFERENCES dbo.RLPhieu(ID),
    LanDieuChinh int NOT NULL,
    TongDiemTruoc decimal(5,2) NOT NULL,
    TongDiemSau decimal(5,2) NOT NULL,
    XepLoaiTruocID bigint NOT NULL REFERENCES dbo.RLXepLoai(ID),
    XepLoaiSauID bigint NOT NULL REFERENCES dbo.RLXepLoai(ID),
    LyDo nvarchar(2000) NOT NULL,
    TepToTrinhID bigint NOT NULL REFERENCES dbo.tep_dinh_kem(id),
    NguoiDieuChinhID bigint NOT NULL REFERENCES dbo.nguoi_dung(id),
    ThoiDiemDieuChinh datetimeoffset(7) NOT NULL CONSTRAINT DF_RLDieuChinhDiem_ThoiDiemDieuChinh
        DEFAULT (TODATETIMEOFFSET(SYSUTCDATETIME(), '+00:00')),
    PhienBanKetQuaSau bigint NOT NULL,
    MaChongTrung uniqueidentifier NOT NULL,
    MaBamYeuCau char(64) COLLATE Latin1_General_100_BIN2 NOT NULL,
    CONSTRAINT UQ_RLDieuChinhDiem_NguoiDung_Ma UNIQUE (NguoiDieuChinhID, MaChongTrung),
    CONSTRAINT CK_RLDieuChinhDiem_Lan CHECK (LanDieuChinh > 0),
    CONSTRAINT CK_RLDieuChinhDiem_TongDiem CHECK (TongDiemTruoc >= 0 AND TongDiemSau >= 0),
    CONSTRAINT CK_RLDieuChinhDiem_PhienBan CHECK (PhienBanKetQuaSau > 0),
    CONSTRAINT CK_RLDieuChinhDiem_MaBam CHECK (LEN(MaBamYeuCau) = 64 AND MaBamYeuCau NOT LIKE '%[^0-9a-f]%')
);

CREATE UNIQUE INDEX UX_RLDieuChinhDiem_Phieu_Lan
    ON dbo.RLDieuChinhDiem(PhieuID, LanDieuChinh DESC) INCLUDE (TongDiemSau);
CREATE INDEX IX_RLDieuChinhDiem_TepToTrinh ON dbo.RLDieuChinhDiem(TepToTrinhID);

-- The student path serves personal results. The class path also serves reads
-- by faculty and round through the class FK, in ballot ID order within a class.
CREATE INDEX IX_RLPhieu_SinhVien ON dbo.RLPhieu(SinhVienID, LopDotID)
    INCLUDE (XacNhanSV, XacNhanLop, KhongDanhGia, HanGiaHanSV, TongDiemLopChot, NguonDiemLopChot)
    WITH (DROP_EXISTING = ON);
CREATE INDEX IX_RLPhieu_LopDot_ID ON dbo.RLPhieu(LopDotID, ID)
    INCLUDE (SinhVienID, XacNhanSV, XacNhanLop, KhongDanhGia, HanGiaHanSV, TongDiemLopChot, NguonDiemLopChot);
GO

CREATE TRIGGER dbo.TR_RLDieuChinhDiem_Companion ON dbo.RLDieuChinhDiem AFTER INSERT AS
BEGIN
    SET NOCOUNT ON;
    SET ROWCOUNT 0;
    IF NOT EXISTS (SELECT 1 FROM inserted) RETURN;

    -- DRL-115 locks the round and advances its result revision in the caller's
    -- transaction. This trigger advances only the affected ballot companions.
    DECLARE @versionChanges nvarchar(max) = (
        SELECT 'RLPhieu' AS RootName, p.PhieuID AS ID,
               CONVERT(bit, 0) AS CreateVersion, CONVERT(bit, 0) AS AttendanceChange
        FROM (SELECT DISTINCT PhieuID FROM inserted) AS p
        FOR JSON PATH
    );
    EXEC dbo.RL_TouchAggregateVersions @versionChanges, @lockClassForBallotWrite = 1;
END;
GO

ALTER VIEW dbo.RLKetQuaSV AS
SELECT p.ID AS PhieuID, p.SinhVienID, p.LopDotID, d.ID AS DotID, d.HocKyID,
       diem.TongDiemCN, diem.TongDiemLop, xlCuoi.TenXepLoai AS XepLoai,
       ISNULL(CONVERT(bit, CASE WHEN d.TrangThai = 2 THEN 1 ELSE 0 END), CONVERT(bit, 0)) AS DaCongBo,
       p.TongDiemLopChot, p.NguonDiemLopChot, dieuChinh.TongDiemSau AS TongDiemCTSV,
       ketQua.DiemCuoi, xlLop.TenXepLoai AS XepLoaiLop
FROM dbo.RLPhieu AS p
JOIN dbo.RLLopDot AS l ON l.ID = p.LopDotID
JOIN dbo.RLKhoaDot AS k ON k.ID = l.KhoaDotID
JOIN dbo.RLDot AS d ON d.ID = k.DotID
OUTER APPLY (
    SELECT SUM(ct.DiemCN) AS CaNhan, SUM(ct.DiemLop) AS Lop
    FROM dbo.RLPhieuDiemCT AS ct WHERE ct.PhieuID = p.ID
) AS tong
CROSS APPLY (VALUES (
    CASE WHEN p.HanGiaHanSV > d.KetThucSV THEN p.HanGiaHanSV ELSE d.KetThucSV END
)) AS han(HieuLuc)
CROSS APPLY (VALUES (
    CONVERT(decimal(5,2), CASE WHEN p.XacNhanSV = 1 THEN COALESCE(tong.CaNhan, 0)
                              WHEN SYSDATETIMEOFFSET() >= han.HieuLuc THEN 0 END),
    CONVERT(decimal(5,2), COALESCE(p.TongDiemLopChot,
                         CASE WHEN p.XacNhanLop = 1 THEN COALESCE(tong.Lop, 0) END))
)) AS diem(TongDiemCN, TongDiemLop)
OUTER APPLY (
    SELECT TOP (1) dc.TongDiemSau
    FROM dbo.RLDieuChinhDiem AS dc
    WHERE dc.PhieuID = p.ID
    ORDER BY dc.LanDieuChinh DESC
) AS dieuChinh
CROSS APPLY (VALUES (COALESCE(dieuChinh.TongDiemSau, diem.TongDiemLop))) AS ketQua(DiemCuoi)
OUTER APPLY (
    SELECT TOP (1) x.TenXepLoai FROM dbo.RLXepLoai AS x
    WHERE x.BieuMauID = d.BieuMauID AND x.DiemToiThieu <= diem.TongDiemLop
    ORDER BY x.DiemToiThieu DESC
) AS xlLop
OUTER APPLY (
    SELECT TOP (1) x.TenXepLoai FROM dbo.RLXepLoai AS x
    WHERE x.BieuMauID = d.BieuMauID AND x.DiemToiThieu <= ketQua.DiemCuoi
    ORDER BY x.DiemToiThieu DESC
) AS xlCuoi;
GO

-- DRL: editable draft rosters and schedules, deletion of unused drafts, historical roster filters.
SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;

-- Existing published rows are frozen. Mark legacy rounds conservatively, then clear the flag
-- only for drafts with no actual enrollment. A zero-add receipt alone is not an enrollment.
ALTER TABLE dbo.RLDot ADD DaTungCoSinhVien bit NOT NULL
    CONSTRAINT DF_RLDot_LegacyDaTungCoSinhVien DEFAULT (1);
ALTER TABLE dbo.RLDot DROP CONSTRAINT DF_RLDot_LegacyDaTungCoSinhVien;
ALTER TABLE dbo.RLDot ADD CONSTRAINT DF_RLDot_DaTungCoSinhVien DEFAULT (0) FOR DaTungCoSinhVien;

-- These describe the student's attachment at enrollment, not today's source profile.
-- No guess from the class name or current Foundation rows for pre-migration ballots.
ALTER TABLE dbo.RLPhieu ADD
    LoaiLopGhep bit NULL,
    KhoaHocID bigint NULL,
    MaKhoaHoc nvarchar(128) NULL,
    HeDaoTao nvarchar(16) NULL,
    LopDaoTaoID bigint NULL;
GO

UPDATE d SET DaTungCoSinhVien = 0
FROM dbo.RLDot AS d
WHERE d.TrangThai = 0
  AND NOT EXISTS (
      SELECT 1 FROM dbo.RLKhoaDot AS k
      JOIN dbo.RLLopDot AS l ON l.KhoaDotID = k.ID
      JOIN dbo.RLPhieu AS p ON p.LopDotID = l.ID
      WHERE k.DotID = d.ID
  )
  AND NOT EXISTS (
      SELECT 1 FROM dbo.RLDanhSachXetBienNhan AS b
      WHERE b.DotID = d.ID AND TRY_CONVERT(bigint, JSON_VALUE(b.PhanHoi, '$.addedCount')) > 0
  )
  AND NOT EXISTS (
      SELECT 1 FROM dbo.nhat_ky_thao_tac AS a
      JOIN dbo.chi_tiet_nhat_ky_thao_tac AS c ON c.nhat_ky_id = a.id
      WHERE a.loai_doi_tuong = N'RLDot' AND a.hanh_dong = N'RL_THEM_DANH_SACH_XET'
        AND a.doi_tuong_id = CONVERT(nvarchar(128), d.ID)
        AND c.ten_truong = N'addedCount' AND TRY_CONVERT(bigint, c.chuoi_moi) > 0
  );

ALTER TABLE dbo.RLDanhSachXetBienNhan DROP CONSTRAINT CK_RLDanhSachXetBienNhan_ThaoTac;
ALTER TABLE dbo.RLDanhSachXetBienNhan WITH CHECK ADD CONSTRAINT CK_RLDanhSachXetBienNhan_ThaoTac CHECK (
    (ThaoTac = 'ADD_STUDENTS' AND DATALENGTH(ThaoTac) = 12)
    OR (ThaoTac = 'EDIT_DRAFT' AND DATALENGTH(ThaoTac) = 10)
);

-- DotID in a receipt is the immutable command target. Preserve both idempotency keys and
-- responses across deletion. Verify a live round on write instead of cascading the history.
DECLARE @dropKeys nvarchar(max), @keyCount int;
SELECT @keyCount = COUNT(*), @dropKeys = STRING_AGG(
    N'ALTER TABLE dbo.' + QUOTENAME(OBJECT_NAME(parent_object_id))
    + N' DROP CONSTRAINT ' + QUOTENAME(name) + N';', NCHAR(10))
FROM sys.foreign_keys
WHERE referenced_object_id = OBJECT_ID(N'dbo.RLDot')
  AND parent_object_id IN (OBJECT_ID(N'dbo.RLDotBienNhan'), OBJECT_ID(N'dbo.RLDanhSachXetBienNhan'));
IF @keyCount <> 2
    THROW 50000, 'DRL: unexpected round receipt constraints.', 1;
EXEC sys.sp_executesql @dropKeys;
GO

CREATE TRIGGER dbo.TR_RLDotBienNhan_Dot ON dbo.RLDotBienNhan AFTER INSERT, UPDATE AS
BEGIN
    SET NOCOUNT ON;
    SET ROWCOUNT 0;
    IF EXISTS (SELECT 1 FROM inserted AS i WHERE NOT EXISTS (
            SELECT 1 FROM dbo.RLDot AS d WITH (HOLDLOCK) WHERE d.ID = i.DotID))
        THROW 51731, 'DRL: the creation receipt requires a live round.', 1;
END;
GO

CREATE TRIGGER dbo.TR_RLDanhSachXetBienNhan_Dot ON dbo.RLDanhSachXetBienNhan AFTER INSERT, UPDATE AS
BEGIN
    SET NOCOUNT ON;
    SET ROWCOUNT 0;
    IF EXISTS (SELECT 1 FROM inserted AS i WHERE NOT EXISTS (
            SELECT 1 FROM dbo.RLDot AS d WITH (HOLDLOCK) WHERE d.ID = i.DotID))
        THROW 51731, 'DRL: the roster receipt requires a live round.', 1;
END;
GO

CREATE TRIGGER dbo.TR_RLDot_BaoVeXoa ON dbo.RLDot AFTER UPDATE, DELETE AS
BEGIN
    SET NOCOUNT ON;
    SET ROWCOUNT 0;
    IF EXISTS (
        SELECT 1 FROM deleted AS old LEFT JOIN inserted AS i ON i.ID = old.ID
        WHERE (old.DaTungCoSinhVien = 1 AND i.DaTungCoSinhVien = 0)
           OR (i.ID IS NULL AND (old.TrangThai <> 0 OR old.DaTungCoSinhVien = 1))
    )
        THROW 51730, 'DRL: only an unused draft can be deleted.', 1;
END;
GO

CREATE TRIGGER dbo.TR_RLPhieu_DanhSachXet ON dbo.RLPhieu AFTER INSERT, DELETE AS
BEGIN
    SET NOCOUNT ON;
    SET ROWCOUNT 0;
    IF EXISTS (
        SELECT 1 FROM deleted AS p
        JOIN dbo.RLLopDot AS l ON l.ID = p.LopDotID
        JOIN dbo.RLKhoaDot AS k ON k.ID = l.KhoaDotID
        JOIN dbo.RLDot AS d WITH (HOLDLOCK, NOWAIT) ON d.ID = k.DotID
        WHERE d.TrangThai = 1
    )
        THROW 51730, 'DRL: students cannot be removed from an open round.', 1;

    IF NOT EXISTS (SELECT 1 FROM inserted) RETURN;
    -- The application already holds the exclusive round lock for the first roster write.
    UPDATE d SET DaTungCoSinhVien = 1
    FROM (
        SELECT DISTINCT k.DotID
        FROM (SELECT DISTINCT LopDotID FROM inserted) AS p
        JOIN dbo.RLLopDot AS l ON l.ID = p.LopDotID
        JOIN dbo.RLKhoaDot AS k ON k.ID = l.KhoaDotID
    ) AS affected
    INNER LOOP JOIN dbo.RLDot AS d WITH (NOWAIT, ROWLOCK, INDEX(PK_RLDot)) ON d.ID = affected.DotID
    WHERE d.DaTungCoSinhVien = 0 AND d.TrangThai <> 2
    OPTION (FORCE ORDER, MAXDOP 1);
END;
GO

-- New server writes are already normalized. Normalize historical/raw values for comparison
-- without changing published names or rejecting an upgrade with legacy duplicates.
CREATE FUNCTION dbo.RL_TenDotChuan(@title nvarchar(512))
RETURNS nvarchar(512) WITH SCHEMABINDING
AS
BEGIN
    DECLARE @spaces nvarchar(32) = NCHAR(9) + NCHAR(10) + NCHAR(11) + NCHAR(12) + NCHAR(13)
        + NCHAR(160) + NCHAR(5760) + NCHAR(8192) + NCHAR(8193) + NCHAR(8194) + NCHAR(8195)
        + NCHAR(8196) + NCHAR(8197) + NCHAR(8198) + NCHAR(8199) + NCHAR(8200) + NCHAR(8201)
        + NCHAR(8202) + NCHAR(8232) + NCHAR(8233) + NCHAR(8239) + NCHAR(8287) + NCHAR(12288) + NCHAR(65279);
    SET @title = TRIM(TRANSLATE(@title, @spaces, REPLICATE(N' ', DATALENGTH(@spaces) / 2)));
    WHILE CHARINDEX(N'  ', @title) > 0 SET @title = REPLACE(@title, N'  ', N' ');
    RETURN @title;
END;
GO

CREATE TRIGGER dbo.TR_RLDot_TenHocKy ON dbo.RLDot AFTER INSERT, UPDATE AS
BEGIN
    SET NOCOUNT ON;
    SET ROWCOUNT 0;
    IF NOT UPDATE(TenDot) RETURN;
    -- UQ_RLDot_ChuaCongBo permits only one mutable row per semester.
    IF EXISTS (
        SELECT 1 FROM inserted AS i LEFT JOIN deleted AS old ON old.ID = i.ID
        JOIN dbo.RLDot AS other ON other.HocKyID = i.HocKyID AND other.ID <> i.ID
        WHERE (old.ID IS NULL OR CONVERT(varbinary(1024), old.TenDot) <> CONVERT(varbinary(1024), i.TenDot))
          AND dbo.RL_TenDotChuan(other.TenDot) COLLATE Vietnamese_100_CI_AS
              = dbo.RL_TenDotChuan(i.TenDot) COLLATE Vietnamese_100_CI_AS
    )
        THROW 51729, 'DRL: the round title is already in use for this semester.', 1;
END;
GO

ALTER TRIGGER dbo.TR_RLDot_BaoVeLich ON dbo.RLDot AFTER UPDATE AS
BEGIN
    SET NOCOUNT ON;
    SET ROWCOUNT 0;
    IF NOT (UPDATE(BatDauSV) OR UPDATE(KetThucSV) OR UPDATE(BatDauLop) OR UPDATE(KetThucLop)) RETURN;

    DECLARE @now datetimeoffset(7) = SYSUTCDATETIME();
    IF EXISTS (
        SELECT 1 FROM inserted AS i JOIN deleted AS old ON old.ID = i.ID
        WHERE old.TrangThai = 1 AND @now >= old.BatDauLop
          AND (i.BatDauSV <> old.BatDauSV OR i.KetThucSV <> old.KetThucSV
              OR i.BatDauLop <> old.BatDauLop OR i.KetThucLop < old.KetThucLop)
    )
        THROW 51719, 'DRL: the active class scoring schedule can only be extended.', 1;

    IF EXISTS (
        SELECT 1 FROM inserted AS i JOIN deleted AS old ON old.ID = i.ID
        JOIN dbo.RLKhoaDot AS k WITH (HOLDLOCK, NOWAIT) ON k.DotID = i.ID
        JOIN dbo.RLLopDot AS l WITH (HOLDLOCK, NOWAIT) ON l.KhoaDotID = k.ID
        JOIN dbo.RLPhieu AS p WITH (HOLDLOCK, NOWAIT) ON p.LopDotID = l.ID
        WHERE old.TrangThai <> 2
          AND (i.BatDauSV <> old.BatDauSV OR i.KetThucSV <> old.KetThucSV OR i.KetThucLop <> old.KetThucLop)
          AND l.NgayChotLop IS NULL AND l.NgayLapHoSo IS NULL
          AND p.XacNhanSV = 0 AND p.HanGiaHanSV > @now
          AND (i.KetThucLop < p.HanGiaHanSV OR i.KetThucSV >= p.HanGiaHanSV
              OR (old.BatDauSV <= @now AND i.BatDauSV > @now))
    )
        THROW 51719, 'DRL: the schedule would cut an active personal deadline.', 1;
END;
GO

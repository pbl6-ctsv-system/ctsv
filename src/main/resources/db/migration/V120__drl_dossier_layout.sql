-- DRL-110 / B5H: record the layout of newly generated original pairs.
-- Historical locked originals remain NULL. Never infer or rewrite their layout.
ALTER TABLE dbo.RLVanBanKy ADD LayoutVersion nvarchar(64) NULL;
GO

CREATE OR ALTER TRIGGER dbo.TR_RLLopDot_HoSo ON dbo.RLLopDot AFTER INSERT, UPDATE, DELETE AS
BEGIN
    SET NOCOUNT ON;

    IF EXISTS (
        SELECT 1 FROM deleted AS old LEFT JOIN inserted AS i ON i.ID = old.ID
        WHERE old.NgayLapHoSo IS NOT NULL
          AND (i.ID IS NULL OR EXISTS (
              SELECT CONVERT(varbinary(16), i.NgayLapHoSo)
              EXCEPT SELECT CONVERT(varbinary(16), old.NgayLapHoSo)))
    )
        THROW 51716, 'DRL: a completed dossier cannot be reopened or replaced.', 1;

    -- Root DML already owns the root's write lock. Hold the document ranges and
    -- shared metadata until commit, including when READ_COMMITTED_SNAPSHOT is on.
    IF EXISTS (
        SELECT 1 FROM inserted AS i LEFT JOIN deleted AS old ON old.ID = i.ID
        WHERE i.NgayLapHoSo IS NOT NULL AND old.NgayLapHoSo IS NULL
          AND NOT EXISTS (
              SELECT 1
              FROM dbo.RLVanBanKy AS k WITH (UPDLOCK, HOLDLOCK)
              JOIN dbo.phien_ban_van_ban AS v WITH (UPDLOCK, HOLDLOCK) ON v.id = k.PhienBanVanBanID
              JOIN dbo.tep_dinh_kem AS t WITH (UPDLOCK, HOLDLOCK) ON t.id = v.tep_goc_id
              WHERE k.LopDotID = i.ID
              HAVING COUNT_BIG(*) = 2
                 AND COUNT(DISTINCT k.LoaiVanBan) = 2
                 AND COUNT(DISTINCT v.van_ban_id) = 2
                 AND COUNT(k.LayoutVersion) = 2
                 AND COUNT(DISTINCT CONVERT(varbinary(128), k.LayoutVersion)) = 1
                 AND SUM(CASE WHEN LEN(LTRIM(RTRIM(k.LayoutVersion))) > 0 THEN 1 ELSE 0 END) = 2
                 AND COUNT(v.thoi_diem_chot) = 2
                 AND COUNT(v.sha256_tap_du_lieu) = 2
                 AND COUNT(DISTINCT CONVERT(varbinary(64), v.sha256_tap_du_lieu)) = 1
                 AND SUM(CASE WHEN t.trang_thai_luu_tru = N'available' THEN 1 ELSE 0 END) = 2
          )
    )
        THROW 51716, 'DRL: dossier completion requires two stored originals from one snapshot and layout.', 1;
END;
GO

-- The migration runs in one Flyway transaction. The snapshot includes every old
-- column in physical order plus the only value the new column may receive.
SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;

SELECT p.*, d.HocKyID
INTO #ExpectedBallots
FROM dbo.RLPhieu AS p WITH (TABLOCKX, HOLDLOCK)
JOIN dbo.RLLopDot AS l ON l.ID = p.LopDotID
JOIN dbo.RLKhoaDot AS k ON k.ID = l.KhoaDotID
JOIN dbo.RLDot AS d ON d.ID = k.DotID
JOIN dbo.hoc_ky AS h ON h.id = d.HocKyID;

IF @@TRANCOUNT = 0 OR (SELECT COUNT_BIG(*) FROM #ExpectedBallots) <> (SELECT COUNT_BIG(*) FROM dbo.RLPhieu)
    THROW 51710, 'DRL: a transactional upgrade with a valid semester for every ballot is required.', 1;
IF EXISTS (SELECT 1 FROM #ExpectedBallots GROUP BY HocKyID, SinhVienID HAVING COUNT_BIG(*) > 1)
    THROW 51711, 'DRL: resolve duplicate semester ballots before upgrading.', 1;

ALTER TABLE dbo.RLPhieu ADD HocKyID bigint NULL;
GO

-- The three old guards reject even metadata-only changes to frozen ballots.
-- Under the schema lock, accept only the exact snapshot above, including its IDs.
-- Restore the V26 and V105 bodies verbatim. The scope guard is replaced below.
DECLARE @dossier nvarchar(max) = OBJECT_DEFINITION(OBJECT_ID(N'dbo.TR_RLPhieu_HoSo'));
DECLARE @deadline nvarchar(max) = OBJECT_DEFINITION(OBJECT_ID(N'dbo.TR_RLPhieu_HanVaChotLop'));
IF ISNULL(@dossier, N'') NOT LIKE N'CREATE TRIGGER dbo.TR_RLPhieu_HoSo %'
   OR ISNULL(@deadline, N'') NOT LIKE N'CREATE TRIGGER dbo.TR_RLPhieu_HanVaChotLop %'
    THROW 51710, 'DRL: unexpected ballot protection definitions.', 1;

DECLARE @backfill nvarchar(max) = N' ON dbo.RLPhieu AFTER INSERT, UPDATE, DELETE AS
BEGIN
    SET NOCOUNT ON;
    IF NOT UPDATE(HocKyID)
       OR EXISTS (SELECT * FROM inserted EXCEPT SELECT * FROM #ExpectedBallots)
       OR EXISTS (SELECT * FROM #ExpectedBallots EXCEPT SELECT * FROM inserted)
       OR EXISTS (SELECT 1 FROM deleted WHERE HocKyID IS NOT NULL)
        THROW 51710, ''DRL: only the historical semester backfill is allowed.'', 1;
END;';
EXEC (N'ALTER TRIGGER dbo.TR_RLPhieu_HoSo' + @backfill);
EXEC (N'ALTER TRIGGER dbo.TR_RLPhieu_HanVaChotLop' + @backfill);
EXEC (N'ALTER TRIGGER dbo.TR_RLPhieu_PhamVi' + @backfill);

UPDATE p SET HocKyID = e.HocKyID
FROM dbo.RLPhieu AS p JOIN #ExpectedBallots AS e ON e.ID = p.ID;

IF EXISTS (SELECT * FROM dbo.RLPhieu EXCEPT SELECT * FROM #ExpectedBallots)
   OR EXISTS (SELECT * FROM #ExpectedBallots EXCEPT SELECT * FROM dbo.RLPhieu)
    THROW 51710, 'DRL: historical ballot mismatch.', 1;

SET @dossier = STUFF(@dossier, 1, 6, N'ALTER');
SET @deadline = STUFF(@deadline, 1, 6, N'ALTER');
EXEC sys.sp_executesql @dossier;
EXEC sys.sp_executesql @deadline;

ALTER TABLE dbo.RLPhieu ALTER COLUMN HocKyID bigint NOT NULL;
ALTER TABLE dbo.RLPhieu WITH CHECK ADD CONSTRAINT FK_RLPhieu_HocKy FOREIGN KEY (HocKyID) REFERENCES dbo.hoc_ky(id);
ALTER TABLE dbo.RLPhieu ADD CONSTRAINT UQ_RLPhieu_HocKy_SinhVien UNIQUE (HocKyID, SinhVienID);
GO

ALTER TRIGGER dbo.TR_RLPhieu_PhamVi ON dbo.RLPhieu AFTER INSERT, UPDATE, DELETE AS
BEGIN
    SET NOCOUNT ON;
    SET ROWCOUNT 0;
    IF EXISTS (SELECT 1 FROM (SELECT LopDotID FROM inserted UNION SELECT LopDotID FROM deleted) AS affected
               JOIN dbo.RLLopDot AS l ON l.ID = affected.LopDotID
               JOIN dbo.RLKhoaDot AS k ON k.ID = l.KhoaDotID
               JOIN dbo.RLDot AS d WITH (HOLDLOCK) ON d.ID = k.DotID WHERE d.TrangThai = 2)
        THROW 51709, 'DRL: the published roster is fixed.', 1;

    IF EXISTS (SELECT 1 FROM inserted AS i JOIN deleted AS old ON old.ID = i.ID
               WHERE i.SinhVienID <> old.SinhVienID OR i.LopDotID <> old.LopDotID OR i.HocKyID <> old.HocKyID
                  OR i.XacNhanSV < old.XacNhanSV OR i.XacNhanLop < old.XacNhanLop)
        THROW 51710, 'DRL: cannot reassign a ballot or clear its confirmation.', 1;

    IF UPDATE(HocKyID) AND EXISTS (
        SELECT 1 FROM (SELECT DISTINCT LopDotID, HocKyID FROM inserted) AS i
        JOIN dbo.RLLopDot AS l ON l.ID = i.LopDotID
        JOIN dbo.RLKhoaDot AS k ON k.ID = l.KhoaDotID
        JOIN dbo.RLDot AS d ON d.ID = k.DotID
        WHERE i.HocKyID <> d.HocKyID
    )
        THROW 51710, 'DRL: the ballot semester must match its round.', 1;
END;
GO

DROP TABLE #ExpectedBallots;
GO

-- TR_RLDot_PhienBan already requires a sealed form. Check existing pins once
-- before replacing the four per-write lookups with the seal alone.
IF EXISTS (SELECT 1 FROM dbo.RLDot AS d JOIN dbo.RLBieuMau AS m ON m.ID = d.BieuMauID
           WHERE m.DaNiemPhong = 0)
    THROW 51725, 'DRL: a round references an unsealed form version.', 1;
GO

ALTER TRIGGER dbo.TR_RLBieuMau_DaGhim ON dbo.RLBieuMau AFTER INSERT, UPDATE, DELETE AS
BEGIN
    SET NOCOUNT ON;
    SET ROWCOUNT 0;
    IF EXISTS (SELECT 1 FROM deleted AS d WHERE d.DaNiemPhong = 1
                  OR NOT EXISTS (SELECT 1 FROM inserted AS i WHERE i.ID = d.ID))
       OR EXISTS (SELECT 1 FROM inserted AS i LEFT JOIN deleted AS d ON d.ID = i.ID
                  WHERE USER_NAME() <> N'drl_form_executor'
                     OR (d.ID IS NULL AND i.DaNiemPhong <> 0)
                     OR (d.ID IS NOT NULL AND i.DaNiemPhong <> 1))
        THROW 51725, 'DRL: a form version is immutable outside the controlled creation procedure.', 1;
END;
GO

ALTER TRIGGER dbo.TR_RLNhomTieuChi_DaGhim ON dbo.RLNhomTieuChi AFTER INSERT, UPDATE, DELETE AS
BEGIN
    SET NOCOUNT ON;
    SET ROWCOUNT 0;
    IF EXISTS (SELECT 1 FROM (SELECT BieuMauID FROM inserted UNION SELECT BieuMauID FROM deleted) AS affected
               JOIN dbo.RLBieuMau AS m WITH (HOLDLOCK) ON m.ID = affected.BieuMauID
               WHERE m.DaNiemPhong = 1)
        THROW 51725, 'DRL: the criterion group belongs to a sealed version.', 1;
END;
GO

ALTER TRIGGER dbo.TR_RLBieuMauCT_Nhom ON dbo.RLBieuMauCT AFTER INSERT, UPDATE, DELETE AS
BEGIN
    SET NOCOUNT ON;
    SET ROWCOUNT 0;
    IF EXISTS (SELECT 1 FROM (SELECT NhomTieuChiID FROM inserted UNION SELECT NhomTieuChiID FROM deleted) AS affected
               JOIN dbo.RLNhomTieuChi AS n WITH (HOLDLOCK) ON n.ID = affected.NhomTieuChiID
               JOIN dbo.RLBieuMau AS m WITH (HOLDLOCK) ON m.ID = n.BieuMauID
               WHERE m.DaNiemPhong = 1)
        THROW 51725, 'DRL: the criterion belongs to a sealed version.', 1;

    IF EXISTS (SELECT 1 FROM dbo.RLBieuMauCT AS child WITH (HOLDLOCK)
               JOIN dbo.RLBieuMauCT AS parent WITH (HOLDLOCK) ON parent.ID = child.TieuChiChaID
               WHERE (child.ID IN (SELECT ID FROM inserted) OR parent.ID IN (SELECT ID FROM inserted))
                 AND (parent.LoaiDong <> 0 OR parent.NhomTieuChiID <> child.NhomTieuChiID))
        THROW 51705, 'DRL: a guidance row requires a scoring criterion in the same group.', 1;
END;
GO

ALTER TRIGGER dbo.TR_RLXepLoai_DaGhim ON dbo.RLXepLoai AFTER INSERT, UPDATE, DELETE AS
BEGIN
    SET NOCOUNT ON;
    SET ROWCOUNT 0;
    IF EXISTS (SELECT 1 FROM (SELECT BieuMauID FROM inserted UNION SELECT BieuMauID FROM deleted) AS affected
               JOIN dbo.RLBieuMau AS m WITH (HOLDLOCK) ON m.ID = affected.BieuMauID
               WHERE m.DaNiemPhong = 1)
        THROW 51725, 'DRL: the rating scale belongs to a sealed version.', 1;
END;
GO

-- Score writers own separate ballot locks before acquiring adjacent score ranges.
-- Do not scan another writer's ballot while checking inserted/deleted rows.
SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
GO

CREATE OR ALTER TRIGGER dbo.TR_RLPhieuDiemCT_Diem
ON dbo.RLPhieuDiemCT AFTER INSERT, UPDATE, DELETE AS
BEGIN
    IF ROWCOUNT_BIG() = 0 RETURN;
    SET NOCOUNT ON;
    SET ROWCOUNT 0;
    IF EXISTS (SELECT 1 FROM (SELECT PhieuID FROM inserted UNION SELECT PhieuID FROM deleted) AS affected
               JOIN dbo.RLPhieu AS p WITH (FORCESEEK (PK_RLPhieu (ID))) ON p.ID = affected.PhieuID
               JOIN dbo.RLLopDot AS l ON l.ID = p.LopDotID
               JOIN dbo.RLKhoaDot AS k ON k.ID = l.KhoaDotID
               JOIN dbo.RLDot AS d WITH (HOLDLOCK) ON d.ID = k.DotID
               WHERE d.TrangThai = 2 OR EXISTS (
                   SELECT 1 FROM dbo.nhat_ky_thao_tac AS nk WITH (HOLDLOCK)
                   WHERE nk.hanh_dong = N'RL_CHOT_LOP' AND nk.loai_doi_tuong = N'RLLopDot'
                     AND nk.doi_tuong_id = CONVERT(nvarchar(128), l.ID)))
        THROW 51712, 'DRL: class scores are closed.', 1;

    IF EXISTS (SELECT 1 FROM inserted AS i FULL JOIN deleted AS old
                 ON old.PhieuID = i.PhieuID AND old.BieuMauCTID = i.BieuMauCTID
               JOIN dbo.RLPhieu AS p WITH (HOLDLOCK, FORCESEEK (PK_RLPhieu (ID))) ON p.ID = COALESCE(i.PhieuID, old.PhieuID)
               WHERE p.XacNhanSV = 1 AND EXISTS (SELECT i.DiemCN EXCEPT SELECT old.DiemCN))
        THROW 51713, 'DRL: confirmed individual scores are fixed.', 1;

    IF EXISTS (SELECT 1 FROM inserted AS i
               JOIN dbo.RLBieuMauCT AS c ON c.ID = i.BieuMauCTID
               JOIN dbo.RLNhomTieuChi AS n ON n.ID = c.NhomTieuChiID
               JOIN dbo.RLPhieu AS p WITH (FORCESEEK (PK_RLPhieu (ID))) ON p.ID = i.PhieuID
               JOIN dbo.RLLopDot AS l ON l.ID = p.LopDotID
               JOIN dbo.RLKhoaDot AS k ON k.ID = l.KhoaDotID
               JOIN dbo.RLDot AS d ON d.ID = k.DotID
               WHERE c.LoaiDong <> 0 OR n.BieuMauID <> d.BieuMauID
                  OR i.DiemCN > c.DiemToiDa OR i.DiemLop > c.DiemToiDa
                  OR i.DiemCN % 0.1 <> 0 OR i.DiemLop % 0.1 <> 0)
        THROW 51714, 'DRL: invalid criterion, form version or criterion score.', 1;

    IF EXISTS (SELECT 1 FROM inserted AS i JOIN dbo.RLPhieu AS p WITH (HOLDLOCK, FORCESEEK (PK_RLPhieu (ID))) ON p.ID = i.PhieuID
               WHERE p.XacNhanSV = 0 AND i.DiemLop IS NOT NULL)
        THROW 51717, 'DRL: class scores require a confirmed self-assessment.', 1;

    IF EXISTS (
        SELECT 1 FROM (
            SELECT n.DiemToiDa AS TranNhom, m.DiemToiDa AS TranPhieu,
                   SUM(ct.DiemCN) OVER (PARTITION BY ct.PhieuID, n.ID) AS CaNhanNhom,
                   SUM(ct.DiemLop) OVER (PARTITION BY ct.PhieuID, n.ID) AS LopNhom,
                   SUM(ct.DiemCN) OVER (PARTITION BY ct.PhieuID) AS CaNhanPhieu,
                   SUM(ct.DiemLop) OVER (PARTITION BY ct.PhieuID) AS LopPhieu
            FROM dbo.RLPhieuDiemCT AS ct WITH (
                UPDLOCK, HOLDLOCK, FORCESEEK (UQ_RLPhieuDiemCT_Phieu_TieuChi (PhieuID))
            )
            JOIN dbo.RLBieuMauCT AS c ON c.ID = ct.BieuMauCTID
            JOIN dbo.RLNhomTieuChi AS n ON n.ID = c.NhomTieuChiID
            JOIN dbo.RLBieuMau AS m ON m.ID = n.BieuMauID
            WHERE ct.PhieuID IN (SELECT PhieuID FROM inserted)
        ) AS totals
        WHERE CaNhanNhom > TranNhom OR LopNhom > TranNhom OR CaNhanPhieu > TranPhieu OR LopPhieu > TranPhieu
    )
        THROW 51715, 'DRL: score exceeds the group or ballot maximum.', 1;
END;
GO

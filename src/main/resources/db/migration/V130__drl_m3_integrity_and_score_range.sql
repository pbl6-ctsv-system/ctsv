-- DRL M3 consolidated migration. V129 is reserved by another owner.
-- Keep adjustment documents immutable and lock only the affected score range.
SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
GO

IF EXISTS (
    SELECT a.TepToTrinhID
    FROM dbo.RLDieuChinhDiem a
    JOIN dbo.RLPhieu p ON p.ID = a.PhieuID
    JOIN dbo.tep_dinh_kem t ON t.id = a.TepToTrinhID
    GROUP BY a.TepToTrinhID
    HAVING MIN(p.LopDotID) <> MAX(p.LopDotID)
        OR MAX(CASE WHEN CONVERT(varbinary(max), t.trang_thai_luu_tru) = CONVERT(varbinary(max), N'available')
                        AND t.thoi_diem_xoa IS NULL
                        AND CONVERT(varbinary(max), t.pham_vi_hien_thi) = CONVERT(varbinary(max), N'module:drl')
                        AND CONVERT(varbinary(max), t.kieu_noi_dung) = CONVERT(varbinary(max), N'application/pdf')
                    THEN 0 ELSE 1 END) = 1
)
    THROW 51722, N'Existing DRL supporting document requires reconciliation.', 1;
GO

CREATE OR ALTER TRIGGER dbo.TR_RLDieuChinhDiem_LichSu
ON dbo.RLDieuChinhDiem AFTER INSERT, UPDATE, DELETE AS
BEGIN
    SET NOCOUNT ON;
    IF EXISTS (SELECT 1 FROM deleted)
        THROW 51720, N'DRL adjustment history is append-only.', 1;

    IF EXISTS (
        SELECT 1 FROM inserted i
        JOIN dbo.tep_dinh_kem t WITH (UPDLOCK, HOLDLOCK) ON t.id = i.TepToTrinhID
        WHERE t.thoi_diem_xoa IS NOT NULL
           OR CONVERT(varbinary(max), ISNULL(t.trang_thai_luu_tru, N'')) <> CONVERT(varbinary(max), N'available')
           OR CONVERT(varbinary(max), ISNULL(t.pham_vi_hien_thi, N'')) <> CONVERT(varbinary(max), N'module:drl')
           OR CONVERT(varbinary(max), ISNULL(t.kieu_noi_dung, N'')) <> CONVERT(varbinary(max), N'application/pdf')
    )
        THROW 51722, N'Invalid DRL supporting document.', 1;

    IF EXISTS (
        SELECT 1 FROM inserted i
        JOIN dbo.RLPhieu currentBallot ON currentBallot.ID = i.PhieuID
        JOIN dbo.RLDieuChinhDiem a WITH (HOLDLOCK, INDEX(IX_RLDieuChinhDiem_TepToTrinh))
          ON a.TepToTrinhID = i.TepToTrinhID
        JOIN dbo.RLPhieu otherBallot ON otherBallot.ID = a.PhieuID
        WHERE currentBallot.LopDotID <> otherBallot.LopDotID
    )
        THROW 51722, N'DRL supporting document belongs to another class round.', 1;
END;
GO

CREATE OR ALTER TRIGGER dbo.TR_TepDinhKem_DrlToTrinh
ON dbo.tep_dinh_kem AFTER UPDATE AS
BEGIN
    SET NOCOUNT ON;
    IF NOT (UPDATE(thoi_diem_xoa) OR UPDATE(trang_thai_luu_tru) OR UPDATE(pham_vi_hien_thi))
        RETURN;
    IF EXISTS (
        SELECT 1 FROM inserted i
        JOIN dbo.RLDieuChinhDiem a ON a.TepToTrinhID = i.id
        WHERE i.thoi_diem_xoa IS NOT NULL
           OR CONVERT(varbinary(max), ISNULL(i.trang_thai_luu_tru, N'')) <> CONVERT(varbinary(max), N'available')
           OR CONVERT(varbinary(max), ISNULL(i.pham_vi_hien_thi, N'')) <> CONVERT(varbinary(max), N'module:drl')
    )
        THROW 51724, N'DRL supporting document must remain available in its original scope.', 1;
END;
GO

CREATE OR ALTER TRIGGER dbo.TR_RLPhieuDiemCT_Diem
ON dbo.RLPhieuDiemCT AFTER INSERT, UPDATE, DELETE AS
BEGIN
    SET NOCOUNT ON;
    SET ROWCOUNT 0;
    IF EXISTS (SELECT 1 FROM (SELECT PhieuID FROM inserted UNION SELECT PhieuID FROM deleted) AS affected
               JOIN dbo.RLPhieu AS p ON p.ID = affected.PhieuID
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
               JOIN dbo.RLPhieu AS p WITH (HOLDLOCK) ON p.ID = COALESCE(i.PhieuID, old.PhieuID)
               WHERE p.XacNhanSV = 1 AND EXISTS (SELECT i.DiemCN EXCEPT SELECT old.DiemCN))
        THROW 51713, 'DRL: confirmed individual scores are fixed.', 1;

    IF EXISTS (SELECT 1 FROM inserted AS i
               JOIN dbo.RLBieuMauCT AS c ON c.ID = i.BieuMauCTID
               JOIN dbo.RLNhomTieuChi AS n ON n.ID = c.NhomTieuChiID
               JOIN dbo.RLPhieu AS p ON p.ID = i.PhieuID
               JOIN dbo.RLLopDot AS l ON l.ID = p.LopDotID
               JOIN dbo.RLKhoaDot AS k ON k.ID = l.KhoaDotID
               JOIN dbo.RLDot AS d ON d.ID = k.DotID
               WHERE c.LoaiDong <> 0 OR n.BieuMauID <> d.BieuMauID
                  OR i.DiemCN > c.DiemToiDa OR i.DiemLop > c.DiemToiDa
                  OR i.DiemCN % 0.1 <> 0 OR i.DiemLop % 0.1 <> 0)
        THROW 51714, 'DRL: invalid criterion, form version or criterion score.', 1;

    IF EXISTS (SELECT 1 FROM inserted AS i JOIN dbo.RLPhieu AS p WITH (HOLDLOCK) ON p.ID = i.PhieuID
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

CREATE INDEX IX_RLPhieuDiemCT_Phieu_Tong
    ON dbo.RLPhieuDiemCT (PhieuID)
    INCLUDE (DiemCN, DiemLop);

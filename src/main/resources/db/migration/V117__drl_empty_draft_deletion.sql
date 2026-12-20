-- Foreign keys protect any remaining scope. The service checks the current
-- roster under the round lock and keeps both kinds of receipts after deletion.
ALTER TRIGGER dbo.TR_RLDot_BaoVeXoa ON dbo.RLDot AFTER DELETE AS
BEGIN
    SET NOCOUNT ON;
    SET ROWCOUNT 0;
    IF EXISTS (SELECT 1 FROM deleted WHERE TrangThai <> 0)
        THROW 51730, 'DRL: only an empty draft can be deleted.', 1;
END;
GO

-- Published rosters remain protected by TR_RLPhieu_PhamVi. Adding ballots
-- no longer writes to the round or advances its schedule version.
ALTER TRIGGER dbo.TR_RLPhieu_DanhSachXet ON dbo.RLPhieu AFTER DELETE AS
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
END;
GO

ALTER TABLE dbo.RLDot DROP CONSTRAINT DF_RLDot_DaTungCoSinhVien;
ALTER TABLE dbo.RLDot DROP COLUMN DaTungCoSinhVien;
GO

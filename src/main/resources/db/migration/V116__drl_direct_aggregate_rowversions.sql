-- Only edits to the round, faculty or class row advance its own token.
-- The published-result revision is business history and stays in place.
SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;

ALTER TABLE dbo.RLDot ADD PhienBan rowversion NOT NULL;
ALTER TABLE dbo.RLKhoaDot ADD PhienBan rowversion NOT NULL;
ALTER TABLE dbo.RLLopDot ADD PhienBan rowversion NOT NULL;
GO

DROP TRIGGER IF EXISTS dbo.TR_RLDot_Companion;
DROP TRIGGER IF EXISTS dbo.TR_RLKhoaDot_Companion;
DROP TRIGGER IF EXISTS dbo.TR_RLLopDot_Companion;
DROP TRIGGER IF EXISTS dbo.TR_RLPhieu_Companion;
DROP TRIGGER IF EXISTS dbo.TR_RLPhieuDiemCT_Companion;
DROP TRIGGER IF EXISTS dbo.TR_RLHopLop_Companion;
DROP TRIGGER IF EXISTS dbo.TR_RLVanBanKy_Companion;
DROP TRIGGER IF EXISTS dbo.TR_RLDieuChinhDiem_Companion;
GO

DROP PROCEDURE IF EXISTS dbo.RL_TouchAggregateVersions;
GO

DROP TABLE dbo.RLPhieuPhienBan;
DROP TABLE dbo.RLHopLopPhienBan;
DROP TABLE dbo.RLLopDotPhienBan;
DROP TABLE dbo.RLKhoaDotPhienBan;
DROP TABLE dbo.RLDotPhienBan;
GO

-- A meeting edit can hold the meeting row while waiting for its class.
-- Fail fast only for a real attendance change in the same class (V105).
CREATE TRIGGER dbo.TR_RLPhieu_DiemDanh ON dbo.RLPhieu AFTER INSERT, UPDATE, DELETE AS
BEGIN
    SET NOCOUNT ON;
    SET ROWCOUNT 0;
    IF NOT EXISTS (SELECT 1 FROM inserted WHERE ThamDuHop IS NOT NULL)
       AND NOT EXISTS (SELECT 1 FROM deleted WHERE ThamDuHop IS NOT NULL) RETURN;

    DECLARE @meetingId bigint;
    WITH changed AS (
        SELECT DISTINCT scope.LopDotID
        FROM inserted AS i FULL JOIN deleted AS d ON d.ID = i.ID
        CROSS APPLY (VALUES (i.LopDotID), (d.LopDotID)) AS scope(LopDotID)
        WHERE scope.LopDotID IS NOT NULL
          AND EXISTS (SELECT i.ThamDuHop EXCEPT SELECT d.ThamDuHop)
    )
    SELECT @meetingId = h.ID
    FROM changed AS c
    INNER LOOP JOIN dbo.RLHopLop AS m WITH (NOWAIT, INDEX(UQ_RLHopLop_LopDot), FORCESEEK)
        ON m.LopDotID = c.LopDotID
    INNER LOOP JOIN dbo.RLHopLop AS h WITH (UPDLOCK, NOWAIT, INDEX(PK_RLHopLop), FORCESEEK)
        ON h.ID = m.ID
    OPTION (FORCE ORDER);
END;
GO

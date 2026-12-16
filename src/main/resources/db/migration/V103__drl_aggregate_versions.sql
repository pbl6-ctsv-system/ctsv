-- DRL-M2 / DRL-103.8. Backfill only metadata, including legacy frozen/published roots.
SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
GO
CREATE TABLE dbo.RLDotPhienBan (
    DotID bigint NOT NULL CONSTRAINT PK_RLDotPhienBan PRIMARY KEY,
    LanGhi bigint NOT NULL CONSTRAINT DF_RLDotPhienBan_LanGhi DEFAULT 0,
    PhienBan rowversion NOT NULL,
    CONSTRAINT FK_RLDotPhienBan_Root FOREIGN KEY (DotID)
        REFERENCES dbo.RLDot(ID) ON DELETE CASCADE
);

CREATE TABLE dbo.RLKhoaDotPhienBan (
    KhoaDotID bigint NOT NULL CONSTRAINT PK_RLKhoaDotPhienBan PRIMARY KEY,
    LanGhi bigint NOT NULL CONSTRAINT DF_RLKhoaDotPhienBan_LanGhi DEFAULT 0,
    PhienBan rowversion NOT NULL,
    CONSTRAINT FK_RLKhoaDotPhienBan_Root FOREIGN KEY (KhoaDotID)
        REFERENCES dbo.RLKhoaDot(ID) ON DELETE CASCADE
);

CREATE TABLE dbo.RLLopDotPhienBan (
    LopDotID bigint NOT NULL CONSTRAINT PK_RLLopDotPhienBan PRIMARY KEY,
    LanGhi bigint NOT NULL CONSTRAINT DF_RLLopDotPhienBan_LanGhi DEFAULT 0,
    PhienBan rowversion NOT NULL,
    CONSTRAINT FK_RLLopDotPhienBan_Root FOREIGN KEY (LopDotID)
        REFERENCES dbo.RLLopDot(ID) ON DELETE CASCADE
);

CREATE TABLE dbo.RLPhieuPhienBan (
    PhieuID bigint NOT NULL CONSTRAINT PK_RLPhieuPhienBan PRIMARY KEY,
    LanGhi bigint NOT NULL CONSTRAINT DF_RLPhieuPhienBan_LanGhi DEFAULT 0,
    PhienBan rowversion NOT NULL,
    CONSTRAINT FK_RLPhieuPhienBan_Root FOREIGN KEY (PhieuID)
        REFERENCES dbo.RLPhieu(ID) ON DELETE CASCADE
);

CREATE TABLE dbo.RLHopLopPhienBan (
    HopLopID bigint NOT NULL CONSTRAINT PK_RLHopLopPhienBan PRIMARY KEY,
    LanGhi bigint NOT NULL CONSTRAINT DF_RLHopLopPhienBan_LanGhi DEFAULT 0,
    PhienBan rowversion NOT NULL,
    CONSTRAINT FK_RLHopLopPhienBan_Root FOREIGN KEY (HopLopID)
        REFERENCES dbo.RLHopLop(ID) ON DELETE CASCADE
);

INSERT dbo.RLDotPhienBan (DotID) SELECT ID FROM dbo.RLDot;
INSERT dbo.RLKhoaDotPhienBan (KhoaDotID) SELECT ID FROM dbo.RLKhoaDot;
INSERT dbo.RLLopDotPhienBan (LopDotID) SELECT ID FROM dbo.RLLopDot;
INSERT dbo.RLPhieuPhienBan (PhieuID) SELECT ID FROM dbo.RLPhieu;
INSERT dbo.RLHopLopPhienBan (HopLopID) SELECT ID FROM dbo.RLHopLop;
GO

CREATE PROCEDURE dbo.RL_TouchAggregateVersions
    @versionChanges nvarchar(max),
    @lockClassForBallotWrite bit = 0
AS
BEGIN
    SET NOCOUNT ON;
    SET ROWCOUNT 0;
    -- Triggers pass a typed change set through JSON so the helper needs no schema-bound table type.
    DECLARE @versions TABLE (
        RootName varchar(16) NOT NULL,
        ID bigint NOT NULL,
        CreateVersion bit NOT NULL DEFAULT 0,
        AttendanceChange bit NOT NULL DEFAULT 0,
        PRIMARY KEY (RootName, ID)
    );
    INSERT @versions (RootName, ID, CreateVersion, AttendanceChange)
    SELECT RootName, ID, CreateVersion, AttendanceChange
    FROM OPENJSON(@versionChanges) WITH (
        RootName varchar(16) '$.RootName',
        ID bigint '$.ID',
        CreateVersion bit '$.CreateVersion',
        AttendanceChange bit '$.AttendanceChange'
    );
    IF @@ROWCOUNT = 0 RETURN;

    DECLARE @scope TABLE (RootName varchar(16), ID bigint, WriteLock tinyint, PRIMARY KEY (RootName, ID));
    INSERT @scope (RootName, ID, WriteLock)
    SELECT 'RLPhieu', ID, 1 FROM @versions WHERE RootName = 'RLPhieu';

    INSERT @scope (RootName, ID, WriteLock)
    SELECT 'RLLopDot', affected.ID, MAX(affected.WriteLock)
    FROM (
        SELECT ID, 1 AS WriteLock FROM @versions WHERE RootName = 'RLLopDot'
        UNION ALL
        SELECT p.LopDotID, CONVERT(tinyint, @lockClassForBallotWrite)
        FROM @scope AS b JOIN dbo.RLPhieu AS p ON p.ID = b.ID WHERE b.RootName = 'RLPhieu'
    ) AS affected GROUP BY affected.ID;

    INSERT @scope (RootName, ID, WriteLock)
    SELECT 'RLKhoaDot', affected.ID, MAX(affected.WriteLock)
    FROM (
        SELECT ID, 1 AS WriteLock FROM @versions WHERE RootName = 'RLKhoaDot'
        UNION ALL
        SELECT l.KhoaDotID, 0
        FROM @scope AS c JOIN dbo.RLLopDot AS l ON l.ID = c.ID WHERE c.RootName = 'RLLopDot'
    ) AS affected GROUP BY affected.ID;

    INSERT @scope (RootName, ID, WriteLock)
    SELECT 'RLDot', affected.ID, MAX(affected.WriteLock)
    FROM (
        SELECT ID, 1 AS WriteLock FROM @versions WHERE RootName = 'RLDot'
        UNION ALL
        SELECT k.DotID, 0
        FROM @scope AS f JOIN dbo.RLKhoaDot AS k ON k.ID = f.ID WHERE f.RootName = 'RLKhoaDot'
    ) AS affected GROUP BY affected.ID;

    DECLARE @rootOrder TABLE (RootName varchar(16) PRIMARY KEY, Position tinyint NOT NULL);
    INSERT @rootOrder (RootName, Position) VALUES
        ('RLDot', 1), ('RLKhoaDot', 2), ('RLLopDot', 3), ('RLPhieu', 4), ('RLHopLop', 5);

    -- Point seeks take the locks in cursor order regardless of the DML plan.
    -- Write locks apply to anything whose version changes and to the existing V26 class guard.
    -- Shared locks on unchanged ancestors let independent class writes share a round.
    DECLARE @root varchar(16), @id bigint, @locked bigint, @writeLock tinyint;
    DECLARE rootLocks CURSOR LOCAL FAST_FORWARD FOR
        SELECT s.RootName, s.ID, s.WriteLock
        FROM @scope AS s JOIN @rootOrder AS o ON o.RootName = s.RootName
        ORDER BY o.Position, s.ID;
    OPEN rootLocks;
    FETCH NEXT FROM rootLocks INTO @root, @id, @writeLock;
    WHILE @@FETCH_STATUS = 0
    BEGIN
        SET @locked = NULL;
        IF @root = 'RLDot'
        BEGIN
            IF @writeLock = 1
                SELECT @locked = ID FROM dbo.RLDot WITH (UPDLOCK, HOLDLOCK, INDEX(PK_RLDot)) WHERE ID = @id;
            ELSE
                SELECT @locked = ID FROM dbo.RLDot WITH (HOLDLOCK, INDEX(PK_RLDot)) WHERE ID = @id;
        END
        ELSE IF @root = 'RLKhoaDot'
        BEGIN
            IF @writeLock = 1
                SELECT @locked = ID FROM dbo.RLKhoaDot WITH (UPDLOCK, HOLDLOCK, INDEX(PK_RLKhoaDot)) WHERE ID = @id;
            ELSE
                SELECT @locked = ID FROM dbo.RLKhoaDot WITH (HOLDLOCK, INDEX(PK_RLKhoaDot)) WHERE ID = @id;
        END
        ELSE IF @root = 'RLLopDot'
        BEGIN
            IF @writeLock = 1
                SELECT @locked = ID FROM dbo.RLLopDot WITH (UPDLOCK, HOLDLOCK, INDEX(PK_RLLopDot)) WHERE ID = @id;
            ELSE
                SELECT @locked = ID FROM dbo.RLLopDot WITH (HOLDLOCK, INDEX(PK_RLLopDot)) WHERE ID = @id;
        END
        ELSE IF @root = 'RLPhieu'
        BEGIN
            -- Score details already own their DML lock. An ordered caller
            -- holds its ballot before DML; an unordered caller must not wait here.
            IF @lockClassForBallotWrite = 0
                SELECT @locked = ID FROM dbo.RLPhieu WITH (UPDLOCK, HOLDLOCK, NOWAIT, INDEX(PK_RLPhieu)) WHERE ID = @id;
            ELSE
                SELECT @locked = ID FROM dbo.RLPhieu WITH (UPDLOCK, HOLDLOCK, INDEX(PK_RLPhieu)) WHERE ID = @id;
        END;

        IF @locked IS NULL
            THROW 50000, 'DRL: an aggregate root is missing while updating versions.', 1;
        FETCH NEXT FROM rootLocks INTO @root, @id, @writeLock;
    END;
    CLOSE rootLocks;
    DEALLOCATE rootLocks;

    -- Resolve the optional meeting while the class is locked, including attendance NULL ↔ value.
    -- An ad hoc meeting write may already own its row while waiting on this class.
    -- Abort conflicting attendance instead of waiting in reverse order.
    IF EXISTS (SELECT 1 FROM @versions WHERE RootName = 'RLLopDot' AND AttendanceChange = 1)
    BEGIN
        INSERT @versions (RootName, ID, AttendanceChange)
        SELECT 'RLHopLop', h.ID, 1
        FROM @versions AS c
        INNER LOOP JOIN dbo.RLHopLop AS h WITH (HOLDLOCK, NOWAIT, INDEX(UQ_RLHopLop_LopDot), FORCESEEK)
            ON h.LopDotID = c.ID
        WHERE c.RootName = 'RLLopDot' AND c.AttendanceChange = 1
          AND NOT EXISTS (SELECT 1 FROM @versions AS v WHERE v.RootName = 'RLHopLop' AND v.ID = h.ID)
        OPTION (FORCE ORDER, MAXDOP 1);
    END;

    DECLARE meetingLocks CURSOR LOCAL FAST_FORWARD FOR
        SELECT ID, AttendanceChange FROM @versions WHERE RootName = 'RLHopLop' ORDER BY ID;
    OPEN meetingLocks;
    FETCH NEXT FROM meetingLocks INTO @id, @writeLock;
    WHILE @@FETCH_STATUS = 0
    BEGIN
        SET @locked = NULL;
        IF @writeLock = 1
            SELECT @locked = ID FROM dbo.RLHopLop WITH (UPDLOCK, HOLDLOCK, NOWAIT, INDEX(PK_RLHopLop)) WHERE ID = @id;
        ELSE
            SELECT @locked = ID FROM dbo.RLHopLop WITH (UPDLOCK, HOLDLOCK, INDEX(PK_RLHopLop)) WHERE ID = @id;
        IF @locked IS NULL
            THROW 50000, 'DRL: an aggregate root is missing while updating versions.', 1;
        FETCH NEXT FROM meetingLocks INTO @id, @writeLock;
    END;
    CLOSE meetingLocks;
    DEALLOCATE meetingLocks;

    DECLARE companionLocks CURSOR LOCAL FAST_FORWARD FOR
        SELECT v.RootName, v.ID
        FROM @versions AS v JOIN @rootOrder AS o ON o.RootName = v.RootName
        WHERE v.CreateVersion = 0
        ORDER BY o.Position, v.ID;
    OPEN companionLocks;
    FETCH NEXT FROM companionLocks INTO @root, @id;
    WHILE @@FETCH_STATUS = 0
    BEGIN
        SET @locked = NULL;
        IF @root = 'RLDot'
            SELECT @locked = DotID FROM dbo.RLDotPhienBan WITH (UPDLOCK, HOLDLOCK, INDEX(PK_RLDotPhienBan))
            WHERE DotID = @id;
        ELSE IF @root = 'RLKhoaDot'
            SELECT @locked = KhoaDotID FROM dbo.RLKhoaDotPhienBan WITH (UPDLOCK, HOLDLOCK, INDEX(PK_RLKhoaDotPhienBan))
            WHERE KhoaDotID = @id;
        ELSE IF @root = 'RLLopDot'
            SELECT @locked = LopDotID FROM dbo.RLLopDotPhienBan WITH (UPDLOCK, HOLDLOCK, INDEX(PK_RLLopDotPhienBan))
            WHERE LopDotID = @id;
        ELSE IF @root = 'RLPhieu'
            SELECT @locked = PhieuID FROM dbo.RLPhieuPhienBan WITH (UPDLOCK, HOLDLOCK, INDEX(PK_RLPhieuPhienBan))
            WHERE PhieuID = @id;
        ELSE IF @root = 'RLHopLop'
            SELECT @locked = HopLopID FROM dbo.RLHopLopPhienBan WITH (UPDLOCK, HOLDLOCK, INDEX(PK_RLHopLopPhienBan))
            WHERE HopLopID = @id;

        IF @locked IS NULL
            THROW 50000, 'DRL: an aggregate companion is missing while updating versions.', 1;
        FETCH NEXT FROM companionLocks INTO @root, @id;
    END;
    CLOSE companionLocks;
    DEALLOCATE companionLocks;

    INSERT dbo.RLDotPhienBan (DotID)
    SELECT ID FROM @versions WHERE RootName = 'RLDot' AND CreateVersion = 1;
    UPDATE v SET LanGhi = LanGhi + 1
    FROM dbo.RLDotPhienBan AS v
    JOIN @versions AS s ON s.RootName = 'RLDot' AND s.ID = v.DotID
    WHERE s.CreateVersion = 0;

    INSERT dbo.RLKhoaDotPhienBan (KhoaDotID)
    SELECT ID FROM @versions WHERE RootName = 'RLKhoaDot' AND CreateVersion = 1;
    UPDATE v SET LanGhi = LanGhi + 1
    FROM dbo.RLKhoaDotPhienBan AS v
    JOIN @versions AS s ON s.RootName = 'RLKhoaDot' AND s.ID = v.KhoaDotID
    WHERE s.CreateVersion = 0;

    INSERT dbo.RLLopDotPhienBan (LopDotID)
    SELECT ID FROM @versions WHERE RootName = 'RLLopDot' AND CreateVersion = 1;
    UPDATE v SET LanGhi = LanGhi + 1
    FROM dbo.RLLopDotPhienBan AS v
    JOIN @versions AS s ON s.RootName = 'RLLopDot' AND s.ID = v.LopDotID
    WHERE s.CreateVersion = 0;

    INSERT dbo.RLPhieuPhienBan (PhieuID)
    SELECT ID FROM @versions WHERE RootName = 'RLPhieu' AND CreateVersion = 1;
    UPDATE v SET LanGhi = LanGhi + 1
    FROM dbo.RLPhieuPhienBan AS v
    JOIN @versions AS s ON s.RootName = 'RLPhieu' AND s.ID = v.PhieuID
    WHERE s.CreateVersion = 0;

    INSERT dbo.RLHopLopPhienBan (HopLopID)
    SELECT ID FROM @versions WHERE RootName = 'RLHopLop' AND CreateVersion = 1;
    UPDATE v SET LanGhi = LanGhi + 1
    FROM dbo.RLHopLopPhienBan AS v
    JOIN @versions AS s ON s.RootName = 'RLHopLop' AND s.ID = v.HopLopID
    WHERE s.CreateVersion = 0;
END;
GO

CREATE TRIGGER dbo.TR_RLDot_Companion ON dbo.RLDot AFTER INSERT, UPDATE AS
BEGIN
    SET NOCOUNT ON;
    SET ROWCOUNT 0;
    DECLARE @changes TABLE (RootName varchar(16), ID bigint, CreateVersion bit DEFAULT 0, AttendanceChange bit DEFAULT 0,
        PRIMARY KEY (RootName, ID));
    INSERT @changes (RootName, ID, CreateVersion)
    SELECT 'RLDot', i.ID, CASE WHEN d.ID IS NULL THEN 1 ELSE 0 END
    FROM inserted AS i LEFT JOIN deleted AS d ON d.ID = i.ID;
    DECLARE @versionChanges nvarchar(max) = (
        SELECT RootName, ID, CreateVersion, AttendanceChange FROM @changes FOR JSON PATH
    );
    EXEC dbo.RL_TouchAggregateVersions @versionChanges;
END;
GO

CREATE TRIGGER dbo.TR_RLKhoaDot_Companion ON dbo.RLKhoaDot AFTER INSERT, UPDATE, DELETE AS
BEGIN
    SET NOCOUNT ON;
    SET ROWCOUNT 0;
    DECLARE @changes TABLE (RootName varchar(16), ID bigint, CreateVersion bit DEFAULT 0, AttendanceChange bit DEFAULT 0,
        PRIMARY KEY (RootName, ID));
    INSERT @changes (RootName, ID, CreateVersion)
    SELECT 'RLKhoaDot', i.ID, CASE WHEN d.ID IS NULL THEN 1 ELSE 0 END
    FROM inserted AS i LEFT JOIN deleted AS d ON d.ID = i.ID;

    INSERT @changes (RootName, ID)
    SELECT DISTINCT 'RLDot', parent.ID
    FROM inserted AS i FULL JOIN deleted AS d ON d.ID = i.ID
    CROSS APPLY (VALUES (i.DotID), (d.DotID)) AS parent(ID)
    WHERE parent.ID IS NOT NULL
      AND (i.ID IS NULL OR d.ID IS NULL OR i.DotID <> d.DotID OR i.KhoaID <> d.KhoaID);

    DECLARE @versionChanges nvarchar(max) = (
        SELECT RootName, ID, CreateVersion, AttendanceChange FROM @changes FOR JSON PATH
    );
    EXEC dbo.RL_TouchAggregateVersions @versionChanges;
END;
GO

CREATE TRIGGER dbo.TR_RLLopDot_Companion ON dbo.RLLopDot AFTER INSERT, UPDATE, DELETE AS
BEGIN
    SET NOCOUNT ON;
    SET ROWCOUNT 0;
    DECLARE @changes TABLE (RootName varchar(16), ID bigint, CreateVersion bit DEFAULT 0, AttendanceChange bit DEFAULT 0,
        PRIMARY KEY (RootName, ID));
    INSERT @changes (RootName, ID, CreateVersion)
    SELECT 'RLLopDot', i.ID, CASE WHEN d.ID IS NULL THEN 1 ELSE 0 END
    FROM inserted AS i LEFT JOIN deleted AS d ON d.ID = i.ID;

    INSERT @changes (RootName, ID)
    SELECT DISTINCT 'RLKhoaDot', parent.ID
    FROM inserted AS i FULL JOIN deleted AS d ON d.ID = i.ID
    CROSS APPLY (VALUES (i.KhoaDotID), (d.KhoaDotID)) AS parent(ID)
    WHERE parent.ID IS NOT NULL
      AND (i.ID IS NULL OR d.ID IS NULL OR i.KhoaDotID <> d.KhoaDotID OR i.LopID <> d.LopID);

    INSERT @changes (RootName, ID)
    SELECT DISTINCT 'RLDot', k.DotID
    FROM @changes AS a JOIN dbo.RLKhoaDot AS k ON k.ID = a.ID WHERE a.RootName = 'RLKhoaDot';

    DECLARE @versionChanges nvarchar(max) = (
        SELECT RootName, ID, CreateVersion, AttendanceChange FROM @changes FOR JSON PATH
    );
    EXEC dbo.RL_TouchAggregateVersions @versionChanges;
END;
GO

CREATE TRIGGER dbo.TR_RLPhieu_Companion ON dbo.RLPhieu AFTER INSERT, UPDATE, DELETE AS
BEGIN
    SET NOCOUNT ON;
    SET ROWCOUNT 0;
    DECLARE @changes TABLE (RootName varchar(16), ID bigint, CreateVersion bit DEFAULT 0, AttendanceChange bit DEFAULT 0,
        PRIMARY KEY (RootName, ID));
    INSERT @changes (RootName, ID, CreateVersion)
    SELECT 'RLPhieu', i.ID, CASE WHEN d.ID IS NULL THEN 1 ELSE 0 END
    FROM inserted AS i LEFT JOIN deleted AS d ON d.ID = i.ID;

    DECLARE @membership TABLE (ID bigint PRIMARY KEY);
    INSERT @membership (ID)
    SELECT DISTINCT parent.ID
    FROM inserted AS i FULL JOIN deleted AS d ON d.ID = i.ID
    CROSS APPLY (VALUES (i.LopDotID), (d.LopDotID)) AS parent(ID)
    WHERE parent.ID IS NOT NULL
      AND (i.ID IS NULL OR d.ID IS NULL OR i.LopDotID <> d.LopDotID OR i.SinhVienID <> d.SinhVienID);

    DECLARE @attendance TABLE (ID bigint PRIMARY KEY);
    INSERT @attendance (ID)
    SELECT DISTINCT parent.ID
    FROM inserted AS i FULL JOIN deleted AS d ON d.ID = i.ID
    CROSS APPLY (VALUES (i.LopDotID), (d.LopDotID)) AS parent(ID)
    WHERE parent.ID IS NOT NULL AND EXISTS (SELECT i.ThamDuHop EXCEPT SELECT d.ThamDuHop);

    INSERT @changes (RootName, ID, AttendanceChange)
    SELECT 'RLLopDot', COALESCE(m.ID, a.ID), CASE WHEN a.ID IS NULL THEN 0 ELSE 1 END
    FROM @membership AS m FULL JOIN @attendance AS a ON a.ID = m.ID;

    INSERT @changes (RootName, ID)
    SELECT DISTINCT 'RLDot', k.DotID
    FROM @membership AS m JOIN dbo.RLLopDot AS l ON l.ID = m.ID
    JOIN dbo.RLKhoaDot AS k ON k.ID = l.KhoaDotID;

    DECLARE @versionChanges nvarchar(max) = (
        SELECT RootName, ID, CreateVersion, AttendanceChange FROM @changes FOR JSON PATH
    );
    EXEC dbo.RL_TouchAggregateVersions @versionChanges, @lockClassForBallotWrite = 1;
END;
GO

CREATE TRIGGER dbo.TR_RLPhieuDiemCT_Companion ON dbo.RLPhieuDiemCT AFTER INSERT, UPDATE, DELETE AS
BEGIN
    SET NOCOUNT ON;
    SET ROWCOUNT 0;
    DECLARE @changes TABLE (RootName varchar(16), ID bigint, CreateVersion bit DEFAULT 0, AttendanceChange bit DEFAULT 0,
        PRIMARY KEY (RootName, ID));
    INSERT @changes (RootName, ID)
    SELECT 'RLPhieu', PhieuID FROM inserted
    UNION SELECT 'RLPhieu', PhieuID FROM deleted;
    DECLARE @versionChanges nvarchar(max) = (
        SELECT RootName, ID, CreateVersion, AttendanceChange FROM @changes FOR JSON PATH
    );
    EXEC dbo.RL_TouchAggregateVersions @versionChanges;
END;
GO

CREATE TRIGGER dbo.TR_RLHopLop_Companion ON dbo.RLHopLop AFTER INSERT, UPDATE, DELETE AS
BEGIN
    SET NOCOUNT ON;
    SET ROWCOUNT 0;
    DECLARE @changes TABLE (RootName varchar(16), ID bigint, CreateVersion bit DEFAULT 0, AttendanceChange bit DEFAULT 0,
        PRIMARY KEY (RootName, ID));
    INSERT @changes (RootName, ID, CreateVersion)
    SELECT 'RLHopLop', i.ID, CASE WHEN d.ID IS NULL THEN 1 ELSE 0 END
    FROM inserted AS i LEFT JOIN deleted AS d ON d.ID = i.ID;
    INSERT @changes (RootName, ID)
    SELECT 'RLLopDot', LopDotID FROM inserted
    UNION SELECT 'RLLopDot', LopDotID FROM deleted;
    DECLARE @versionChanges nvarchar(max) = (
        SELECT RootName, ID, CreateVersion, AttendanceChange FROM @changes FOR JSON PATH
    );
    EXEC dbo.RL_TouchAggregateVersions @versionChanges;
END;
GO

CREATE TRIGGER dbo.TR_RLVanBanKy_Companion ON dbo.RLVanBanKy AFTER INSERT, UPDATE, DELETE AS
BEGIN
    SET NOCOUNT ON;
    SET ROWCOUNT 0;
    DECLARE @changes TABLE (RootName varchar(16), ID bigint, CreateVersion bit DEFAULT 0, AttendanceChange bit DEFAULT 0,
        PRIMARY KEY (RootName, ID));
    INSERT @changes (RootName, ID)
    SELECT 'RLLopDot', LopDotID FROM inserted
    UNION SELECT 'RLLopDot', LopDotID FROM deleted;
    DECLARE @versionChanges nvarchar(max) = (
        SELECT RootName, ID, CreateVersion, AttendanceChange FROM @changes FOR JSON PATH
    );
    EXEC dbo.RL_TouchAggregateVersions @versionChanges;
END;
GO

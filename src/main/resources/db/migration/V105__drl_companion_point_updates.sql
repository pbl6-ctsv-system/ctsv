-- DRL-103.9: keep the companion update on the same key and in the same order as its lock.
-- On small catalogs, a joined target update can scan across unrelated locked companions.
SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
GO
ALTER PROCEDURE dbo.RL_TouchAggregateVersions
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

    DECLARE @createVersion bit, @touched int;
    DECLARE companionWrites CURSOR LOCAL FAST_FORWARD FOR
        SELECT v.RootName, v.ID, v.CreateVersion
        FROM @versions AS v JOIN @rootOrder AS o ON o.RootName = v.RootName
        ORDER BY o.Position, v.ID;
    OPEN companionWrites;
    FETCH NEXT FROM companionWrites INTO @root, @id, @createVersion;
    WHILE @@FETCH_STATUS = 0
    BEGIN
        SET @touched = 0;
        IF @root = 'RLDot'
        BEGIN
            IF @createVersion = 1
                INSERT dbo.RLDotPhienBan (DotID) VALUES (@id);
            ELSE
                UPDATE dbo.RLDotPhienBan WITH (ROWLOCK)
                SET LanGhi = LanGhi + 1 WHERE DotID = @id;
            SET @touched = @@ROWCOUNT;
        END
        ELSE IF @root = 'RLKhoaDot'
        BEGIN
            IF @createVersion = 1
                INSERT dbo.RLKhoaDotPhienBan (KhoaDotID) VALUES (@id);
            ELSE
                UPDATE dbo.RLKhoaDotPhienBan WITH (ROWLOCK)
                SET LanGhi = LanGhi + 1 WHERE KhoaDotID = @id;
            SET @touched = @@ROWCOUNT;
        END
        ELSE IF @root = 'RLLopDot'
        BEGIN
            IF @createVersion = 1
                INSERT dbo.RLLopDotPhienBan (LopDotID) VALUES (@id);
            ELSE
                UPDATE dbo.RLLopDotPhienBan WITH (ROWLOCK)
                SET LanGhi = LanGhi + 1 WHERE LopDotID = @id;
            SET @touched = @@ROWCOUNT;
        END
        ELSE IF @root = 'RLPhieu'
        BEGIN
            IF @createVersion = 1
                INSERT dbo.RLPhieuPhienBan (PhieuID) VALUES (@id);
            ELSE
                UPDATE dbo.RLPhieuPhienBan WITH (ROWLOCK)
                SET LanGhi = LanGhi + 1 WHERE PhieuID = @id;
            SET @touched = @@ROWCOUNT;
        END
        ELSE IF @root = 'RLHopLop'
        BEGIN
            IF @createVersion = 1
                INSERT dbo.RLHopLopPhienBan (HopLopID) VALUES (@id);
            ELSE
                UPDATE dbo.RLHopLopPhienBan WITH (ROWLOCK)
                SET LanGhi = LanGhi + 1 WHERE HopLopID = @id;
            SET @touched = @@ROWCOUNT;
        END

        IF @touched <> 1
            THROW 50000, 'DRL: an aggregate companion is missing while updating versions.', 1;
        FETCH NEXT FROM companionWrites INTO @root, @id, @createVersion;
    END;
    CLOSE companionWrites;
    DEALLOCATE companionWrites;
END;
GO

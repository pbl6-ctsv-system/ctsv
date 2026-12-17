-- DRL-M2: round schedules, personal deadlines, class closure/GVCN guards, round receipts and aggregate versions.
SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;

ALTER TABLE dbo.RLDot DROP CONSTRAINT CK_RLDot_Lich;
ALTER TABLE dbo.RLDot ALTER COLUMN BatDauKhoa datetimeoffset(7) NULL;
ALTER TABLE dbo.RLDot ALTER COLUMN KetThucKhoa datetimeoffset(7) NULL;
ALTER TABLE dbo.RLDot WITH CHECK ADD CONSTRAINT CK_RLDot_Lich CHECK (
    BatDauSV < KetThucSV AND KetThucSV <= BatDauLop AND BatDauLop < KetThucLop
    AND ((BatDauKhoa IS NULL AND KetThucKhoa IS NULL)
        OR (BatDauKhoa IS NOT NULL AND KetThucKhoa IS NOT NULL AND BatDauKhoa < KetThucKhoa))
);

ALTER TABLE dbo.RLLopDot ADD
    NgayChotLop datetimeoffset(7) NULL,
    XacNhanGVCN bit NOT NULL CONSTRAINT DF_RLLopDot_XacNhanGVCN DEFAULT 0,
    NgayXNGVCN datetimeoffset(7) NULL,
    NgayKhoaKy datetimeoffset(7) NULL,
    CONSTRAINT CK_RLLopDot_XacNhanGVCN CHECK (
        (XacNhanGVCN = 0 AND NgayXNGVCN IS NULL)
        OR (XacNhanGVCN = 1 AND NgayXNGVCN IS NOT NULL)
    );

ALTER TABLE dbo.RLPhieu ADD
    HanGiaHanSV datetimeoffset(7) NULL,
    TongDiemLopChot decimal(5,2) NULL,
    NguonDiemLopChot nvarchar(32) NULL,
    CONSTRAINT CK_RLPhieu_DiemChot CHECK (
        (TongDiemLopChot IS NULL AND NguonDiemLopChot IS NULL)
        OR (TongDiemLopChot IS NOT NULL AND NguonDiemLopChot IS NOT NULL AND (
            (CONVERT(varbinary(64), NguonDiemLopChot) = CONVERT(varbinary(64), N'KHONG_TU_DANH_GIA') AND TongDiemLopChot = 0
                AND XacNhanSV = 0 AND XacNhanLop = 0 AND KhongDanhGia = 0)
            OR (CONVERT(varbinary(64), NguonDiemLopChot) = CONVERT(varbinary(64), N'LT_CHAM') AND TongDiemLopChot >= 0
                AND XacNhanSV = 1 AND XacNhanLop = 1)
        ))
    );

-- V17 allowed class-only confirmations. Preserve legacy rows and enforce
-- the new relationship on new writes. A fresh installation trusts the CHECK.
IF EXISTS (SELECT 1 FROM dbo.RLPhieu WHERE XacNhanLop = 1 AND XacNhanSV = 0)
    ALTER TABLE dbo.RLPhieu WITH NOCHECK ADD CONSTRAINT CK_RLPhieu_XacNhanTuanTu
        CHECK (XacNhanLop = 0 OR XacNhanSV = 1);
ELSE
    ALTER TABLE dbo.RLPhieu WITH CHECK ADD CONSTRAINT CK_RLPhieu_XacNhanTuanTu
        CHECK (XacNhanLop = 0 OR XacNhanSV = 1);

-- Shared audit owner approved the filtered uniqueness for this DRL event.
CREATE UNIQUE INDEX UX_nhat_ky_thao_tac_RL_CHOT_LOP
    ON dbo.nhat_ky_thao_tac (doi_tuong_id)
    WHERE loai_doi_tuong = N'RLLopDot' AND hanh_dong = N'RL_CHOT_LOP';

CREATE TABLE dbo.RLDotBienNhan (
    NguoiDungID bigint NOT NULL REFERENCES dbo.nguoi_dung(id),
    MaChongTrung uniqueidentifier NOT NULL,
    MaBamYeuCau binary(32) NOT NULL,
    DotID bigint NOT NULL REFERENCES dbo.RLDot(ID),
    ThoiDiemTao datetimeoffset(7) NOT NULL CONSTRAINT DF_RLDotBienNhan_ThoiDiem
        DEFAULT (TODATETIMEOFFSET(SYSUTCDATETIME(), '+00:00')),
    CONSTRAINT PK_RLDotBienNhan PRIMARY KEY (NguoiDungID, MaChongTrung),
    CONSTRAINT UQ_RLDotBienNhan_Dot UNIQUE (DotID)
);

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

-- Backfill only metadata, including legacy frozen/published roots.
INSERT dbo.RLDotPhienBan (DotID) SELECT ID FROM dbo.RLDot;
INSERT dbo.RLKhoaDotPhienBan (KhoaDotID) SELECT ID FROM dbo.RLKhoaDot;
INSERT dbo.RLLopDotPhienBan (LopDotID) SELECT ID FROM dbo.RLLopDot;
INSERT dbo.RLPhieuPhienBan (PhieuID) SELECT ID FROM dbo.RLPhieu;
INSERT dbo.RLHopLopPhienBan (HopLopID) SELECT ID FROM dbo.RLHopLop;
GO

CREATE TRIGGER dbo.TR_RLDot_BaoVeLich ON dbo.RLDot AFTER UPDATE AS
BEGIN
    SET NOCOUNT ON;
    SET ROWCOUNT 0;
    IF NOT (UPDATE(BatDauSV) OR UPDATE(KetThucSV) OR UPDATE(BatDauLop) OR UPDATE(KetThucLop)) RETURN;

    DECLARE @now datetimeoffset(7) = SYSUTCDATETIME();
    IF EXISTS (
        SELECT 1
        FROM inserted AS i JOIN deleted AS old ON old.ID = i.ID
        WHERE old.TrangThai <> 2 AND @now >= old.BatDauLop
          AND (i.BatDauSV <> old.BatDauSV OR i.KetThucSV <> old.KetThucSV
              OR i.BatDauLop <> old.BatDauLop OR i.KetThucLop < old.KetThucLop)
    )
        THROW 51719, 'DRL: the active class scoring schedule can only be extended.', 1;

    IF EXISTS (
        SELECT 1
        FROM inserted AS i JOIN deleted AS old ON old.ID = i.ID
        -- The round X lock excludes ordered callers. Fail fast if raw DML
        -- already owns a descendant lock and could be waiting on this round.
        JOIN dbo.RLKhoaDot AS k WITH (HOLDLOCK, NOWAIT) ON k.DotID = i.ID
        JOIN dbo.RLLopDot AS l WITH (HOLDLOCK, NOWAIT) ON l.KhoaDotID = k.ID
        JOIN dbo.RLPhieu AS p WITH (HOLDLOCK, NOWAIT) ON p.LopDotID = l.ID
        WHERE old.TrangThai <> 2
          AND (i.BatDauSV <> old.BatDauSV OR i.KetThucLop <> old.KetThucLop)
          AND l.NgayChotLop IS NULL AND l.NgayLapHoSo IS NULL
          AND p.XacNhanSV = 0 AND p.HanGiaHanSV > @now
          AND (i.KetThucLop < p.HanGiaHanSV OR i.BatDauSV >= p.HanGiaHanSV
              OR (old.BatDauSV <= @now AND i.BatDauSV > @now))
    )
        THROW 51719, 'DRL: the schedule would cut an active personal deadline.', 1;
END;
GO

CREATE TRIGGER dbo.TR_RLLopDot_ChotLop ON dbo.RLLopDot AFTER INSERT, UPDATE, DELETE AS
BEGIN
    SET NOCOUNT ON;
    SET ROWCOUNT 0;

    IF EXISTS (
        SELECT 1 FROM deleted AS old LEFT JOIN inserted AS i ON old.ID = i.ID
        WHERE (old.NgayChotLop IS NOT NULL AND
                   EXISTS (SELECT CONVERT(varbinary(16), old.NgayChotLop)
                           EXCEPT SELECT CONVERT(varbinary(16), i.NgayChotLop)))
           OR (i.ID IS NULL AND old.NgayLapHoSo IS NULL AND old.NgayGuiKhoa IS NOT NULL)
           OR (i.ID IS NOT NULL AND (i.XacNhanGVCN < old.XacNhanGVCN
               OR (old.NgayXNGVCN IS NOT NULL AND
                   EXISTS (SELECT CONVERT(varbinary(16), old.NgayXNGVCN)
                           EXCEPT SELECT CONVERT(varbinary(16), i.NgayXNGVCN)))
               OR (old.NgayGuiKhoa IS NOT NULL AND
                   EXISTS (SELECT CONVERT(varbinary(16), old.NgayGuiKhoa)
                           EXCEPT SELECT CONVERT(varbinary(16), i.NgayGuiKhoa)))
               OR (old.NgayKhoaKy IS NOT NULL AND
                   EXISTS (SELECT CONVERT(varbinary(16), old.NgayKhoaKy)
                           EXCEPT SELECT CONVERT(varbinary(16), i.NgayKhoaKy)))))
    )
        THROW 51718, 'DRL: class workflow milestones cannot be removed or replaced.', 1;

    IF EXISTS (
        SELECT 1 FROM inserted AS i LEFT JOIN deleted AS old ON old.ID = i.ID
        WHERE (i.NgayLapHoSo IS NOT NULL AND old.NgayLapHoSo IS NULL AND i.NgayChotLop IS NULL)
           OR (i.NgayLapHoSo IS NULL AND
               ((i.XacNhanGVCN = 1 AND COALESCE(old.XacNhanGVCN, 0) = 0)
                OR (i.NgayGuiKhoa IS NOT NULL AND old.NgayGuiKhoa IS NULL)))
           OR (i.NgayKhoaKy IS NOT NULL AND old.NgayKhoaKy IS NULL AND i.NgayGuiKhoa IS NULL)
    )
        THROW 51718, 'DRL: class workflow milestones must follow their prerequisites.', 1;

    DECLARE @closing TABLE (ID bigint PRIMARY KEY, DotID bigint NOT NULL);
    INSERT @closing (ID, DotID)
    SELECT i.ID, k.DotID
    FROM inserted AS i LEFT JOIN deleted AS old ON old.ID = i.ID
    JOIN dbo.RLKhoaDot AS k ON k.ID = i.KhoaDotID
    WHERE i.NgayChotLop IS NOT NULL AND old.NgayChotLop IS NULL;

    IF NOT EXISTS (SELECT 1 FROM @closing) RETURN;
    DECLARE @windows TABLE (ID bigint PRIMARY KEY, BatDauLop datetimeoffset(7) NOT NULL,
        LastPendingDeadline datetimeoffset(7) NULL);
    INSERT @windows (ID, BatDauLop, LastPendingDeadline)
    SELECT c.ID, d.BatDauLop, pending.LastDeadline
    FROM @closing AS c
    JOIN dbo.RLDot AS d WITH (HOLDLOCK, NOWAIT) ON d.ID = c.DotID
    OUTER APPLY (
        SELECT TOP (1) GREATEST(d.KetThucSV, p.HanGiaHanSV) AS LastDeadline
        FROM dbo.RLPhieu AS p WITH (HOLDLOCK, NOWAIT)
        WHERE p.LopDotID = c.ID AND p.XacNhanSV = 0
        ORDER BY LastDeadline DESC
    ) AS pending;

    DECLARE @now datetimeoffset(7) = SYSUTCDATETIME();
    IF EXISTS (
        SELECT 1 FROM @windows WHERE @now < BatDauLop OR LastPendingDeadline > @now
    )
        THROW 51719, 'DRL: the class cannot close before scoring starts or while a student deadline is active.', 1;

    IF EXISTS (
        SELECT 1 FROM @closing AS c WHERE NOT EXISTS (
            SELECT 1 FROM dbo.nhat_ky_thao_tac AS audit WITH (HOLDLOCK)
            WHERE audit.loai_doi_tuong = N'RLLopDot' AND audit.hanh_dong = N'RL_CHOT_LOP'
              AND audit.doi_tuong_id = CONVERT(nvarchar(128), c.ID)
        )
    )
        THROW 51718, 'DRL: closing a class requires its audit event.', 1;

    IF EXISTS (
        SELECT 1
        FROM @closing AS c JOIN dbo.RLDot AS d ON d.ID = c.DotID
        JOIN dbo.RLPhieu AS p WITH (HOLDLOCK, NOWAIT) ON p.LopDotID = c.ID
        WHERE p.NguonDiemLopChot IS NULL OR (p.NguonDiemLopChot = N'LT_CHAM' AND (
            EXISTS (
                SELECT 1 FROM dbo.RLBieuMauCT AS ct
                JOIN dbo.RLNhomTieuChi AS n ON n.ID = ct.NhomTieuChiID
                WHERE n.BieuMauID = d.BieuMauID AND ct.LoaiDong = 0
                  AND NOT EXISTS (
                      SELECT 1 FROM dbo.RLPhieuDiemCT AS s WITH (HOLDLOCK, NOWAIT)
                      WHERE s.PhieuID = p.ID AND s.BieuMauCTID = ct.ID AND s.DiemLop IS NOT NULL
                  )
            )
            OR p.TongDiemLopChot IS DISTINCT FROM (
                SELECT SUM(s.DiemLop) FROM dbo.RLPhieuDiemCT AS s WITH (HOLDLOCK, NOWAIT) WHERE s.PhieuID = p.ID
            )
        ))
    )
        THROW 51718, 'DRL: class closure requires valid snapshots for all ballots.', 1;
END;
GO

CREATE TRIGGER dbo.TR_RLPhieu_HanVaChotLop ON dbo.RLPhieu AFTER INSERT, UPDATE, DELETE AS
BEGIN
    SET NOCOUNT ON;
    SET ROWCOUNT 0;
    -- Hold deadlines read from the round before acquiring the V26 class lock.
    -- An unordered write already holds its ballot lock when the trigger runs.
    DECLARE @windows TABLE (LopDotID bigint PRIMARY KEY, TrangThai tinyint NOT NULL,
        KetThucSV datetimeoffset(7) NOT NULL, KetThucLop datetimeoffset(7) NOT NULL);
    IF UPDATE(HanGiaHanSV)
        INSERT @windows (LopDotID, TrangThai, KetThucSV, KetThucLop)
        SELECT l.ID, d.TrangThai, d.KetThucSV, d.KetThucLop
        FROM (SELECT DISTINCT i.LopDotID FROM inserted AS i LEFT JOIN deleted AS old ON old.ID = i.ID
              WHERE EXISTS (SELECT i.HanGiaHanSV EXCEPT SELECT old.HanGiaHanSV)) AS affected
        JOIN dbo.RLLopDot AS l ON l.ID = affected.LopDotID
        JOIN dbo.RLKhoaDot AS k ON k.ID = l.KhoaDotID
        JOIN dbo.RLDot AS d WITH (HOLDLOCK, NOWAIT, INDEX(PK_RLDot)) ON d.ID = k.DotID;

    -- Take the same class lock as V26 before checking either side of a write.
    DECLARE @classes TABLE (ID bigint PRIMARY KEY, NgayChotLop datetimeoffset(7) NULL,
        NgayLapHoSo datetimeoffset(7) NULL);
    INSERT @classes (ID, NgayChotLop, NgayLapHoSo)
    SELECT l.ID, l.NgayChotLop, l.NgayLapHoSo
    FROM dbo.RLLopDot AS l WITH (UPDLOCK, HOLDLOCK)
    JOIN (SELECT LopDotID FROM inserted UNION SELECT LopDotID FROM deleted) AS a ON a.LopDotID = l.ID;

    DECLARE @attendanceColumn int = COLUMNPROPERTY(OBJECT_ID(N'dbo.RLPhieu'), N'ThamDuHop', 'ColumnID');
    DECLARE @written varbinary(128) = COLUMNS_UPDATED();
    DECLARE @attendanceByte int = (@attendanceColumn + 7) / 8;
    DECLARE @onlyAttendance varbinary(128) =
        CONVERT(varbinary(128), REPLICATE(CHAR(0), @attendanceByte - 1))
        + CONVERT(binary(1), POWER(2, (@attendanceColumn - 1) % 8))
        + CONVERT(varbinary(128), REPLICATE(CHAR(0), DATALENGTH(@written) - @attendanceByte));

    -- Leave the post-dossier freeze and its error code to the V26 trigger.
    IF EXISTS (
        SELECT 1 FROM deleted AS old FULL JOIN inserted AS i ON old.ID = i.ID
        JOIN @classes AS l ON l.ID IN (old.LopDotID, i.LopDotID)
        WHERE l.NgayLapHoSo IS NULL AND l.NgayChotLop IS NOT NULL
          AND (i.ID IS NULL OR old.ID IS NULL OR @onlyAttendance IS NULL OR @written <> @onlyAttendance)
    )
        THROW 51718, 'DRL: only attendance can change after class closure.', 1;

    DECLARE @now datetimeoffset(7) = SYSUTCDATETIME();
    IF EXISTS (
        SELECT 1 FROM inserted AS i LEFT JOIN deleted AS old ON old.ID = i.ID
        JOIN @classes AS l ON l.ID = i.LopDotID
        JOIN @windows AS d ON d.LopDotID = l.ID
        WHERE l.NgayLapHoSo IS NULL AND d.TrangThai <> 2
          AND EXISTS (SELECT i.HanGiaHanSV EXCEPT SELECT old.HanGiaHanSV)
          AND (i.XacNhanSV = 1 OR old.XacNhanSV = 1 OR
              (i.HanGiaHanSV IS NOT NULL AND
                  (i.HanGiaHanSV <= GREATEST(@now, d.KetThucSV) OR i.HanGiaHanSV > d.KetThucLop)))
    )
        THROW 51719, 'DRL: the personal deadline is outside the permitted range or the student already confirmed.', 1;
END;
GO

ALTER TRIGGER dbo.TR_RLPhieuDiemCT_Diem ON dbo.RLPhieuDiemCT AFTER INSERT, UPDATE, DELETE AS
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
                  OR i.DiemCN > ROUND(c.DiemToiDa, 1) OR i.DiemLop > ROUND(c.DiemToiDa, 1))
        THROW 51714, 'DRL: invalid criterion, form version or criterion score.', 1;

    IF EXISTS (
        SELECT 1 FROM inserted AS i JOIN dbo.RLPhieu AS p WITH (HOLDLOCK) ON p.ID = i.PhieuID
        WHERE p.XacNhanSV = 0 AND i.DiemLop IS NOT NULL
    )
        THROW 51717, 'DRL: class scores require a confirmed self-assessment.', 1;

    IF EXISTS (
        SELECT 1 FROM (
            SELECT n.DiemToiDa AS TranNhom, m.DiemToiDa AS TranPhieu,
                   SUM(ct.DiemCN) OVER (PARTITION BY ct.PhieuID, n.ID) AS CaNhanNhom,
                   SUM(ct.DiemLop) OVER (PARTITION BY ct.PhieuID, n.ID) AS LopNhom,
                   SUM(ct.DiemCN) OVER (PARTITION BY ct.PhieuID) AS CaNhanPhieu,
                   SUM(ct.DiemLop) OVER (PARTITION BY ct.PhieuID) AS LopPhieu
            FROM dbo.RLPhieuDiemCT AS ct WITH (UPDLOCK, HOLDLOCK)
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

    -- Resolve the optional meeting while the class is locked, including attendance NULL <-> value.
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

    -- Keep companion updates on the exact PK and in the same order as their root locks.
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
        END;

        IF @touched <> 1
            THROW 50000, 'DRL: an aggregate companion is missing while updating versions.', 1;
        FETCH NEXT FROM companionWrites INTO @root, @id, @createVersion;
    END;
    CLOSE companionWrites;
    DEALLOCATE companionWrites;
END;
GO

CREATE TRIGGER dbo.TR_RLDot_Companion ON dbo.RLDot AFTER INSERT, UPDATE AS
BEGIN
    SET NOCOUNT ON;
    SET ROWCOUNT 0;
    IF NOT EXISTS (SELECT 1 FROM inserted) RETURN;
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
    IF NOT EXISTS (SELECT 1 FROM inserted) AND NOT EXISTS (SELECT 1 FROM deleted) RETURN;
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
    IF NOT EXISTS (SELECT 1 FROM inserted) AND NOT EXISTS (SELECT 1 FROM deleted) RETURN;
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
    IF NOT EXISTS (SELECT 1 FROM inserted) AND NOT EXISTS (SELECT 1 FROM deleted) RETURN;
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
    IF NOT EXISTS (SELECT 1 FROM inserted) AND NOT EXISTS (SELECT 1 FROM deleted) RETURN;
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
    IF NOT EXISTS (SELECT 1 FROM inserted) AND NOT EXISTS (SELECT 1 FROM deleted) RETURN;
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
    IF NOT EXISTS (SELECT 1 FROM inserted) AND NOT EXISTS (SELECT 1 FROM deleted) RETURN;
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

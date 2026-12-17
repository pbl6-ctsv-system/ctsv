-- DRL-M1: sealed form versions, controlled creation and durable form commands.
SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;

ALTER TABLE dbo.RLBieuMau ADD
    PhienBanGocID bigint NULL,
    DaNiemPhong bit NOT NULL CONSTRAINT DF_RLBieuMau_DaNiemPhong DEFAULT (1);

ALTER TABLE dbo.RLBieuMau WITH CHECK ADD
    CONSTRAINT FK_RLBieuMau_PhienBanGoc FOREIGN KEY (PhienBanGocID) REFERENCES dbo.RLBieuMau(ID),
    CONSTRAINT CK_RLBieuMau_PhienBanGoc CHECK (PhienBanGocID IS NULL OR PhienBanGocID <> ID);

CREATE TABLE dbo.RLBieuMauBienNhan (
    NguoiDungID bigint NOT NULL REFERENCES dbo.nguoi_dung(id),
    LoaiLenh tinyint NOT NULL CONSTRAINT CK_RLBieuMauBienNhan_Lenh CHECK (LoaiLenh IN (0,1)),
    MaChongTrung uniqueidentifier NOT NULL,
    MaBamYeuCau binary(32) NOT NULL,
    BieuMauID bigint NOT NULL REFERENCES dbo.RLBieuMau(ID),
    ThoiDiemTao datetimeoffset(7) NOT NULL CONSTRAINT DF_RLBieuMauBienNhan_ThoiDiem
        DEFAULT (TODATETIMEOFFSET(SYSUTCDATETIME(), '+00:00')),
    CONSTRAINT PK_RLBieuMauBienNhan PRIMARY KEY (NguoiDungID, LoaiLenh, MaChongTrung),
    CONSTRAINT UQ_RLBieuMauBienNhan_BieuMau UNIQUE (BieuMauID)
);

CREATE ROLE drl_form_runtime AUTHORIZATION dbo;
CREATE USER drl_form_executor WITHOUT LOGIN;
GRANT SELECT ON dbo.RLBieuMau TO drl_form_runtime;
GRANT SELECT ON dbo.RLNhomTieuChi TO drl_form_runtime;
GRANT SELECT ON dbo.RLBieuMauCT TO drl_form_runtime;
GRANT SELECT ON dbo.RLXepLoai TO drl_form_runtime;
GRANT SELECT, INSERT ON dbo.RLBieuMauBienNhan TO drl_form_runtime;
DENY INSERT, UPDATE, DELETE ON dbo.RLBieuMau TO drl_form_runtime;
DENY INSERT, UPDATE, DELETE ON dbo.RLNhomTieuChi TO drl_form_runtime;
DENY INSERT, UPDATE, DELETE ON dbo.RLBieuMauCT TO drl_form_runtime;
DENY INSERT, UPDATE, DELETE ON dbo.RLXepLoai TO drl_form_runtime;
DENY UPDATE, DELETE ON dbo.RLBieuMauBienNhan TO drl_form_runtime;

GRANT SELECT, INSERT ON dbo.RLBieuMau TO drl_form_executor;
GRANT UPDATE ON dbo.RLBieuMau (DaNiemPhong) TO drl_form_executor;
GRANT SELECT, INSERT ON dbo.RLNhomTieuChi TO drl_form_executor;
GRANT SELECT, INSERT ON dbo.RLBieuMauCT TO drl_form_executor;
GRANT SELECT, INSERT ON dbo.RLXepLoai TO drl_form_executor;
GO

ALTER TRIGGER dbo.TR_RLBieuMau_DaGhim ON dbo.RLBieuMau AFTER INSERT, UPDATE, DELETE AS
BEGIN
    SET NOCOUNT ON;
    SET ROWCOUNT 0;
    IF EXISTS (SELECT 1 FROM deleted AS m JOIN dbo.RLDot AS d WITH (HOLDLOCK) ON d.BieuMauID = m.ID)
        THROW 51704, 'DRL: the form version is pinned to a round.', 1;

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
    IF EXISTS (SELECT 1 FROM (SELECT BieuMauID FROM inserted UNION SELECT BieuMauID FROM deleted) AS m
               JOIN dbo.RLDot AS d WITH (HOLDLOCK) ON d.BieuMauID = m.BieuMauID)
        THROW 51704, 'DRL: the criterion group belongs to a pinned version.', 1;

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
    IF EXISTS (SELECT 1 FROM (SELECT NhomTieuChiID FROM inserted UNION SELECT NhomTieuChiID FROM deleted) AS c
               JOIN dbo.RLNhomTieuChi AS n ON n.ID = c.NhomTieuChiID
               JOIN dbo.RLDot AS d WITH (HOLDLOCK) ON d.BieuMauID = n.BieuMauID)
        THROW 51704, 'DRL: the criterion belongs to a pinned version.', 1;

    IF EXISTS (SELECT 1 FROM dbo.RLBieuMauCT AS child WITH (HOLDLOCK)
               JOIN dbo.RLBieuMauCT AS parent WITH (HOLDLOCK) ON parent.ID = child.TieuChiChaID
               WHERE (child.ID IN (SELECT ID FROM inserted) OR parent.ID IN (SELECT ID FROM inserted))
                 AND (parent.LoaiDong <> 0 OR parent.NhomTieuChiID <> child.NhomTieuChiID))
        THROW 51705, 'DRL: a guidance row requires a scoring criterion in the same group.', 1;

    IF EXISTS (SELECT 1 FROM (SELECT NhomTieuChiID FROM inserted UNION SELECT NhomTieuChiID FROM deleted) AS affected
               JOIN dbo.RLNhomTieuChi AS n WITH (HOLDLOCK) ON n.ID = affected.NhomTieuChiID
               JOIN dbo.RLBieuMau AS m WITH (HOLDLOCK) ON m.ID = n.BieuMauID
               WHERE m.DaNiemPhong = 1)
        THROW 51725, 'DRL: the criterion belongs to a sealed version.', 1;
END;
GO

ALTER TRIGGER dbo.TR_RLXepLoai_DaGhim ON dbo.RLXepLoai AFTER INSERT, UPDATE, DELETE AS
BEGIN
    SET NOCOUNT ON;
    SET ROWCOUNT 0;
    IF EXISTS (SELECT 1 FROM (SELECT BieuMauID FROM inserted UNION SELECT BieuMauID FROM deleted) AS m
               JOIN dbo.RLDot AS d WITH (HOLDLOCK) ON d.BieuMauID = m.BieuMauID)
        THROW 51704, 'DRL: the rating scale belongs to a pinned version.', 1;

    IF EXISTS (SELECT 1 FROM (SELECT BieuMauID FROM inserted UNION SELECT BieuMauID FROM deleted) AS affected
               JOIN dbo.RLBieuMau AS m WITH (HOLDLOCK) ON m.ID = affected.BieuMauID
               WHERE m.DaNiemPhong = 1)
        THROW 51725, 'DRL: the rating scale belongs to a sealed version.', 1;
END;
GO

ALTER TRIGGER dbo.TR_RLDot_PhienBan ON dbo.RLDot AFTER INSERT, UPDATE, DELETE AS
BEGIN
    SET NOCOUNT ON;
    SET ROWCOUNT 0;
    IF EXISTS (
        SELECT 1 FROM deleted AS old
        LEFT JOIN inserted AS i ON i.ID = old.ID
        WHERE old.TrangThai = 2 OR (i.ID IS NOT NULL AND (i.TrangThai < old.TrangThai OR i.TrangThai > old.TrangThai + 1))
           OR i.HocKyID <> old.HocKyID OR i.BieuMauID <> old.BieuMauID
    )
        THROW 51701, 'DRL: the round identity and published status are fixed.', 1;

    IF EXISTS (SELECT 1 FROM inserted AS i JOIN dbo.RLBieuMau AS m WITH (HOLDLOCK) ON m.ID = i.BieuMauID
               WHERE m.DaNiemPhong = 0)
        THROW 51725, 'DRL: a round requires a sealed form version.', 1;

    IF EXISTS (
        SELECT 1 FROM inserted AS i
        JOIN dbo.RLBieuMau AS m ON m.ID = i.BieuMauID
        WHERE NOT EXISTS (SELECT 1 FROM dbo.RLXepLoai AS x WITH (HOLDLOCK)
                          WHERE x.BieuMauID = m.ID AND x.DiemToiThieu = 0)
           OR EXISTS (SELECT 1 FROM dbo.RLXepLoai AS x WITH (HOLDLOCK)
                      WHERE x.BieuMauID = m.ID AND x.DiemToiThieu > m.DiemToiDa)
    )
        THROW 51702, 'DRL: the rating scale must cover zero and fit the form maximum.', 1;

    IF EXISTS (
        SELECT 1 FROM inserted AS i
        WHERE i.TrangThai = 2 AND (
            NOT EXISTS (SELECT 1 FROM dbo.RLKhoaDot AS k JOIN dbo.RLLopDot AS l ON l.KhoaDotID = k.ID
                        WHERE k.DotID = i.ID)
            OR EXISTS (SELECT 1 FROM dbo.RLKhoaDot AS k LEFT JOIN dbo.RLLopDot AS l ON l.KhoaDotID = k.ID
                       WHERE k.DotID = i.ID AND (k.NgayGuiCTSV IS NULL OR l.NgayGuiKhoa IS NULL OR l.NgayXNCTSV IS NULL))
        )
    )
        THROW 51703, 'DRL: publication requires CTSV confirmation for every class.', 1;
END;
GO

CREATE PROCEDURE dbo.RL_TaoBieuMau
    @BaseFormVersionID bigint,
    @Payload nvarchar(max)
WITH EXECUTE AS 'drl_form_executor'
AS
BEGIN
    SET NOCOUNT ON;
    SET ROWCOUNT 0;
    SET XACT_ABORT ON;
    SET ANSI_PADDING ON;
    SET ANSI_WARNINGS ON;
    SET ARITHABORT ON;
    SET CONCAT_NULL_YIELDS_NULL ON;
    SET NUMERIC_ROUNDABORT OFF;
    IF XACT_STATE() <> 1
        THROW 50000, 'DRL: form creation requires an active application transaction.', 1;

    IF @Payload IS NULL OR ISJSON(@Payload, OBJECT) <> 1 OR DATALENGTH(@Payload) > 2097152
        THROW 51726, 'DRL: expected a form object.', 1;

    DECLARE @FormCode nvarchar(max), @Title nvarchar(max), @MaxScore nvarchar(max),
            @Instructions nvarchar(max), @GroupsJson nvarchar(max), @RatingsJson nvarchar(max),
            @Version int, @FormVersionID bigint;
    -- Unicode White_Space. Trim codes and test required text without altering the stored text itself.
    DECLARE @Whitespace nvarchar(25) = NCHAR(9) + NCHAR(10) + NCHAR(11) + NCHAR(12) + NCHAR(13) + N' '
        + NCHAR(133) + NCHAR(160) + NCHAR(5760) + NCHAR(8192) + NCHAR(8193) + NCHAR(8194) + NCHAR(8195)
        + NCHAR(8196) + NCHAR(8197) + NCHAR(8198) + NCHAR(8199) + NCHAR(8200) + NCHAR(8201) + NCHAR(8202)
        + NCHAR(8232) + NCHAR(8233) + NCHAR(8239) + NCHAR(8287) + NCHAR(12288);
    SELECT @FormCode = TRIM(@Whitespace FROM FormCode), @Title = Title, @MaxScore = MaxScore, @Instructions = Instructions,
           @GroupsJson = Groups, @RatingsJson = Ratings
    FROM OPENJSON(@Payload) WITH (
        FormCode nvarchar(max) '$.formCode', Title nvarchar(max) '$.title',
        MaxScore nvarchar(max) '$.maxScore', Instructions nvarchar(max) '$.generalInstructions',
        Groups nvarchar(max) '$.groups' AS JSON, Ratings nvarchar(max) '$.ratingThresholds' AS JSON
    );

    IF @Title IS NULL OR DATALENGTH(TRIM(@Whitespace FROM @Title)) = 0 OR DATALENGTH(@Title) > 1024
       OR ISNULL(ISJSON(@GroupsJson, ARRAY), 0) <> 1 OR ISNULL(ISJSON(@RatingsJson, ARRAY), 0) <> 1
       OR EXISTS (SELECT [key] FROM OPENJSON(@Payload) GROUP BY [key] HAVING COUNT(*) > 1)
       OR EXISTS (SELECT 1 FROM OPENJSON(@Payload)
                  WHERE DATALENGTH([key]) <> DATALENGTH(RTRIM([key]))
                     OR NOT (([key] COLLATE Latin1_General_100_BIN2 IN (N'formCode', N'title', N'maxScore') AND [type] = 1)
                          OR ([key] COLLATE Latin1_General_100_BIN2 = N'generalInstructions' AND [type] IN (0,1))
                          OR ([key] COLLATE Latin1_General_100_BIN2 IN (N'groups', N'ratingThresholds') AND [type] = 4)))
       OR EXISTS (SELECT 1 FROM OPENJSON(@GroupsJson) WHERE [type] <> 5)
       OR EXISTS (SELECT 1 FROM OPENJSON(@RatingsJson) WHERE [type] <> 5)
        THROW 51726, 'DRL: invalid form header, groups or ratings.', 1;

    IF @BaseFormVersionID IS NULL
    BEGIN
        IF @FormCode IS NULL OR LEN(@FormCode) = 0 OR DATALENGTH(@FormCode) > 128
            THROW 51726, 'DRL: invalid form code.', 1;
    END
    ELSE
    BEGIN
        IF EXISTS (SELECT 1 FROM OPENJSON(@Payload) WHERE [key] COLLATE Latin1_General_100_BIN2 = N'formCode')
            THROW 51726, 'DRL: a derived version inherits its source code.', 1;

        SELECT @FormCode = MaBieuMau FROM dbo.RLBieuMau WHERE ID = @BaseFormVersionID AND DaNiemPhong = 1;
        IF @FormCode IS NULL
            THROW 51728, 'DRL: the source form version is unavailable.', 1;
    END;

    DECLARE @Groups TABLE (
        Position int PRIMARY KEY,
        DisplayOrder int NULL,
        Name nvarchar(max) NULL,
        MaxScore nvarchar(max) NULL,
        Criteria nvarchar(max) NULL
    );
    IF EXISTS (SELECT 1 FROM OPENJSON(@GroupsJson) AS item CROSS APPLY OPENJSON(item.value) AS field
               WHERE DATALENGTH(field.[key]) <> DATALENGTH(RTRIM(field.[key]))
                  OR NOT ((field.[key] COLLATE Latin1_General_100_BIN2 = N'displayOrder' AND field.[type] = 2)
                       OR (field.[key] COLLATE Latin1_General_100_BIN2 IN (N'name', N'maxScore') AND field.[type] = 1)
                       OR (field.[key] COLLATE Latin1_General_100_BIN2 = N'criteria' AND field.[type] = 4)))
       OR EXISTS (SELECT item.[key], field.[key] FROM OPENJSON(@GroupsJson) AS item
                  CROSS APPLY OPENJSON(item.value) AS field GROUP BY item.[key], field.[key] HAVING COUNT(*) > 1)
        THROW 51726, 'DRL: invalid form group fields.', 1;

    INSERT @Groups (Position, DisplayOrder, Name, MaxScore, Criteria)
    SELECT CONVERT(int, item.[key]), TRY_CONVERT(int, g.DisplayOrder), g.Name, g.MaxScore, g.Criteria
    FROM OPENJSON(@GroupsJson) AS item
    CROSS APPLY OPENJSON(item.value) WITH (
        DisplayOrder nvarchar(max) '$.displayOrder', Name nvarchar(max) '$.name',
        MaxScore nvarchar(max) '$.maxScore', Criteria nvarchar(max) '$.criteria' AS JSON
    ) AS g;

    IF NOT EXISTS (SELECT 1 FROM @Groups)
       OR EXISTS (SELECT 1 FROM @Groups WHERE DisplayOrder IS NULL OR DisplayOrder <= 0
                  OR Name IS NULL OR DATALENGTH(TRIM(@Whitespace FROM Name)) = 0 OR DATALENGTH(Name) > 1024
                  OR ISNULL(ISJSON(Criteria, ARRAY), 0) <> 1)
       OR EXISTS (SELECT DisplayOrder FROM @Groups GROUP BY DisplayOrder HAVING COUNT(*) > 1)
       OR EXISTS (SELECT 1 FROM @Groups AS g CROSS APPLY OPENJSON(g.Criteria) AS item WHERE item.[type] <> 5)
        THROW 51726, 'DRL: invalid or repeated form group.', 1;

    IF EXISTS (SELECT 1 FROM @Groups AS g CROSS APPLY OPENJSON(g.Criteria) AS item
               CROSS APPLY OPENJSON(item.value) AS field
               WHERE DATALENGTH(field.[key]) <> DATALENGTH(RTRIM(field.[key]))
                  OR NOT ((field.[key] COLLATE Latin1_General_100_BIN2 = N'displayOrder' AND field.[type] = 2)
                       OR (field.[key] COLLATE Latin1_General_100_BIN2 IN (N'criterionCode', N'kind', N'content') AND field.[type] = 1)
                       OR (field.[key] COLLATE Latin1_General_100_BIN2 IN (N'outlineLabel', N'maxScore', N'parentCriterionCode') AND field.[type] IN (0,1))))
       OR EXISTS (SELECT g.Position, item.[key], field.[key] FROM @Groups AS g
                  CROSS APPLY OPENJSON(g.Criteria) AS item CROSS APPLY OPENJSON(item.value) AS field
                  GROUP BY g.Position, item.[key], field.[key] HAVING COUNT(*) > 1)
        THROW 51726, 'DRL: invalid criterion fields.', 1;

    DECLARE @Criteria TABLE (
        GroupPosition int NOT NULL,
        DisplayOrder int NULL,
        CriterionCode nvarchar(max) NULL,
        Kind nvarchar(max) COLLATE Latin1_General_100_BIN2 NULL,
        Content nvarchar(max) NULL,
        OutlineLabel nvarchar(max) NULL,
        MaxScore nvarchar(max) NULL,
        ParentCode nvarchar(max) NULL
    );
    INSERT @Criteria (GroupPosition, DisplayOrder, CriterionCode, Kind, Content, OutlineLabel, MaxScore, ParentCode)
    SELECT g.Position, TRY_CONVERT(int, c.DisplayOrder), TRIM(@Whitespace FROM c.CriterionCode), c.Kind, c.Content,
           c.OutlineLabel, c.MaxScore, TRIM(@Whitespace FROM c.ParentCode)
    FROM @Groups AS g
    CROSS APPLY OPENJSON(g.Criteria) WITH (
        DisplayOrder nvarchar(max) '$.displayOrder', CriterionCode nvarchar(max) '$.criterionCode',
        Kind nvarchar(max) '$.kind', Content nvarchar(max) '$.content',
        OutlineLabel nvarchar(max) '$.outlineLabel', MaxScore nvarchar(max) '$.maxScore',
        ParentCode nvarchar(max) '$.parentCriterionCode'
    ) AS c;

    IF EXISTS (SELECT 1 FROM @Criteria WHERE DisplayOrder IS NULL OR DisplayOrder <= 0
               OR CriterionCode IS NULL OR LEN(CriterionCode) = 0 OR DATALENGTH(CriterionCode) > 128
               OR DATALENGTH(ParentCode) > 128
               OR Kind IS NULL OR NOT ((Kind = N'SCORING' AND DATALENGTH(Kind) = 14)
                                    OR (Kind = N'GUIDANCE' AND DATALENGTH(Kind) = 16))
               OR Content IS NULL OR DATALENGTH(TRIM(@Whitespace FROM Content)) = 0 OR DATALENGTH(OutlineLabel) > 64
               OR (Kind = N'SCORING' AND ParentCode IS NOT NULL)
               OR (Kind = N'GUIDANCE' AND MaxScore IS NOT NULL))
       OR EXISTS (SELECT GroupPosition, DisplayOrder FROM @Criteria GROUP BY GroupPosition, DisplayOrder HAVING COUNT(*) > 1)
       OR EXISTS (SELECT GroupPosition, CriterionCode FROM @Criteria GROUP BY GroupPosition, CriterionCode HAVING COUNT(*) > 1)
       OR EXISTS (SELECT 1 FROM @Groups AS g WHERE NOT EXISTS
                  (SELECT 1 FROM @Criteria AS c WHERE c.GroupPosition = g.Position AND c.Kind = N'SCORING'))
        THROW 51726, 'DRL: invalid or repeated criterion.', 1;

    IF EXISTS (SELECT 1 FROM @Criteria AS c WHERE c.Kind = N'GUIDANCE' AND NOT EXISTS
               (SELECT 1 FROM @Criteria AS p WHERE p.GroupPosition = c.GroupPosition AND p.Kind = N'SCORING'
                  AND p.CriterionCode = c.ParentCode))
        THROW 51705, 'DRL: a guidance row requires a scoring criterion in the same group.', 1;

    IF EXISTS (SELECT 1 FROM OPENJSON(@RatingsJson) AS item CROSS APPLY OPENJSON(item.value) AS field
               WHERE DATALENGTH(field.[key]) <> DATALENGTH(RTRIM(field.[key]))
                  OR field.[key] COLLATE Latin1_General_100_BIN2 NOT IN (N'minScore', N'label') OR field.[type] <> 1)
       OR EXISTS (SELECT item.[key], field.[key] FROM OPENJSON(@RatingsJson) AS item
                  CROSS APPLY OPENJSON(item.value) AS field GROUP BY item.[key], field.[key] HAVING COUNT(*) > 1)
        THROW 51726, 'DRL: invalid rating fields.', 1;

    DECLARE @Ratings TABLE (MinScore nvarchar(max) NULL, Label nvarchar(max) NULL);
    INSERT @Ratings (MinScore, Label)
    SELECT MinScore, Label FROM OPENJSON(@RatingsJson)
    WITH (MinScore nvarchar(max) '$.minScore', Label nvarchar(max) '$.label');

    -- Inspect the decimal text before conversion can round it to the column scale.
    IF EXISTS (
        SELECT 1
        FROM (SELECT @MaxScore AS Score
              UNION ALL SELECT MaxScore FROM @Groups
              UNION ALL SELECT MaxScore FROM @Criteria WHERE Kind = N'SCORING'
              UNION ALL SELECT MinScore FROM @Ratings) AS scores
        WHERE Score IS NULL OR Score COLLATE Latin1_General_100_BIN2 LIKE N'%[^0-9.]%'
           OR Score COLLATE Latin1_General_100_BIN2 NOT LIKE N'[0-9]%'
           OR RIGHT(Score, 1) COLLATE Latin1_General_100_BIN2 NOT LIKE N'[0-9]'
           OR LEN(Score) - LEN(REPLACE(Score, N'.', N'')) > 1
           OR (CHARINDEX(N'.', Score) > 0 AND LEN(Score) - CHARINDEX(N'.', Score) > 2)
           OR TRY_CONVERT(decimal(5,2), Score) IS NULL
    )
        THROW 51726, 'DRL: invalid score precision or range.', 1;

    DECLARE @FormMax decimal(5,2) = CONVERT(decimal(5,2), @MaxScore);
    IF (SELECT SUM(CONVERT(decimal(5,2), MaxScore)) FROM @Groups) <> @FormMax
       OR EXISTS (SELECT 1 FROM @Criteria AS c JOIN @Groups AS g ON g.Position = c.GroupPosition
                  WHERE c.Kind = N'SCORING' AND CONVERT(decimal(5,2), c.MaxScore) > CONVERT(decimal(5,2), g.MaxScore))
       OR NOT EXISTS (SELECT 1 FROM @Ratings WHERE CONVERT(decimal(5,2), MinScore) = 0)
       OR EXISTS (SELECT 1 FROM @Ratings WHERE CONVERT(decimal(5,2), MinScore) > @FormMax
                  OR Label IS NULL OR DATALENGTH(TRIM(@Whitespace FROM Label)) = 0 OR DATALENGTH(Label) > 128)
       OR EXISTS (SELECT CONVERT(decimal(5,2), MinScore) FROM @Ratings
                  GROUP BY CONVERT(decimal(5,2), MinScore) HAVING COUNT(*) > 1)
        THROW 51726, 'DRL: inconsistent score caps or rating thresholds.', 1;

    -- Use the unique key's comparison rules for both existing and not-yet-created codes.
    DECLARE @IndexedFormCode nvarchar(64) = @FormCode;
    SELECT @Version = MAX(SoPhienBan) FROM dbo.RLBieuMau WITH (UPDLOCK, HOLDLOCK, INDEX(UQ_RLBieuMau_PhienBan))
    WHERE MaBieuMau = @IndexedFormCode;
    IF @BaseFormVersionID IS NULL AND @Version IS NOT NULL
        THROW 51727, 'DRL: the form code already exists.', 1;
    SET @Version = COALESCE(@Version, 0) + 1;

    INSERT dbo.RLBieuMau (MaBieuMau, SoPhienBan, TenBieuMau, DiemToiDa, HuongDanChung, PhienBanGocID, DaNiemPhong)
    VALUES (@IndexedFormCode, @Version, @Title, @FormMax, @Instructions, @BaseFormVersionID, 0);
    SET @FormVersionID = CONVERT(bigint, SCOPE_IDENTITY());

    DECLARE @GroupIds TABLE (DisplayOrder int PRIMARY KEY, ID bigint NOT NULL);
    INSERT dbo.RLNhomTieuChi (BieuMauID, TenNhom, ThuTu, DiemToiDa)
    OUTPUT inserted.ThuTu, inserted.ID INTO @GroupIds (DisplayOrder, ID)
    SELECT @FormVersionID, Name, DisplayOrder, CONVERT(decimal(5,2), MaxScore) FROM @Groups;

    DECLARE @ScoringIds TABLE (GroupID bigint NOT NULL, CriterionCode nvarchar(64) NOT NULL, ID bigint NOT NULL,
                              PRIMARY KEY (GroupID, CriterionCode));
    INSERT dbo.RLBieuMauCT (NhomTieuChiID, MaNoiDung, LoaiDong, NoiDung, ThuTu, MucLuc, DiemToiDa)
    OUTPUT inserted.NhomTieuChiID, inserted.MaNoiDung, inserted.ID INTO @ScoringIds (GroupID, CriterionCode, ID)
    SELECT ids.ID, c.CriterionCode, 0, c.Content, c.DisplayOrder, c.OutlineLabel, CONVERT(decimal(5,2), c.MaxScore)
    FROM @Criteria AS c JOIN @Groups AS g ON g.Position = c.GroupPosition
    JOIN @GroupIds AS ids ON ids.DisplayOrder = g.DisplayOrder WHERE c.Kind = N'SCORING';

    INSERT dbo.RLBieuMauCT (NhomTieuChiID, MaNoiDung, LoaiDong, TieuChiChaID, NoiDung, ThuTu, MucLuc)
    SELECT ids.ID, c.CriterionCode, 1, parent.ID, c.Content, c.DisplayOrder, c.OutlineLabel
    FROM @Criteria AS c JOIN @Groups AS g ON g.Position = c.GroupPosition
    JOIN @GroupIds AS ids ON ids.DisplayOrder = g.DisplayOrder
    JOIN @ScoringIds AS parent ON parent.GroupID = ids.ID AND parent.CriterionCode = c.ParentCode
    WHERE c.Kind = N'GUIDANCE';

    INSERT dbo.RLXepLoai (BieuMauID, DiemToiThieu, TenXepLoai)
    SELECT @FormVersionID, CONVERT(decimal(5,2), MinScore), Label FROM @Ratings;

    UPDATE dbo.RLBieuMau SET DaNiemPhong = 1 WHERE ID = @FormVersionID;
    SELECT @FormVersionID AS FormVersionId, @IndexedFormCode AS FormCode, @Version AS FormVersion,
           @BaseFormVersionID AS BaseFormVersionId;
END;
GO

GRANT EXECUTE ON dbo.RL_TaoBieuMau TO drl_form_runtime;

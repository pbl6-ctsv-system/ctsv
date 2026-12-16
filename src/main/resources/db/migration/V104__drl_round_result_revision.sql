-- DRL-M3 / DRL-103.6: separate the result revision from the aggregate rowversion.
SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;

CREATE TABLE dbo.RLDotPhienBanKetQua (
    DotID bigint NOT NULL CONSTRAINT PK_RLDotPhienBanKetQua PRIMARY KEY,
    PhienBanKetQua bigint NOT NULL CONSTRAINT DF_RLDotPhienBanKetQua DEFAULT 0,
    CONSTRAINT FK_RLDotPhienBanKetQua_Dot FOREIGN KEY (DotID) REFERENCES dbo.RLDot(ID),
    CONSTRAINT CK_RLDotPhienBanKetQua_KhongAm CHECK (PhienBanKetQua >= 0)
);

INSERT dbo.RLDotPhienBanKetQua (DotID)
SELECT ID FROM dbo.RLDot;

ALTER TABLE dbo.RLDot ADD PhienBanKetQuaCongBo bigint NULL;
GO

-- Existing published rounds have no recorded publication revision.
-- Keep the legacy rows intact; the same CHECK still applies to new writes.
IF EXISTS (SELECT 1 FROM dbo.RLDot WHERE TrangThai = 2)
    ALTER TABLE dbo.RLDot WITH NOCHECK ADD CONSTRAINT CK_RLDot_PhienBanKetQuaCongBo CHECK (
        (TrangThai <> 2 AND PhienBanKetQuaCongBo IS NULL)
        OR (TrangThai = 2 AND PhienBanKetQuaCongBo IS NOT NULL AND PhienBanKetQuaCongBo >= 0)
    );
ELSE
    ALTER TABLE dbo.RLDot WITH CHECK ADD CONSTRAINT CK_RLDot_PhienBanKetQuaCongBo CHECK (
        (TrangThai <> 2 AND PhienBanKetQuaCongBo IS NULL)
        OR (TrangThai = 2 AND PhienBanKetQuaCongBo IS NOT NULL AND PhienBanKetQuaCongBo >= 0)
    );

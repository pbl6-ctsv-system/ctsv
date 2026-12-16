-- DRL-103.1: a successful round-creation command can be replayed by the same actor.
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

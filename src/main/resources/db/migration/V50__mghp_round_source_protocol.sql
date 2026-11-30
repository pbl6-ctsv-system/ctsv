-- Header belongs to the existing round; groups and members remain normalized provenance indexes.
ALTER TABLE dbo.mghp_dot_xet ADD snapshot_nguon_dong_xet nvarchar(max) NULL
 CONSTRAINT ck_el_round_source_json CHECK(snapshot_nguon_dong_xet IS NULL OR ISJSON(snapshot_nguon_dong_xet)=1);
GO
CREATE TRIGGER dbo.tr_el_round_source_guard ON dbo.mghp_dot_xet AFTER UPDATE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM deleted d JOIN inserted i ON i.id=d.id WHERE d.thoi_diem_dong_xet IS NOT NULL
 AND EXISTS(SELECT i.giao_thuc_nguon,CONVERT(varbinary(max),i.snapshot_nguon_dong_xet) EXCEPT SELECT d.giao_thuc_nguon,CONVERT(varbinary(max),d.snapshot_nguon_dong_xet)))
 THROW 51158,N'Historical round source protocol and manifest are immutable.',1;
 IF EXISTS(SELECT 1 FROM inserted i WHERE i.giao_thuc_nguon=2 AND (i.thoi_diem_dong_xet IS NULL OR i.snapshot_nguon_dong_xet IS NULL OR i.sha256_nguon_dong_xet IS NULL))
 THROW 51159,N'Protocol v2 requires its atomic close marker and source manifest.',1;
END;

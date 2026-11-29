-- Additive only. No fake completion dates on historical rounds.
ALTER TABLE dbo.mghp_dot_xet ADD thoi_diem_hoan_tat datetimeoffset(7) NULL,cong_bo_hoan_tat_id bigint NULL;
GO
ALTER TABLE dbo.mghp_dot_xet ADD CONSTRAINT fk_mghp_round_completion_publication FOREIGN KEY(cong_bo_hoan_tat_id) REFERENCES dbo.mghp_cong_bo(id);
ALTER TABLE dbo.mghp_dot_xet ADD CONSTRAINT ck_mghp_round_completion CHECK(
 (thoi_diem_hoan_tat IS NULL AND cong_bo_hoan_tat_id IS NULL)
 OR (thoi_diem_hoan_tat IS NOT NULL AND cong_bo_hoan_tat_id IS NOT NULL AND trang_thai IS NOT NULL AND trang_thai=N'completed'));
GO
CREATE TRIGGER dbo.tr_mghp_round_completion_immutable ON dbo.mghp_dot_xet AFTER UPDATE,DELETE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM deleted d LEFT JOIN inserted i ON i.id=d.id WHERE d.cong_bo_hoan_tat_id IS NOT NULL AND
 (i.id IS NULL OR EXISTS(SELECT i.thoi_diem_hoan_tat,i.cong_bo_hoan_tat_id,i.trang_thai EXCEPT SELECT d.thoi_diem_hoan_tat,d.cong_bo_hoan_tat_id,d.trang_thai)))
 THROW 51982,N'Round completion evidence is immutable.',1;
END;

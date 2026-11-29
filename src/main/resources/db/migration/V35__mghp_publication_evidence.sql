-- Additive P12: reuse publication/result/Portal outbox tables. Historical rows stay nullable.
ALTER TABLE dbo.mghp_phien_ban_qd ADD ly_do_chan_cong_bo nvarchar(4000) NULL;
ALTER TABLE dbo.mghp_cong_bo ADD tep_bb_da_ky_id bigint NULL,tep_qd_da_ky_id bigint NULL,
 sha256_pdf_bb varchar(64) NULL,sha256_pdf_qd varchar(64) NULL;
GO
ALTER TABLE dbo.mghp_cong_bo ADD CONSTRAINT fk_p12_publication_minutes_file FOREIGN KEY(tep_bb_da_ky_id) REFERENCES dbo.tep_dinh_kem(id);
ALTER TABLE dbo.mghp_cong_bo ADD CONSTRAINT fk_p12_publication_decision_file FOREIGN KEY(tep_qd_da_ky_id) REFERENCES dbo.tep_dinh_kem(id);
ALTER TABLE dbo.mghp_cong_bo ADD CONSTRAINT ck_p12_publication_evidence CHECK(
 (tep_bb_da_ky_id IS NULL AND tep_qd_da_ky_id IS NULL AND sha256_pdf_bb IS NULL AND sha256_pdf_qd IS NULL)
 OR (tep_bb_da_ky_id IS NOT NULL AND tep_qd_da_ky_id IS NOT NULL
 AND sha256_pdf_bb IS NOT NULL AND sha256_pdf_qd IS NOT NULL AND LEN(sha256_pdf_bb)=64 AND LEN(sha256_pdf_qd)=64
 AND sha256_pdf_bb NOT LIKE '%[^0-9a-f]%' COLLATE Latin1_General_100_BIN2
 AND sha256_pdf_qd NOT LIKE '%[^0-9a-f]%' COLLATE Latin1_General_100_BIN2));
GO
CREATE TRIGGER dbo.tr_p12_publication_evidence_immutable ON dbo.mghp_cong_bo AFTER UPDATE,DELETE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM deleted d LEFT JOIN inserted i ON i.id=d.id WHERE i.id IS NULL OR EXISTS(
  SELECT i.tep_bb_da_ky_id,i.tep_qd_da_ky_id,i.sha256_pdf_bb,i.sha256_pdf_qd
  EXCEPT SELECT d.tep_bb_da_ky_id,d.tep_qd_da_ky_id,d.sha256_pdf_bb,d.sha256_pdf_qd))
  THROW 51981,N'Publication PDF evidence is immutable.',1;
END;

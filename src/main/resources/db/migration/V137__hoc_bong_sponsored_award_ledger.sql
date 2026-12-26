-- T11.11: empty-at-launch HBTT ledger. Publication/writer integration belongs to T11.15.
-- No backfill, no modification of prior candidates/receipts or V1..V136.
SET NOCOUNT ON;
SET XACT_ABORT ON;
SET ANSI_NULLS ON;
SET ANSI_PADDING ON;
SET ANSI_WARNINGS ON;
SET ARITHABORT ON;
SET CONCAT_NULL_YIELDS_NULL ON;
SET QUOTED_IDENTIFIER ON;
SET NUMERIC_ROUNDABORT OFF;
CREATE TABLE dbo.hbtt_hoc_bong_da_nhan(
 id bigint IDENTITY PRIMARY KEY,
 ma_sv nvarchar(64) COLLATE Latin1_General_100_BIN2 NOT NULL,
 nam_hoc varchar(9) NOT NULL,thong_bao_tt_id bigint NULL,
 ten_hb nvarchar(200) NOT NULL,so_tien_da_nhan decimal(19,0) NOT NULL,ngay_nhan date NOT NULL,
 nguon varchar(32) COLLATE Latin1_General_100_BIN2 NOT NULL,
 khoa_nguon nvarchar(128) COLLATE Latin1_General_100_BIN2 NOT NULL,
 can_cu_tep_id bigint NULL,trang_thai_xac_nhan varchar(16) NOT NULL CONSTRAINT df_hbtt_ledger_confirmed DEFAULT 'DA_XAC_NHAN',
 nguoi_xac_nhan_id bigint NOT NULL,xac_nhan_luc datetimeoffset(7) NOT NULL,
 ghi_nhan_luc datetimeoffset(7) NOT NULL CONSTRAINT df_hbtt_ledger_recorded DEFAULT SYSUTCDATETIME(),
 ban_ghi_dieu_chinh_cho_id bigint NULL,ly_do_dieu_chinh nvarchar(2000) NULL,
 CONSTRAINT fk_hbtt_ledger_notice FOREIGN KEY(thong_bao_tt_id) REFERENCES dbo.hbtt_thong_bao(id),
 CONSTRAINT fk_hbtt_ledger_file FOREIGN KEY(can_cu_tep_id) REFERENCES dbo.tep_dinh_kem(id),
 CONSTRAINT fk_hbtt_ledger_user FOREIGN KEY(nguoi_xac_nhan_id) REFERENCES dbo.nguoi_dung(id),
 CONSTRAINT fk_hbtt_ledger_parent FOREIGN KEY(ban_ghi_dieu_chinh_cho_id) REFERENCES dbo.hbtt_hoc_bong_da_nhan(id),
 CONSTRAINT uq_hbtt_ledger_source UNIQUE(nguon,khoa_nguon),
 CONSTRAINT ck_hbtt_ledger_values CHECK(LEN(LTRIM(RTRIM(ma_sv)))>0 AND LEN(LTRIM(RTRIM(ten_hb)))>0
 AND LEN(LTRIM(RTRIM(nguon)))>0 AND LEN(LTRIM(RTRIM(khoa_nguon)))>0
 AND nam_hoc LIKE '[0-9][0-9][0-9][0-9]-[0-9][0-9][0-9][0-9]'
 AND TRY_CONVERT(int,LEFT(nam_hoc,4)) BETWEEN 1 AND 9998
 AND TRY_CONVERT(int,RIGHT(nam_hoc,4))=TRY_CONVERT(int,LEFT(nam_hoc,4))+1
 AND trang_thai_xac_nhan='DA_XAC_NHAN' AND xac_nhan_luc<=ghi_nhan_luc
 AND((ban_ghi_dieu_chinh_cho_id IS NULL AND so_tien_da_nhan>=0 AND ly_do_dieu_chinh IS NULL)
 OR(ban_ghi_dieu_chinh_cho_id IS NOT NULL AND ly_do_dieu_chinh IS NOT NULL AND LEN(LTRIM(RTRIM(ly_do_dieu_chinh)))>0)))
);
CREATE INDEX ix_hbtt_ledger_student_year ON dbo.hbtt_hoc_bong_da_nhan(ma_sv,nam_hoc,ghi_nhan_luc,id);
CREATE INDEX ix_hbtt_ledger_adjustment ON dbo.hbtt_hoc_bong_da_nhan(ban_ghi_dieu_chinh_cho_id) INCLUDE(so_tien_da_nhan);
GO
CREATE TRIGGER dbo.tr_hbtt_ledger_immutable ON dbo.hbtt_hoc_bong_da_nhan AFTER INSERT,UPDATE,DELETE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM deleted) THROW 52137,'HBTT_LEDGER_IMMUTABLE',1;
 IF EXISTS(SELECT 1 FROM inserted i JOIN dbo.hbtt_hoc_bong_da_nhan p ON p.id=i.ban_ghi_dieu_chinh_cho_id
 WHERE p.ban_ghi_dieu_chinh_cho_id IS NOT NULL OR p.id>=i.id OR p.ghi_nhan_luc>i.ghi_nhan_luc
 OR EXISTS(SELECT i.ma_sv,i.nam_hoc,i.thong_bao_tt_id EXCEPT SELECT p.ma_sv,p.nam_hoc,p.thong_bao_tt_id))
 THROW 52137,'HBTT_LEDGER_ADJUSTMENT_SCOPE',1;
 -- Lock the original before checking its signed deltas. A failed insert rolls back as a whole.
 DECLARE @locked bigint;
 SELECT @locked=p.id FROM dbo.hbtt_hoc_bong_da_nhan p WITH(UPDLOCK,HOLDLOCK)
 WHERE p.id IN(SELECT ISNULL(ban_ghi_dieu_chinh_cho_id,id) FROM inserted);
 -- Every cutoff must have a nonnegative balance; a future credit cannot cover a debit today.
 IF EXISTS(SELECT 1 FROM(
  SELECT SUM(CONVERT(decimal(38,0),x.so_tien_da_nhan)) OVER(PARTITION BY ISNULL(x.ban_ghi_dieu_chinh_cho_id,x.id)
   ORDER BY x.ghi_nhan_luc,x.id ROWS UNBOUNDED PRECEDING) AS balance
  FROM dbo.hbtt_hoc_bong_da_nhan x WHERE x.id IN(SELECT ISNULL(ban_ghi_dieu_chinh_cho_id,id) FROM inserted)
   OR x.ban_ghi_dieu_chinh_cho_id IN(SELECT ISNULL(ban_ghi_dieu_chinh_cho_id,id) FROM inserted)
 ) balances WHERE balance<0)
 THROW 52137,'HBTT_LEDGER_NEGATIVE_BALANCE',1;
END;

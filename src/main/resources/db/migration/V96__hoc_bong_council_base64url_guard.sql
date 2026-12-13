-- V95 is already applied on owned test databases. Correct SQL Server Unicode LIKE's hyphen placement.
-- No result, audit, request hash or history is rewritten.
SET NOCOUNT ON;
SET XACT_ABORT ON;
ALTER TABLE dbo.hb_phien_ket_qua_hoi_dong DROP CONSTRAINT ck_hb_council_hash;
ALTER TABLE dbo.hb_phien_ket_qua_hoi_dong WITH CHECK ADD CONSTRAINT ck_hb_council_hash CHECK(
 DATALENGTH(result_hash)=43 AND DATALENGTH(bam_lenh)=43
 AND result_hash NOT LIKE '%[^-_A-Za-z0-9]%' AND bam_lenh NOT LIKE '%[^-_A-Za-z0-9]%');
GO
ALTER TRIGGER dbo.tr_hb_council_noop ON dbo.hb_nhat_ky AFTER INSERT AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM inserted i LEFT JOIN dbo.hb_phien_ket_qua_hoi_dong h ON h.id=i.doi_tuong_id
  WHERE i.hanh_dong=N'council.noop' AND i.loai_doi_tuong=N'hb_phien_ket_qua_hoi_dong' AND(h.id IS NULL OR h.hoan_tat<>1
   OR COALESCE(APPLOCK_MODE('public',CONCAT(N'hocbong:council:run:',h.lan_xet_kkht_id),'Transaction'),'NoLock')<>N'Exclusive'
   OR EXISTS(SELECT 1 FROM dbo.hb_phien_ket_qua_hoi_dong n WHERE n.nguoi_nhap_id=i.nguoi_dung_id AND n.ma_lenh=i.correlation_id)
   OR ISJSON(i.du_lieu_sau)<>1 OR JSON_VALUE(i.du_lieu_sau,'$.requestHash') IS NULL OR DATALENGTH(JSON_VALUE(i.du_lieu_sau,'$.requestHash'))<>86
   OR JSON_VALUE(i.du_lieu_sau,'$.requestHash') COLLATE Latin1_General_100_BIN2 LIKE N'%[^-_A-Za-z0-9]%')) THROW 51996,'COUNCIL_NOOP_RECEIPT_INVALID',1;
END;
GO

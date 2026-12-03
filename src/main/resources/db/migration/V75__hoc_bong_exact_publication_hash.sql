-- V74 remains immutable. Base64url SHA256 is case-sensitive even on the shared CI database.
SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
GO
CREATE TRIGGER dbo.tr_kkht_publish_hash_exact ON dbo.kkht_lan_xet AFTER INSERT,UPDATE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM inserted i WHERE i.pipeline_version='KKHT-GROUPS-FULL-1' AND i.trang_thai='succeeded'
  AND(i.result_hash IS NULL OR i.ket_qua_cong_bo_json IS NULL
   OR i.result_hash COLLATE Latin1_General_100_BIN2<>dbo.fn_hb_json_sha256(i.ket_qua_cong_bo_json) COLLATE Latin1_General_100_BIN2))
  THROW 51976,'RESULT_INTEGRITY_FAILED',1;
END;

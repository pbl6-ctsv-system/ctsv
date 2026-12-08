-- V74/V75 stay immutable. A saved selection must reference the exact published digest and checked ordered IDs.
SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
GO
CREATE TRIGGER dbo.tr_kkht_selection_reference_exact ON dbo.kkht_lua_chon_xuat AFTER INSERT AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM inserted i LEFT JOIN dbo.kkht_lan_xet r ON r.id=i.lan_xet_id
  WHERE r.id IS NULL OR r.result_hash IS NULL
   OR r.result_hash COLLATE Latin1_General_100_BIN2<>i.result_hash COLLATE Latin1_General_100_BIN2
   OR JSON_VALUE(i.tong_hop_json,'$.runId') IS NULL
   OR JSON_VALUE(i.tong_hop_json,'$.runId')<>CONVERT(varchar(20),i.lan_xet_id)
   OR JSON_VALUE(i.tong_hop_json,'$.resultHash') IS NULL
   OR JSON_VALUE(i.tong_hop_json,'$.resultHash') COLLATE Latin1_General_100_BIN2<>i.result_hash COLLATE Latin1_General_100_BIN2
   OR JSON_QUERY(i.tong_hop_json,'$.resultIds') IS NULL
   OR JSON_QUERY(i.tong_hop_json,'$.resultIds') COLLATE Latin1_General_100_BIN2<>i.result_ids_json COLLATE Latin1_General_100_BIN2
   OR TRY_CONVERT(int,JSON_VALUE(i.tong_hop_json,'$.selectedCount')) IS NULL
   OR TRY_CONVERT(int,JSON_VALUE(i.tong_hop_json,'$.selectedCount'))<>(SELECT COUNT(*) FROM OPENJSON(i.result_ids_json)))
  THROW 51977,'SELECTION_RESULT_INVALID',1;
END;

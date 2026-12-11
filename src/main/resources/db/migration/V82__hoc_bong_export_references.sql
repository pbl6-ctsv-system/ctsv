-- T09.1a: export is a receipt of immutable references, never a copy of results or a stored workbook.
CREATE TABLE dbo.hb_ban_xuat (
 id bigint IDENTITY(1,1) NOT NULL CONSTRAINT pk_hb_ban_xuat PRIMARY KEY,
 lan_xet_id bigint NOT NULL CONSTRAINT fk_hb_export_run REFERENCES dbo.kkht_lan_xet(id),
 lua_chon_xuat_id bigint NOT NULL CONSTRAINT fk_hb_export_selection REFERENCES dbo.kkht_lua_chon_xuat(id),
 phien_mau varchar(40) COLLATE Latin1_General_100_BIN2 NOT NULL,
 nguoi_tao_id bigint NOT NULL CONSTRAINT fk_hb_export_actor REFERENCES dbo.nguoi_dung(id),
 request_id uniqueidentifier NOT NULL,
 request_hash varchar(43) COLLATE Latin1_General_100_BIN2 NOT NULL,
 tao_luc datetimeoffset(7) NOT NULL,
 CONSTRAINT uq_hb_export_receipt UNIQUE(nguoi_tao_id,request_id),
 CONSTRAINT ck_hb_export_template CHECK(phien_mau='KKHT-PRE-COUNCIL-1' AND DATALENGTH(phien_mau)=18),
 CONSTRAINT ck_hb_export_hash CHECK(DATALENGTH(request_hash)=43 AND request_hash NOT LIKE '%[^A-Za-z0-9_-]%'),
 CONSTRAINT ck_hb_export_utc CHECK(DATEPART(TZOFFSET,tao_luc)=0)
);
CREATE INDEX ix_hb_export_history ON dbo.hb_ban_xuat(lan_xet_id,id DESC);
GO
CREATE TRIGGER dbo.tr_hb_export_immutable ON dbo.hb_ban_xuat AFTER INSERT,UPDATE,DELETE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM deleted) THROW 51985,'EXPORT_APPEND_ONLY',1;
 IF EXISTS(
  SELECT 1 FROM inserted e
  LEFT JOIN dbo.kkht_lua_chon_xuat s ON s.id=e.lua_chon_xuat_id
  LEFT JOIN dbo.kkht_lan_xet r WITH(UPDLOCK,HOLDLOCK) ON r.id=e.lan_xet_id
  LEFT JOIN dbo.kkht_dot_xet d ON d.id=r.dot_xet_id
  WHERE s.id IS NULL OR r.id IS NULL OR d.id IS NULL OR s.lan_xet_id<>r.id OR s.dot_xet_id<>r.dot_xet_id
   OR r.trang_thai<>'succeeded' OR r.pipeline_version<>'KKHT-GROUPS-FULL-1'
   OR r.published_generation IS NULL OR r.published_generation<>r.generation
   OR r.result_hash IS NULL OR s.result_hash COLLATE Latin1_General_100_BIN2<>r.result_hash COLLATE Latin1_General_100_BIN2
   OR d.trang_thai<>N'draft' OR d.phien_ban_dau_vao<>r.input_revision OR d.pham_vi_hien_tai_id<>r.pham_vi_id
   OR d.quy_tac_id<>r.quy_tac_id
   OR EXISTS(SELECT 1 FROM dbo.kkht_lan_xet n WHERE n.dot_xet_id=r.dot_xet_id AND n.lan_chay>r.lan_chay)
 ) THROW 51984,'EXPORT_REFERENCE_INVALID',1;
END;

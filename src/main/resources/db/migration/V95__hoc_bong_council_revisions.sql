-- T08.2: immutable KKHT Council revisions; no grant effectivity, PP confirmation or signing.
SET NOCOUNT ON;
SET XACT_ABORT ON;
CREATE TABLE dbo.hb_phien_ket_qua_hoi_dong(
 id bigint IDENTITY PRIMARY KEY,
 dot_xet_id bigint NOT NULL REFERENCES dbo.kkht_dot_xet(id),
 lan_xet_kkht_id bigint NOT NULL REFERENCES dbo.kkht_lan_xet(id),
 generation bigint NOT NULL,
 hoc_ky_id bigint NOT NULL REFERENCES dbo.hoc_ky(id),
 pham_vi_id bigint NOT NULL REFERENCES dbo.kkht_pham_vi_dot(id),
 phien_ban int NOT NULL,
 phien_truoc_id bigint NULL REFERENCES dbo.hb_phien_ket_qua_hoi_dong(id),
 ban_xuat_truoc_hop_id bigint NULL REFERENCES dbo.hb_ban_xuat(id),
 result_hash varchar(43) COLLATE Latin1_General_100_BIN2 NOT NULL,
 che_do_chon varchar(16) COLLATE Latin1_General_100_BIN2 NOT NULL,
 trang_thai varchar(16) COLLATE Latin1_General_100_BIN2 NOT NULL,
 nguoi_nhap_id bigint NOT NULL REFERENCES dbo.nguoi_dung(id),
 ma_lenh uniqueidentifier NOT NULL,
 bam_lenh varchar(43) COLLATE Latin1_General_100_BIN2 NOT NULL,
 tao_luc datetimeoffset(7) NOT NULL,
 so_sv int NOT NULL,
 hoan_tat bit NOT NULL,
 bam_tap_du_lieu varchar(64) COLLATE Latin1_General_100_BIN2 NULL,
 CONSTRAINT uq_hb_council_version UNIQUE(lan_xet_kkht_id,phien_ban),
 CONSTRAINT uq_hb_council_receipt UNIQUE(nguoi_nhap_id,ma_lenh),
 CONSTRAINT ck_hb_council_version CHECK(phien_ban>=1 AND generation>=1 AND so_sv>=0),
 CONSTRAINT ck_hb_council_state CHECK(CONVERT(varbinary(max),trang_thai)=CONVERT(varbinary(max),'draft')),
 CONSTRAINT ck_hb_council_mode CHECK(CONVERT(varbinary(max),che_do_chon) IN(CONVERT(varbinary(max),'all'),CONVERT(varbinary(max),'none'),CONVERT(varbinary(max),'previous'),CONVERT(varbinary(max),'explicit'),CONVERT(varbinary(max),'export'))),
 CONSTRAINT ck_hb_council_hash CHECK(DATALENGTH(result_hash)=43 AND DATALENGTH(bam_lenh)=43 AND result_hash NOT LIKE '%[^A-Za-z0-9_-]%' AND bam_lenh NOT LIKE '%[^A-Za-z0-9_-]%'),
 CONSTRAINT ck_hb_council_seal CHECK((hoan_tat=0 AND bam_tap_du_lieu IS NULL) OR(hoan_tat=1 AND bam_tap_du_lieu IS NOT NULL AND DATALENGTH(bam_tap_du_lieu)=64 AND bam_tap_du_lieu NOT LIKE '%[^a-f0-9]%')),
 CONSTRAINT ck_hb_council_utc CHECK(DATEPART(TZOFFSET,tao_luc)=0)
);
CREATE INDEX ix_hb_council_history ON dbo.hb_phien_ket_qua_hoi_dong(lan_xet_kkht_id,hoan_tat,phien_ban DESC);
-- A no-op needs a durable receipt, not another full copy of Council output.
CREATE UNIQUE INDEX uq_hb_council_noop_receipt ON dbo.hb_nhat_ky(nguoi_dung_id,correlation_id)
 WHERE hanh_dong=N'council.noop' AND loai_doi_tuong=N'hb_phien_ket_qua_hoi_dong';
CREATE TABLE dbo.hb_ket_qua_cuoi(
 id bigint IDENTITY PRIMARY KEY,
 phien_id bigint NOT NULL REFERENCES dbo.hb_phien_ket_qua_hoi_dong(id),
 ket_qua_kkht_id bigint NOT NULL REFERENCES dbo.kkht_ket_qua_xet(id),
 sinh_vien_id bigint NOT NULL REFERENCES dbo.sinh_vien(id),
 hoc_ky_id bigint NOT NULL REFERENCES dbo.hoc_ky(id),
 quyet_dinh varchar(16) COLLATE Latin1_General_100_BIN2 NOT NULL,
 muc_hb_cuoi decimal(38,0) NOT NULL,
 ly_do nvarchar(2000) NULL,
 CONSTRAINT uq_hb_council_result UNIQUE(phien_id,ket_qua_kkht_id),
 CONSTRAINT uq_hb_council_student UNIQUE(phien_id,sinh_vien_id),
 CONSTRAINT ck_hb_council_decision CHECK(CONVERT(varbinary(max),quyet_dinh) IN(CONVERT(varbinary(max),'CAP'),CONVERT(varbinary(max),'KHONG_CAP'))),
 CONSTRAINT ck_hb_council_amount CHECK(muc_hb_cuoi>=0 AND(quyet_dinh='CAP' OR muc_hb_cuoi=0))
);
GO
-- Hash exact immutable references and Council output, not a second copy of source/result JSON.
CREATE FUNCTION dbo.fn_hb_council_dataset(@id bigint) RETURNS varchar(64) AS
BEGIN
 -- Length-prefix free text; NULL (-1) is distinct from empty. IDs/decision/integer amounts have no '|'.
 DECLARE @rows nvarchar(max),@body nvarchar(max);
 SELECT @rows=STRING_AGG(CONVERT(nvarchar(max),CONCAT(r.ket_qua_kkht_id,N':',r.quyet_dinh,N':',CONVERT(varchar(38),r.muc_hb_cuoi),N':',COALESCE(CONVERT(varchar(20),DATALENGTH(r.ly_do)),'-1'),N':',COALESCE(r.ly_do,N''))) COLLATE Latin1_General_100_BIN2,N'|' COLLATE Latin1_General_100_BIN2) WITHIN GROUP(ORDER BY r.ket_qua_kkht_id)
 FROM dbo.hb_ket_qua_cuoi r WHERE r.phien_id=@id;
 SELECT @body=CONCAT(N'council-1|',h.lan_xet_kkht_id,N'|',h.result_hash,N'|',COALESCE(CONVERT(varchar(20),h.ban_xuat_truoc_hop_id),'-'),N'|',COALESCE(@rows,N'')) FROM dbo.hb_phien_ket_qua_hoi_dong h WHERE h.id=@id;
 RETURN LOWER(CONVERT(varchar(64),HASHBYTES('SHA2_256',CONVERT(varchar(max),@body COLLATE Latin1_General_100_BIN2_UTF8)),2));
END;
GO
CREATE TRIGGER dbo.tr_hb_council_revision ON dbo.hb_phien_ket_qua_hoi_dong AFTER INSERT,UPDATE,DELETE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM deleted d LEFT JOIN inserted i ON i.id=d.id WHERE i.id IS NULL OR d.hoan_tat=1 OR EXISTS(
  SELECT i.id,i.dot_xet_id,i.lan_xet_kkht_id,i.generation,i.hoc_ky_id,i.pham_vi_id,i.phien_ban,i.phien_truoc_id,i.ban_xuat_truoc_hop_id,CONVERT(varbinary(max),i.result_hash),CONVERT(varbinary(max),i.che_do_chon),CONVERT(varbinary(max),i.trang_thai),i.nguoi_nhap_id,i.ma_lenh,CONVERT(varbinary(max),i.bam_lenh),i.tao_luc,i.so_sv
  EXCEPT SELECT d.id,d.dot_xet_id,d.lan_xet_kkht_id,d.generation,d.hoc_ky_id,d.pham_vi_id,d.phien_ban,d.phien_truoc_id,d.ban_xuat_truoc_hop_id,CONVERT(varbinary(max),d.result_hash),CONVERT(varbinary(max),d.che_do_chon),CONVERT(varbinary(max),d.trang_thai),d.nguoi_nhap_id,d.ma_lenh,CONVERT(varbinary(max),d.bam_lenh),d.tao_luc,d.so_sv))
  THROW 51996,'COUNCIL_APPEND_ONLY',1;
 IF EXISTS(SELECT 1 FROM inserted i WHERE COALESCE(APPLOCK_MODE('public',CONCAT(N'hocbong:council:run:',i.lan_xet_kkht_id),'Transaction'),'NoLock')<>N'Exclusive'
  OR COALESCE(APPLOCK_MODE('public',N'ctsv.hocbong.kkht.rounds','Transaction'),'NoLock')<>N'Exclusive') THROW 51996,'COUNCIL_FENCE_REQUIRED',1;
 IF EXISTS(SELECT 1 FROM inserted i LEFT JOIN dbo.kkht_lan_xet r ON r.id=i.lan_xet_kkht_id LEFT JOIN dbo.kkht_dot_xet d ON d.id=i.dot_xet_id
  WHERE r.id IS NULL OR d.id IS NULL OR r.dot_xet_id<>d.id OR r.trang_thai<>'succeeded' OR r.published_generation<>i.generation OR r.published_generation IS NULL
   OR r.hoc_ky_id<>i.hoc_ky_id OR r.pham_vi_id<>i.pham_vi_id OR r.result_hash IS NULL OR CONVERT(varbinary(max),r.result_hash)<>CONVERT(varbinary(max),i.result_hash)
   OR d.trang_thai<>N'draft' OR d.phien_ban_dau_vao<>r.input_revision OR d.pham_vi_hien_tai_id<>r.pham_vi_id OR d.quy_tac_id<>r.quy_tac_id
   OR EXISTS(SELECT 1 FROM dbo.kkht_lan_xet n WHERE n.dot_xet_id=r.dot_xet_id AND n.lan_chay>r.lan_chay)
   OR i.so_sv<>(SELECT COUNT(*) FROM dbo.kkht_ket_qua_xet k WHERE k.lan_xet_id=r.id AND k.generation=i.generation AND k.ket_qua_dieu_kien='DAT'))
  THROW 51996,'COUNCIL_SOURCE_INVALID',1;
 IF EXISTS(SELECT 1 FROM inserted i LEFT JOIN deleted old ON old.id=i.id LEFT JOIN dbo.hb_phien_ket_qua_hoi_dong p ON p.id=i.phien_truoc_id WHERE old.id IS NULL AND(
  i.hoan_tat<>0 OR(i.phien_truoc_id IS NULL AND i.phien_ban<>1) OR(i.phien_truoc_id IS NOT NULL AND(p.id IS NULL OR p.hoan_tat<>1 OR p.lan_xet_kkht_id<>i.lan_xet_kkht_id OR p.phien_ban+1<>i.phien_ban))
  OR EXISTS(SELECT 1 FROM dbo.hb_phien_ket_qua_hoi_dong n WHERE n.lan_xet_kkht_id=i.lan_xet_kkht_id AND n.id<>i.id AND(n.hoan_tat=0 OR n.phien_ban>=i.phien_ban))))
  THROW 51996,'COUNCIL_PARENT_INVALID',1;
 IF EXISTS(SELECT 1 FROM inserted i JOIN dbo.hb_nhat_ky a ON a.nguoi_dung_id=i.nguoi_nhap_id AND a.correlation_id=i.ma_lenh AND a.hanh_dong=N'council.noop' AND a.loai_doi_tuong=N'hb_phien_ket_qua_hoi_dong') THROW 51996,'COUNCIL_RECEIPT_REUSED',1;
 IF EXISTS(SELECT 1 FROM inserted i LEFT JOIN dbo.hb_ban_xuat e ON e.id=i.ban_xuat_truoc_hop_id WHERE i.ban_xuat_truoc_hop_id IS NOT NULL AND(e.id IS NULL OR e.lan_xet_id<>i.lan_xet_kkht_id)) THROW 51996,'COUNCIL_EXPORT_INVALID',1;
 IF EXISTS(SELECT 1 FROM inserted i JOIN dbo.kkht_nhom_pham_vi s ON s.pham_vi_id=i.pham_vi_id LEFT JOIN dbo.hb_nhom_ctdt g WITH(HOLDLOCK) ON g.id=s.nhom_ctdt_id WHERE g.id IS NULL OR g.da_xoa=1 OR g.phien_thanh_vien<>s.phien_thanh_vien) THROW 51996,'COUNCIL_MEMBERSHIP_STALE',1;
 IF EXISTS(SELECT 1 FROM inserted i JOIN dbo.kkht_lan_xet r ON r.id=i.lan_xet_kkht_id CROSS APPLY OPENJSON(r.ket_qua_cong_bo_json,'$.groups') WITH(rootId bigint '$.fund.rootId',versionId bigint '$.fund.versionId') b LEFT JOIN dbo.kkht_nhom_quy f WITH(HOLDLOCK) ON f.id=b.rootId WHERE f.id IS NULL OR f.phien_quy_hien_tai_id<>b.versionId) THROW 51996,'COUNCIL_FUND_STALE',1;
 IF EXISTS(SELECT 1 FROM inserted i JOIN deleted d ON d.id=i.id WHERE d.hoan_tat<>0 OR i.hoan_tat<>1 OR i.so_sv<>(SELECT COUNT(*) FROM dbo.hb_ket_qua_cuoi k WHERE k.phien_id=i.id)
  OR CONVERT(varbinary(max),i.bam_tap_du_lieu)<>CONVERT(varbinary(max),dbo.fn_hb_council_dataset(i.id))) THROW 51996,'COUNCIL_INCOMPLETE',1;
END;
GO
CREATE TRIGGER dbo.tr_hb_council_noop ON dbo.hb_nhat_ky AFTER INSERT AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM inserted i LEFT JOIN dbo.hb_phien_ket_qua_hoi_dong h ON h.id=i.doi_tuong_id
  WHERE i.hanh_dong=N'council.noop' AND i.loai_doi_tuong=N'hb_phien_ket_qua_hoi_dong' AND(h.id IS NULL OR h.hoan_tat<>1
   OR COALESCE(APPLOCK_MODE('public',CONCAT(N'hocbong:council:run:',h.lan_xet_kkht_id),'Transaction'),'NoLock')<>N'Exclusive'
   OR EXISTS(SELECT 1 FROM dbo.hb_phien_ket_qua_hoi_dong n WHERE n.nguoi_nhap_id=i.nguoi_dung_id AND n.ma_lenh=i.correlation_id)
   OR ISJSON(i.du_lieu_sau)<>1 OR JSON_VALUE(i.du_lieu_sau,'$.requestHash') IS NULL OR DATALENGTH(JSON_VALUE(i.du_lieu_sau,'$.requestHash'))<>86
   OR JSON_VALUE(i.du_lieu_sau,'$.requestHash') COLLATE Latin1_General_100_BIN2 LIKE N'%[^A-Za-z0-9_-]%')) THROW 51996,'COUNCIL_NOOP_RECEIPT_INVALID',1;
END;
GO
CREATE TRIGGER dbo.tr_hb_council_rows ON dbo.hb_ket_qua_cuoi AFTER INSERT,UPDATE,DELETE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM deleted) THROW 51996,'COUNCIL_ROWS_APPEND_ONLY',1;
 IF EXISTS(SELECT 1 FROM inserted i LEFT JOIN dbo.hb_phien_ket_qua_hoi_dong h ON h.id=i.phien_id LEFT JOIN dbo.kkht_ket_qua_xet k ON k.id=i.ket_qua_kkht_id WHERE
  h.id IS NULL OR h.hoan_tat<>0 OR k.id IS NULL OR k.ket_qua_dieu_kien<>'DAT' OR k.so_tien_tu_dong IS NULL OR k.loai_hoc_bong IS NULL
  OR k.lan_xet_id<>h.lan_xet_kkht_id OR k.generation<>h.generation OR k.sinh_vien_id<>i.sinh_vien_id OR k.hoc_ky_id<>i.hoc_ky_id OR i.hoc_ky_id<>h.hoc_ky_id
  OR COALESCE(APPLOCK_MODE('public',CONCAT(N'hocbong:council:run:',h.lan_xet_kkht_id),'Transaction'),'NoLock')<>N'Exclusive'
  OR(i.quyet_dinh='CAP' AND i.muc_hb_cuoi<>k.so_tien_tu_dong AND NULLIF(LTRIM(RTRIM(i.ly_do)),N'') IS NULL)) THROW 51996,'COUNCIL_ROW_INVALID',1;
END;
GO
ALTER TABLE dbo.hb_tai_lieu_nghiep_vu ADD phien_ket_qua_id bigint NULL CONSTRAINT fk_hb_document_council REFERENCES dbo.hb_phien_ket_qua_hoi_dong(id);
GO
CREATE TRIGGER dbo.tr_hb_document_council ON dbo.hb_tai_lieu_nghiep_vu AFTER INSERT,UPDATE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM inserted i JOIN deleted d ON d.id=i.id WHERE EXISTS(SELECT i.phien_ket_qua_id EXCEPT SELECT d.phien_ket_qua_id)) THROW 51996,'DOCUMENT_COUNCIL_IDENTITY_IMMUTABLE',1;
 IF EXISTS(SELECT 1 FROM inserted i LEFT JOIN dbo.hb_phien_ket_qua_hoi_dong h ON h.id=i.phien_ket_qua_id WHERE i.phien_ket_qua_id IS NOT NULL AND(h.id IS NULL OR h.hoan_tat<>1 OR h.dot_xet_id<>i.dot_xet_id OR h.lan_xet_kkht_id<>i.lan_xet_id OR h.pham_vi_id<>i.pham_vi_id)) THROW 51996,'DOCUMENT_COUNCIL_INVALID',1;
END;
GO

ALTER TRIGGER dbo.tr_hb_pdf_versions ON dbo.phien_ban_van_ban AFTER INSERT,UPDATE,DELETE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM deleted d JOIN inserted i ON i.id=d.id JOIN dbo.hb_tai_lieu_nghiep_vu h ON h.van_ban_id=i.van_ban_id WHERE i.van_ban_id<>d.van_ban_id)
  THROW 51994,N'Foreign versions cannot be moved into HB by UPDATE.',1;
 IF EXISTS(SELECT 1 FROM deleted d JOIN dbo.hb_tai_lieu_nghiep_vu h ON h.van_ban_id=d.van_ban_id LEFT JOIN inserted i ON i.id=d.id
  WHERE i.id IS NULL OR EXISTS(
   SELECT i.id,i.van_ban_id,i.so_phien_ban,CONVERT(varbinary(max),i.tieu_de_tai_thoi_diem_chot),i.tep_goc_id,CONVERT(varbinary(max),i.ma_tham_chieu_nghiep_vu),i.lan_sua_doi_nghiep_vu,CONVERT(varbinary(max),i.sha256_tap_du_lieu),i.nguoi_tao_id,i.thoi_diem_tao,i.nguoi_doi_chieu_id,i.thoi_diem_doi_chieu
   EXCEPT SELECT d.id,d.van_ban_id,d.so_phien_ban,CONVERT(varbinary(max),d.tieu_de_tai_thoi_diem_chot),d.tep_goc_id,CONVERT(varbinary(max),d.ma_tham_chieu_nghiep_vu),d.lan_sua_doi_nghiep_vu,CONVERT(varbinary(max),d.sha256_tap_du_lieu),d.nguoi_tao_id,d.thoi_diem_tao,d.nguoi_doi_chieu_id,d.thoi_diem_doi_chieu) OR
   (d.thoi_diem_chot IS NOT NULL AND EXISTS(SELECT CONVERT(varbinary(max),i.trang_thai_noi_dung),i.nguoi_chot_id,i.thoi_diem_chot EXCEPT SELECT CONVERT(varbinary(max),d.trang_thai_noi_dung),d.nguoi_chot_id,d.thoi_diem_chot)))
  THROW 51995,N'HB PDF versions are append-only; locked versions cannot change.',1;
 IF EXISTS(SELECT 1 FROM inserted i JOIN dbo.van_ban b ON b.id=i.van_ban_id LEFT JOIN dbo.hb_tai_lieu_nghiep_vu h ON h.van_ban_id=i.van_ban_id
  WHERE b.ma_phan_he=N'HOC_BONG' AND h.id IS NULL)
  THROW 51994,N'HB PDF requires its real business document.',1;
 IF EXISTS(SELECT 1 FROM inserted i JOIN dbo.hb_tai_lieu_nghiep_vu h ON h.van_ban_id=i.van_ban_id LEFT JOIN deleted d ON d.id=i.id
  WHERE COALESCE(APPLOCK_MODE('public',CONCAT(N'hocbong:documents:run:',h.lan_xet_id),'Transaction'),'NoLock')<>N'Exclusive'
   OR (d.id IS NULL AND(h.trang_thai<>N'draft' OR EXISTS(SELECT 1 FROM dbo.phien_ban_van_ban p WHERE p.van_ban_id=i.van_ban_id AND p.thoi_diem_chot IS NOT NULL)))
   OR (d.id IS NULL AND i.so_phien_ban<>(SELECT COUNT(*) FROM dbo.phien_ban_van_ban p WHERE p.van_ban_id=i.van_ban_id))
   OR (i.thoi_diem_chot IS NOT NULL AND i.so_phien_ban<>(SELECT MAX(p.so_phien_ban) FROM dbo.phien_ban_van_ban p WHERE p.van_ban_id=i.van_ban_id))
   OR (i.thoi_diem_chot IS NULL AND(ISNULL(i.trang_thai_noi_dung,N'')<>N'draft' OR i.nguoi_chot_id IS NOT NULL))
   OR (i.thoi_diem_chot IS NOT NULL AND(ISNULL(i.trang_thai_noi_dung,N'')<>N'locked' OR i.nguoi_chot_id IS NULL OR i.thoi_diem_chot<i.thoi_diem_tao))
   OR i.tep_goc_id IS NULL OR i.nguoi_tao_id IS NULL OR i.thoi_diem_tao IS NULL
   OR (h.phien_ket_qua_id IS NULL AND i.sha256_tap_du_lieu IS NOT NULL)
   OR (h.phien_ket_qua_id IS NOT NULL AND NOT EXISTS(SELECT 1 FROM dbo.hb_phien_ket_qua_hoi_dong c WHERE c.id=h.phien_ket_qua_id AND c.hoan_tat=1 AND CONVERT(varbinary(max),i.sha256_tap_du_lieu)=CONVERT(varbinary(max),c.bam_tap_du_lieu))))
  THROW 51994,N'Invalid HB PDF version/order/lock; Council dataset hash must match the exact sealed revision.',1;
 IF EXISTS(SELECT 1 FROM inserted i JOIN dbo.hb_tai_lieu_nghiep_vu h ON h.van_ban_id=i.van_ban_id LEFT JOIN dbo.tep_dinh_kem f WITH(UPDLOCK,HOLDLOCK) ON f.id=i.tep_goc_id
  WHERE f.id IS NULL OR EXISTS(SELECT CONVERT(varbinary(max),f.pham_vi_hien_thi) EXCEPT SELECT CONVERT(varbinary(max),N'module:hoc_bong')) OR f.nguoi_so_huu_id IS NULL OR f.nguoi_so_huu_id<>i.nguoi_tao_id
   OR ISNULL(f.kieu_noi_dung,N'')<>N'application/pdf' OR ISNULL(f.trang_thai_luu_tru,N'')<>N'available' OR f.thoi_diem_xoa IS NOT NULL
   OR f.sha256 IS NULL OR DATALENGTH(f.sha256)<>64 OR f.sha256 COLLATE Latin1_General_100_BIN2 LIKE '%[^0-9a-f]%'
   OR (SELECT COUNT_BIG(*) FROM dbo.phien_ban_van_ban p WHERE p.tep_goc_id=i.tep_goc_id)>1)
  THROW 51994,N'HB PDF scope, owner, readiness, hash or single binding is invalid.',1;
END;

GO

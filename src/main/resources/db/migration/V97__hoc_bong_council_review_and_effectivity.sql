-- T08.4 + T08.5 / NCTDT-06. Preserve every sealed dataset; activate only at PP confirmation.
SET NOCOUNT ON;
SET XACT_ABORT ON;
DECLARE @lock int,@version bigint,@pp bigint;
SELECT @version=catalog_version FROM dbo.authz_catalog_meta WHERE id=1;
EXEC @lock=sys.sp_getapplock @Resource=N'ctsv:authz:admin-ctsv-guard',@LockMode=N'Exclusive',@LockOwner=N'Transaction',@LockTimeout=5000;
IF @lock IS NULL OR @lock<0 THROW 51997,'REVIEW_CATALOG_UNAVAILABLE',1;
SELECT @version=catalog_version FROM dbo.authz_catalog_meta WITH(UPDLOCK,HOLDLOCK) WHERE id=1;
SELECT @pp=id FROM dbo.vai_tro WHERE ma=N'pho_truong_phong' AND cach_gan=N'GAN_TRUC_TIEP' AND pham_vi_mac_dinh=N'TOAN_TRUONG';
IF @version IS NULL OR @pp IS NULL THROW 51997,'REVIEW_CANONICAL_ROLE_REQUIRED',1;
IF EXISTS(SELECT 1 FROM dbo.quyen WHERE ma=N'hocbong.kkht.decision.confirm' AND(ma_phan_he<>N'HOC_BONG' OR chi_doc<>0 OR la_quyen_bao_ve<>0)) THROW 51997,'REVIEW_CATALOG_CONFLICT',1;
IF NOT EXISTS(SELECT 1 FROM dbo.quyen WHERE ma=N'hocbong.kkht.decision.confirm')
 INSERT dbo.quyen(ma,ma_phan_he,chi_doc,la_quyen_bao_ve,dang_hoat_dong) VALUES(N'hocbong.kkht.decision.confirm',N'HOC_BONG',0,0,1);
DECLARE @permission bigint=(SELECT id FROM dbo.quyen WHERE ma=N'hocbong.kkht.decision.confirm');
IF NOT EXISTS(SELECT 1 FROM dbo.vai_tro_tran_quyen WHERE vai_tro_id=@pp AND quyen_id=@permission AND ma_phan_he_ap_dung=N'HOC_BONG')
 INSERT dbo.vai_tro_tran_quyen(vai_tro_id,quyen_id,ma_phan_he_ap_dung,pham_vi_yeu_cau,la_bat_buoc) VALUES(@pp,@permission,N'HOC_BONG',N'TOAN_TRUONG',0);
IF NOT EXISTS(SELECT 1 FROM dbo.vai_tro_quyen WHERE vai_tro_id=@pp AND quyen_id=@permission AND ma_phan_he_ap_dung=N'HOC_BONG')
 INSERT dbo.vai_tro_quyen(vai_tro_id,quyen_id,ma_phan_he_ap_dung,pham_vi_yeu_cau) VALUES(@pp,@permission,N'HOC_BONG',N'TOAN_TRUONG');
-- Do not grant global round.read or mutate any account grant. PHT is not a confirmer.
UPDATE dbo.authz_catalog_meta SET catalog_version=catalog_version+1,updated_at=SYSUTCDATETIME() WHERE id=1;

CREATE TABLE dbo.hb_kiem_tra_ket_qua(
 id bigint IDENTITY PRIMARY KEY,
 dot_xet_id bigint NOT NULL REFERENCES dbo.kkht_dot_xet(id),
 phien_id bigint NOT NULL REFERENCES dbo.hb_phien_ket_qua_hoi_dong(id),
 tai_lieu_id bigint NOT NULL REFERENCES dbo.hb_tai_lieu_nghiep_vu(id),
 phien_van_ban_id bigint NOT NULL REFERENCES dbo.phien_ban_van_ban(id),
 nguoi_gui_id bigint NOT NULL REFERENCES dbo.nguoi_dung(id),
 gui_luc datetimeoffset(7) NOT NULL,
 ma_lenh_gui uniqueidentifier NOT NULL,
 bam_lenh_gui varchar(43) COLLATE Latin1_General_100_BIN2 NOT NULL,
 trang_thai varchar(24) COLLATE Latin1_General_100_BIN2 NOT NULL,
 nguoi_kiem_tra_id bigint NULL REFERENCES dbo.nguoi_dung(id),
 kiem_tra_luc datetimeoffset(7) NULL,
 noi_dung_can_sua nvarchar(2000) NULL,
 ma_lenh_kiem_tra uniqueidentifier NULL,
 bam_lenh_kiem_tra varchar(43) COLLATE Latin1_General_100_BIN2 NULL,
 phien_ban_ky_thuat rowversion NOT NULL,
 CONSTRAINT uq_hb_review_send UNIQUE(nguoi_gui_id,ma_lenh_gui),
 CONSTRAINT ck_hb_review_state CHECK(trang_thai IN('submitted','changes_requested','confirmed')),
 CONSTRAINT ck_hb_review_hash CHECK(DATALENGTH(bam_lenh_gui)=43 AND bam_lenh_gui NOT LIKE '%[^-_A-Za-z0-9]%' AND
  (bam_lenh_kiem_tra IS NULL OR(DATALENGTH(bam_lenh_kiem_tra)=43 AND bam_lenh_kiem_tra NOT LIKE '%[^-_A-Za-z0-9]%'))),
 CONSTRAINT ck_hb_review_terminal CHECK(
  (trang_thai='submitted' AND nguoi_kiem_tra_id IS NULL AND kiem_tra_luc IS NULL AND noi_dung_can_sua IS NULL AND ma_lenh_kiem_tra IS NULL AND bam_lenh_kiem_tra IS NULL) OR
  (trang_thai IN('changes_requested','confirmed') AND nguoi_kiem_tra_id IS NOT NULL AND kiem_tra_luc IS NOT NULL AND ma_lenh_kiem_tra IS NOT NULL AND bam_lenh_kiem_tra IS NOT NULL AND
   ((trang_thai='confirmed' AND noi_dung_can_sua IS NULL) OR(trang_thai='changes_requested' AND NULLIF(TRIM(noi_dung_can_sua),N'') IS NOT NULL)))),
 CONSTRAINT ck_hb_review_utc CHECK(DATEPART(TZOFFSET,gui_luc)=0 AND(kiem_tra_luc IS NULL OR(DATEPART(TZOFFSET,kiem_tra_luc)=0 AND kiem_tra_luc>=gui_luc)))
);
CREATE UNIQUE INDEX uq_hb_review_terminal_receipt ON dbo.hb_kiem_tra_ket_qua(nguoi_kiem_tra_id,ma_lenh_kiem_tra) WHERE ma_lenh_kiem_tra IS NOT NULL;
CREATE UNIQUE INDEX uq_hb_review_pending ON dbo.hb_kiem_tra_ket_qua(dot_xet_id) WHERE trang_thai='submitted';
CREATE UNIQUE INDEX uq_hb_review_confirmed ON dbo.hb_kiem_tra_ket_qua(dot_xet_id) WHERE trang_thai='confirmed';
CREATE INDEX ix_hb_review_state ON dbo.hb_kiem_tra_ket_qua(trang_thai,id DESC);
CREATE INDEX ix_hb_review_round ON dbo.hb_kiem_tra_ket_qua(dot_xet_id,id DESC);

ALTER TABLE dbo.hb_ket_qua_cuoi ADD dang_hieu_luc bit NOT NULL CONSTRAINT df_hb_final_effective DEFAULT(0) WITH VALUES;
GO
-- Local predicate, not a join to header and not restricted to CAP. Covers absent keys too.
CREATE UNIQUE INDEX uq_hb_final_effective_student_semester ON dbo.hb_ket_qua_cuoi(sinh_vien_id,hoc_ky_id) WHERE dang_hieu_luc=1;
GO
ALTER TRIGGER dbo.tr_hb_council_rows ON dbo.hb_ket_qua_cuoi AFTER INSERT,UPDATE,DELETE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM deleted d LEFT JOIN inserted i ON i.id=d.id WHERE i.id IS NULL OR d.dang_hieu_luc<>0 OR i.dang_hieu_luc<>1 OR EXISTS(
  SELECT i.id,i.phien_id,i.ket_qua_kkht_id,i.sinh_vien_id,i.hoc_ky_id,CONVERT(varbinary(max),i.quyet_dinh),i.muc_hb_cuoi,CONVERT(varbinary(max),i.ly_do)
  EXCEPT SELECT d.id,d.phien_id,d.ket_qua_kkht_id,d.sinh_vien_id,d.hoc_ky_id,CONVERT(varbinary(max),d.quyet_dinh),d.muc_hb_cuoi,CONVERT(varbinary(max),d.ly_do))) THROW 51996,'COUNCIL_ROWS_APPEND_ONLY',1;
 IF EXISTS(SELECT 1 FROM inserted i JOIN deleted d ON d.id=i.id JOIN dbo.hb_phien_ket_qua_hoi_dong h ON h.id=i.phien_id WHERE
  NOT EXISTS(SELECT 1 FROM dbo.hb_kiem_tra_ket_qua v WHERE v.phien_id=i.phien_id AND v.trang_thai='confirmed') OR
  COALESCE(APPLOCK_MODE('public',CONCAT(N'hocbong:council:run:',h.lan_xet_kkht_id),'Transaction'),'NoLock')<>N'Exclusive' OR
  COALESCE(APPLOCK_MODE('public',N'ctsv.hocbong.kkht.rounds','Transaction'),'NoLock')<>N'Exclusive') THROW 51997,'EFFECTIVITY_CONFIRMATION_REQUIRED',1;
 IF EXISTS(SELECT 1 FROM inserted i LEFT JOIN deleted old ON old.id=i.id LEFT JOIN dbo.hb_phien_ket_qua_hoi_dong h ON h.id=i.phien_id LEFT JOIN dbo.kkht_ket_qua_xet k ON k.id=i.ket_qua_kkht_id WHERE old.id IS NULL AND(
  i.dang_hieu_luc<>0 OR h.id IS NULL OR h.hoan_tat<>0 OR k.id IS NULL OR k.ket_qua_dieu_kien<>'DAT' OR k.so_tien_tu_dong IS NULL OR k.loai_hoc_bong IS NULL
  OR k.lan_xet_id<>h.lan_xet_kkht_id OR k.generation<>h.generation OR k.sinh_vien_id<>i.sinh_vien_id OR k.hoc_ky_id<>i.hoc_ky_id OR i.hoc_ky_id<>h.hoc_ky_id
  OR COALESCE(APPLOCK_MODE('public',CONCAT(N'hocbong:council:run:',h.lan_xet_kkht_id),'Transaction'),'NoLock')<>N'Exclusive'
  OR(i.quyet_dinh='CAP' AND i.muc_hb_cuoi<>k.so_tien_tu_dong AND NULLIF(LTRIM(RTRIM(i.ly_do)),N'') IS NULL))) THROW 51996,'COUNCIL_ROW_INVALID',1;
END;
GO
CREATE TRIGGER dbo.tr_hb_review ON dbo.hb_kiem_tra_ket_qua AFTER INSERT,UPDATE,DELETE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM deleted d LEFT JOIN inserted i ON i.id=d.id WHERE i.id IS NULL OR d.trang_thai<>'submitted' OR i.trang_thai NOT IN('changes_requested','confirmed') OR EXISTS(
  SELECT i.id,i.dot_xet_id,i.phien_id,i.tai_lieu_id,i.phien_van_ban_id,i.nguoi_gui_id,i.gui_luc,i.ma_lenh_gui,CONVERT(varbinary(max),i.bam_lenh_gui)
  EXCEPT SELECT d.id,d.dot_xet_id,d.phien_id,d.tai_lieu_id,d.phien_van_ban_id,d.nguoi_gui_id,d.gui_luc,d.ma_lenh_gui,CONVERT(varbinary(max),d.bam_lenh_gui))) THROW 51997,'REVIEW_IMMUTABLE_OR_TERMINAL',1;
 IF EXISTS(SELECT 1 FROM inserted i LEFT JOIN deleted d ON d.id=i.id WHERE d.id IS NULL AND i.trang_thai<>'submitted') THROW 51997,'REVIEW_STATE_INVALID',1;
 IF EXISTS(SELECT 1 FROM inserted i JOIN dbo.hb_phien_ket_qua_hoi_dong h ON h.id=i.phien_id WHERE
  COALESCE(APPLOCK_MODE('public',N'ctsv.hocbong.kkht.rounds','Transaction'),'NoLock')<>'Exclusive' OR
  COALESCE(APPLOCK_MODE('public',CONCAT(N'hocbong:council:run:',h.lan_xet_kkht_id),'Transaction'),'NoLock')<>'Exclusive' OR
  COALESCE(APPLOCK_MODE('public',N'hocbong:configured-groups:1','Transaction'),'NoLock')<>'Exclusive' OR
  COALESCE(APPLOCK_MODE('public',CONCAT(N'hocbong:documents:run:',h.lan_xet_kkht_id),'Transaction'),'NoLock')<>'Exclusive') THROW 51997,'REVIEW_FENCE_REQUIRED',1;
 IF EXISTS(SELECT 1 FROM inserted i LEFT JOIN dbo.hb_phien_ket_qua_hoi_dong h ON h.id=i.phien_id LEFT JOIN dbo.hb_tai_lieu_nghiep_vu b ON b.id=i.tai_lieu_id LEFT JOIN dbo.phien_ban_van_ban p ON p.id=i.phien_van_ban_id
  WHERE h.id IS NULL OR h.hoan_tat<>1 OR h.dot_xet_id<>i.dot_xet_id OR b.id IS NULL OR b.phien_ket_qua_id IS NULL OR b.phien_ket_qua_id<>h.id OR b.loai_tai_lieu<>N'BIEN_BAN_HOI_DONG' OR b.loai_pham_vi<>N'round'
   OR b.trang_thai<>N'locked' OR p.id IS NULL OR p.van_ban_id<>b.van_ban_id OR p.thoi_diem_chot IS NULL OR p.sha256_tap_du_lieu IS NULL OR CONVERT(varbinary(max),p.sha256_tap_du_lieu)<>CONVERT(varbinary(max),h.bam_tap_du_lieu)) THROW 51997,'REVIEW_EXACT_DOCUMENT_REQUIRED',1;
 IF EXISTS(SELECT 1 FROM inserted i JOIN dbo.hb_phien_ket_qua_hoi_dong h ON h.id=i.phien_id JOIN dbo.kkht_lan_xet r ON r.id=h.lan_xet_kkht_id JOIN dbo.kkht_dot_xet d ON d.id=i.dot_xet_id LEFT JOIN deleted old ON old.id=i.id
  WHERE(old.id IS NULL OR i.trang_thai='confirmed') AND(d.trang_thai<>CASE WHEN old.id IS NULL THEN N'draft' ELSE N'reviewing' END
   OR r.trang_thai<>'succeeded' OR d.pham_vi_hien_tai_id<>h.pham_vi_id OR d.phien_ban_dau_vao<>r.input_revision OR d.quy_tac_id<>r.quy_tac_id
   OR EXISTS(SELECT 1 FROM dbo.kkht_lan_xet n WHERE n.dot_xet_id=d.id AND n.lan_chay>r.lan_chay)
   OR EXISTS(SELECT 1 FROM dbo.hb_phien_ket_qua_hoi_dong n WHERE n.lan_xet_kkht_id=r.id AND n.phien_ban>h.phien_ban))) THROW 51997,'REVIEW_SOURCE_CHANGED',1;
 IF EXISTS(SELECT 1 FROM inserted i JOIN dbo.hb_phien_ket_qua_hoi_dong h ON h.id=i.phien_id LEFT JOIN deleted old ON old.id=i.id
  JOIN dbo.kkht_nhom_pham_vi s ON s.pham_vi_id=h.pham_vi_id LEFT JOIN dbo.hb_nhom_ctdt g WITH(UPDLOCK,HOLDLOCK) ON g.id=s.nhom_ctdt_id
  WHERE(old.id IS NULL OR i.trang_thai='confirmed') AND(g.id IS NULL OR g.da_xoa=1 OR g.phien_thanh_vien<>s.phien_thanh_vien)) THROW 51997,'REVIEW_MEMBERSHIP_CHANGED',1;
 IF EXISTS(SELECT 1 FROM inserted i JOIN dbo.hb_phien_ket_qua_hoi_dong h ON h.id=i.phien_id JOIN dbo.kkht_lan_xet r ON r.id=h.lan_xet_kkht_id LEFT JOIN deleted old ON old.id=i.id
  CROSS APPLY OPENJSON(r.ket_qua_cong_bo_json,'$.groups') WITH(rootId bigint '$.fund.rootId',versionId bigint '$.fund.versionId') b LEFT JOIN dbo.kkht_nhom_quy f WITH(HOLDLOCK) ON f.id=b.rootId
  WHERE(old.id IS NULL OR i.trang_thai='confirmed') AND(f.id IS NULL OR f.phien_quy_hien_tai_id<>b.versionId)) THROW 51997,'REVIEW_FUND_CHANGED',1;
 IF EXISTS(SELECT 1 FROM inserted i JOIN dbo.hb_kiem_tra_ket_qua other ON other.id<>i.id AND(
  (other.nguoi_gui_id=i.nguoi_kiem_tra_id AND other.ma_lenh_gui=i.ma_lenh_kiem_tra) OR(other.nguoi_kiem_tra_id=i.nguoi_gui_id AND other.ma_lenh_kiem_tra=i.ma_lenh_gui)))
  OR EXISTS(SELECT 1 FROM inserted i WHERE i.nguoi_gui_id=i.nguoi_kiem_tra_id AND i.ma_lenh_gui=i.ma_lenh_kiem_tra) THROW 51997,'REVIEW_RECEIPT_REUSED',1;
 -- All effects are part of this statement/caller transaction; an audit failure rolls them back.
 UPDATE c SET dang_hieu_luc=1 FROM dbo.hb_ket_qua_cuoi c JOIN inserted i ON i.phien_id=c.phien_id WHERE i.trang_thai='confirmed';
 UPDATE g SET khoa_thanh_vien_luc=i.kiem_tra_luc,sua_luc=i.kiem_tra_luc FROM dbo.hb_nhom_ctdt g JOIN dbo.kkht_nhom_pham_vi s ON s.nhom_ctdt_id=g.id
  JOIN dbo.hb_phien_ket_qua_hoi_dong h ON h.pham_vi_id=s.pham_vi_id JOIN inserted i ON i.phien_id=h.id WHERE i.trang_thai='confirmed' AND g.khoa_thanh_vien_luc IS NULL;
 UPDATE d SET trang_thai=CASE i.trang_thai WHEN 'submitted' THEN N'reviewing' WHEN 'confirmed' THEN N'confirmed' ELSE N'draft' END
  FROM dbo.kkht_dot_xet d JOIN inserted i ON i.dot_xet_id=d.id;
END;
GO
CREATE TRIGGER dbo.tr_hb_review_round ON dbo.kkht_dot_xet AFTER UPDATE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM inserted i JOIN deleted d ON d.id=i.id WHERE d.trang_thai=N'confirmed' OR(d.trang_thai=N'reviewing' AND i.trang_thai=N'reviewing') OR
  (i.trang_thai<>d.trang_thai AND(N'reviewing' IN(i.trang_thai,d.trang_thai) OR i.trang_thai=N'confirmed') AND(
   COALESCE(APPLOCK_MODE('public',N'ctsv.hocbong.kkht.rounds','Transaction'),'NoLock')<>'Exclusive' OR NOT EXISTS(
    SELECT 1 FROM dbo.hb_kiem_tra_ket_qua v WHERE v.dot_xet_id=i.id AND v.id=(SELECT MAX(n.id) FROM dbo.hb_kiem_tra_ket_qua n WHERE n.dot_xet_id=i.id)
     AND i.trang_thai=CASE v.trang_thai WHEN 'submitted' THEN N'reviewing' WHEN 'confirmed' THEN N'confirmed' ELSE N'draft' END)))) THROW 51997,'REVIEW_ROUND_LOCKED_OR_INVALID',1;
END;
GO
CREATE TRIGGER dbo.tr_hb_review_group_lock ON dbo.hb_nhom_ctdt AFTER UPDATE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM inserted i JOIN deleted d ON d.id=i.id WHERE d.khoa_thanh_vien_luc IS NULL AND i.khoa_thanh_vien_luc IS NOT NULL AND NOT EXISTS(
  SELECT 1 FROM dbo.kkht_nhom_pham_vi s JOIN dbo.hb_phien_ket_qua_hoi_dong h ON h.pham_vi_id=s.pham_vi_id JOIN dbo.hb_kiem_tra_ket_qua v ON v.phien_id=h.id
  WHERE s.nhom_ctdt_id=i.id AND s.phien_thanh_vien=i.phien_thanh_vien AND v.trang_thai='confirmed' AND v.kiem_tra_luc=i.khoa_thanh_vien_luc)) THROW 51997,'GROUP_CONFIRMATION_REQUIRED',1;
END;
GO

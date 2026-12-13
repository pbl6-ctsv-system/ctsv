-- T08.1: logical HB documents reuse Shared document versions and scoped ManagedFiles.
-- No PDF bytes, result copies, Council confirmation or signing workflow is introduced here.
SET NOCOUNT ON;
SET XACT_ABORT ON;

DECLARE @version bigint,@lock int,@cv bigint,@permission bigint;
-- JDBC starts its physical transaction on table access, before the transaction-owned app lock.
SELECT @version=catalog_version FROM dbo.authz_catalog_meta WHERE id=1;
IF @@TRANCOUNT=0 THROW 51994,N'T08.1 requires a physical migration transaction.',1;
EXEC @lock=sys.sp_getapplock @Resource=N'ctsv:authz:admin-ctsv-guard',@LockMode=N'Exclusive',@LockOwner=N'Transaction',@LockTimeout=5000;
IF @lock<0 THROW 51994,N'Permission catalogue unavailable.',1;
SELECT @version=catalog_version FROM dbo.authz_catalog_meta WITH(UPDLOCK,HOLDLOCK) WHERE id=1;
SELECT @cv=id FROM dbo.vai_tro WHERE ma=N'cv_ctsv' AND cach_gan=N'GAN_TRUC_TIEP' AND pham_vi_mac_dinh=N'TOAN_TRUONG';
IF @version IS NULL OR @cv IS NULL THROW 51994,N'Canonical authorization catalogue missing.',1;
IF EXISTS(SELECT 1 FROM dbo.quyen WHERE ma=N'hocbong.kkht.decision.manage' AND (ma_phan_he<>N'HOC_BONG' OR chi_doc<>0 OR la_quyen_bao_ve<>0))
 THROW 51994,N'Conflicting decision permission metadata.',1;
IF NOT EXISTS(SELECT 1 FROM dbo.quyen WHERE ma=N'hocbong.kkht.decision.manage')
 INSERT dbo.quyen(ma,ma_phan_he,chi_doc,la_quyen_bao_ve,dang_hoat_dong) VALUES(N'hocbong.kkht.decision.manage',N'HOC_BONG',0,0,1);
SELECT @permission=id FROM dbo.quyen WHERE ma=N'hocbong.kkht.decision.manage';
IF NOT EXISTS(SELECT 1 FROM dbo.vai_tro_tran_quyen WHERE vai_tro_id=@cv AND quyen_id=@permission AND ma_phan_he_ap_dung=N'HOC_BONG')
 INSERT dbo.vai_tro_tran_quyen(vai_tro_id,quyen_id,ma_phan_he_ap_dung,pham_vi_yeu_cau,la_bat_buoc) VALUES(@cv,@permission,N'HOC_BONG',N'TOAN_TRUONG',0);
IF NOT EXISTS(SELECT 1 FROM dbo.vai_tro_quyen WHERE vai_tro_id=@cv AND quyen_id=@permission AND ma_phan_he_ap_dung=N'HOC_BONG')
 INSERT dbo.vai_tro_quyen(vai_tro_id,quyen_id,ma_phan_he_ap_dung,pham_vi_yeu_cau) VALUES(@cv,@permission,N'HOC_BONG',N'TOAN_TRUONG');
-- No direct user grants or PP/PHT confirmation/signing permissions are created.
UPDATE dbo.authz_catalog_meta SET catalog_version=catalog_version+1,updated_at=SYSUTCDATETIME() WHERE id=1;

CREATE TABLE dbo.hb_tai_lieu_nghiep_vu(
 id bigint IDENTITY PRIMARY KEY,
 van_ban_id bigint NOT NULL CONSTRAINT fk_hb_document_shared REFERENCES dbo.van_ban(id),
 dot_xet_id bigint NOT NULL CONSTRAINT fk_hb_document_round REFERENCES dbo.kkht_dot_xet(id),
 lan_xet_id bigint NOT NULL CONSTRAINT fk_hb_document_run REFERENCES dbo.kkht_lan_xet(id),
 pham_vi_id bigint NOT NULL CONSTRAINT fk_hb_document_scope REFERENCES dbo.kkht_pham_vi_dot(id),
 loai_tai_lieu nvarchar(32) NOT NULL,
 loai_pham_vi nvarchar(32) NOT NULL,
 nhom_pham_vi_id bigint NULL CONSTRAINT fk_hb_document_group REFERENCES dbo.kkht_nhom_pham_vi(id),
 nganh_quoc_gia_id bigint NULL,
 chuong_trinh_dao_tao_id bigint NULL,
 trang_thai nvarchar(16) NOT NULL,
 nguoi_tao_id bigint NOT NULL CONSTRAINT fk_hb_document_actor REFERENCES dbo.nguoi_dung(id),
 tao_luc datetimeoffset(7) NOT NULL,
 cap_nhat_luc datetimeoffset(7) NOT NULL,
 ma_lenh_tao uniqueidentifier NOT NULL,
 bam_lenh_tao binary(32) NOT NULL,
 phien_ban_ky_thuat rowversion NOT NULL,
 CONSTRAINT uq_hb_document_shared UNIQUE(van_ban_id),
 CONSTRAINT uq_hb_document_request UNIQUE(nguoi_tao_id,ma_lenh_tao),
 CONSTRAINT ck_hb_document_type CHECK(CONVERT(varbinary(max),loai_tai_lieu) IN(CONVERT(varbinary(max),N'BIEN_BAN_HOI_DONG'),CONVERT(varbinary(max),N'DANH_SACH_KET_QUA'))),
 CONSTRAINT ck_hb_document_state CHECK(CONVERT(varbinary(max),trang_thai) IN(CONVERT(varbinary(max),N'draft'),CONVERT(varbinary(max),N'locked'))),
 CONSTRAINT ck_hb_document_scope_kind CHECK(CONVERT(varbinary(max),loai_pham_vi) IN(CONVERT(varbinary(max),N'round'),CONVERT(varbinary(max),N'group'),CONVERT(varbinary(max),N'national-major'),CONVERT(varbinary(max),N'programme'))),
 CONSTRAINT ck_hb_document_scope CHECK(
  (loai_pham_vi=N'round' AND nhom_pham_vi_id IS NULL AND nganh_quoc_gia_id IS NULL AND chuong_trinh_dao_tao_id IS NULL) OR
  (loai_tai_lieu=N'DANH_SACH_KET_QUA' AND (
   (loai_pham_vi=N'group' AND nhom_pham_vi_id IS NOT NULL AND nganh_quoc_gia_id IS NULL AND chuong_trinh_dao_tao_id IS NULL) OR
   (loai_pham_vi=N'national-major' AND nhom_pham_vi_id IS NULL AND nganh_quoc_gia_id IS NOT NULL AND chuong_trinh_dao_tao_id IS NULL) OR
   (loai_pham_vi=N'programme' AND nhom_pham_vi_id IS NOT NULL AND nganh_quoc_gia_id IS NULL AND chuong_trinh_dao_tao_id IS NOT NULL)))),
 CONSTRAINT ck_hb_document_times CHECK(cap_nhat_luc>=tao_luc)
);
CREATE INDEX ix_hb_document_run ON dbo.hb_tai_lieu_nghiep_vu(dot_xet_id,lan_xet_id,id DESC);
GO
CREATE TRIGGER dbo.tr_hb_document_context ON dbo.hb_tai_lieu_nghiep_vu AFTER INSERT,UPDATE,DELETE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM deleted d LEFT JOIN inserted i ON i.id=d.id WHERE i.id IS NULL OR EXISTS(
  SELECT i.id,i.van_ban_id,i.dot_xet_id,i.lan_xet_id,i.pham_vi_id,CONVERT(varbinary(max),i.loai_tai_lieu),CONVERT(varbinary(max),i.loai_pham_vi),i.nhom_pham_vi_id,i.nganh_quoc_gia_id,i.chuong_trinh_dao_tao_id,i.nguoi_tao_id,i.tao_luc,i.ma_lenh_tao,i.bam_lenh_tao
  EXCEPT SELECT d.id,d.van_ban_id,d.dot_xet_id,d.lan_xet_id,d.pham_vi_id,CONVERT(varbinary(max),d.loai_tai_lieu),CONVERT(varbinary(max),d.loai_pham_vi),d.nhom_pham_vi_id,d.nganh_quoc_gia_id,d.chuong_trinh_dao_tao_id,d.nguoi_tao_id,d.tao_luc,d.ma_lenh_tao,d.bam_lenh_tao))
  THROW 51994,N'Document identity, source references and receipt are immutable.',1;
 IF EXISTS(SELECT 1 FROM deleted d JOIN inserted i ON i.id=d.id WHERE d.trang_thai=N'locked' AND EXISTS(SELECT CONVERT(varbinary(max),i.trang_thai),i.cap_nhat_luc EXCEPT SELECT CONVERT(varbinary(max),d.trang_thai),d.cap_nhat_luc))
  THROW 51995,N'Document is locked.',1;
 IF EXISTS(SELECT 1 FROM inserted i WHERE COALESCE(APPLOCK_MODE('public',CONCAT(N'hocbong:documents:run:',i.lan_xet_id),'Transaction'),'NoLock')<>N'Exclusive')
  THROW 51994,N'Document transaction fence required.',1;
 IF EXISTS(SELECT 1 FROM inserted i LEFT JOIN deleted d ON d.id=i.id WHERE d.id IS NULL AND EXISTS(SELECT 1 FROM dbo.phien_ban_van_ban p WHERE p.van_ban_id=i.van_ban_id))
  THROW 51994,N'Existing foreign versions cannot be adopted into an HB document.',1;
 IF EXISTS(SELECT 1 FROM inserted i LEFT JOIN dbo.kkht_lan_xet r ON r.id=i.lan_xet_id LEFT JOIN dbo.van_ban v ON v.id=i.van_ban_id
  WHERE r.id IS NULL OR r.dot_xet_id<>i.dot_xet_id OR r.pham_vi_id<>i.pham_vi_id OR r.trang_thai<>N'succeeded' OR r.published_generation IS NULL OR r.result_hash IS NULL
   OR v.nguoi_tao_id IS NULL OR v.nguoi_tao_id<>i.nguoi_tao_id
   OR EXISTS(SELECT CONVERT(varbinary(max),v.ma_phan_he),CONVERT(varbinary(max),v.loai_van_ban) EXCEPT SELECT CONVERT(varbinary(max),N'HOC_BONG'),CONVERT(varbinary(max),i.loai_tai_lieu)))
  THROW 51994,N'Document requires its exact published run and shared namespace.',1;
 IF EXISTS(SELECT 1 FROM inserted i WHERE
  (i.loai_pham_vi IN(N'group',N'programme') AND NOT EXISTS(SELECT 1 FROM dbo.kkht_nhom_pham_vi g WHERE g.id=i.nhom_pham_vi_id AND g.pham_vi_id=i.pham_vi_id)) OR
  (i.loai_pham_vi=N'national-major' AND NOT EXISTS(SELECT 1 FROM dbo.kkht_nhom_pham_vi g WHERE g.pham_vi_id=i.pham_vi_id AND g.nganh_quoc_gia_id=i.nganh_quoc_gia_id)) OR
  (i.loai_pham_vi=N'programme' AND NOT EXISTS(SELECT 1 FROM dbo.kkht_nhom_pham_vi g CROSS APPLY OPENJSON(g.ctdt_json) WITH(id bigint '$.id') p WHERE g.id=i.nhom_pham_vi_id AND p.id=i.chuong_trinh_dao_tao_id)))
  THROW 51994,N'Document scope must belong to its immutable run scope.',1;
 IF EXISTS(SELECT 1 FROM inserted i WHERE i.trang_thai=N'locked' AND NOT EXISTS(
   SELECT 1 FROM dbo.phien_ban_van_ban v WHERE v.van_ban_id=i.van_ban_id AND v.thoi_diem_chot IS NOT NULL
    AND v.so_phien_ban=(SELECT MAX(p.so_phien_ban) FROM dbo.phien_ban_van_ban p WHERE p.van_ban_id=i.van_ban_id)))
  THROW 51994,N'Document lock requires its exact frozen PDF version.',1;
END;
GO
-- Scoped guards do not change any MGHP/DRL/SHCN document semantics or old trigger definitions.
CREATE TRIGGER dbo.tr_hb_shared_document_identity ON dbo.van_ban AFTER UPDATE,DELETE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM deleted d JOIN dbo.hb_tai_lieu_nghiep_vu h ON h.van_ban_id=d.id LEFT JOIN inserted i ON i.id=d.id
  WHERE i.id IS NULL OR EXISTS(SELECT i.id,i.ma_van_ban,CONVERT(varbinary(max),i.ma_phan_he),CONVERT(varbinary(max),i.loai_van_ban),CONVERT(varbinary(max),i.tieu_de),i.don_vi_so_huu_id,i.nguoi_tao_id,i.thoi_diem_tao
   EXCEPT SELECT d.id,d.ma_van_ban,CONVERT(varbinary(max),d.ma_phan_he),CONVERT(varbinary(max),d.loai_van_ban),CONVERT(varbinary(max),d.tieu_de),d.don_vi_so_huu_id,d.nguoi_tao_id,d.thoi_diem_tao))
  THROW 51994,N'HB shared-document identity is immutable.',1;
END;
GO
CREATE TRIGGER dbo.tr_hb_pdf_versions ON dbo.phien_ban_van_ban AFTER INSERT,UPDATE,DELETE AS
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
   OR i.sha256_tap_du_lieu IS NOT NULL)
  THROW 51994,N'Invalid HB PDF version/order/lock; Council dataset hash belongs to its future owning task.',1;
 IF EXISTS(SELECT 1 FROM inserted i JOIN dbo.hb_tai_lieu_nghiep_vu h ON h.van_ban_id=i.van_ban_id LEFT JOIN dbo.tep_dinh_kem f WITH(UPDLOCK,HOLDLOCK) ON f.id=i.tep_goc_id
  WHERE f.id IS NULL OR EXISTS(SELECT CONVERT(varbinary(max),f.pham_vi_hien_thi) EXCEPT SELECT CONVERT(varbinary(max),N'module:hoc_bong')) OR f.nguoi_so_huu_id IS NULL OR f.nguoi_so_huu_id<>i.nguoi_tao_id
   OR ISNULL(f.kieu_noi_dung,N'')<>N'application/pdf' OR ISNULL(f.trang_thai_luu_tru,N'')<>N'available' OR f.thoi_diem_xoa IS NOT NULL
   OR f.sha256 IS NULL OR DATALENGTH(f.sha256)<>64 OR f.sha256 COLLATE Latin1_General_100_BIN2 LIKE '%[^0-9a-f]%'
   OR (SELECT COUNT_BIG(*) FROM dbo.phien_ban_van_ban p WHERE p.tep_goc_id=i.tep_goc_id)>1)
  THROW 51994,N'HB PDF scope, owner, readiness, hash or single binding is invalid.',1;
END;
GO
-- PDF byte hash already belongs to tep_dinh_kem. Keep that original reference immutable once
-- bound to HB instead of copying it into sha256_tap_du_lieu (which means dataset SHA).
CREATE TRIGGER dbo.tr_hb_bound_pdf_identity ON dbo.tep_dinh_kem AFTER UPDATE,DELETE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM deleted d JOIN dbo.phien_ban_van_ban p ON p.tep_goc_id=d.id JOIN dbo.hb_tai_lieu_nghiep_vu h ON h.van_ban_id=p.van_ban_id LEFT JOIN inserted i ON i.id=d.id
  WHERE i.id IS NULL OR EXISTS(
   SELECT i.id,CONVERT(varbinary(max),i.ten_cloud),CONVERT(varbinary(max),i.ma_tai_nguyen),CONVERT(varbinary(max),i.ma_cong_khai),CONVERT(varbinary(max),i.loai_tai_nguyen),CONVERT(varbinary(max),i.kieu_phan_phoi),i.phien_ban_luu_tru,CONVERT(varbinary(max),i.dinh_dang_tep),CONVERT(varbinary(max),i.ten_tep),CONVERT(varbinary(max),i.kieu_noi_dung),i.kich_thuoc_tep,CONVERT(varbinary(max),i.sha256),CONVERT(varbinary(max),i.trang_thai_luu_tru),CONVERT(varbinary(max),i.pham_vi_hien_thi),i.nguoi_so_huu_id,i.nguoi_tai_len_id,i.thoi_diem_tai_len,i.thoi_diem_xoa
   EXCEPT SELECT d.id,CONVERT(varbinary(max),d.ten_cloud),CONVERT(varbinary(max),d.ma_tai_nguyen),CONVERT(varbinary(max),d.ma_cong_khai),CONVERT(varbinary(max),d.loai_tai_nguyen),CONVERT(varbinary(max),d.kieu_phan_phoi),d.phien_ban_luu_tru,CONVERT(varbinary(max),d.dinh_dang_tep),CONVERT(varbinary(max),d.ten_tep),CONVERT(varbinary(max),d.kieu_noi_dung),d.kich_thuoc_tep,CONVERT(varbinary(max),d.sha256),CONVERT(varbinary(max),d.trang_thai_luu_tru),CONVERT(varbinary(max),d.pham_vi_hien_thi),d.nguoi_so_huu_id,d.nguoi_tai_len_id,d.thoi_diem_tai_len,d.thoi_diem_xoa))
  THROW 51995,N'Bound HB PDF identity and integrity metadata are immutable.',1;
END;
GO

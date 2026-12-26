-- HBTT publication reuses hb_cong_bo and the V137 award ledger. No new table/backfill.
SET NOCOUNT ON;
SET XACT_ABORT ON;
ALTER TABLE dbo.hb_cong_bo DROP CONSTRAINT uq_hb_publication_review;
ALTER TABLE dbo.hb_cong_bo ALTER COLUMN kiem_tra_id bigint NULL;
ALTER TABLE dbo.hb_cong_bo ADD thong_bao_tt_id bigint NULL REFERENCES dbo.hbtt_thong_bao(id),
 phien_tt_id bigint NULL REFERENCES dbo.hb_phien_ket_qua_hoi_dong(id),
 tieu_de_tt nvarchar(200) NULL,nam_hoc_tt varchar(9) NULL,bam_lenh_tt char(64) NULL;
GO
ALTER TABLE dbo.hb_cong_bo ADD CONSTRAINT ck_hb_publication_source_xor CHECK(
 (kiem_tra_id IS NOT NULL AND thong_bao_tt_id IS NULL AND phien_tt_id IS NULL AND tieu_de_tt IS NULL AND nam_hoc_tt IS NULL AND bam_lenh_tt IS NULL) OR
 (kiem_tra_id IS NULL AND thong_bao_tt_id IS NOT NULL AND phien_tt_id IS NOT NULL
  AND tieu_de_tt IS NOT NULL AND LEN(LTRIM(RTRIM(tieu_de_tt)))>0 AND nam_hoc_tt IS NOT NULL
  AND nam_hoc_tt LIKE '[0-9][0-9][0-9][0-9]-[0-9][0-9][0-9][0-9]'
  AND TRY_CONVERT(int,LEFT(nam_hoc_tt,4)) BETWEEN 1 AND 9998
  AND TRY_CONVERT(int,RIGHT(nam_hoc_tt,4))=TRY_CONVERT(int,LEFT(nam_hoc_tt,4))+1
  AND bam_lenh_tt IS NOT NULL AND bam_lenh_tt COLLATE Latin1_General_100_BIN2 NOT LIKE '%[^0-9a-f]%'));
CREATE UNIQUE INDEX uq_hb_publication_review ON dbo.hb_cong_bo(kiem_tra_id) WHERE kiem_tra_id IS NOT NULL;
CREATE UNIQUE INDEX uq_hbtt_publication_notice ON dbo.hb_cong_bo(thong_bao_tt_id) WHERE thong_bao_tt_id IS NOT NULL;
CREATE UNIQUE INDEX uq_hbtt_publication_revision ON dbo.hb_cong_bo(phien_tt_id) WHERE phien_tt_id IS NOT NULL;
GO
-- Keep all existing KKHT checks and immutable publication protection. TT gets its own exact-source check.
DECLARE @body nvarchar(max)=OBJECT_DEFINITION(OBJECT_ID(N'dbo.tr_hb_publication_immutable'));
IF @body IS NULL OR CHARINDEX(N'FROM inserted i WHERE NOT EXISTS(',@body)=0 THROW 52140,'HB_PUBLICATION_TRIGGER_REQUIRED',1;
SET @body=N'ALTER '+SUBSTRING(@body,CHARINDEX(N'TRIGGER',@body),LEN(@body));
SET @body=REPLACE(@body,N'FROM inserted i WHERE NOT EXISTS(',N'FROM inserted i WHERE i.kiem_tra_id IS NOT NULL AND NOT EXISTS(');
EXEC sys.sp_executesql @body;
GO
CREATE TRIGGER dbo.tr_hbtt_publication_source ON dbo.hb_cong_bo AFTER INSERT AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM inserted i WHERE i.thong_bao_tt_id IS NOT NULL AND NOT EXISTS(
  SELECT 1 FROM dbo.hb_phien_ket_qua_hoi_dong c
  JOIN dbo.hbtt_thong_bao notice ON notice.id=c.thong_bao_tt_id AND notice.thoi_diem_khoa_rut IS NOT NULL
  JOIN dbo.hb_tai_lieu_nghiep_vu h ON h.phien_ket_qua_id=c.id AND h.thong_bao_tt_id=notice.id AND h.loai_tai_lieu=N'DANH_SACH_KET_QUA' AND h.trang_thai=N'locked'
  JOIN dbo.phien_ban_van_ban v ON v.van_ban_id=h.van_ban_id AND v.thoi_diem_chot IS NOT NULL
  JOIN dbo.yeu_cau_ky q ON q.id=i.yeu_cau_ky_danh_sach_id AND q.phien_ban_van_ban_id=v.id AND q.phien_ban_adapter=N'ctsv-hbtt-awards-v1' AND q.trang_thai=N'completed'
  JOIN dbo.buoc_ky b ON b.yeu_cau_ky_id=q.id AND b.thu_tu_ky=2 AND b.trang_thai=N'completed'
  JOIN dbo.lan_goi_dich_vu_ky a ON a.buoc_ky_id=b.id AND a.giai_doan_xu_ly=N'completed' AND a.tep_dau_ra_id=i.tep_danh_sach_id
  JOIN dbo.bien_nhan_ky receipt ON receipt.lan_goi_id=a.id AND receipt.duoc_chon=1 AND receipt.trang_thai_chu_ky_phia_ca=N'valid'
  JOIN dbo.tep_ket_qua_ky artifact ON artifact.bien_nhan_ky_id=receipt.id AND artifact.tep_dinh_kem_id=i.tep_danh_sach_id AND artifact.trang_thai_toan_ven=N'verified'
  JOIN dbo.tep_dinh_kem f ON f.id=i.tep_danh_sach_id AND f.sha256=receipt.sha256_pdf_da_ky AND f.trang_thai_luu_tru=N'available' AND f.pham_vi_hien_thi=N'module:hoc_bong'
  WHERE c.id=i.phien_tt_id AND c.thong_bao_tt_id=i.thong_bao_tt_id AND c.hoan_tat=1 AND c.tt_xac_nhan_luc IS NOT NULL AND c.nguoi_nhap_id=i.nguoi_cong_bo_id
  AND NOT EXISTS(SELECT 1 FROM dbo.hb_phien_ket_qua_hoi_dong newer WHERE newer.thong_bao_tt_id=c.thong_bao_tt_id AND newer.phien_ban>c.phien_ban AND newer.hoan_tat=1)
  AND(SELECT COUNT(*) FROM dbo.buoc_ky x WHERE x.yeu_cau_ky_id=q.id AND x.trang_thai=N'completed')=2
  AND EXISTS(SELECT 1 FROM dbo.hb_tai_lieu_nghiep_vu m JOIN dbo.phien_ban_van_ban mv ON mv.van_ban_id=m.van_ban_id
   JOIN dbo.yeu_cau_ky mq ON mq.phien_ban_van_ban_id=mv.id AND mq.phien_ban_adapter=N'ctsv-hbtt-minutes-v1' AND mq.trang_thai=N'completed'
   WHERE m.phien_ket_qua_id=c.id AND m.thong_bao_tt_id=c.thong_bao_tt_id AND m.loai_tai_lieu=N'BIEN_BAN_HOI_DONG'
   AND(SELECT COUNT(*) FROM dbo.buoc_ky x WHERE x.yeu_cau_ky_id=mq.id AND x.trang_thai=N'completed')=2)
  AND NOT EXISTS(SELECT 1 FROM dbo.hb_ket_qua_cuoi k JOIN dbo.hbtt_ho_so root ON root.id=k.ho_so_tt_id
   JOIN dbo.hbtt_ket_qua_du_kien d ON d.id=k.du_kien_tt_id
   JOIN dbo.hbtt_lan_nop_ho_so s ON s.id=TRY_CONVERT(bigint,JSON_VALUE(d.can_cu_json,'$.submissionId'))
   WHERE k.phien_id=c.id AND(root.trang_thai<>N'DA_NOP' OR JSON_VALUE(s.can_cu_json,'$.academicYear')<>i.nam_hoc_tt
    OR(k.quyet_dinh=N'CAP' AND k.muc_hb_cuoi<>TRY_CONVERT(decimal(19,0),JSON_VALUE(s.can_cu_json,'$.awardAmount')))))
 )) THROW 52140,'HBTT_PUBLICATION_REQUIRES_EXACT_SIGNED_LIST',1;
END;
GO
CREATE TRIGGER dbo.tr_hbtt_publication_receipt ON dbo.hb_nhat_ky AFTER UPDATE,DELETE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM deleted WHERE loai_doi_tuong=N'hbtt_publication') THROW 52140,'HBTT_PUBLICATION_RECEIPT_IMMUTABLE',1;
END;
GO
DECLARE @catalog bigint,@lock int;
SELECT @catalog=catalog_version FROM dbo.authz_catalog_meta WHERE id=1;
EXEC @lock=sys.sp_getapplock @Resource=N'ctsv:authz:admin-ctsv-guard',@LockMode='Exclusive',@LockOwner='Transaction',@LockTimeout=5000;
IF @catalog IS NULL OR @lock<0 THROW 52140,'HBTT_CATALOG_UNAVAILABLE',1;
SELECT @catalog=catalog_version FROM dbo.authz_catalog_meta WITH(UPDLOCK,HOLDLOCK) WHERE id=1;
IF EXISTS(SELECT 1 FROM dbo.quyen WHERE ma=N'hocbong.taitro.result.publish' AND(ma_phan_he<>N'HOC_BONG' OR chi_doc<>0 OR la_quyen_bao_ve<>0)) THROW 52140,'HBTT_CATALOG_CONFLICT',1;
INSERT dbo.quyen(ma,ma_phan_he,chi_doc,la_quyen_bao_ve,dang_hoat_dong) SELECT N'hocbong.taitro.result.publish',N'HOC_BONG',0,0,1 WHERE NOT EXISTS(SELECT 1 FROM dbo.quyen WHERE ma=N'hocbong.taitro.result.publish');
INSERT dbo.vai_tro_tran_quyen(vai_tro_id,quyen_id,ma_phan_he_ap_dung,pham_vi_yeu_cau,la_bat_buoc)
 SELECT r.id,q.id,N'HOC_BONG',N'TOAN_TRUONG',0 FROM dbo.vai_tro r CROSS JOIN dbo.quyen q WHERE r.ma=N'cv_ctsv' AND q.ma=N'hocbong.taitro.result.publish'
 AND NOT EXISTS(SELECT 1 FROM dbo.vai_tro_tran_quyen x WHERE x.vai_tro_id=r.id AND x.quyen_id=q.id AND x.ma_phan_he_ap_dung=N'HOC_BONG');
INSERT dbo.vai_tro_quyen(vai_tro_id,quyen_id,ma_phan_he_ap_dung,pham_vi_yeu_cau)
 SELECT r.id,q.id,N'HOC_BONG',N'TOAN_TRUONG' FROM dbo.vai_tro r CROSS JOIN dbo.quyen q WHERE r.ma=N'cv_ctsv' AND q.ma=N'hocbong.taitro.result.publish'
 AND NOT EXISTS(SELECT 1 FROM dbo.vai_tro_quyen x WHERE x.vai_tro_id=r.id AND x.quyen_id=q.id AND x.ma_phan_he_ap_dung=N'HOC_BONG');
UPDATE dbo.authz_catalog_meta SET catalog_version=catalog_version+1,updated_at=SYSUTCDATETIME() WHERE id=1;

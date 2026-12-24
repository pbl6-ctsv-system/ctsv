-- Final-list upload/signing and immutable publication. Existing V1-V128 and other modules remain unchanged.
SET NOCOUNT ON;
SET XACT_ABORT ON;
SET ANSI_NULLS ON;
SET ANSI_PADDING ON;
SET ANSI_WARNINGS ON;
SET ARITHABORT ON;
SET CONCAT_NULL_YIELDS_NULL ON;
SET QUOTED_IDENTIFIER ON;
SET NUMERIC_ROUNDABORT OFF;
DECLARE @catalog bigint,@lock int;
SELECT @catalog=catalog_version FROM dbo.authz_catalog_meta WHERE id=1;
EXEC @lock=sys.sp_getapplock @Resource=N'ctsv:authz:admin-ctsv-guard',@LockMode=N'Exclusive',@LockOwner=N'Transaction',@LockTimeout=5000;
IF @catalog IS NULL OR @lock<0 THROW 52129,'HB_PUBLICATION_CATALOG_UNAVAILABLE',1;
SELECT @catalog=catalog_version FROM dbo.authz_catalog_meta WITH(UPDLOCK,HOLDLOCK) WHERE id=1;
IF EXISTS(SELECT 1 FROM dbo.quyen WHERE ma IN(N'hocbong.kkht.result.publish',N'hocbong.kkht.result.read') AND (ma_phan_he<>N'HOC_BONG' OR la_quyen_bao_ve<>0 OR chi_doc<>CASE WHEN ma=N'hocbong.kkht.result.read' THEN 1 ELSE 0 END))
 THROW 52129,'HB_PUBLICATION_CATALOG_CONFLICT',1;
INSERT dbo.quyen(ma,ma_phan_he,chi_doc,la_quyen_bao_ve,dang_hoat_dong)
 SELECT v.ma,N'HOC_BONG',v.ro,0,1 FROM (VALUES(N'hocbong.kkht.result.publish',0),(N'hocbong.kkht.result.read',1))v(ma,ro)
 WHERE NOT EXISTS(SELECT 1 FROM dbo.quyen q WHERE q.ma=v.ma);
INSERT dbo.vai_tro_tran_quyen(vai_tro_id,quyen_id,ma_phan_he_ap_dung,pham_vi_yeu_cau,la_bat_buoc)
 SELECT r.id,q.id,N'HOC_BONG',CASE WHEN r.ma=N'sinh_vien' THEN N'CA_NHAN' ELSE N'TOAN_TRUONG' END,0
 FROM dbo.vai_tro r CROSS JOIN dbo.quyen q WHERE ((r.ma=N'cv_ctsv' AND q.ma IN(N'hocbong.kkht.result.publish',N'hocbong.kkht.result.read')) OR(r.ma=N'sinh_vien' AND q.ma=N'hocbong.kkht.result.read'))
 AND NOT EXISTS(SELECT 1 FROM dbo.vai_tro_tran_quyen c WHERE c.vai_tro_id=r.id AND c.quyen_id=q.id AND c.ma_phan_he_ap_dung=N'HOC_BONG');
INSERT dbo.vai_tro_quyen(vai_tro_id,quyen_id,ma_phan_he_ap_dung,pham_vi_yeu_cau)
 SELECT r.id,q.id,N'HOC_BONG',CASE WHEN r.ma=N'sinh_vien' THEN N'CA_NHAN' ELSE N'TOAN_TRUONG' END
 FROM dbo.vai_tro r CROSS JOIN dbo.quyen q WHERE ((r.ma=N'cv_ctsv' AND q.ma IN(N'hocbong.kkht.result.publish',N'hocbong.kkht.result.read')) OR(r.ma=N'sinh_vien' AND q.ma=N'hocbong.kkht.result.read'))
 AND NOT EXISTS(SELECT 1 FROM dbo.vai_tro_quyen c WHERE c.vai_tro_id=r.id AND c.quyen_id=q.id AND c.ma_phan_he_ap_dung=N'HOC_BONG');
-- No user grants are inserted. Existing role selections remain owner-managed.
UPDATE dbo.authz_catalog_meta SET catalog_version=catalog_version+1,updated_at=SYSUTCDATETIME() WHERE id=1;
CREATE UNIQUE INDEX uq_hb_final_list_council ON dbo.hb_tai_lieu_nghiep_vu(phien_ket_qua_id)
 WHERE phien_ket_qua_id IS NOT NULL AND loai_tai_lieu=N'DANH_SACH_KET_QUA' AND loai_pham_vi=N'round';
CREATE UNIQUE INDEX uq_hb_awards_prepare_key ON dbo.yeu_cau_ky(nguoi_yeu_cau_id,ma_lenh_noi_bo)
 WHERE phien_ban_adapter=N'ctsv-hocbong-awards-v1' AND ma_lenh_noi_bo IS NOT NULL;
CREATE UNIQUE INDEX uq_hb_awards_sign_key ON dbo.lan_goi_dich_vu_ky(nguoi_thao_tac_noi_bo_id,ma_lenh_noi_bo)
 WHERE phien_ban_adapter=N'ctsv-hocbong-awards-v1' AND ma_lenh_noi_bo IS NOT NULL;
CREATE TABLE dbo.hb_cong_bo(
 id bigint IDENTITY PRIMARY KEY,
 kiem_tra_id bigint NOT NULL REFERENCES dbo.hb_kiem_tra_ket_qua(id),
 yeu_cau_ky_danh_sach_id bigint NOT NULL REFERENCES dbo.yeu_cau_ky(id),
 tep_danh_sach_id bigint NOT NULL REFERENCES dbo.tep_dinh_kem(id),
 nguoi_cong_bo_id bigint NOT NULL REFERENCES dbo.nguoi_dung(id),
 ma_lenh uniqueidentifier NOT NULL,
 cong_bo_luc datetimeoffset(7) NOT NULL,
 CONSTRAINT uq_hb_publication_review UNIQUE(kiem_tra_id),
 CONSTRAINT uq_hb_publication_key UNIQUE(nguoi_cong_bo_id,ma_lenh)
);
GO
CREATE TRIGGER dbo.tr_hb_final_list_minutes ON dbo.hb_tai_lieu_nghiep_vu AFTER INSERT,UPDATE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM inserted i WHERE i.loai_tai_lieu=N'DANH_SACH_KET_QUA' AND i.phien_ket_qua_id IS NOT NULL AND NOT EXISTS(
 SELECT 1 FROM dbo.hb_kiem_tra_ket_qua r JOIN dbo.yeu_cau_ky q ON q.phien_ban_van_ban_id=r.phien_van_ban_id AND q.phien_ban_adapter=N'ctsv-hocbong-minutes-v1'
 WHERE r.phien_id=i.phien_ket_qua_id AND r.trang_thai=N'confirmed' AND r.nguoi_gui_id=i.nguoi_tao_id AND q.trang_thai=N'completed'
 AND (SELECT COUNT(*) FROM dbo.buoc_ky b WHERE b.yeu_cau_ky_id=q.id AND b.trang_thai=N'completed')=3))
 THROW 52129,'HB_LIST_REQUIRES_COMPLETED_MINUTES',1;
END;
GO
CREATE TRIGGER dbo.tr_hb_awards_signing_request ON dbo.yeu_cau_ky AFTER INSERT,UPDATE,DELETE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM deleted d LEFT JOIN inserted i ON i.id=d.id WHERE d.phien_ban_adapter=N'ctsv-hocbong-awards-v1'
 AND (i.id IS NULL OR EXISTS(SELECT i.phien_ban_van_ban_id,i.danh_muc_ca_id,i.che_do_thuc_hien,i.nguoi_yeu_cau_id,i.ma_lenh_noi_bo,i.thoi_diem_tao,i.phien_ban_adapter,i.he_thong_cung_cap_id
 EXCEPT SELECT d.phien_ban_van_ban_id,d.danh_muc_ca_id,d.che_do_thuc_hien,d.nguoi_yeu_cau_id,d.ma_lenh_noi_bo,d.thoi_diem_tao,d.phien_ban_adapter,d.he_thong_cung_cap_id)))
 THROW 52129,'HB_SIGNING_BINDING_IMMUTABLE',1;
 IF EXISTS(SELECT 1 FROM inserted i WHERE i.phien_ban_adapter=N'ctsv-hocbong-awards-v1' AND
 (i.che_do_thuc_hien<>'TEST' OR i.ma_lenh_noi_bo IS NULL OR NOT EXISTS(
 SELECT 1 FROM dbo.hb_kiem_tra_ket_qua r JOIN dbo.hb_tai_lieu_nghiep_vu h ON h.phien_ket_qua_id=r.phien_id AND h.loai_tai_lieu=N'DANH_SACH_KET_QUA' AND h.loai_pham_vi=N'round' AND h.trang_thai=N'locked' JOIN dbo.phien_ban_van_ban p ON p.van_ban_id=h.van_ban_id AND p.thoi_diem_chot IS NOT NULL JOIN dbo.van_ban v ON v.id=p.van_ban_id WHERE p.id=i.phien_ban_van_ban_id AND r.trang_thai='confirmed' AND r.nguoi_gui_id=i.nguoi_yeu_cau_id AND v.ma_phan_he=N'HOC_BONG')))
 THROW 52129,'HB_SIGNING_CONFIRMED_REVIEW_REQUIRED',1;
END;
GO
CREATE TRIGGER dbo.tr_hb_awards_signing_step ON dbo.buoc_ky AFTER INSERT,UPDATE,DELETE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM deleted d JOIN dbo.yeu_cau_ky q ON q.id=d.yeu_cau_ky_id LEFT JOIN inserted i ON i.id=d.id
 WHERE q.phien_ban_adapter=N'ctsv-hocbong-awards-v1' AND (i.id IS NULL OR d.trang_thai='completed' OR EXISTS(
 SELECT i.yeu_cau_ky_id,i.thu_tu_ky,i.vai_tro_nguoi_ky,i.email_nguoi_ky EXCEPT SELECT d.yeu_cau_ky_id,d.thu_tu_ky,d.vai_tro_nguoi_ky,d.email_nguoi_ky)))
 THROW 52129,'HB_SIGNING_STEP_IMMUTABLE',1;
 IF EXISTS(SELECT 1 FROM inserted i JOIN dbo.yeu_cau_ky q ON q.id=i.yeu_cau_ky_id WHERE q.phien_ban_adapter=N'ctsv-hocbong-awards-v1' AND
 (i.trang_thai NOT IN('waiting','queued','upload_intent','uploaded','sign_intent','receipt','completed','unknown') OR NOT(
 (i.thu_tu_ky=1 AND i.vai_tro_nguoi_ky=N'pho_truong_phong') OR(i.thu_tu_ky=2 AND i.vai_tro_nguoi_ky=N'pho_hieu_truong'))
 OR EXISTS(SELECT 1 FROM dbo.buoc_ky p WHERE p.yeu_cau_ky_id=i.yeu_cau_ky_id AND p.thu_tu_ky<i.thu_tu_ky AND i.trang_thai<>'waiting' AND p.trang_thai<>'completed')))
 THROW 52129,'HB_SIGNING_STEP_ORDER_REQUIRED',1;
 IF EXISTS(SELECT 1 FROM inserted i JOIN dbo.yeu_cau_ky q ON q.id=i.yeu_cau_ky_id
 LEFT JOIN dbo.lan_goi_dich_vu_ky a ON a.buoc_ky_id=i.id AND a.yeu_cau_ky_id=q.id
 WHERE q.phien_ban_adapter=N'ctsv-hocbong-awards-v1' AND i.trang_thai<>'waiting' AND
 (a.id IS NULL OR i.nguoi_dung_noi_bo_id IS NULL OR i.nguoi_dung_noi_bo_id<>a.nguoi_thao_tac_noi_bo_id OR
 EXISTS(SELECT i.so_trang,i.toa_do_x,i.toa_do_y,i.chieu_rong,i.chieu_cao EXCEPT SELECT
 CONVERT(int,JSON_VALUE(a.vung_ky_goc_json,'$.page')),CONVERT(decimal(28,10),CONVERT(float,JSON_VALUE(a.vung_ky_goc_json,'$.x'))),
 CONVERT(decimal(28,10),CONVERT(float,JSON_VALUE(a.vung_ky_goc_json,'$.y'))),CONVERT(decimal(28,10),CONVERT(float,JSON_VALUE(a.vung_ky_goc_json,'$.width'))),CONVERT(decimal(28,10),CONVERT(float,JSON_VALUE(a.vung_ky_goc_json,'$.height'))))
 OR (i.trang_thai='completed' AND (a.giai_doan_xu_ly<>'completed' OR NOT EXISTS(
 SELECT 1 FROM dbo.bien_nhan_ky n JOIN dbo.tep_ket_qua_ky o ON o.bien_nhan_ky_id=n.id
 WHERE n.lan_goi_id=a.id AND o.tep_dinh_kem_id=a.tep_dau_ra_id AND o.trang_thai_toan_ven='verified')))))
 THROW 52129,'HB_SIGNING_STEP_FACTS_REQUIRED',1;
 IF EXISTS(SELECT 1 FROM deleted d JOIN inserted i ON i.id=d.id JOIN dbo.yeu_cau_ky q ON q.id=d.yeu_cau_ky_id
 WHERE q.phien_ban_adapter=N'ctsv-hocbong-awards-v1' AND d.chung_thu_id IS NOT NULL AND EXISTS(
 SELECT i.chung_thu_id,i.nguoi_dung_ca_id,CONVERT(varbinary(max),i.so_seri_chung_thu),CONVERT(varbinary(max),i.ten_nguoi_ky)
 EXCEPT SELECT d.chung_thu_id,d.nguoi_dung_ca_id,CONVERT(varbinary(max),d.so_seri_chung_thu),CONVERT(varbinary(max),d.ten_nguoi_ky)))
 THROW 52129,'HB_SIGNING_CERTIFICATE_BINDING_IMMUTABLE',1;
END;
GO
CREATE TRIGGER dbo.tr_hb_awards_signing_command ON dbo.lan_goi_dich_vu_ky AFTER INSERT,UPDATE,DELETE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM deleted d LEFT JOIN inserted i ON i.id=d.id WHERE d.phien_ban_adapter=N'ctsv-hocbong-awards-v1' AND
 (i.id IS NULL OR d.giai_doan_xu_ly='completed' OR EXISTS(
 SELECT i.yeu_cau_ky_id,i.buoc_ky_id,i.ma_lenh_noi_bo,i.nguoi_thao_tac_noi_bo_id,i.vai_tro_noi_bo_id,i.sha256_yeu_cau,i.ma_lien_ket_yeu_cau,CONVERT(varbinary(max),i.vung_ky_goc_json),i.tep_dau_vao_id,i.sha256_dau_vao_du_kien,i.nha_phat_hanh_auth,i.chu_the_auth,i.phien_ban_auth,i.phien_ban_adapter
 EXCEPT SELECT d.yeu_cau_ky_id,d.buoc_ky_id,d.ma_lenh_noi_bo,d.nguoi_thao_tac_noi_bo_id,d.vai_tro_noi_bo_id,d.sha256_yeu_cau,d.ma_lien_ket_yeu_cau,CONVERT(varbinary(max),d.vung_ky_goc_json),d.tep_dau_vao_id,d.sha256_dau_vao_du_kien,d.nha_phat_hanh_auth,d.chu_the_auth,d.phien_ban_auth,d.phien_ban_adapter)))
 THROW 52129,'HB_SIGNING_COMMAND_IMMUTABLE',1;
 IF EXISTS(SELECT 1 FROM inserted i LEFT JOIN dbo.buoc_ky b ON b.id=i.buoc_ky_id AND b.yeu_cau_ky_id=i.yeu_cau_ky_id
 LEFT JOIN dbo.yeu_cau_ky q ON q.id=b.yeu_cau_ky_id WHERE i.phien_ban_adapter=N'ctsv-hocbong-awards-v1' AND
 (q.id IS NULL OR q.phien_ban_adapter<>i.phien_ban_adapter OR i.ma_lenh_noi_bo IS NULL OR i.nguoi_thao_tac_noi_bo_id IS NULL OR i.vai_tro_noi_bo_id IS NULL
 OR i.nha_phat_hanh_auth IS NULL OR i.chu_the_auth IS NULL OR i.phien_ban_auth IS NULL OR i.sha256_yeu_cau IS NULL OR i.ma_lien_ket_yeu_cau IS NULL OR i.vung_ky_goc_json IS NULL OR i.tep_dau_vao_id IS NULL OR i.sha256_dau_vao_du_kien IS NULL))
 THROW 52129,'HB_SIGNING_COMMAND_BINDING_REQUIRED',1;
 IF EXISTS(SELECT 1 FROM inserted i WHERE i.phien_ban_adapter=N'ctsv-hocbong-awards-v1' AND i.giai_doan_xu_ly='completed' AND
 NOT EXISTS(SELECT 1 FROM dbo.bien_nhan_ky n JOIN dbo.tep_ket_qua_ky o ON o.bien_nhan_ky_id=n.id
 WHERE n.lan_goi_id=i.id AND n.yeu_cau_ky_id=i.yeu_cau_ky_id AND n.buoc_ky_id=i.buoc_ky_id
 AND o.tep_dinh_kem_id=i.tep_dau_ra_id AND o.trang_thai_toan_ven='verified'))
 THROW 52129,'HB_SIGNING_COMPLETED_RESULT_REQUIRED',1;
END;
GO
CREATE TRIGGER dbo.tr_hb_awards_signing_receipt ON dbo.bien_nhan_ky AFTER INSERT,UPDATE,DELETE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM deleted d JOIN dbo.yeu_cau_ky q ON q.id=d.yeu_cau_ky_id WHERE q.phien_ban_adapter=N'ctsv-hocbong-awards-v1')
 THROW 52129,'HB_SIGNING_RECEIPT_IMMUTABLE',1;
 IF EXISTS(SELECT 1 FROM inserted i JOIN dbo.yeu_cau_ky q ON q.id=i.yeu_cau_ky_id
 LEFT JOIN dbo.lan_goi_dich_vu_ky a ON a.id=i.lan_goi_id AND a.yeu_cau_ky_id=q.id AND a.buoc_ky_id=i.buoc_ky_id
 LEFT JOIN dbo.buoc_ky b ON b.id=i.buoc_ky_id AND b.yeu_cau_ky_id=q.id
 WHERE q.phien_ban_adapter=N'ctsv-hocbong-awards-v1' AND
 (a.id IS NULL OR b.id IS NULL OR i.du_lieu_bien_nhan_json IS NULL OR i.thoi_diem_ky IS NULL OR i.trang_thai_chu_ky_phia_ca<>'valid'
 OR EXISTS(SELECT i.he_thong_cung_cap_id,i.van_ban_ben_ngoai_id,i.chung_thu_id,i.nguoi_thao_tac_phia_ca_id,i.so_seri_chung_thu,i.ten_nguoi_ky,i.email_nguoi_ky,i.sha256_van_ban
 EXCEPT SELECT q.he_thong_cung_cap_id,a.van_ban_ca_luc_goi_id,b.chung_thu_id,b.nguoi_dung_ca_id,b.so_seri_chung_thu,b.ten_nguoi_ky,b.email_nguoi_ky,a.sha256_dau_vao_du_kien)))
 THROW 52129,'HB_SIGNING_RECEIPT_BINDING_REQUIRED',1;
END;
GO
CREATE TRIGGER dbo.tr_hb_publication_immutable ON dbo.hb_cong_bo AFTER INSERT,UPDATE,DELETE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM deleted) THROW 52129,'HB_PUBLICATION_IMMUTABLE',1;
 IF EXISTS(SELECT 1 FROM inserted i WHERE NOT EXISTS(
  SELECT 1 FROM dbo.hb_kiem_tra_ket_qua r
  JOIN dbo.yeu_cau_ky minutes ON minutes.phien_ban_van_ban_id=r.phien_van_ban_id AND minutes.phien_ban_adapter=N'ctsv-hocbong-minutes-v1' AND minutes.trang_thai=N'completed'
  JOIN dbo.yeu_cau_ky list ON list.id=i.yeu_cau_ky_danh_sach_id AND list.phien_ban_adapter=N'ctsv-hocbong-awards-v1' AND list.trang_thai=N'completed'
  JOIN dbo.phien_ban_van_ban v ON v.id=list.phien_ban_van_ban_id AND v.thoi_diem_chot IS NOT NULL
  JOIN dbo.hb_tai_lieu_nghiep_vu h ON h.van_ban_id=v.van_ban_id AND h.phien_ket_qua_id=r.phien_id AND h.loai_tai_lieu=N'DANH_SACH_KET_QUA' AND h.loai_pham_vi=N'round' AND h.trang_thai=N'locked'
  JOIN dbo.buoc_ky b ON b.yeu_cau_ky_id=list.id AND b.thu_tu_ky=2 AND b.trang_thai=N'completed'
  JOIN dbo.lan_goi_dich_vu_ky a ON a.buoc_ky_id=b.id AND a.giai_doan_xu_ly=N'completed' AND a.tep_dau_ra_id=i.tep_danh_sach_id
  JOIN dbo.bien_nhan_ky n ON n.lan_goi_id=a.id AND n.duoc_chon=1 AND n.trang_thai_chu_ky_phia_ca=N'valid'
  JOIN dbo.tep_ket_qua_ky artifact ON artifact.bien_nhan_ky_id=n.id AND artifact.tep_dinh_kem_id=i.tep_danh_sach_id AND artifact.trang_thai_toan_ven=N'verified'
  JOIN dbo.tep_dinh_kem f ON f.id=i.tep_danh_sach_id AND f.trang_thai_luu_tru=N'available' AND f.sha256=n.sha256_pdf_da_ky AND f.pham_vi_hien_thi=N'module:hoc_bong'
  WHERE r.id=i.kiem_tra_id AND r.trang_thai=N'confirmed' AND r.nguoi_gui_id=i.nguoi_cong_bo_id
  AND (SELECT COUNT(*) FROM dbo.buoc_ky x WHERE x.yeu_cau_ky_id=minutes.id AND x.trang_thai=N'completed')=3
  AND (SELECT COUNT(*) FROM dbo.buoc_ky x WHERE x.yeu_cau_ky_id=list.id AND x.trang_thai=N'completed')=2))
 THROW 52129,'HB_PUBLICATION_REQUIRES_EXACT_SIGNED_LIST',1;
END;
GO

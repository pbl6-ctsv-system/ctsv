-- V127 is reserved by another task. V121 remains immutable.
-- Stop the old HB signing worker before this transactional upgrade; never replay an uncertain POST.
SET NOCOUNT ON;
SET XACT_ABORT ON;
SET ANSI_NULLS ON;
SET ANSI_PADDING ON;
SET ANSI_WARNINGS ON;
SET ARITHABORT ON;
SET CONCAT_NULL_YIELDS_NULL ON;
SET QUOTED_IDENTIFIER ON;
SET NUMERIC_ROUNDABORT OFF;

IF EXISTS(SELECT 1 FROM dbo.hb_buoc_ky_bien_ban WHERE lease_den>SYSDATETIMEOFFSET())
 THROW 52128,'HB_SIGNING_WORKER_STILL_LEASED',1;
IF EXISTS(SELECT phien_van_ban_id FROM dbo.hb_kiem_tra_ket_qua WHERE trang_thai='confirmed' GROUP BY phien_van_ban_id HAVING COUNT(*)>1)
 THROW 52128,'HB_SIGNING_AMBIGUOUS_CONFIRMED_VERSION',1;
IF EXISTS(SELECT 1 FROM dbo.hb_ky_bien_ban q JOIN dbo.hb_kiem_tra_ket_qua r ON r.id=q.kiem_tra_id
 JOIN dbo.yeu_cau_ky other ON other.phien_ban_van_ban_id=r.phien_van_ban_id)
 THROW 52128,'HB_SIGNING_VERSION_ALREADY_BOUND',1;
IF EXISTS(SELECT 1 FROM dbo.hb_ky_bien_ban q WHERE (SELECT COUNT(*) FROM dbo.hb_buoc_ky_bien_ban b WHERE b.yeu_cau_id=q.id)<>3)
 THROW 52128,'HB_SIGNING_INCOMPLETE_LEGACY_PLAN',1;

-- Generic command metadata absent from the original shared schema. Existing adapters remain NULL.
ALTER TABLE dbo.yeu_cau_ky ADD ma_lenh_noi_bo uniqueidentifier NULL;
ALTER TABLE dbo.lan_goi_dich_vu_ky ADD
 ma_lenh_noi_bo uniqueidentifier NULL,
 nguoi_thao_tac_noi_bo_id bigint NULL REFERENCES dbo.nguoi_dung(id),
 vai_tro_noi_bo_id bigint NULL REFERENCES dbo.vai_tro(id),
 vung_ky_goc_json nvarchar(1000) NULL;
ALTER TABLE dbo.bien_nhan_ky ADD du_lieu_bien_nhan_json nvarchar(max) NULL;
-- Provider serials are opaque strings, not X.509 integers. Preserve all V121 values without truncation.
ALTER TABLE dbo.buoc_ky ALTER COLUMN so_seri_chung_thu nvarchar(1000) NULL;
ALTER TABLE dbo.bien_nhan_ky ALTER COLUMN so_seri_chung_thu nvarchar(1000) NULL;
ALTER TABLE dbo.lan_kiem_tra_chung_thu ALTER COLUMN so_seri nvarchar(1000) NULL;
GO

ALTER TABLE dbo.lan_goi_dich_vu_ky ADD CONSTRAINT CK_signing_original_geometry_json CHECK(vung_ky_goc_json IS NULL OR ISJSON(vung_ky_goc_json)=1);
ALTER TABLE dbo.bien_nhan_ky ADD CONSTRAINT CK_signing_original_receipt_json CHECK(du_lieu_bien_nhan_json IS NULL OR ISJSON(du_lieu_bien_nhan_json)=1);
CREATE UNIQUE INDEX UX_hb_shared_signing_version ON dbo.yeu_cau_ky(phien_ban_van_ban_id)
 WHERE phien_ban_adapter=N'ctsv-hocbong-minutes-v1';
CREATE UNIQUE INDEX UX_hb_shared_signing_prepare ON dbo.yeu_cau_ky(nguoi_yeu_cau_id,ma_lenh_noi_bo)
 WHERE phien_ban_adapter=N'ctsv-hocbong-minutes-v1' AND ma_lenh_noi_bo IS NOT NULL;
CREATE UNIQUE INDEX UX_hb_shared_signing_command ON dbo.lan_goi_dich_vu_ky(nguoi_thao_tac_noi_bo_id,ma_lenh_noi_bo)
 WHERE phien_ban_adapter=N'ctsv-hocbong-minutes-v1' AND ma_lenh_noi_bo IS NOT NULL;
CREATE UNIQUE INDEX UX_hb_shared_signing_step_attempt ON dbo.lan_goi_dich_vu_ky(buoc_ky_id)
 WHERE phien_ban_adapter=N'ctsv-hocbong-minutes-v1';

-- Technical provider registry only: no credentials, account grants or external calls.
IF NOT EXISTS(SELECT 1 FROM dbo.he_thong_ngoai WHERE ma=N'CA_DUT')
 INSERT dbo.he_thong_ngoai(ma,ten,loai_he_thong,dang_hoat_dong,thoi_diem_tao)
 VALUES(N'CA_DUT',N'CA DUT',N'digital_signature',1,SYSDATETIMEOFFSET());
DECLARE @provider bigint=(SELECT id FROM dbo.he_thong_ngoai WHERE ma=N'CA_DUT');
DECLARE @requests TABLE(old_id bigint PRIMARY KEY,new_id bigint NOT NULL);
DECLARE @steps TABLE(old_id bigint PRIMARY KEY,new_id bigint NOT NULL);

MERGE dbo.yeu_cau_ky AS target
USING(SELECT q.*,r.phien_van_ban_id FROM dbo.hb_ky_bien_ban q JOIN dbo.hb_kiem_tra_ket_qua r ON r.id=q.kiem_tra_id) AS src ON 1=0
WHEN NOT MATCHED THEN INSERT(ma_yeu_cau,phien_ban_van_ban_id,he_thong_cung_cap_id,che_do_thuc_hien,danh_muc_ca_id,trang_thai,
 nguoi_yeu_cau_id,ma_lenh_noi_bo,thoi_diem_yeu_cau,thoi_diem_tao,thoi_diem_cap_nhat,phien_ban_adapter)
VALUES(NEWID(),src.phien_van_ban_id,@provider,src.che_do,src.category_id,N'signing',src.nguoi_tao_id,src.ma_lenh_tao,src.tao_luc,src.tao_luc,src.cap_nhat_luc,N'ctsv-hocbong-minutes-v1')
OUTPUT src.id,inserted.id INTO @requests;

MERGE dbo.buoc_ky AS target
USING(SELECT b.*,m.new_id FROM dbo.hb_buoc_ky_bien_ban b JOIN @requests m ON m.old_id=b.yeu_cau_id) AS src ON 1=0
WHEN NOT MATCHED THEN INSERT(yeu_cau_ky_id,thu_tu_ky,vai_tro_nguoi_ky,email_nguoi_ky,trang_thai,nguoi_dung_noi_bo_id,
 nguoi_dung_ca_id,chung_thu_id,so_seri_chung_thu,ten_nguoi_ky,so_trang,toa_do_x,toa_do_y,chieu_rong,chieu_cao,thoi_diem_tao,thoi_diem_cap_nhat)
VALUES(src.new_id,src.thu_tu,src.vai_tro,src.email_ca,src.trang_thai,src.nguoi_ky_id,src.ca_user_id,src.chung_thu_id,src.serial_ca,src.ten_ca,
 JSON_VALUE(src.vung_ky_json,'$.page'),CONVERT(float,JSON_VALUE(src.vung_ky_json,'$.x')),CONVERT(float,JSON_VALUE(src.vung_ky_json,'$.y')),CONVERT(float,JSON_VALUE(src.vung_ky_json,'$.width')),CONVERT(float,JSON_VALUE(src.vung_ky_json,'$.height')),src.tao_luc,src.cap_nhat_luc)
OUTPUT src.id,inserted.id INTO @steps;

INSERT dbo.lan_goi_dich_vu_ky(yeu_cau_ky_id,buoc_ky_id,loai_thao_tac,so_thu_tu_lan_goi,ma_lien_ket_yeu_cau,sha256_yeu_cau,sha256_dau_vao_du_kien,
 ket_luan,co_the_da_thay_doi_ben_ngoai,ma_loi,thoi_diem_bat_dau,thoi_diem_ket_thuc,phien_ban_adapter,tep_dau_vao_id,van_ban_ca_luc_goi_id,
 chu_ky_ca_phan_hoi_id,sha256_pdf_phan_hoi,giai_doan_xu_ly,lease_token,lease_den,nha_phat_hanh_auth,chu_the_auth,phien_ban_auth,tep_dau_ra_id,
 ma_lenh_noi_bo,nguoi_thao_tac_noi_bo_id,vai_tro_noi_bo_id,vung_ky_goc_json)
SELECT q.new_id,s.new_id,N'sign',1,b.operation_id,LOWER(CONVERT(varchar(64),b.bam_lenh_ky,2)),b.bam_dau_vao,b.trang_thai,
 CASE WHEN b.trang_thai IN('upload_intent','sign_intent','unknown') THEN 1 ELSE 0 END,b.ma_loi,b.tao_luc,
 CASE WHEN b.trang_thai='completed' THEN b.cap_nhat_luc END,N'ctsv-hocbong-minutes-v1',b.tep_dau_vao_id,b.document_ca_id,
 b.receipt_ca_id,JSON_VALUE(b.bien_nhan_json,'$.signedPdfHash'),b.trang_thai,b.lease_id,b.lease_den,b.account_issuer,b.account_id,b.token_version,b.tep_dau_ra_id,
 b.ma_lenh_ky,b.nguoi_ky_id,b.vai_tro_id,b.vung_ky_json
FROM dbo.hb_buoc_ky_bien_ban b JOIN @requests q ON q.old_id=b.yeu_cau_id JOIN @steps s ON s.old_id=b.id
WHERE b.ma_lenh_ky IS NOT NULL;

INSERT dbo.bien_nhan_ky(yeu_cau_ky_id,buoc_ky_id,lan_goi_id,he_thong_cung_cap_id,chu_ky_ben_ngoai_id,van_ban_ben_ngoai_id,
 nguoi_thao_tac_phia_ca_id,chung_thu_id,so_seri_chung_thu,ten_nguoi_ky,email_nguoi_ky,sha256_van_ban,sha256_pdf_da_ky,trang_thai_chu_ky_phia_ca,
 duoc_chon,thoi_diem_ky,thoi_diem_tiep_nhan,du_lieu_bien_nhan_json)
SELECT q.new_id,s.new_id,a.id,@provider,b.receipt_ca_id,b.document_ca_id,b.ca_user_id,b.chung_thu_id,b.serial_ca,b.ten_ca,b.email_ca,b.bam_dau_vao,
 JSON_VALUE(b.bien_nhan_json,'$.signedPdfHash'),JSON_VALUE(b.bien_nhan_json,'$.status'),1,
 CASE WHEN t.epoch IS NULL THEN TRY_CONVERT(datetimeoffset(7),t.stamp)
 ELSE DATEADD(nanosecond,CONVERT(int,(t.epoch%CONVERT(decimal(29,9),1))*1000000000),
      DATEADD(second,CONVERT(int,FLOOR(t.epoch)%86400),DATEADD(day,CONVERT(int,FLOOR(t.epoch)/86400),CONVERT(datetimeoffset(7),'1970-01-01T00:00:00Z')))) END,b.cap_nhat_luc,b.bien_nhan_json
FROM dbo.hb_buoc_ky_bien_ban b JOIN @requests q ON q.old_id=b.yeu_cau_id JOIN @steps s ON s.old_id=b.id
JOIN dbo.lan_goi_dich_vu_ky a ON a.ma_lien_ket_yeu_cau=b.operation_id
CROSS APPLY(SELECT JSON_VALUE(b.bien_nhan_json,'$.signedAt') stamp,TRY_CONVERT(decimal(29,9),JSON_VALUE(b.bien_nhan_json,'$.signedAt')) epoch)t
WHERE b.bien_nhan_json IS NOT NULL;

INSERT dbo.tep_ket_qua_ky(yeu_cau_ky_id,bien_nhan_ky_id,tep_dinh_kem_id,loai_tep_ket_qua,trang_thai_toan_ven,trang_thai_kiem_tra_chu_ky,phuong_phap_kiem_tra,thoi_diem_tai_ve,thoi_diem_xac_minh)
SELECT q.new_id,n.id,b.tep_dau_ra_id,N'step_pdf',N'verified',N'cryptographic_verified',N'pdfbox-bc-sha256',b.cap_nhat_luc,b.cap_nhat_luc
FROM dbo.hb_buoc_ky_bien_ban b JOIN @requests q ON q.old_id=b.yeu_cau_id
JOIN dbo.bien_nhan_ky n ON n.chu_ky_ben_ngoai_id=b.receipt_ca_id AND n.he_thong_cung_cap_id=@provider WHERE b.tep_dau_ra_id IS NOT NULL;

UPDATE q SET trang_thai='completed' FROM dbo.yeu_cau_ky q JOIN @requests m ON m.new_id=q.id
WHERE NOT EXISTS(SELECT 1 FROM dbo.buoc_ky b WHERE b.yeu_cau_ky_id=q.id AND b.trang_thai<>'completed');

-- Reconcile every original binding and byte string, not just aggregate row counts.
IF EXISTS(SELECT 1 FROM dbo.hb_ky_bien_ban old LEFT JOIN @requests m ON m.old_id=old.id
 LEFT JOIN dbo.yeu_cau_ky q ON q.id=m.new_id LEFT JOIN dbo.hb_kiem_tra_ket_qua r ON r.id=old.kiem_tra_id
 WHERE q.id IS NULL OR EXISTS(SELECT old.category_id,CONVERT(varbinary(max),CONVERT(nvarchar(max),old.che_do)),old.nguoi_tao_id,old.ma_lenh_tao,old.tao_luc,old.cap_nhat_luc,r.phien_van_ban_id
 EXCEPT SELECT q.danh_muc_ca_id,CONVERT(varbinary(max),CONVERT(nvarchar(max),q.che_do_thuc_hien)),q.nguoi_yeu_cau_id,q.ma_lenh_noi_bo,q.thoi_diem_tao,q.thoi_diem_cap_nhat,q.phien_ban_van_ban_id))
 THROW 52128,'HB_SIGNING_REQUEST_COPY_MISMATCH',1;
IF EXISTS(SELECT 1 FROM dbo.hb_buoc_ky_bien_ban old JOIN @steps m ON m.old_id=old.id
 JOIN dbo.buoc_ky b ON b.id=m.new_id LEFT JOIN dbo.lan_goi_dich_vu_ky a ON a.buoc_ky_id=b.id
 LEFT JOIN dbo.bien_nhan_ky n ON n.lan_goi_id=a.id LEFT JOIN dbo.tep_ket_qua_ky o ON o.bien_nhan_ky_id=n.id
 WHERE EXISTS(SELECT old.thu_tu,CONVERT(varbinary(max),CONVERT(nvarchar(max),old.vai_tro)),CONVERT(varbinary(max),CONVERT(nvarchar(max),old.email_ca)),CONVERT(varbinary(max),CONVERT(nvarchar(max),old.trang_thai)),old.nguoi_ky_id,old.vai_tro_id,CONVERT(varbinary(max),CONVERT(nvarchar(max),old.account_issuer)),old.account_id,old.token_version,
 old.ma_lenh_ky,old.bam_lenh_ky,old.operation_id,CONVERT(varbinary(max),old.vung_ky_json),old.tep_dau_vao_id,CONVERT(varbinary(max),CONVERT(nvarchar(max),old.bam_dau_vao)),
 old.chung_thu_id,old.ca_user_id,CONVERT(varbinary(max),old.serial_ca),CONVERT(varbinary(max),old.ten_ca),old.document_ca_id,old.receipt_ca_id,
 CONVERT(varbinary(max),old.bien_nhan_json),old.tep_dau_ra_id,CONVERT(varbinary(max),CONVERT(nvarchar(max),old.bam_dau_ra)),old.ky_luc,CONVERT(varbinary(max),CONVERT(nvarchar(max),old.ma_loi)),old.lease_id,old.lease_den,old.tao_luc,old.cap_nhat_luc
 EXCEPT SELECT b.thu_tu_ky,CONVERT(varbinary(max),CONVERT(nvarchar(max),b.vai_tro_nguoi_ky)),CONVERT(varbinary(max),CONVERT(nvarchar(max),b.email_nguoi_ky)),CONVERT(varbinary(max),CONVERT(nvarchar(max),b.trang_thai)),b.nguoi_dung_noi_bo_id,a.vai_tro_noi_bo_id,CONVERT(varbinary(max),CONVERT(nvarchar(max),a.nha_phat_hanh_auth)),a.chu_the_auth,a.phien_ban_auth,
 a.ma_lenh_noi_bo,CONVERT(binary(32),a.sha256_yeu_cau,2),a.ma_lien_ket_yeu_cau,CONVERT(varbinary(max),a.vung_ky_goc_json),a.tep_dau_vao_id,CONVERT(varbinary(max),CONVERT(nvarchar(max),a.sha256_dau_vao_du_kien)),
 b.chung_thu_id,b.nguoi_dung_ca_id,CONVERT(varbinary(max),b.so_seri_chung_thu),CONVERT(varbinary(max),b.ten_nguoi_ky),a.van_ban_ca_luc_goi_id,n.chu_ky_ben_ngoai_id,
 CONVERT(varbinary(max),n.du_lieu_bien_nhan_json),o.tep_dinh_kem_id,CASE WHEN o.id IS NOT NULL THEN CONVERT(varbinary(max),CONVERT(nvarchar(max),n.sha256_pdf_da_ky)) END,
 CASE WHEN o.id IS NOT NULL THEN n.thoi_diem_ky END,CONVERT(varbinary(max),CONVERT(nvarchar(max),a.ma_loi)),a.lease_token,a.lease_den,b.thoi_diem_tao,b.thoi_diem_cap_nhat))
 THROW 52128,'HB_SIGNING_STEP_COPY_MISMATCH',1;
IF (SELECT COUNT(*) FROM @requests)<>(SELECT COUNT(*) FROM dbo.hb_ky_bien_ban)
 OR (SELECT COUNT(*) FROM @steps)<>(SELECT COUNT(*) FROM dbo.hb_buoc_ky_bien_ban)
 THROW 52128,'HB_SIGNING_COPY_COUNT_MISMATCH',1;

DROP TABLE dbo.hb_buoc_ky_bien_ban;
DROP TABLE dbo.hb_ky_bien_ban;
GO

-- Guards are restricted to this adapter; MGHP/SHCN/DRL rows and lifecycle rules are untouched.
CREATE TRIGGER dbo.tr_hb_shared_signing_request ON dbo.yeu_cau_ky AFTER INSERT,UPDATE,DELETE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM deleted d LEFT JOIN inserted i ON i.id=d.id WHERE d.phien_ban_adapter=N'ctsv-hocbong-minutes-v1'
 AND (i.id IS NULL OR EXISTS(SELECT i.phien_ban_van_ban_id,i.danh_muc_ca_id,i.che_do_thuc_hien,i.nguoi_yeu_cau_id,i.ma_lenh_noi_bo,i.thoi_diem_tao,i.phien_ban_adapter,i.he_thong_cung_cap_id
 EXCEPT SELECT d.phien_ban_van_ban_id,d.danh_muc_ca_id,d.che_do_thuc_hien,d.nguoi_yeu_cau_id,d.ma_lenh_noi_bo,d.thoi_diem_tao,d.phien_ban_adapter,d.he_thong_cung_cap_id)))
 THROW 52128,'HB_SIGNING_BINDING_IMMUTABLE',1;
 IF EXISTS(SELECT 1 FROM inserted i WHERE i.phien_ban_adapter=N'ctsv-hocbong-minutes-v1' AND
 (i.che_do_thuc_hien<>'TEST' OR i.ma_lenh_noi_bo IS NULL OR NOT EXISTS(
 SELECT 1 FROM dbo.hb_kiem_tra_ket_qua r JOIN dbo.phien_ban_van_ban p ON p.id=r.phien_van_ban_id
 JOIN dbo.van_ban v ON v.id=p.van_ban_id WHERE r.phien_van_ban_id=i.phien_ban_van_ban_id AND r.trang_thai='confirmed' AND r.nguoi_gui_id=i.nguoi_yeu_cau_id AND v.ma_phan_he=N'HOC_BONG')))
 THROW 52128,'HB_SIGNING_CONFIRMED_REVIEW_REQUIRED',1;
END;
GO
CREATE TRIGGER dbo.tr_hb_shared_signing_step ON dbo.buoc_ky AFTER INSERT,UPDATE,DELETE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM deleted d JOIN dbo.yeu_cau_ky q ON q.id=d.yeu_cau_ky_id LEFT JOIN inserted i ON i.id=d.id
 WHERE q.phien_ban_adapter=N'ctsv-hocbong-minutes-v1' AND (i.id IS NULL OR d.trang_thai='completed' OR EXISTS(
 SELECT i.yeu_cau_ky_id,i.thu_tu_ky,i.vai_tro_nguoi_ky,i.email_nguoi_ky EXCEPT SELECT d.yeu_cau_ky_id,d.thu_tu_ky,d.vai_tro_nguoi_ky,d.email_nguoi_ky)))
 THROW 52128,'HB_SIGNING_STEP_IMMUTABLE',1;
 IF EXISTS(SELECT 1 FROM inserted i JOIN dbo.yeu_cau_ky q ON q.id=i.yeu_cau_ky_id WHERE q.phien_ban_adapter=N'ctsv-hocbong-minutes-v1' AND
 (i.trang_thai NOT IN('waiting','queued','upload_intent','uploaded','sign_intent','receipt','completed','unknown') OR NOT(
 (i.thu_tu_ky=1 AND i.vai_tro_nguoi_ky=N'cv_ctsv') OR(i.thu_tu_ky=2 AND i.vai_tro_nguoi_ky=N'pho_truong_phong') OR(i.thu_tu_ky=3 AND i.vai_tro_nguoi_ky=N'pho_hieu_truong'))
 OR EXISTS(SELECT 1 FROM dbo.buoc_ky p WHERE p.yeu_cau_ky_id=i.yeu_cau_ky_id AND p.thu_tu_ky<i.thu_tu_ky AND i.trang_thai<>'waiting' AND p.trang_thai<>'completed')))
 THROW 52128,'HB_SIGNING_STEP_ORDER_REQUIRED',1;
 IF EXISTS(SELECT 1 FROM inserted i JOIN dbo.yeu_cau_ky q ON q.id=i.yeu_cau_ky_id
 LEFT JOIN dbo.lan_goi_dich_vu_ky a ON a.buoc_ky_id=i.id AND a.yeu_cau_ky_id=q.id
 WHERE q.phien_ban_adapter=N'ctsv-hocbong-minutes-v1' AND i.trang_thai<>'waiting' AND
 (a.id IS NULL OR i.nguoi_dung_noi_bo_id IS NULL OR i.nguoi_dung_noi_bo_id<>a.nguoi_thao_tac_noi_bo_id OR
 EXISTS(SELECT i.so_trang,i.toa_do_x,i.toa_do_y,i.chieu_rong,i.chieu_cao EXCEPT SELECT
 CONVERT(int,JSON_VALUE(a.vung_ky_goc_json,'$.page')),CONVERT(decimal(28,10),CONVERT(float,JSON_VALUE(a.vung_ky_goc_json,'$.x'))),
 CONVERT(decimal(28,10),CONVERT(float,JSON_VALUE(a.vung_ky_goc_json,'$.y'))),CONVERT(decimal(28,10),CONVERT(float,JSON_VALUE(a.vung_ky_goc_json,'$.width'))),CONVERT(decimal(28,10),CONVERT(float,JSON_VALUE(a.vung_ky_goc_json,'$.height'))))
 OR (i.trang_thai='completed' AND (a.giai_doan_xu_ly<>'completed' OR NOT EXISTS(
 SELECT 1 FROM dbo.bien_nhan_ky n JOIN dbo.tep_ket_qua_ky o ON o.bien_nhan_ky_id=n.id
 WHERE n.lan_goi_id=a.id AND o.tep_dinh_kem_id=a.tep_dau_ra_id AND o.trang_thai_toan_ven='verified')))))
 THROW 52128,'HB_SIGNING_STEP_FACTS_REQUIRED',1;
 IF EXISTS(SELECT 1 FROM deleted d JOIN inserted i ON i.id=d.id JOIN dbo.yeu_cau_ky q ON q.id=d.yeu_cau_ky_id
 WHERE q.phien_ban_adapter=N'ctsv-hocbong-minutes-v1' AND d.chung_thu_id IS NOT NULL AND EXISTS(
 SELECT i.chung_thu_id,i.nguoi_dung_ca_id,CONVERT(varbinary(max),i.so_seri_chung_thu),CONVERT(varbinary(max),i.ten_nguoi_ky)
 EXCEPT SELECT d.chung_thu_id,d.nguoi_dung_ca_id,CONVERT(varbinary(max),d.so_seri_chung_thu),CONVERT(varbinary(max),d.ten_nguoi_ky)))
 THROW 52128,'HB_SIGNING_CERTIFICATE_BINDING_IMMUTABLE',1;
END;
GO
CREATE TRIGGER dbo.tr_hb_shared_signing_command ON dbo.lan_goi_dich_vu_ky AFTER INSERT,UPDATE,DELETE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM deleted d LEFT JOIN inserted i ON i.id=d.id WHERE d.phien_ban_adapter=N'ctsv-hocbong-minutes-v1' AND
 (i.id IS NULL OR d.giai_doan_xu_ly='completed' OR EXISTS(
 SELECT i.yeu_cau_ky_id,i.buoc_ky_id,i.ma_lenh_noi_bo,i.nguoi_thao_tac_noi_bo_id,i.vai_tro_noi_bo_id,i.sha256_yeu_cau,i.ma_lien_ket_yeu_cau,CONVERT(varbinary(max),i.vung_ky_goc_json),i.tep_dau_vao_id,i.sha256_dau_vao_du_kien,i.nha_phat_hanh_auth,i.chu_the_auth,i.phien_ban_auth,i.phien_ban_adapter
 EXCEPT SELECT d.yeu_cau_ky_id,d.buoc_ky_id,d.ma_lenh_noi_bo,d.nguoi_thao_tac_noi_bo_id,d.vai_tro_noi_bo_id,d.sha256_yeu_cau,d.ma_lien_ket_yeu_cau,CONVERT(varbinary(max),d.vung_ky_goc_json),d.tep_dau_vao_id,d.sha256_dau_vao_du_kien,d.nha_phat_hanh_auth,d.chu_the_auth,d.phien_ban_auth,d.phien_ban_adapter)))
 THROW 52128,'HB_SIGNING_COMMAND_IMMUTABLE',1;
 IF EXISTS(SELECT 1 FROM inserted i LEFT JOIN dbo.buoc_ky b ON b.id=i.buoc_ky_id AND b.yeu_cau_ky_id=i.yeu_cau_ky_id
 LEFT JOIN dbo.yeu_cau_ky q ON q.id=b.yeu_cau_ky_id WHERE i.phien_ban_adapter=N'ctsv-hocbong-minutes-v1' AND
 (q.id IS NULL OR q.phien_ban_adapter<>i.phien_ban_adapter OR i.ma_lenh_noi_bo IS NULL OR i.nguoi_thao_tac_noi_bo_id IS NULL OR i.vai_tro_noi_bo_id IS NULL
 OR i.nha_phat_hanh_auth IS NULL OR i.chu_the_auth IS NULL OR i.phien_ban_auth IS NULL OR i.sha256_yeu_cau IS NULL OR i.ma_lien_ket_yeu_cau IS NULL OR i.vung_ky_goc_json IS NULL OR i.tep_dau_vao_id IS NULL OR i.sha256_dau_vao_du_kien IS NULL))
 THROW 52128,'HB_SIGNING_COMMAND_BINDING_REQUIRED',1;
 IF EXISTS(SELECT 1 FROM inserted i WHERE i.phien_ban_adapter=N'ctsv-hocbong-minutes-v1' AND i.giai_doan_xu_ly='completed' AND
 NOT EXISTS(SELECT 1 FROM dbo.bien_nhan_ky n JOIN dbo.tep_ket_qua_ky o ON o.bien_nhan_ky_id=n.id
 WHERE n.lan_goi_id=i.id AND n.yeu_cau_ky_id=i.yeu_cau_ky_id AND n.buoc_ky_id=i.buoc_ky_id
 AND o.tep_dinh_kem_id=i.tep_dau_ra_id AND o.trang_thai_toan_ven='verified'))
 THROW 52128,'HB_SIGNING_COMPLETED_RESULT_REQUIRED',1;
END;
GO
CREATE TRIGGER dbo.tr_hb_shared_signing_receipt ON dbo.bien_nhan_ky AFTER INSERT,UPDATE,DELETE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM deleted d JOIN dbo.yeu_cau_ky q ON q.id=d.yeu_cau_ky_id WHERE q.phien_ban_adapter=N'ctsv-hocbong-minutes-v1')
 THROW 52128,'HB_SIGNING_RECEIPT_IMMUTABLE',1;
 IF EXISTS(SELECT 1 FROM inserted i JOIN dbo.yeu_cau_ky q ON q.id=i.yeu_cau_ky_id
 LEFT JOIN dbo.lan_goi_dich_vu_ky a ON a.id=i.lan_goi_id AND a.yeu_cau_ky_id=q.id AND a.buoc_ky_id=i.buoc_ky_id
 LEFT JOIN dbo.buoc_ky b ON b.id=i.buoc_ky_id AND b.yeu_cau_ky_id=q.id
 WHERE q.phien_ban_adapter=N'ctsv-hocbong-minutes-v1' AND
 (a.id IS NULL OR b.id IS NULL OR i.du_lieu_bien_nhan_json IS NULL OR i.thoi_diem_ky IS NULL OR i.trang_thai_chu_ky_phia_ca<>'valid'
 OR EXISTS(SELECT i.he_thong_cung_cap_id,i.van_ban_ben_ngoai_id,i.chung_thu_id,i.nguoi_thao_tac_phia_ca_id,i.so_seri_chung_thu,i.ten_nguoi_ky,i.email_nguoi_ky,i.sha256_van_ban
 EXCEPT SELECT q.he_thong_cung_cap_id,a.van_ban_ca_luc_goi_id,b.chung_thu_id,b.nguoi_dung_ca_id,b.so_seri_chung_thu,b.ten_nguoi_ky,b.email_nguoi_ky,a.sha256_dau_vao_du_kien)))
 THROW 52128,'HB_SIGNING_RECEIPT_BINDING_REQUIRED',1;
END;
GO

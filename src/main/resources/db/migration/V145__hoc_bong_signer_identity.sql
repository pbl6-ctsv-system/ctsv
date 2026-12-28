-- Bind the authorized CTSV account email once on waiting -> queued. Keep original order, receipt and output checks.
ALTER TRIGGER dbo.tr_hb_shared_signing_step ON dbo.buoc_ky AFTER INSERT,UPDATE,DELETE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM deleted d JOIN dbo.yeu_cau_ky q ON q.id=d.yeu_cau_ky_id LEFT JOIN inserted i ON i.id=d.id
 WHERE q.phien_ban_adapter=N'ctsv-hocbong-minutes-v1' AND (i.id IS NULL OR d.trang_thai='completed'
 OR (d.nguoi_dung_noi_bo_id IS NOT NULL AND (i.nguoi_dung_noi_bo_id IS NULL OR d.nguoi_dung_noi_bo_id<>i.nguoi_dung_noi_bo_id))
 OR EXISTS(
 SELECT i.yeu_cau_ky_id,i.thu_tu_ky,i.vai_tro_nguoi_ky,CONVERT(varbinary(max),i.email_nguoi_ky)
 EXCEPT SELECT d.yeu_cau_ky_id,d.thu_tu_ky,d.vai_tro_nguoi_ky,CONVERT(varbinary(max),
 CASE WHEN d.trang_thai='waiting' AND d.email_nguoi_ky IS NULL AND d.nguoi_dung_noi_bo_id IS NULL
       AND i.trang_thai='queued' AND EXISTS (
           SELECT 1 FROM dbo.nguoi_dung u WHERE u.id=i.nguoi_dung_noi_bo_id
             AND u.dang_hoat_dong=1 AND u.thoi_diem_xoa IS NULL
             AND LOWER(TRIM(u.dia_chi_email))=i.email_nguoi_ky AND LEN(TRIM(i.email_nguoi_ky))>0
             AND NOT EXISTS (SELECT 1 FROM dbo.nguoi_dung other WHERE other.id<>u.id
                  AND other.dang_hoat_dong=1 AND other.thoi_diem_xoa IS NULL
                  AND LOWER(TRIM(other.dia_chi_email))=i.email_nguoi_ky))
 THEN i.email_nguoi_ky ELSE d.email_nguoi_ky END))))
 THROW 52128,'HB_SIGNING_STEP_IMMUTABLE',1;
 IF EXISTS(SELECT 1 FROM inserted i JOIN dbo.yeu_cau_ky q ON q.id=i.yeu_cau_ky_id WHERE q.phien_ban_adapter=N'ctsv-hocbong-minutes-v1' AND
 ((i.trang_thai='waiting' AND (i.email_nguoi_ky IS NOT NULL OR i.nguoi_dung_noi_bo_id IS NOT NULL))
 OR (i.trang_thai<>'waiting' AND (i.email_nguoi_ky IS NULL OR NOT EXISTS(SELECT 1 FROM deleted d WHERE d.id=i.id)))
 OR i.trang_thai NOT IN('waiting','queued','upload_intent','uploaded','sign_intent','receipt','completed','unknown') OR NOT(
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
ALTER TRIGGER dbo.tr_hb_awards_signing_step ON dbo.buoc_ky AFTER INSERT,UPDATE,DELETE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM deleted d JOIN dbo.yeu_cau_ky q ON q.id=d.yeu_cau_ky_id LEFT JOIN inserted i ON i.id=d.id
 WHERE q.phien_ban_adapter=N'ctsv-hocbong-awards-v1' AND (i.id IS NULL OR d.trang_thai='completed'
 OR (d.nguoi_dung_noi_bo_id IS NOT NULL AND (i.nguoi_dung_noi_bo_id IS NULL OR d.nguoi_dung_noi_bo_id<>i.nguoi_dung_noi_bo_id))
 OR EXISTS(
 SELECT i.yeu_cau_ky_id,i.thu_tu_ky,i.vai_tro_nguoi_ky,CONVERT(varbinary(max),i.email_nguoi_ky)
 EXCEPT SELECT d.yeu_cau_ky_id,d.thu_tu_ky,d.vai_tro_nguoi_ky,CONVERT(varbinary(max),
 CASE WHEN d.trang_thai='waiting' AND d.email_nguoi_ky IS NULL AND d.nguoi_dung_noi_bo_id IS NULL
       AND i.trang_thai='queued' AND EXISTS (
           SELECT 1 FROM dbo.nguoi_dung u WHERE u.id=i.nguoi_dung_noi_bo_id
             AND u.dang_hoat_dong=1 AND u.thoi_diem_xoa IS NULL
             AND LOWER(TRIM(u.dia_chi_email))=i.email_nguoi_ky AND LEN(TRIM(i.email_nguoi_ky))>0
             AND NOT EXISTS (SELECT 1 FROM dbo.nguoi_dung other WHERE other.id<>u.id
                  AND other.dang_hoat_dong=1 AND other.thoi_diem_xoa IS NULL
                  AND LOWER(TRIM(other.dia_chi_email))=i.email_nguoi_ky))
 THEN i.email_nguoi_ky ELSE d.email_nguoi_ky END))))
 THROW 52129,'HB_SIGNING_STEP_IMMUTABLE',1;
 IF EXISTS(SELECT 1 FROM inserted i JOIN dbo.yeu_cau_ky q ON q.id=i.yeu_cau_ky_id WHERE q.phien_ban_adapter=N'ctsv-hocbong-awards-v1' AND
 ((i.trang_thai='waiting' AND (i.email_nguoi_ky IS NOT NULL OR i.nguoi_dung_noi_bo_id IS NOT NULL))
 OR (i.trang_thai<>'waiting' AND (i.email_nguoi_ky IS NULL OR NOT EXISTS(SELECT 1 FROM deleted d WHERE d.id=i.id)))
 OR i.trang_thai NOT IN('waiting','queued','upload_intent','uploaded','sign_intent','receipt','completed','unknown') OR NOT(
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
ALTER TRIGGER dbo.tr_hbtt_minutes_signing_step ON dbo.buoc_ky AFTER INSERT,UPDATE,DELETE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM deleted d JOIN dbo.yeu_cau_ky q ON q.id=d.yeu_cau_ky_id LEFT JOIN inserted i ON i.id=d.id
 WHERE q.phien_ban_adapter=N'ctsv-hbtt-minutes-v1' AND (i.id IS NULL OR d.trang_thai='completed'
 OR (d.nguoi_dung_noi_bo_id IS NOT NULL AND (i.nguoi_dung_noi_bo_id IS NULL OR d.nguoi_dung_noi_bo_id<>i.nguoi_dung_noi_bo_id))
 OR EXISTS(
 SELECT i.yeu_cau_ky_id,i.thu_tu_ky,i.vai_tro_nguoi_ky,CONVERT(varbinary(max),i.email_nguoi_ky)
 EXCEPT SELECT d.yeu_cau_ky_id,d.thu_tu_ky,d.vai_tro_nguoi_ky,CONVERT(varbinary(max),
 CASE WHEN d.trang_thai='waiting' AND d.email_nguoi_ky IS NULL AND d.nguoi_dung_noi_bo_id IS NULL
       AND i.trang_thai='queued' AND EXISTS (
           SELECT 1 FROM dbo.nguoi_dung u WHERE u.id=i.nguoi_dung_noi_bo_id
             AND u.dang_hoat_dong=1 AND u.thoi_diem_xoa IS NULL
             AND LOWER(TRIM(u.dia_chi_email))=i.email_nguoi_ky AND LEN(TRIM(i.email_nguoi_ky))>0
             AND NOT EXISTS (SELECT 1 FROM dbo.nguoi_dung other WHERE other.id<>u.id
                  AND other.dang_hoat_dong=1 AND other.thoi_diem_xoa IS NULL
                  AND LOWER(TRIM(other.dia_chi_email))=i.email_nguoi_ky))
 THEN i.email_nguoi_ky ELSE d.email_nguoi_ky END))))
 THROW 52129,'HB_SIGNING_STEP_IMMUTABLE',1;
 IF EXISTS(SELECT 1 FROM inserted i JOIN dbo.yeu_cau_ky q ON q.id=i.yeu_cau_ky_id WHERE q.phien_ban_adapter=N'ctsv-hbtt-minutes-v1' AND
 ((i.trang_thai='waiting' AND (i.email_nguoi_ky IS NOT NULL OR i.nguoi_dung_noi_bo_id IS NOT NULL))
 OR (i.trang_thai<>'waiting' AND (i.email_nguoi_ky IS NULL OR NOT EXISTS(SELECT 1 FROM deleted d WHERE d.id=i.id)))
 OR i.trang_thai NOT IN('waiting','queued','upload_intent','uploaded','sign_intent','receipt','completed','unknown') OR NOT(
 (i.thu_tu_ky=1 AND i.vai_tro_nguoi_ky=N'cv_ctsv') OR(i.thu_tu_ky=2 AND i.vai_tro_nguoi_ky=N'pho_hieu_truong'))
 OR EXISTS(SELECT 1 FROM dbo.buoc_ky p WHERE p.yeu_cau_ky_id=i.yeu_cau_ky_id AND p.thu_tu_ky<i.thu_tu_ky AND i.trang_thai<>'waiting' AND p.trang_thai<>'completed')))
 THROW 52129,'HB_SIGNING_STEP_ORDER_REQUIRED',1;
 IF EXISTS(SELECT 1 FROM inserted i JOIN dbo.yeu_cau_ky q ON q.id=i.yeu_cau_ky_id
 LEFT JOIN dbo.lan_goi_dich_vu_ky a ON a.buoc_ky_id=i.id AND a.yeu_cau_ky_id=q.id
 WHERE q.phien_ban_adapter=N'ctsv-hbtt-minutes-v1' AND i.trang_thai<>'waiting' AND
 (a.id IS NULL OR i.nguoi_dung_noi_bo_id IS NULL OR i.nguoi_dung_noi_bo_id<>a.nguoi_thao_tac_noi_bo_id OR
 EXISTS(SELECT i.so_trang,i.toa_do_x,i.toa_do_y,i.chieu_rong,i.chieu_cao EXCEPT SELECT
 CONVERT(int,JSON_VALUE(a.vung_ky_goc_json,'$.page')),CONVERT(decimal(28,10),CONVERT(float,JSON_VALUE(a.vung_ky_goc_json,'$.x'))),
 CONVERT(decimal(28,10),CONVERT(float,JSON_VALUE(a.vung_ky_goc_json,'$.y'))),CONVERT(decimal(28,10),CONVERT(float,JSON_VALUE(a.vung_ky_goc_json,'$.width'))),CONVERT(decimal(28,10),CONVERT(float,JSON_VALUE(a.vung_ky_goc_json,'$.height'))))
 OR (i.trang_thai='completed' AND (a.giai_doan_xu_ly<>'completed' OR NOT EXISTS(
 SELECT 1 FROM dbo.bien_nhan_ky n JOIN dbo.tep_ket_qua_ky o ON o.bien_nhan_ky_id=n.id
 WHERE n.lan_goi_id=a.id AND o.tep_dinh_kem_id=a.tep_dau_ra_id AND o.trang_thai_toan_ven='verified')))))
 THROW 52129,'HB_SIGNING_STEP_FACTS_REQUIRED',1;
 IF EXISTS(SELECT 1 FROM deleted d JOIN inserted i ON i.id=d.id JOIN dbo.yeu_cau_ky q ON q.id=d.yeu_cau_ky_id
 WHERE q.phien_ban_adapter=N'ctsv-hbtt-minutes-v1' AND d.chung_thu_id IS NOT NULL AND EXISTS(
 SELECT i.chung_thu_id,i.nguoi_dung_ca_id,CONVERT(varbinary(max),i.so_seri_chung_thu),CONVERT(varbinary(max),i.ten_nguoi_ky)
 EXCEPT SELECT d.chung_thu_id,d.nguoi_dung_ca_id,CONVERT(varbinary(max),d.so_seri_chung_thu),CONVERT(varbinary(max),d.ten_nguoi_ky)))
 THROW 52129,'HB_SIGNING_CERTIFICATE_BINDING_IMMUTABLE',1;
END;
GO
ALTER TRIGGER dbo.tr_hbtt_awards_signing_step ON dbo.buoc_ky AFTER INSERT,UPDATE,DELETE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM deleted d JOIN dbo.yeu_cau_ky q ON q.id=d.yeu_cau_ky_id LEFT JOIN inserted i ON i.id=d.id
 WHERE q.phien_ban_adapter=N'ctsv-hbtt-awards-v1' AND (i.id IS NULL OR d.trang_thai='completed'
 OR (d.nguoi_dung_noi_bo_id IS NOT NULL AND (i.nguoi_dung_noi_bo_id IS NULL OR d.nguoi_dung_noi_bo_id<>i.nguoi_dung_noi_bo_id))
 OR EXISTS(
 SELECT i.yeu_cau_ky_id,i.thu_tu_ky,i.vai_tro_nguoi_ky,CONVERT(varbinary(max),i.email_nguoi_ky)
 EXCEPT SELECT d.yeu_cau_ky_id,d.thu_tu_ky,d.vai_tro_nguoi_ky,CONVERT(varbinary(max),
 CASE WHEN d.trang_thai='waiting' AND d.email_nguoi_ky IS NULL AND d.nguoi_dung_noi_bo_id IS NULL
       AND i.trang_thai='queued' AND EXISTS (
           SELECT 1 FROM dbo.nguoi_dung u WHERE u.id=i.nguoi_dung_noi_bo_id
             AND u.dang_hoat_dong=1 AND u.thoi_diem_xoa IS NULL
             AND LOWER(TRIM(u.dia_chi_email))=i.email_nguoi_ky AND LEN(TRIM(i.email_nguoi_ky))>0
             AND NOT EXISTS (SELECT 1 FROM dbo.nguoi_dung other WHERE other.id<>u.id
                  AND other.dang_hoat_dong=1 AND other.thoi_diem_xoa IS NULL
                  AND LOWER(TRIM(other.dia_chi_email))=i.email_nguoi_ky))
 THEN i.email_nguoi_ky ELSE d.email_nguoi_ky END))))
 THROW 52129,'HB_SIGNING_STEP_IMMUTABLE',1;
 IF EXISTS(SELECT 1 FROM inserted i JOIN dbo.yeu_cau_ky q ON q.id=i.yeu_cau_ky_id WHERE q.phien_ban_adapter=N'ctsv-hbtt-awards-v1' AND
 ((i.trang_thai='waiting' AND (i.email_nguoi_ky IS NOT NULL OR i.nguoi_dung_noi_bo_id IS NOT NULL))
 OR (i.trang_thai<>'waiting' AND (i.email_nguoi_ky IS NULL OR NOT EXISTS(SELECT 1 FROM deleted d WHERE d.id=i.id)))
 OR i.trang_thai NOT IN('waiting','queued','upload_intent','uploaded','sign_intent','receipt','completed','unknown') OR NOT(
 (i.thu_tu_ky=1 AND i.vai_tro_nguoi_ky=N'pho_truong_phong') OR(i.thu_tu_ky=2 AND i.vai_tro_nguoi_ky=N'pho_hieu_truong'))
 OR EXISTS(SELECT 1 FROM dbo.buoc_ky p WHERE p.yeu_cau_ky_id=i.yeu_cau_ky_id AND p.thu_tu_ky<i.thu_tu_ky AND i.trang_thai<>'waiting' AND p.trang_thai<>'completed')))
 THROW 52129,'HB_SIGNING_STEP_ORDER_REQUIRED',1;
 IF EXISTS(SELECT 1 FROM inserted i JOIN dbo.yeu_cau_ky q ON q.id=i.yeu_cau_ky_id
 LEFT JOIN dbo.lan_goi_dich_vu_ky a ON a.buoc_ky_id=i.id AND a.yeu_cau_ky_id=q.id
 WHERE q.phien_ban_adapter=N'ctsv-hbtt-awards-v1' AND i.trang_thai<>'waiting' AND
 (a.id IS NULL OR i.nguoi_dung_noi_bo_id IS NULL OR i.nguoi_dung_noi_bo_id<>a.nguoi_thao_tac_noi_bo_id OR
 EXISTS(SELECT i.so_trang,i.toa_do_x,i.toa_do_y,i.chieu_rong,i.chieu_cao EXCEPT SELECT
 CONVERT(int,JSON_VALUE(a.vung_ky_goc_json,'$.page')),CONVERT(decimal(28,10),CONVERT(float,JSON_VALUE(a.vung_ky_goc_json,'$.x'))),
 CONVERT(decimal(28,10),CONVERT(float,JSON_VALUE(a.vung_ky_goc_json,'$.y'))),CONVERT(decimal(28,10),CONVERT(float,JSON_VALUE(a.vung_ky_goc_json,'$.width'))),CONVERT(decimal(28,10),CONVERT(float,JSON_VALUE(a.vung_ky_goc_json,'$.height'))))
 OR (i.trang_thai='completed' AND (a.giai_doan_xu_ly<>'completed' OR NOT EXISTS(
 SELECT 1 FROM dbo.bien_nhan_ky n JOIN dbo.tep_ket_qua_ky o ON o.bien_nhan_ky_id=n.id
 WHERE n.lan_goi_id=a.id AND o.tep_dinh_kem_id=a.tep_dau_ra_id AND o.trang_thai_toan_ven='verified')))))
 THROW 52129,'HB_SIGNING_STEP_FACTS_REQUIRED',1;
 IF EXISTS(SELECT 1 FROM deleted d JOIN inserted i ON i.id=d.id JOIN dbo.yeu_cau_ky q ON q.id=d.yeu_cau_ky_id
 WHERE q.phien_ban_adapter=N'ctsv-hbtt-awards-v1' AND d.chung_thu_id IS NOT NULL AND EXISTS(
 SELECT i.chung_thu_id,i.nguoi_dung_ca_id,CONVERT(varbinary(max),i.so_seri_chung_thu),CONVERT(varbinary(max),i.ten_nguoi_ky)
 EXCEPT SELECT d.chung_thu_id,d.nguoi_dung_ca_id,CONVERT(varbinary(max),d.so_seri_chung_thu),CONVERT(varbinary(max),d.ten_nguoi_ky)))
 THROW 52129,'HB_SIGNING_CERTIFICATE_BINDING_IMMUTABLE',1;
END;
GO

-- T11.13/14: shared Council/document/signing persistence for HBTT. No new tables.
SET NOCOUNT ON;
SET XACT_ABORT ON;
SET ANSI_NULLS ON;
SET ANSI_PADDING ON;
SET ANSI_WARNINGS ON;
SET ARITHABORT ON;
SET CONCAT_NULL_YIELDS_NULL ON;
SET QUOTED_IDENTIFIER ON;
SET NUMERIC_ROUNDABORT OFF;
ALTER TABLE dbo.hb_phien_ket_qua_hoi_dong DROP CONSTRAINT uq_hb_council_version;
ALTER TABLE dbo.hb_phien_ket_qua_hoi_dong ALTER COLUMN dot_xet_id bigint NULL;
ALTER TABLE dbo.hb_phien_ket_qua_hoi_dong ALTER COLUMN lan_xet_kkht_id bigint NULL;
ALTER TABLE dbo.hb_phien_ket_qua_hoi_dong ALTER COLUMN hoc_ky_id bigint NULL;
ALTER TABLE dbo.hb_phien_ket_qua_hoi_dong ALTER COLUMN pham_vi_id bigint NULL;
ALTER TABLE dbo.hb_phien_ket_qua_hoi_dong ADD thong_bao_tt_id bigint NULL REFERENCES dbo.hbtt_thong_bao(id),
 tt_xac_nhan_luc datetimeoffset(7) NULL,tt_nguoi_xac_nhan_id bigint NULL REFERENCES dbo.nguoi_dung(id),tt_rowversion rowversion;
GO
ALTER TABLE dbo.hb_phien_ket_qua_hoi_dong ADD CONSTRAINT ck_hb_council_source_xor CHECK(
 (thong_bao_tt_id IS NULL AND dot_xet_id IS NOT NULL AND lan_xet_kkht_id IS NOT NULL AND hoc_ky_id IS NOT NULL AND pham_vi_id IS NOT NULL AND tt_xac_nhan_luc IS NULL AND tt_nguoi_xac_nhan_id IS NULL) OR
 (thong_bao_tt_id IS NOT NULL AND dot_xet_id IS NULL AND lan_xet_kkht_id IS NULL AND hoc_ky_id IS NULL AND pham_vi_id IS NULL AND ban_xuat_truoc_hop_id IS NULL AND che_do_chon='all' AND
 ((tt_xac_nhan_luc IS NULL AND tt_nguoi_xac_nhan_id IS NULL) OR(tt_xac_nhan_luc IS NOT NULL AND tt_nguoi_xac_nhan_id IS NOT NULL AND hoan_tat=1 AND tt_xac_nhan_luc>=tao_luc))));
CREATE UNIQUE INDEX uq_hb_council_version ON dbo.hb_phien_ket_qua_hoi_dong(lan_xet_kkht_id,phien_ban) WHERE lan_xet_kkht_id IS NOT NULL;
CREATE UNIQUE INDEX uq_hbtt_council_version ON dbo.hb_phien_ket_qua_hoi_dong(thong_bao_tt_id,phien_ban) WHERE thong_bao_tt_id IS NOT NULL;
ALTER TABLE dbo.hb_ket_qua_cuoi DROP CONSTRAINT uq_hb_council_result;
ALTER TABLE dbo.hb_ket_qua_cuoi ALTER COLUMN ket_qua_kkht_id bigint NULL;
ALTER TABLE dbo.hb_ket_qua_cuoi ALTER COLUMN hoc_ky_id bigint NULL;
ALTER TABLE dbo.hb_ket_qua_cuoi ADD ho_so_tt_id bigint NULL REFERENCES dbo.hbtt_ho_so(id),du_kien_tt_id bigint NULL REFERENCES dbo.hbtt_ket_qua_du_kien(id);
GO
ALTER TABLE dbo.hb_ket_qua_cuoi ADD CONSTRAINT ck_hb_final_source_xor CHECK(
 (ket_qua_kkht_id IS NOT NULL AND hoc_ky_id IS NOT NULL AND ho_so_tt_id IS NULL AND du_kien_tt_id IS NULL) OR
 (ket_qua_kkht_id IS NULL AND hoc_ky_id IS NULL AND ho_so_tt_id IS NOT NULL AND du_kien_tt_id IS NOT NULL AND dang_hieu_luc=0));
CREATE UNIQUE INDEX uq_hb_council_result ON dbo.hb_ket_qua_cuoi(phien_id,ket_qua_kkht_id) WHERE ket_qua_kkht_id IS NOT NULL;
CREATE UNIQUE INDEX uq_hbtt_council_application ON dbo.hb_ket_qua_cuoi(phien_id,ho_so_tt_id) WHERE ho_so_tt_id IS NOT NULL;
ALTER TABLE dbo.hb_tai_lieu_nghiep_vu ALTER COLUMN dot_xet_id bigint NULL;
ALTER TABLE dbo.hb_tai_lieu_nghiep_vu ALTER COLUMN lan_xet_id bigint NULL;
ALTER TABLE dbo.hb_tai_lieu_nghiep_vu ALTER COLUMN pham_vi_id bigint NULL;
ALTER TABLE dbo.hb_tai_lieu_nghiep_vu ADD thong_bao_tt_id bigint NULL REFERENCES dbo.hbtt_thong_bao(id);
GO
ALTER TABLE dbo.hb_tai_lieu_nghiep_vu ADD CONSTRAINT ck_hb_document_source_xor CHECK(
 (thong_bao_tt_id IS NULL AND dot_xet_id IS NOT NULL AND lan_xet_id IS NOT NULL AND pham_vi_id IS NOT NULL) OR
 (thong_bao_tt_id IS NOT NULL AND dot_xet_id IS NULL AND lan_xet_id IS NULL AND pham_vi_id IS NULL AND phien_ket_qua_id IS NOT NULL AND loai_pham_vi=N'round'));
CREATE UNIQUE INDEX uq_hbtt_document_revision ON dbo.hb_tai_lieu_nghiep_vu(phien_ket_qua_id,loai_tai_lieu) WHERE thong_bao_tt_id IS NOT NULL;
CREATE UNIQUE INDEX uq_hbtt_council_command ON dbo.hb_nhat_ky(nguoi_dung_id,correlation_id) WHERE loai_doi_tuong=N'hbtt_council_command';
GO
DECLARE @body nvarchar(max)=OBJECT_DEFINITION(OBJECT_ID(N'dbo.tr_hb_council_revision'));
IF @body IS NULL OR CHARINDEX(N'SET NOCOUNT ON;',@body)=0 THROW 52138,'HB_TRIGGER_DEFINITION_REQUIRED',1;
SET @body=N'ALTER '+SUBSTRING(@body,CHARINDEX(N'TRIGGER',@body),LEN(@body));
SET @body=REPLACE(@body,N'SET NOCOUNT ON;',N'SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM inserted WHERE thong_bao_tt_id IS NOT NULL) OR EXISTS(SELECT 1 FROM deleted WHERE thong_bao_tt_id IS NOT NULL)
 BEGIN
  IF EXISTS(SELECT 1 FROM inserted WHERE thong_bao_tt_id IS NULL) OR EXISTS(SELECT 1 FROM deleted WHERE thong_bao_tt_id IS NULL) THROW 52138,''HB_MIXED_SOURCE_STATEMENT'',1;
  RETURN;
 END;
 ');
EXEC sys.sp_executesql @body;
GO
DECLARE @body nvarchar(max)=OBJECT_DEFINITION(OBJECT_ID(N'dbo.tr_hb_council_rows'));
IF @body IS NULL OR CHARINDEX(N'SET NOCOUNT ON;',@body)=0 THROW 52138,'HB_TRIGGER_DEFINITION_REQUIRED',1;
SET @body=N'ALTER '+SUBSTRING(@body,CHARINDEX(N'TRIGGER',@body),LEN(@body));
SET @body=REPLACE(@body,N'SET NOCOUNT ON;',N'SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM inserted WHERE ho_so_tt_id IS NOT NULL) OR EXISTS(SELECT 1 FROM deleted WHERE ho_so_tt_id IS NOT NULL)
 BEGIN
  IF EXISTS(SELECT 1 FROM inserted WHERE ho_so_tt_id IS NULL) OR EXISTS(SELECT 1 FROM deleted WHERE ho_so_tt_id IS NULL) THROW 52138,''HB_MIXED_SOURCE_STATEMENT'',1;
  RETURN;
 END;
 ');
EXEC sys.sp_executesql @body;
GO
DECLARE @body nvarchar(max)=OBJECT_DEFINITION(OBJECT_ID(N'dbo.tr_hb_document_context'));
IF @body IS NULL OR CHARINDEX(N'SET NOCOUNT ON;',@body)=0 THROW 52138,'HB_TRIGGER_DEFINITION_REQUIRED',1;
SET @body=N'ALTER '+SUBSTRING(@body,CHARINDEX(N'TRIGGER',@body),LEN(@body));
SET @body=REPLACE(@body,N'SET NOCOUNT ON;',N'SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM inserted WHERE thong_bao_tt_id IS NOT NULL) OR EXISTS(SELECT 1 FROM deleted WHERE thong_bao_tt_id IS NOT NULL)
 BEGIN
  IF EXISTS(SELECT 1 FROM inserted WHERE thong_bao_tt_id IS NULL) OR EXISTS(SELECT 1 FROM deleted WHERE thong_bao_tt_id IS NULL) THROW 52138,''HB_MIXED_SOURCE_STATEMENT'',1;
  RETURN;
 END;
 ');
EXEC sys.sp_executesql @body;
GO
DECLARE @body nvarchar(max)=OBJECT_DEFINITION(OBJECT_ID(N'dbo.tr_hb_document_council'));
IF @body IS NULL OR CHARINDEX(N'SET NOCOUNT ON;',@body)=0 THROW 52138,'HB_TRIGGER_DEFINITION_REQUIRED',1;
SET @body=N'ALTER '+SUBSTRING(@body,CHARINDEX(N'TRIGGER',@body),LEN(@body));
SET @body=REPLACE(@body,N'SET NOCOUNT ON;',N'SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM inserted WHERE thong_bao_tt_id IS NOT NULL) OR EXISTS(SELECT 1 FROM deleted WHERE thong_bao_tt_id IS NOT NULL)
 BEGIN
  IF EXISTS(SELECT 1 FROM inserted WHERE thong_bao_tt_id IS NULL) OR EXISTS(SELECT 1 FROM deleted WHERE thong_bao_tt_id IS NULL) THROW 52138,''HB_MIXED_SOURCE_STATEMENT'',1;
  RETURN;
 END;
 ');
EXEC sys.sp_executesql @body;
GO
DECLARE @body nvarchar(max)=OBJECT_DEFINITION(OBJECT_ID(N'dbo.tr_hb_final_list_minutes'));
IF @body IS NULL OR CHARINDEX(N'SET NOCOUNT ON;',@body)=0 THROW 52138,'HB_TRIGGER_DEFINITION_REQUIRED',1;
SET @body=N'ALTER '+SUBSTRING(@body,CHARINDEX(N'TRIGGER',@body),LEN(@body));
SET @body=REPLACE(@body,N'SET NOCOUNT ON;',N'SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM inserted WHERE thong_bao_tt_id IS NOT NULL) OR EXISTS(SELECT 1 FROM deleted WHERE thong_bao_tt_id IS NOT NULL)
 BEGIN
  IF EXISTS(SELECT 1 FROM inserted WHERE thong_bao_tt_id IS NULL) OR EXISTS(SELECT 1 FROM deleted WHERE thong_bao_tt_id IS NULL) THROW 52138,''HB_MIXED_SOURCE_STATEMENT'',1;
  RETURN;
 END;
 ');
EXEC sys.sp_executesql @body;
GO
DECLARE @body nvarchar(max)=OBJECT_DEFINITION(OBJECT_ID(N'dbo.tr_hb_pdf_versions'));
IF @body IS NULL THROW 52138,'HB_TRIGGER_DEFINITION_REQUIRED',1;
SET @body=N'ALTER '+SUBSTRING(@body,CHARINDEX(N'TRIGGER',@body),LEN(@body));
SET @body=REPLACE(@body,N'SET NOCOUNT ON;',N'SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM inserted i JOIN dbo.hb_tai_lieu_nghiep_vu h ON h.van_ban_id=i.van_ban_id WHERE h.thong_bao_tt_id IS NOT NULL)
 OR EXISTS(SELECT 1 FROM deleted i JOIN dbo.hb_tai_lieu_nghiep_vu h ON h.van_ban_id=i.van_ban_id WHERE h.thong_bao_tt_id IS NOT NULL)
 BEGIN
  IF EXISTS(SELECT 1 FROM inserted i LEFT JOIN dbo.hb_tai_lieu_nghiep_vu h ON h.van_ban_id=i.van_ban_id WHERE h.thong_bao_tt_id IS NULL)
  OR EXISTS(SELECT 1 FROM deleted i LEFT JOIN dbo.hb_tai_lieu_nghiep_vu h ON h.van_ban_id=i.van_ban_id WHERE h.thong_bao_tt_id IS NULL) THROW 52138,''HB_MIXED_SOURCE_STATEMENT'',1;
  RETURN;
 END;
 ');
EXEC sys.sp_executesql @body;
GO
CREATE FUNCTION dbo.fn_hbtt_council_dataset(@id bigint) RETURNS varchar(64) AS
BEGIN
 DECLARE @body nvarchar(max);
 SELECT @body=STRING_AGG(CONVERT(nvarchar(max),CONCAT(ho_so_tt_id,':',du_kien_tt_id,':',quyet_dinh,':',CONVERT(varchar(38),muc_hb_cuoi),':',COALESCE(CONVERT(varchar(20),DATALENGTH(ly_do)),'-1'),':',COALESCE(ly_do,N''))) COLLATE Latin1_General_100_BIN2,N'|' COLLATE Latin1_General_100_BIN2) WITHIN GROUP(ORDER BY ho_so_tt_id) FROM dbo.hb_ket_qua_cuoi WHERE phien_id=@id;
 RETURN LOWER(CONVERT(varchar(64),HASHBYTES('SHA2_256',COALESCE(@body,N'')),2));
END;
GO
CREATE TRIGGER dbo.tr_hbtt_council_revision ON dbo.hb_phien_ket_qua_hoi_dong AFTER INSERT,UPDATE,DELETE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM inserted i JOIN dbo.hb_phien_ket_qua_hoi_dong p ON p.id=i.phien_truoc_id WHERE(i.thong_bao_tt_id IS NULL AND p.thong_bao_tt_id IS NOT NULL) OR(i.thong_bao_tt_id IS NOT NULL AND(p.thong_bao_tt_id IS NULL OR p.thong_bao_tt_id<>i.thong_bao_tt_id))) THROW 52138,'HB_COUNCIL_PARENT_SOURCE_MISMATCH',1;
 IF EXISTS(SELECT 1 FROM deleted d LEFT JOIN inserted i ON i.id=d.id WHERE d.thong_bao_tt_id IS NOT NULL AND(i.id IS NULL OR EXISTS(
 SELECT i.thong_bao_tt_id,i.phien_ban,i.phien_truoc_id,i.result_hash,i.che_do_chon,i.trang_thai,i.nguoi_nhap_id,i.ma_lenh,i.bam_lenh,i.tao_luc,i.so_sv,i.generation
 EXCEPT SELECT d.thong_bao_tt_id,d.phien_ban,d.phien_truoc_id,d.result_hash,d.che_do_chon,d.trang_thai,d.nguoi_nhap_id,d.ma_lenh,d.bam_lenh,d.tao_luc,d.so_sv,d.generation)
 OR NOT((d.hoan_tat=0 AND i.hoan_tat=1 AND d.tt_xac_nhan_luc IS NULL AND i.tt_xac_nhan_luc IS NULL) OR
 (d.hoan_tat=1 AND i.hoan_tat=1 AND d.tt_xac_nhan_luc IS NULL AND i.tt_xac_nhan_luc IS NOT NULL AND i.tt_nguoi_xac_nhan_id=i.nguoi_nhap_id AND i.bam_tap_du_lieu=d.bam_tap_du_lieu)))) THROW 52138,'HBTT_COUNCIL_IMMUTABLE',1;
 IF EXISTS(SELECT 1 FROM inserted i LEFT JOIN deleted d ON d.id=i.id JOIN dbo.hbtt_thong_bao n ON n.id=i.thong_bao_tt_id WHERE
 COALESCE(APPLOCK_MODE('public',CONCAT(N'ctsv:hb:tt:notice:',i.thong_bao_tt_id),'Transaction'),'NoLock')<>N'Exclusive' OR n.thoi_diem_khoa_rut IS NULL
 OR(d.id IS NULL AND(i.hoan_tat<>0 OR i.tt_xac_nhan_luc IS NOT NULL OR i.phien_ban<>1+COALESCE((SELECT MAX(p.phien_ban) FROM dbo.hb_phien_ket_qua_hoi_dong p WHERE p.thong_bao_tt_id=i.thong_bao_tt_id AND p.id<>i.id),0)))
 OR(d.id IS NULL AND((i.phien_ban=1 AND i.phien_truoc_id IS NOT NULL) OR(i.phien_ban>1 AND NOT EXISTS(SELECT 1 FROM dbo.hb_phien_ket_qua_hoi_dong p WHERE p.id=i.phien_truoc_id AND p.thong_bao_tt_id=i.thong_bao_tt_id AND p.hoan_tat=1 AND p.phien_ban=i.phien_ban-1))))
 OR EXISTS(SELECT 1 FROM dbo.hb_phien_ket_qua_hoi_dong p WHERE p.thong_bao_tt_id=i.thong_bao_tt_id AND p.id<>i.id AND p.tt_xac_nhan_luc IS NOT NULL)
 OR(i.hoan_tat=1 AND(CONVERT(varbinary(max),i.bam_tap_du_lieu)<>CONVERT(varbinary(max),dbo.fn_hbtt_council_dataset(i.id)) OR i.so_sv<>(SELECT COUNT(*) FROM dbo.hb_ket_qua_cuoi k WHERE k.phien_id=i.id) OR i.so_sv=0 OR i.so_sv<>(SELECT COUNT(*) FROM dbo.hbtt_ho_so a WHERE a.thong_bao_tt_id=i.thong_bao_tt_id AND a.trang_thai='DA_NOP')))
 OR(i.tt_xac_nhan_luc IS NOT NULL AND EXISTS(SELECT 1 FROM dbo.hb_ket_qua_cuoi k JOIN dbo.hbtt_ket_qua_du_kien r ON r.id=k.du_kien_tt_id WHERE k.phien_id=i.id AND(r.cho_hoi_dong=1 OR r.ket_qua='CHO_HOI_DONG' OR k.quyet_dinh<>CASE WHEN r.ket_qua='TRUNG_TUYEN' THEN 'CAP' ELSE 'KHONG_CAP' END) AND NULLIF(LTRIM(RTRIM(k.ly_do)),N'') IS NULL))
 OR(i.tt_xac_nhan_luc IS NOT NULL AND EXISTS(SELECT 1 FROM dbo.hb_phien_ket_qua_hoi_dong p WHERE p.thong_bao_tt_id=i.thong_bao_tt_id AND p.phien_ban>i.phien_ban))) THROW 52138,'HBTT_COUNCIL_CONTEXT_INVALID',1;
END;
GO
CREATE TRIGGER dbo.tr_hbtt_council_rows ON dbo.hb_ket_qua_cuoi AFTER INSERT,UPDATE,DELETE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM inserted i JOIN dbo.hb_phien_ket_qua_hoi_dong h ON h.id=i.phien_id WHERE(h.thong_bao_tt_id IS NULL AND i.ho_so_tt_id IS NOT NULL) OR(h.thong_bao_tt_id IS NOT NULL AND i.ho_so_tt_id IS NULL)) THROW 52138,'HB_COUNCIL_PARENT_SOURCE_MISMATCH',1;
 IF EXISTS(SELECT 1 FROM deleted WHERE ho_so_tt_id IS NOT NULL) THROW 52138,'HBTT_COUNCIL_ROWS_IMMUTABLE',1;
 IF EXISTS(SELECT 1 FROM inserted i LEFT JOIN dbo.hb_phien_ket_qua_hoi_dong h ON h.id=i.phien_id LEFT JOIN dbo.hbtt_ho_so a ON a.id=i.ho_so_tt_id
 LEFT JOIN dbo.hbtt_ket_qua_du_kien r ON r.id=i.du_kien_tt_id LEFT JOIN dbo.hbtt_lan_nop_ho_so s ON s.id=TRY_CONVERT(bigint,JSON_VALUE(r.can_cu_json,'$.submissionId'))
 WHERE i.ho_so_tt_id IS NOT NULL AND(h.thong_bao_tt_id IS NULL OR h.hoan_tat<>0 OR a.id IS NULL OR a.trang_thai<>'DA_NOP' OR a.thong_bao_tt_id<>h.thong_bao_tt_id OR a.sinh_vien_id<>i.sinh_vien_id
 OR s.ho_so_tt_id<>a.id OR s.id IS NULL OR r.ho_so_tt_id<>a.id OR r.id IS NULL
 OR s.lan_nop<>(SELECT MAX(x.lan_nop) FROM dbo.hbtt_lan_nop_ho_so x WHERE x.ho_so_tt_id=a.id)
 OR r.phien_ban<>(SELECT MAX(x.phien_ban) FROM dbo.hbtt_ket_qua_du_kien x WHERE x.ho_so_tt_id=a.id)
 OR ISNULL(TRY_CONVERT(bigint,JSON_VALUE(r.can_cu_json,'$.submissionId')),0)<>s.id OR ISNULL(a.so_duyet_lan_nop,0)<>s.lan_nop OR EXISTS(SELECT 1 FROM dbo.hbtt_yeu_cau_bo_sung y WHERE y.ho_so_tt_id=a.id AND y.trang_thai='CHO_BO_SUNG')
 OR(i.quyet_dinh='CAP' AND i.muc_hb_cuoi<>TRY_CONVERT(decimal(38,0),JSON_VALUE(s.can_cu_json,'$.awardAmount')))
 OR COALESCE(APPLOCK_MODE('public',CONCAT(N'ctsv:hb:tt:notice:',h.thong_bao_tt_id),'Transaction'),'NoLock')<>N'Exclusive')) THROW 52138,'HBTT_COUNCIL_ROW_INVALID',1;
END;
GO
CREATE TRIGGER dbo.tr_hbtt_document ON dbo.hb_tai_lieu_nghiep_vu AFTER INSERT,UPDATE,DELETE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM inserted i JOIN dbo.hb_phien_ket_qua_hoi_dong h ON h.id=i.phien_ket_qua_id WHERE(i.thong_bao_tt_id IS NULL AND h.thong_bao_tt_id IS NOT NULL) OR(i.thong_bao_tt_id IS NOT NULL AND(h.thong_bao_tt_id IS NULL OR h.thong_bao_tt_id<>i.thong_bao_tt_id))) THROW 52138,'HB_DOCUMENT_PARENT_SOURCE_MISMATCH',1;
 IF EXISTS(SELECT 1 FROM deleted d LEFT JOIN inserted i ON i.id=d.id WHERE d.thong_bao_tt_id IS NOT NULL AND(i.id IS NULL OR d.trang_thai=N'locked' OR EXISTS(
 SELECT i.thong_bao_tt_id,i.phien_ket_qua_id,i.van_ban_id,i.loai_tai_lieu,i.nguoi_tao_id,i.tao_luc,i.ma_lenh_tao,i.bam_lenh_tao
 EXCEPT SELECT d.thong_bao_tt_id,d.phien_ket_qua_id,d.van_ban_id,d.loai_tai_lieu,d.nguoi_tao_id,d.tao_luc,d.ma_lenh_tao,d.bam_lenh_tao))) THROW 52138,'HBTT_DOCUMENT_IMMUTABLE',1;
 IF EXISTS(SELECT 1 FROM inserted i LEFT JOIN deleted old ON old.id=i.id LEFT JOIN dbo.hb_phien_ket_qua_hoi_dong h ON h.id=i.phien_ket_qua_id JOIN dbo.van_ban v ON v.id=i.van_ban_id WHERE i.thong_bao_tt_id IS NOT NULL AND(
 h.id IS NULL OR h.thong_bao_tt_id<>i.thong_bao_tt_id OR(old.id IS NULL AND EXISTS(SELECT 1 FROM dbo.phien_ban_van_ban x WHERE x.van_ban_id=i.van_ban_id)) OR h.tt_xac_nhan_luc IS NULL OR h.nguoi_nhap_id<>i.nguoi_tao_id OR ISNULL(v.ma_phan_he,N'')<>N'HOC_BONG' OR ISNULL(v.loai_van_ban,N'')<>i.loai_tai_lieu OR v.nguoi_tao_id IS NULL OR v.nguoi_tao_id<>i.nguoi_tao_id
 OR COALESCE(APPLOCK_MODE('public',CONCAT(N'ctsv:hb:tt:notice:',i.thong_bao_tt_id),'Transaction'),'NoLock')<>N'Exclusive'
 OR(i.loai_tai_lieu=N'DANH_SACH_KET_QUA' AND NOT EXISTS(SELECT 1 FROM dbo.hb_tai_lieu_nghiep_vu m JOIN dbo.phien_ban_van_ban p ON p.van_ban_id=m.van_ban_id JOIN dbo.yeu_cau_ky q ON q.phien_ban_van_ban_id=p.id WHERE m.phien_ket_qua_id=h.id AND m.loai_tai_lieu=N'BIEN_BAN_HOI_DONG' AND q.phien_ban_adapter=N'ctsv-hbtt-minutes-v1' AND q.trang_thai='completed' AND(SELECT COUNT(*) FROM dbo.buoc_ky b WHERE b.yeu_cau_ky_id=q.id AND b.trang_thai='completed')=2))
 OR(i.trang_thai=N'locked' AND NOT EXISTS(SELECT 1 FROM dbo.phien_ban_van_ban p WHERE p.van_ban_id=i.van_ban_id AND p.thoi_diem_chot IS NOT NULL)))) THROW 52138,'HBTT_DOCUMENT_CONTEXT_INVALID',1;
END;
GO
CREATE TRIGGER dbo.tr_hbtt_pdf ON dbo.phien_ban_van_ban AFTER INSERT,UPDATE,DELETE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM deleted d JOIN dbo.hb_tai_lieu_nghiep_vu h ON h.van_ban_id=d.van_ban_id LEFT JOIN inserted i ON i.id=d.id WHERE h.thong_bao_tt_id IS NOT NULL AND(i.id IS NULL OR d.thoi_diem_chot IS NOT NULL OR EXISTS(
 SELECT i.van_ban_id,i.so_phien_ban,i.tep_goc_id,i.sha256_tap_du_lieu,i.nguoi_tao_id,i.thoi_diem_tao,i.tieu_de_tai_thoi_diem_chot,i.ma_tham_chieu_nghiep_vu
 EXCEPT SELECT d.van_ban_id,d.so_phien_ban,d.tep_goc_id,d.sha256_tap_du_lieu,d.nguoi_tao_id,d.thoi_diem_tao,d.tieu_de_tai_thoi_diem_chot,d.ma_tham_chieu_nghiep_vu))) THROW 52138,'HBTT_PDF_IMMUTABLE',1;
 IF EXISTS(SELECT 1 FROM inserted i JOIN dbo.hb_tai_lieu_nghiep_vu h ON h.van_ban_id=i.van_ban_id JOIN dbo.hb_phien_ket_qua_hoi_dong c ON c.id=h.phien_ket_qua_id LEFT JOIN dbo.tep_dinh_kem f WITH(UPDLOCK,HOLDLOCK) ON f.id=i.tep_goc_id LEFT JOIN deleted d ON d.id=i.id
 WHERE h.thong_bao_tt_id IS NOT NULL AND(
 COALESCE(APPLOCK_MODE('public',CONCAT(N'ctsv:hb:tt:notice:',h.thong_bao_tt_id),'Transaction'),'NoLock')<>N'Exclusive' OR h.trang_thai<>N'draft'
 OR i.sha256_tap_du_lieu IS NULL OR CONVERT(varbinary(max),i.sha256_tap_du_lieu)<>CONVERT(varbinary(max),c.bam_tap_du_lieu) OR i.nguoi_tao_id IS NULL OR i.nguoi_tao_id<>h.nguoi_tao_id
 OR f.id IS NULL OR f.nguoi_so_huu_id IS NULL OR f.nguoi_so_huu_id<>h.nguoi_tao_id OR ISNULL(f.pham_vi_hien_thi,N'')<>N'module:hoc_bong' OR ISNULL(f.kieu_noi_dung,N'')<>N'application/pdf' OR ISNULL(f.trang_thai_luu_tru,N'')<>N'available' OR f.thoi_diem_xoa IS NOT NULL OR f.sha256 IS NULL OR DATALENGTH(f.sha256)<>64
 OR(d.id IS NULL AND(i.so_phien_ban<>(SELECT COUNT(*) FROM dbo.phien_ban_van_ban p WHERE p.van_ban_id=i.van_ban_id) OR EXISTS(SELECT 1 FROM dbo.phien_ban_van_ban p WHERE p.van_ban_id=i.van_ban_id AND p.thoi_diem_chot IS NOT NULL)))
 OR(i.thoi_diem_chot IS NOT NULL AND(i.nguoi_chot_id IS NULL OR i.nguoi_chot_id<>h.nguoi_tao_id OR i.trang_thai_noi_dung<>N'locked' OR i.so_phien_ban<>(SELECT MAX(p.so_phien_ban) FROM dbo.phien_ban_van_ban p WHERE p.van_ban_id=i.van_ban_id)))
 OR(i.thoi_diem_chot IS NULL AND(i.nguoi_chot_id IS NOT NULL OR i.trang_thai_noi_dung<>N'draft'))
 OR(SELECT COUNT(*) FROM dbo.phien_ban_van_ban p WHERE p.tep_goc_id=i.tep_goc_id)>1)) THROW 52138,'HBTT_PDF_CONTEXT_INVALID',1;
END;
GO
CREATE TRIGGER dbo.tr_hbtt_minutes_signing_step ON dbo.buoc_ky AFTER INSERT,UPDATE,DELETE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM deleted d JOIN dbo.yeu_cau_ky q ON q.id=d.yeu_cau_ky_id LEFT JOIN inserted i ON i.id=d.id
 WHERE q.phien_ban_adapter=N'ctsv-hbtt-minutes-v1' AND (i.id IS NULL OR d.trang_thai='completed' OR EXISTS(
 SELECT i.yeu_cau_ky_id,i.thu_tu_ky,i.vai_tro_nguoi_ky,i.email_nguoi_ky EXCEPT SELECT d.yeu_cau_ky_id,d.thu_tu_ky,d.vai_tro_nguoi_ky,d.email_nguoi_ky)))
 THROW 52129,'HB_SIGNING_STEP_IMMUTABLE',1;
 IF EXISTS(SELECT 1 FROM inserted i JOIN dbo.yeu_cau_ky q ON q.id=i.yeu_cau_ky_id WHERE q.phien_ban_adapter=N'ctsv-hbtt-minutes-v1' AND
 (i.trang_thai NOT IN('waiting','queued','upload_intent','uploaded','sign_intent','receipt','completed','unknown') OR NOT(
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
CREATE TRIGGER dbo.tr_hbtt_minutes_signing_command ON dbo.lan_goi_dich_vu_ky AFTER INSERT,UPDATE,DELETE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM deleted d LEFT JOIN inserted i ON i.id=d.id WHERE d.phien_ban_adapter=N'ctsv-hbtt-minutes-v1' AND
 (i.id IS NULL OR d.giai_doan_xu_ly='completed' OR EXISTS(
 SELECT i.yeu_cau_ky_id,i.buoc_ky_id,i.ma_lenh_noi_bo,i.nguoi_thao_tac_noi_bo_id,i.vai_tro_noi_bo_id,i.sha256_yeu_cau,i.ma_lien_ket_yeu_cau,CONVERT(varbinary(max),i.vung_ky_goc_json),i.tep_dau_vao_id,i.sha256_dau_vao_du_kien,i.nha_phat_hanh_auth,i.chu_the_auth,i.phien_ban_auth,i.phien_ban_adapter
 EXCEPT SELECT d.yeu_cau_ky_id,d.buoc_ky_id,d.ma_lenh_noi_bo,d.nguoi_thao_tac_noi_bo_id,d.vai_tro_noi_bo_id,d.sha256_yeu_cau,d.ma_lien_ket_yeu_cau,CONVERT(varbinary(max),d.vung_ky_goc_json),d.tep_dau_vao_id,d.sha256_dau_vao_du_kien,d.nha_phat_hanh_auth,d.chu_the_auth,d.phien_ban_auth,d.phien_ban_adapter)))
 THROW 52129,'HB_SIGNING_COMMAND_IMMUTABLE',1;
 IF EXISTS(SELECT 1 FROM inserted i LEFT JOIN dbo.buoc_ky b ON b.id=i.buoc_ky_id AND b.yeu_cau_ky_id=i.yeu_cau_ky_id
 LEFT JOIN dbo.yeu_cau_ky q ON q.id=b.yeu_cau_ky_id WHERE i.phien_ban_adapter=N'ctsv-hbtt-minutes-v1' AND
 (q.id IS NULL OR q.phien_ban_adapter<>i.phien_ban_adapter OR i.ma_lenh_noi_bo IS NULL OR i.nguoi_thao_tac_noi_bo_id IS NULL OR i.vai_tro_noi_bo_id IS NULL
 OR i.nha_phat_hanh_auth IS NULL OR i.chu_the_auth IS NULL OR i.phien_ban_auth IS NULL OR i.sha256_yeu_cau IS NULL OR i.ma_lien_ket_yeu_cau IS NULL OR i.vung_ky_goc_json IS NULL OR i.tep_dau_vao_id IS NULL OR i.sha256_dau_vao_du_kien IS NULL))
 THROW 52129,'HB_SIGNING_COMMAND_BINDING_REQUIRED',1;
 IF EXISTS(SELECT 1 FROM inserted i WHERE i.phien_ban_adapter=N'ctsv-hbtt-minutes-v1' AND i.giai_doan_xu_ly='completed' AND
 NOT EXISTS(SELECT 1 FROM dbo.bien_nhan_ky n JOIN dbo.tep_ket_qua_ky o ON o.bien_nhan_ky_id=n.id
 WHERE n.lan_goi_id=i.id AND n.yeu_cau_ky_id=i.yeu_cau_ky_id AND n.buoc_ky_id=i.buoc_ky_id
 AND o.tep_dinh_kem_id=i.tep_dau_ra_id AND o.trang_thai_toan_ven='verified'))
 THROW 52129,'HB_SIGNING_COMPLETED_RESULT_REQUIRED',1;
END;
GO
CREATE TRIGGER dbo.tr_hbtt_minutes_signing_receipt ON dbo.bien_nhan_ky AFTER INSERT,UPDATE,DELETE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM deleted d JOIN dbo.yeu_cau_ky q ON q.id=d.yeu_cau_ky_id WHERE q.phien_ban_adapter=N'ctsv-hbtt-minutes-v1')
 THROW 52129,'HB_SIGNING_RECEIPT_IMMUTABLE',1;
 IF EXISTS(SELECT 1 FROM inserted i JOIN dbo.yeu_cau_ky q ON q.id=i.yeu_cau_ky_id
 LEFT JOIN dbo.lan_goi_dich_vu_ky a ON a.id=i.lan_goi_id AND a.yeu_cau_ky_id=q.id AND a.buoc_ky_id=i.buoc_ky_id
 LEFT JOIN dbo.buoc_ky b ON b.id=i.buoc_ky_id AND b.yeu_cau_ky_id=q.id
 WHERE q.phien_ban_adapter=N'ctsv-hbtt-minutes-v1' AND
 (a.id IS NULL OR b.id IS NULL OR i.du_lieu_bien_nhan_json IS NULL OR i.thoi_diem_ky IS NULL OR i.trang_thai_chu_ky_phia_ca<>'valid'
 OR EXISTS(SELECT i.he_thong_cung_cap_id,i.van_ban_ben_ngoai_id,i.chung_thu_id,i.nguoi_thao_tac_phia_ca_id,i.so_seri_chung_thu,i.ten_nguoi_ky,i.email_nguoi_ky,i.sha256_van_ban
 EXCEPT SELECT q.he_thong_cung_cap_id,a.van_ban_ca_luc_goi_id,b.chung_thu_id,b.nguoi_dung_ca_id,b.so_seri_chung_thu,b.ten_nguoi_ky,b.email_nguoi_ky,a.sha256_dau_vao_du_kien)))
 THROW 52129,'HB_SIGNING_RECEIPT_BINDING_REQUIRED',1;
END;
GO
CREATE UNIQUE INDEX uq_hbtt_minutes_version ON dbo.yeu_cau_ky(phien_ban_van_ban_id) WHERE phien_ban_adapter=N'ctsv-hbtt-minutes-v1';
CREATE UNIQUE INDEX uq_hbtt_minutes_prepare ON dbo.yeu_cau_ky(nguoi_yeu_cau_id,ma_lenh_noi_bo) WHERE phien_ban_adapter=N'ctsv-hbtt-minutes-v1' AND ma_lenh_noi_bo IS NOT NULL;
CREATE UNIQUE INDEX uq_hbtt_minutes_command ON dbo.lan_goi_dich_vu_ky(nguoi_thao_tac_noi_bo_id,ma_lenh_noi_bo) WHERE phien_ban_adapter=N'ctsv-hbtt-minutes-v1' AND ma_lenh_noi_bo IS NOT NULL;
GO
CREATE TRIGGER dbo.tr_hbtt_awards_signing_step ON dbo.buoc_ky AFTER INSERT,UPDATE,DELETE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM deleted d JOIN dbo.yeu_cau_ky q ON q.id=d.yeu_cau_ky_id LEFT JOIN inserted i ON i.id=d.id
 WHERE q.phien_ban_adapter=N'ctsv-hbtt-awards-v1' AND (i.id IS NULL OR d.trang_thai='completed' OR EXISTS(
 SELECT i.yeu_cau_ky_id,i.thu_tu_ky,i.vai_tro_nguoi_ky,i.email_nguoi_ky EXCEPT SELECT d.yeu_cau_ky_id,d.thu_tu_ky,d.vai_tro_nguoi_ky,d.email_nguoi_ky)))
 THROW 52129,'HB_SIGNING_STEP_IMMUTABLE',1;
 IF EXISTS(SELECT 1 FROM inserted i JOIN dbo.yeu_cau_ky q ON q.id=i.yeu_cau_ky_id WHERE q.phien_ban_adapter=N'ctsv-hbtt-awards-v1' AND
 (i.trang_thai NOT IN('waiting','queued','upload_intent','uploaded','sign_intent','receipt','completed','unknown') OR NOT(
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
CREATE TRIGGER dbo.tr_hbtt_awards_signing_command ON dbo.lan_goi_dich_vu_ky AFTER INSERT,UPDATE,DELETE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM deleted d LEFT JOIN inserted i ON i.id=d.id WHERE d.phien_ban_adapter=N'ctsv-hbtt-awards-v1' AND
 (i.id IS NULL OR d.giai_doan_xu_ly='completed' OR EXISTS(
 SELECT i.yeu_cau_ky_id,i.buoc_ky_id,i.ma_lenh_noi_bo,i.nguoi_thao_tac_noi_bo_id,i.vai_tro_noi_bo_id,i.sha256_yeu_cau,i.ma_lien_ket_yeu_cau,CONVERT(varbinary(max),i.vung_ky_goc_json),i.tep_dau_vao_id,i.sha256_dau_vao_du_kien,i.nha_phat_hanh_auth,i.chu_the_auth,i.phien_ban_auth,i.phien_ban_adapter
 EXCEPT SELECT d.yeu_cau_ky_id,d.buoc_ky_id,d.ma_lenh_noi_bo,d.nguoi_thao_tac_noi_bo_id,d.vai_tro_noi_bo_id,d.sha256_yeu_cau,d.ma_lien_ket_yeu_cau,CONVERT(varbinary(max),d.vung_ky_goc_json),d.tep_dau_vao_id,d.sha256_dau_vao_du_kien,d.nha_phat_hanh_auth,d.chu_the_auth,d.phien_ban_auth,d.phien_ban_adapter)))
 THROW 52129,'HB_SIGNING_COMMAND_IMMUTABLE',1;
 IF EXISTS(SELECT 1 FROM inserted i LEFT JOIN dbo.buoc_ky b ON b.id=i.buoc_ky_id AND b.yeu_cau_ky_id=i.yeu_cau_ky_id
 LEFT JOIN dbo.yeu_cau_ky q ON q.id=b.yeu_cau_ky_id WHERE i.phien_ban_adapter=N'ctsv-hbtt-awards-v1' AND
 (q.id IS NULL OR q.phien_ban_adapter<>i.phien_ban_adapter OR i.ma_lenh_noi_bo IS NULL OR i.nguoi_thao_tac_noi_bo_id IS NULL OR i.vai_tro_noi_bo_id IS NULL
 OR i.nha_phat_hanh_auth IS NULL OR i.chu_the_auth IS NULL OR i.phien_ban_auth IS NULL OR i.sha256_yeu_cau IS NULL OR i.ma_lien_ket_yeu_cau IS NULL OR i.vung_ky_goc_json IS NULL OR i.tep_dau_vao_id IS NULL OR i.sha256_dau_vao_du_kien IS NULL))
 THROW 52129,'HB_SIGNING_COMMAND_BINDING_REQUIRED',1;
 IF EXISTS(SELECT 1 FROM inserted i WHERE i.phien_ban_adapter=N'ctsv-hbtt-awards-v1' AND i.giai_doan_xu_ly='completed' AND
 NOT EXISTS(SELECT 1 FROM dbo.bien_nhan_ky n JOIN dbo.tep_ket_qua_ky o ON o.bien_nhan_ky_id=n.id
 WHERE n.lan_goi_id=i.id AND n.yeu_cau_ky_id=i.yeu_cau_ky_id AND n.buoc_ky_id=i.buoc_ky_id
 AND o.tep_dinh_kem_id=i.tep_dau_ra_id AND o.trang_thai_toan_ven='verified'))
 THROW 52129,'HB_SIGNING_COMPLETED_RESULT_REQUIRED',1;
END;
GO
CREATE TRIGGER dbo.tr_hbtt_awards_signing_receipt ON dbo.bien_nhan_ky AFTER INSERT,UPDATE,DELETE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM deleted d JOIN dbo.yeu_cau_ky q ON q.id=d.yeu_cau_ky_id WHERE q.phien_ban_adapter=N'ctsv-hbtt-awards-v1')
 THROW 52129,'HB_SIGNING_RECEIPT_IMMUTABLE',1;
 IF EXISTS(SELECT 1 FROM inserted i JOIN dbo.yeu_cau_ky q ON q.id=i.yeu_cau_ky_id
 LEFT JOIN dbo.lan_goi_dich_vu_ky a ON a.id=i.lan_goi_id AND a.yeu_cau_ky_id=q.id AND a.buoc_ky_id=i.buoc_ky_id
 LEFT JOIN dbo.buoc_ky b ON b.id=i.buoc_ky_id AND b.yeu_cau_ky_id=q.id
 WHERE q.phien_ban_adapter=N'ctsv-hbtt-awards-v1' AND
 (a.id IS NULL OR b.id IS NULL OR i.du_lieu_bien_nhan_json IS NULL OR i.thoi_diem_ky IS NULL OR i.trang_thai_chu_ky_phia_ca<>'valid'
 OR EXISTS(SELECT i.he_thong_cung_cap_id,i.van_ban_ben_ngoai_id,i.chung_thu_id,i.nguoi_thao_tac_phia_ca_id,i.so_seri_chung_thu,i.ten_nguoi_ky,i.email_nguoi_ky,i.sha256_van_ban
 EXCEPT SELECT q.he_thong_cung_cap_id,a.van_ban_ca_luc_goi_id,b.chung_thu_id,b.nguoi_dung_ca_id,b.so_seri_chung_thu,b.ten_nguoi_ky,b.email_nguoi_ky,a.sha256_dau_vao_du_kien)))
 THROW 52129,'HB_SIGNING_RECEIPT_BINDING_REQUIRED',1;
END;
GO
CREATE UNIQUE INDEX uq_hbtt_awards_version ON dbo.yeu_cau_ky(phien_ban_van_ban_id) WHERE phien_ban_adapter=N'ctsv-hbtt-awards-v1';
CREATE UNIQUE INDEX uq_hbtt_awards_prepare ON dbo.yeu_cau_ky(nguoi_yeu_cau_id,ma_lenh_noi_bo) WHERE phien_ban_adapter=N'ctsv-hbtt-awards-v1' AND ma_lenh_noi_bo IS NOT NULL;
CREATE UNIQUE INDEX uq_hbtt_awards_command ON dbo.lan_goi_dich_vu_ky(nguoi_thao_tac_noi_bo_id,ma_lenh_noi_bo) WHERE phien_ban_adapter=N'ctsv-hbtt-awards-v1' AND ma_lenh_noi_bo IS NOT NULL;
GO
CREATE TRIGGER dbo.tr_hbtt_signing_request ON dbo.yeu_cau_ky AFTER INSERT,UPDATE,DELETE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM deleted d LEFT JOIN inserted i ON i.id=d.id WHERE d.phien_ban_adapter IN(N'ctsv-hbtt-minutes-v1',N'ctsv-hbtt-awards-v1') AND(i.id IS NULL OR EXISTS(
 SELECT i.phien_ban_van_ban_id,i.phien_ban_adapter,i.danh_muc_ca_id,i.che_do_thuc_hien,i.nguoi_yeu_cau_id,i.ma_lenh_noi_bo,i.he_thong_cung_cap_id,i.thoi_diem_tao
 EXCEPT SELECT d.phien_ban_van_ban_id,d.phien_ban_adapter,d.danh_muc_ca_id,d.che_do_thuc_hien,d.nguoi_yeu_cau_id,d.ma_lenh_noi_bo,d.he_thong_cung_cap_id,d.thoi_diem_tao))) THROW 52138,'HBTT_SIGNING_REQUEST_IMMUTABLE',1;
 IF EXISTS(SELECT 1 FROM inserted i WHERE i.phien_ban_adapter IN(N'ctsv-hbtt-minutes-v1',N'ctsv-hbtt-awards-v1') AND i.trang_thai='completed' AND(SELECT COUNT(*) FROM dbo.buoc_ky b WHERE b.yeu_cau_ky_id=i.id AND b.trang_thai='completed')<>2) THROW 52138,'HBTT_SIGNING_PAIR_REQUIRED',1;
 IF EXISTS(SELECT 1 FROM inserted i WHERE i.phien_ban_adapter IN(N'ctsv-hbtt-minutes-v1',N'ctsv-hbtt-awards-v1') AND(ISNULL(i.che_do_thuc_hien,N'')<>'TEST' OR i.ma_lenh_noi_bo IS NULL OR NOT EXISTS(
 SELECT 1 FROM dbo.phien_ban_van_ban p JOIN dbo.hb_tai_lieu_nghiep_vu h ON h.van_ban_id=p.van_ban_id JOIN dbo.hb_phien_ket_qua_hoi_dong c ON c.id=h.phien_ket_qua_id JOIN dbo.van_ban v ON v.id=p.van_ban_id
 WHERE p.id=i.phien_ban_van_ban_id AND h.thong_bao_tt_id=c.thong_bao_tt_id AND c.tt_xac_nhan_luc IS NOT NULL AND c.nguoi_nhap_id=i.nguoi_yeu_cau_id AND p.thoi_diem_chot IS NOT NULL AND h.trang_thai=N'locked' AND v.ma_phan_he=N'HOC_BONG'
 AND h.loai_tai_lieu=CASE i.phien_ban_adapter WHEN N'ctsv-hbtt-minutes-v1' THEN N'BIEN_BAN_HOI_DONG' ELSE N'DANH_SACH_KET_QUA' END))) THROW 52138,'HBTT_SIGNING_SOURCE_INVALID',1;
END;
GO
DECLARE @catalog bigint,@lock int;
SELECT @catalog=catalog_version FROM dbo.authz_catalog_meta WHERE id=1;
EXEC @lock=sys.sp_getapplock @Resource=N'ctsv:authz:admin-ctsv-guard',@LockMode='Exclusive',@LockOwner='Transaction',@LockTimeout=5000;
IF @catalog IS NULL OR @lock<0 THROW 52138,'HBTT_CATALOG_UNAVAILABLE',1;
SELECT @catalog=catalog_version FROM dbo.authz_catalog_meta WITH(UPDLOCK,HOLDLOCK) WHERE id=1;
IF EXISTS(SELECT 1 FROM dbo.quyen WHERE ma IN(N'hocbong.taitro.decision.manage',N'hocbong.taitro.signing.sign') AND(ma_phan_he<>N'HOC_BONG' OR chi_doc<>0 OR la_quyen_bao_ve<>0)) THROW 52138,'HBTT_CATALOG_CONFLICT',1;
INSERT dbo.quyen(ma,ma_phan_he,chi_doc,la_quyen_bao_ve,dang_hoat_dong) SELECT m,N'HOC_BONG',0,0,1 FROM(VALUES(N'hocbong.taitro.decision.manage'),(N'hocbong.taitro.signing.sign'))v(m) WHERE NOT EXISTS(SELECT 1 FROM dbo.quyen q WHERE q.ma=v.m);
INSERT dbo.vai_tro_tran_quyen(vai_tro_id,quyen_id,ma_phan_he_ap_dung,pham_vi_yeu_cau,la_bat_buoc)
 SELECT r.id,q.id,N'HOC_BONG',N'TOAN_TRUONG',0 FROM dbo.vai_tro r CROSS JOIN dbo.quyen q WHERE
 ((r.ma=N'cv_ctsv' AND q.ma=N'hocbong.taitro.decision.manage') OR(r.ma IN(N'cv_ctsv',N'pho_truong_phong',N'pho_hieu_truong') AND q.ma=N'hocbong.taitro.signing.sign')) AND NOT EXISTS(SELECT 1 FROM dbo.vai_tro_tran_quyen x WHERE x.vai_tro_id=r.id AND x.quyen_id=q.id AND x.ma_phan_he_ap_dung=N'HOC_BONG');
INSERT dbo.vai_tro_quyen(vai_tro_id,quyen_id,ma_phan_he_ap_dung,pham_vi_yeu_cau)
 SELECT r.id,q.id,N'HOC_BONG',N'TOAN_TRUONG' FROM dbo.vai_tro r CROSS JOIN dbo.quyen q WHERE
 ((r.ma=N'cv_ctsv' AND q.ma=N'hocbong.taitro.decision.manage') OR(r.ma IN(N'cv_ctsv',N'pho_truong_phong',N'pho_hieu_truong') AND q.ma=N'hocbong.taitro.signing.sign')) AND NOT EXISTS(SELECT 1 FROM dbo.vai_tro_quyen x WHERE x.vai_tro_id=r.id AND x.quyen_id=q.id AND x.ma_phan_he_ap_dung=N'HOC_BONG');
UPDATE dbo.authz_catalog_meta SET catalog_version=catalog_version+1,updated_at=SYSUTCDATETIME() WHERE id=1;

GO
CREATE TRIGGER dbo.tr_hbtt_review_source_isolation ON dbo.hb_kiem_tra_ket_qua AFTER INSERT,UPDATE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM inserted i JOIN dbo.hb_phien_ket_qua_hoi_dong h ON h.id=i.phien_id JOIN dbo.hb_tai_lieu_nghiep_vu d ON d.id=i.tai_lieu_id WHERE h.thong_bao_tt_id IS NOT NULL OR d.thong_bao_tt_id IS NOT NULL) THROW 52138,'KKHT_REVIEW_REQUIRES_KKHT_SOURCE',1;
END;
GO
CREATE TRIGGER dbo.tr_hbtt_council_receipt ON dbo.hb_nhat_ky AFTER INSERT,UPDATE,DELETE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM deleted WHERE loai_doi_tuong=N'hbtt_council_command' OR hanh_dong IN(N'tt-minutes-signing.upload-intent',N'tt-awards-signing.upload-intent')) THROW 52138,'HBTT_COUNCIL_RECEIPT_IMMUTABLE',1;
 IF EXISTS(SELECT 1 FROM inserted i JOIN dbo.hb_phien_ket_qua_hoi_dong h ON h.id=i.doi_tuong_id WHERE i.hanh_dong=N'council.noop' AND i.loai_doi_tuong=N'hb_phien_ket_qua_hoi_dong' AND h.thong_bao_tt_id IS NOT NULL) THROW 52138,'KKHT_RECEIPT_REQUIRES_KKHT_SOURCE',1;
END;
GO

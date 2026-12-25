-- T11.5/6: actual student applications/submissions/file links. No review/supplement tables.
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
EXEC @lock=sys.sp_getapplock @Resource=N'ctsv:authz:admin-ctsv-guard',@LockMode='Exclusive',@LockOwner='Transaction',@LockTimeout=5000;
IF @lock<0 THROW 52134,'HBTT_CATALOG_UNAVAILABLE',1;
SELECT @catalog=catalog_version FROM dbo.authz_catalog_meta WITH(UPDLOCK,HOLDLOCK) WHERE id=1;
IF @catalog IS NULL THROW 52134,'HBTT_CATALOG_UNAVAILABLE',1;
IF EXISTS(SELECT 1 FROM dbo.quyen WHERE ma=N'hocbong.taitro.self.interact' AND (ma_phan_he<>N'HOC_BONG' OR chi_doc<>0 OR la_quyen_bao_ve<>0)) THROW 52134,'HBTT_CATALOG_CONFLICT',1;
INSERT dbo.quyen(ma,ma_phan_he,chi_doc,la_quyen_bao_ve,dang_hoat_dong)
 SELECT N'hocbong.taitro.self.interact',N'HOC_BONG',0,0,1 WHERE NOT EXISTS(SELECT 1 FROM dbo.quyen WHERE ma=N'hocbong.taitro.self.interact');
INSERT dbo.vai_tro_tran_quyen(vai_tro_id,quyen_id,ma_phan_he_ap_dung,pham_vi_yeu_cau,la_bat_buoc)
 SELECT r.id,q.id,N'HOC_BONG',N'CA_NHAN',0 FROM dbo.vai_tro r CROSS JOIN dbo.quyen q WHERE r.ma=N'sinh_vien' AND q.ma=N'hocbong.taitro.self.interact'
 AND NOT EXISTS(SELECT 1 FROM dbo.vai_tro_tran_quyen c WHERE c.vai_tro_id=r.id AND c.quyen_id=q.id AND c.ma_phan_he_ap_dung=N'HOC_BONG');
INSERT dbo.vai_tro_quyen(vai_tro_id,quyen_id,ma_phan_he_ap_dung,pham_vi_yeu_cau)
 SELECT r.id,q.id,N'HOC_BONG',N'CA_NHAN' FROM dbo.vai_tro r CROSS JOIN dbo.quyen q WHERE r.ma=N'sinh_vien' AND q.ma=N'hocbong.taitro.self.interact'
 AND NOT EXISTS(SELECT 1 FROM dbo.vai_tro_quyen c WHERE c.vai_tro_id=r.id AND c.quyen_id=q.id AND c.ma_phan_he_ap_dung=N'HOC_BONG');
UPDATE dbo.authz_catalog_meta SET catalog_version=catalog_version+1,updated_at=SYSUTCDATETIME() WHERE id=1;
ALTER TABLE dbo.hbtt_thong_bao ADD thoi_diem_khoa_rut datetimeoffset(7) NULL,nguoi_khoa_rut bigint NULL;
ALTER TABLE dbo.hbtt_thong_bao ADD CONSTRAINT fk_hbtt_withdraw_locker FOREIGN KEY(nguoi_khoa_rut) REFERENCES dbo.nguoi_dung(id),
 CONSTRAINT ck_hbtt_withdraw_lock CHECK((thoi_diem_khoa_rut IS NULL AND nguoi_khoa_rut IS NULL) OR (thoi_diem_khoa_rut IS NOT NULL AND nguoi_khoa_rut IS NOT NULL));
GO
CREATE TABLE dbo.hbtt_ho_so(
 id bigint IDENTITY(1,1) NOT NULL CONSTRAINT pk_hbtt_application PRIMARY KEY,
 thong_bao_tt_id bigint NOT NULL,sinh_vien_id bigint NOT NULL,nguoi_nop_id bigint NOT NULL,form_id bigint NOT NULL,
 ma_sv nvarchar(64) NOT NULL,ten_hb nvarchar(200) NOT NULL,trang_thai varchar(16) NOT NULL,
 nop_luc datetimeoffset(7) NOT NULL,rut_luc datetimeoffset(7) NULL,ly_do_rut nvarchar(2000) NULL,rowversion rowversion NOT NULL,
 CONSTRAINT fk_hbtt_application_notice FOREIGN KEY(thong_bao_tt_id) REFERENCES dbo.hbtt_thong_bao(id),
 CONSTRAINT fk_hbtt_application_student FOREIGN KEY(sinh_vien_id) REFERENCES dbo.sinh_vien(id),
 CONSTRAINT fk_hbtt_application_actor FOREIGN KEY(nguoi_nop_id) REFERENCES dbo.nguoi_dung(id),
 CONSTRAINT fk_hbtt_application_form FOREIGN KEY(form_id) REFERENCES dbo.hb_form_phien_ban(id),
 CONSTRAINT uq_hbtt_application_student UNIQUE(thong_bao_tt_id,sinh_vien_id),
 CONSTRAINT uq_hbtt_application_code UNIQUE(thong_bao_tt_id,ma_sv),
 CONSTRAINT ck_hbtt_application_state CHECK((trang_thai='DA_NOP' AND rut_luc IS NULL AND ly_do_rut IS NULL) OR (trang_thai='DA_RUT' AND rut_luc IS NOT NULL AND rut_luc>=nop_luc AND LEN(LTRIM(RTRIM(ly_do_rut)))>0 AND ly_do_rut IS NOT NULL))
);
CREATE INDEX ix_hbtt_application_own ON dbo.hbtt_ho_so(sinh_vien_id,id DESC);
CREATE TABLE dbo.hbtt_lan_nop_ho_so(
 id bigint IDENTITY(1,1) NOT NULL CONSTRAINT pk_hbtt_submission PRIMARY KEY,
 ho_so_tt_id bigint NOT NULL,lan_nop int NOT NULL,form_id bigint NOT NULL,
 cau_tra_loi_json nvarchar(max) NOT NULL,anh_chup_lop_khoa nvarchar(max) NOT NULL,can_cu_json nvarchar(max) NOT NULL,nop_luc datetimeoffset(7) NOT NULL,
 CONSTRAINT fk_hbtt_submission_application FOREIGN KEY(ho_so_tt_id) REFERENCES dbo.hbtt_ho_so(id),
 CONSTRAINT fk_hbtt_submission_form FOREIGN KEY(form_id) REFERENCES dbo.hb_form_phien_ban(id),
 CONSTRAINT uq_hbtt_submission_number UNIQUE(ho_so_tt_id,lan_nop),
 CONSTRAINT ck_hbtt_submission_json CHECK(ISJSON(cau_tra_loi_json)=1 AND ISJSON(anh_chup_lop_khoa)=1 AND ISJSON(can_cu_json)=1 AND lan_nop=1)
);
CREATE TABLE dbo.hbtt_tep_ho_so(
 id bigint IDENTITY(1,1) NOT NULL CONSTRAINT pk_hbtt_attachment PRIMARY KEY,
 lan_nop_id bigint NOT NULL,ma_truong_form varchar(64) COLLATE Latin1_General_100_BIN2 NOT NULL,tep_id bigint NOT NULL,
 CONSTRAINT fk_hbtt_attachment_submission FOREIGN KEY(lan_nop_id) REFERENCES dbo.hbtt_lan_nop_ho_so(id),
 CONSTRAINT fk_hbtt_attachment_file FOREIGN KEY(tep_id) REFERENCES dbo.tep_dinh_kem(id),
 CONSTRAINT uq_hbtt_attachment_file UNIQUE(tep_id),
 CONSTRAINT ck_hbtt_attachment_field CHECK(ma_truong_form LIKE '[a-z]%' AND ma_truong_form NOT LIKE '%[^a-z0-9_]%')
);
CREATE INDEX ix_hbtt_attachment_submission ON dbo.hbtt_tep_ho_so(lan_nop_id,id);
CREATE UNIQUE INDEX uq_hbtt_application_command ON dbo.hb_nhat_ky(nguoi_dung_id,correlation_id) WHERE loai_doi_tuong=N'hbtt_application_command';
GO
CREATE TRIGGER dbo.tr_hbtt_withdraw_lock ON dbo.hbtt_thong_bao AFTER UPDATE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM deleted d JOIN inserted i ON i.id=d.id WHERE d.thoi_diem_khoa_rut IS NOT NULL AND EXISTS(
  SELECT i.thoi_diem_khoa_rut,i.nguoi_khoa_rut EXCEPT SELECT d.thoi_diem_khoa_rut,d.nguoi_khoa_rut)) THROW 52134,'HBTT_WITHDRAWAL_LOCK_IMMUTABLE',1;
END;
GO
CREATE TRIGGER dbo.tr_hbtt_application_guard ON dbo.hbtt_ho_so AFTER INSERT,UPDATE,DELETE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM deleted d LEFT JOIN inserted i ON i.id=d.id WHERE i.id IS NULL OR d.trang_thai='DA_RUT'
  OR i.trang_thai<>'DA_RUT' OR EXISTS(SELECT i.thong_bao_tt_id,i.sinh_vien_id,i.nguoi_nop_id,i.form_id,HASHBYTES('SHA2_256',i.ma_sv),HASHBYTES('SHA2_256',i.ten_hb),i.nop_luc
    EXCEPT SELECT d.thong_bao_tt_id,d.sinh_vien_id,d.nguoi_nop_id,d.form_id,HASHBYTES('SHA2_256',d.ma_sv),HASHBYTES('SHA2_256',d.ten_hb),d.nop_luc)) THROW 52134,'HBTT_APPLICATION_IMMUTABLE',1;
 IF EXISTS(SELECT 1 FROM inserted i LEFT JOIN deleted d ON d.id=i.id JOIN dbo.hbtt_thong_bao n WITH(HOLDLOCK) ON n.id=i.thong_bao_tt_id
  WHERE (d.id IS NULL AND (i.trang_thai<>'DA_NOP' OR n.form_id<>i.form_id OR n.bat_dau_su_dung_luc IS NULL OR n.trang_thai<>'DANG_HIEN' OR i.nop_luc<n.mo_nhan_luc OR i.nop_luc>=n.han_nop_luc))
    OR n.thoi_diem_khoa_rut IS NOT NULL) THROW 52134,'HBTT_WITHDRAWAL_LOCKED_OR_NOT_ACCEPTING',1;
END;
GO
CREATE TRIGGER dbo.tr_hbtt_submission_guard ON dbo.hbtt_lan_nop_ho_so AFTER INSERT,UPDATE,DELETE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM deleted) THROW 52134,'HBTT_SUBMISSION_IMMUTABLE',1;
 IF EXISTS(SELECT 1 FROM inserted i JOIN dbo.hbtt_ho_so a ON a.id=i.ho_so_tt_id WHERE i.form_id<>a.form_id OR i.nop_luc<>a.nop_luc OR a.trang_thai<>'DA_NOP') THROW 52134,'HBTT_SUBMISSION_MISMATCH',1;
END;
GO
CREATE TRIGGER dbo.tr_hbtt_attachment_guard ON dbo.hbtt_tep_ho_so AFTER INSERT,UPDATE,DELETE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM deleted) THROW 52134,'HBTT_ATTACHMENT_IMMUTABLE',1;
 IF EXISTS(SELECT 1 FROM inserted i JOIN dbo.hbtt_lan_nop_ho_so s ON s.id=i.lan_nop_id JOIN dbo.hbtt_ho_so a ON a.id=s.ho_so_tt_id
  JOIN dbo.hb_form_phien_ban f ON f.id=s.form_id JOIN dbo.tep_dinh_kem t ON t.id=i.tep_id
  WHERE a.trang_thai<>'DA_NOP' OR t.pham_vi_hien_thi<>N'module:hoc_bong' OR t.pham_vi_hien_thi IS NULL OR t.nguoi_so_huu_id<>a.nguoi_nop_id OR t.nguoi_so_huu_id IS NULL
   OR t.trang_thai_luu_tru<>'available' OR NOT EXISTS(SELECT 1 FROM dbo.luot_tai_tep l WHERE l.tep_id=t.id AND l.nguoi_dung_id=a.nguoi_nop_id AND l.loai_tep=N'evidence' AND l.trang_thai=N'committed')
   OR NOT EXISTS(SELECT 1 FROM OPENJSON(f.dinh_nghia_truong_json,'$.fields') WITH(code varchar(64) '$.code',type varchar(32) '$.type') d WHERE d.code COLLATE Latin1_General_100_BIN2=i.ma_truong_form AND d.type='FILE')
   OR NOT EXISTS(SELECT 1 FROM OPENJSON(s.cau_tra_loi_json,'$.'+i.ma_truong_form) v WHERE v.type=1 AND v.value=CONVERT(nvarchar(32),i.tep_id))) THROW 52134,'HBTT_ATTACHMENT_MISMATCH',1;
END;
GO
CREATE TRIGGER dbo.tr_hbtt_application_receipt ON dbo.hb_nhat_ky AFTER UPDATE,DELETE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM deleted WHERE loai_doi_tuong=N'hbtt_application_command') THROW 52134,'HBTT_APPLICATION_RECEIPT_IMMUTABLE',1;
END;
GO
CREATE TRIGGER dbo.tr_hbtt_bound_evidence ON dbo.tep_dinh_kem AFTER UPDATE,DELETE AS
BEGIN
 SET NOCOUNT ON;
 -- Once linked, neither scope/state/deletion nor byte identity may be rewritten.
 IF EXISTS(SELECT 1 FROM deleted d JOIN dbo.hbtt_tep_ho_so f ON f.tep_id=d.id) THROW 52134,'HBTT_BOUND_EVIDENCE_IMMUTABLE',1;
END;

-- T11.7/8: append-only supplementary submissions. Existing V1..V134 remain unchanged.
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
IF @lock<0 THROW 52135,'HBTT_CATALOG_UNAVAILABLE',1;
SELECT @catalog=catalog_version FROM dbo.authz_catalog_meta WITH(UPDLOCK,HOLDLOCK) WHERE id=1;
IF @catalog IS NULL THROW 52135,'HBTT_CATALOG_UNAVAILABLE',1;
IF EXISTS(SELECT 1 FROM dbo.quyen WHERE ma=N'hocbong.taitro.record.manage' AND (ma_phan_he<>N'HOC_BONG' OR chi_doc<>0 OR la_quyen_bao_ve<>0)) THROW 52135,'HBTT_CATALOG_CONFLICT',1;
INSERT dbo.quyen(ma,ma_phan_he,chi_doc,la_quyen_bao_ve,dang_hoat_dong)
 SELECT N'hocbong.taitro.record.manage',N'HOC_BONG',0,0,1 WHERE NOT EXISTS(SELECT 1 FROM dbo.quyen WHERE ma=N'hocbong.taitro.record.manage');
INSERT dbo.vai_tro_tran_quyen(vai_tro_id,quyen_id,ma_phan_he_ap_dung,pham_vi_yeu_cau,la_bat_buoc)
 SELECT r.id,q.id,N'HOC_BONG',N'TOAN_TRUONG',0 FROM dbo.vai_tro r CROSS JOIN dbo.quyen q WHERE r.ma=N'cv_ctsv' AND q.ma=N'hocbong.taitro.record.manage'
 AND NOT EXISTS(SELECT 1 FROM dbo.vai_tro_tran_quyen c WHERE c.vai_tro_id=r.id AND c.quyen_id=q.id AND c.ma_phan_he_ap_dung=N'HOC_BONG');
INSERT dbo.vai_tro_quyen(vai_tro_id,quyen_id,ma_phan_he_ap_dung,pham_vi_yeu_cau)
 SELECT r.id,q.id,N'HOC_BONG',N'TOAN_TRUONG' FROM dbo.vai_tro r CROSS JOIN dbo.quyen q WHERE r.ma=N'cv_ctsv' AND q.ma=N'hocbong.taitro.record.manage'
 AND NOT EXISTS(SELECT 1 FROM dbo.vai_tro_quyen c WHERE c.vai_tro_id=r.id AND c.quyen_id=q.id AND c.ma_phan_he_ap_dung=N'HOC_BONG');
UPDATE dbo.authz_catalog_meta SET catalog_version=catalog_version+1,updated_at=SYSUTCDATETIME() WHERE id=1;
ALTER TABLE dbo.hbtt_ho_so ADD phien_bo_sung int NOT NULL CONSTRAINT df_hbtt_supplement_revision DEFAULT(0) WITH VALUES;
GO
ALTER TABLE dbo.hbtt_ho_so ADD CONSTRAINT ck_hbtt_supplement_revision CHECK(phien_bo_sung>=0);
CREATE TABLE dbo.hbtt_yeu_cau_bo_sung(
 id bigint IDENTITY(1,1) NOT NULL CONSTRAINT pk_hbtt_supplement_request PRIMARY KEY,
 ho_so_tt_id bigint NOT NULL,lan_nop_can_cu_id bigint NOT NULL,noi_dung nvarchar(2000) NOT NULL,
 han_bo_sung datetimeoffset(7) NOT NULL,nguoi_yeu_cau_id bigint NOT NULL,tao_luc datetimeoffset(7) NOT NULL,
 trang_thai varchar(16) NOT NULL,tra_loi_luc datetimeoffset(7) NULL,
 CONSTRAINT fk_hbtt_supplement_application FOREIGN KEY(ho_so_tt_id) REFERENCES dbo.hbtt_ho_so(id),
 CONSTRAINT fk_hbtt_supplement_base FOREIGN KEY(lan_nop_can_cu_id) REFERENCES dbo.hbtt_lan_nop_ho_so(id),
 CONSTRAINT fk_hbtt_supplement_requester FOREIGN KEY(nguoi_yeu_cau_id) REFERENCES dbo.nguoi_dung(id),
 CONSTRAINT ck_hbtt_supplement_content CHECK(LEN(LTRIM(RTRIM(noi_dung)))>0 AND han_bo_sung>tao_luc),
 CONSTRAINT ck_hbtt_supplement_state CHECK((trang_thai IN('CHO_BO_SUNG','HET_HAN') AND tra_loi_luc IS NULL) OR (trang_thai='DA_BO_SUNG' AND tra_loi_luc IS NOT NULL AND tra_loi_luc>=tao_luc AND tra_loi_luc<han_bo_sung))
);
CREATE UNIQUE INDEX uq_hbtt_supplement_pending ON dbo.hbtt_yeu_cau_bo_sung(ho_so_tt_id) WHERE trang_thai='CHO_BO_SUNG';
CREATE INDEX ix_hbtt_supplement_application ON dbo.hbtt_yeu_cau_bo_sung(ho_so_tt_id,id DESC);
ALTER TABLE dbo.hbtt_lan_nop_ho_so ADD yeu_cau_bo_sung_id bigint NULL;
GO
ALTER TABLE dbo.hbtt_lan_nop_ho_so ADD CONSTRAINT fk_hbtt_submission_request FOREIGN KEY(yeu_cau_bo_sung_id) REFERENCES dbo.hbtt_yeu_cau_bo_sung(id);
ALTER TABLE dbo.hbtt_lan_nop_ho_so DROP CONSTRAINT ck_hbtt_submission_json;
ALTER TABLE dbo.hbtt_lan_nop_ho_so ADD CONSTRAINT ck_hbtt_submission_json CHECK(ISJSON(cau_tra_loi_json)=1 AND ISJSON(anh_chup_lop_khoa)=1 AND ISJSON(can_cu_json)=1 AND ((lan_nop=1 AND yeu_cau_bo_sung_id IS NULL) OR (lan_nop>1 AND yeu_cau_bo_sung_id IS NOT NULL)));
CREATE UNIQUE INDEX uq_hbtt_submission_request ON dbo.hbtt_lan_nop_ho_so(yeu_cau_bo_sung_id) WHERE yeu_cau_bo_sung_id IS NOT NULL;
ALTER TABLE dbo.hbtt_tep_ho_so DROP CONSTRAINT uq_hbtt_attachment_file;
ALTER TABLE dbo.hbtt_tep_ho_so ADD CONSTRAINT uq_hbtt_attachment_snapshot_file UNIQUE(lan_nop_id,tep_id);
CREATE INDEX ix_hbtt_attachment_file ON dbo.hbtt_tep_ho_so(tep_id,lan_nop_id);
CREATE UNIQUE INDEX uq_hbtt_supplement_command ON dbo.hb_nhat_ky(nguoi_dung_id,correlation_id) WHERE loai_doi_tuong=N'hbtt_supplement_command';
GO
CREATE OR ALTER TRIGGER dbo.tr_hbtt_application_guard ON dbo.hbtt_ho_so AFTER INSERT,UPDATE,DELETE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM deleted d LEFT JOIN inserted i ON i.id=d.id WHERE i.id IS NULL OR d.trang_thai='DA_RUT'
  OR EXISTS(SELECT i.thong_bao_tt_id,i.sinh_vien_id,i.nguoi_nop_id,i.form_id,HASHBYTES('SHA2_256',i.ma_sv),HASHBYTES('SHA2_256',i.ten_hb),i.nop_luc
    EXCEPT SELECT d.thong_bao_tt_id,d.sinh_vien_id,d.nguoi_nop_id,d.form_id,HASHBYTES('SHA2_256',d.ma_sv),HASHBYTES('SHA2_256',d.ten_hb),d.nop_luc)
  OR NOT((i.trang_thai='DA_RUT' AND i.phien_bo_sung=d.phien_bo_sung) OR (i.trang_thai='DA_NOP' AND i.phien_bo_sung=CONVERT(bigint,d.phien_bo_sung)+1))) THROW 52135,'HBTT_APPLICATION_IMMUTABLE',1;
 IF EXISTS(SELECT 1 FROM inserted i LEFT JOIN deleted d ON d.id=i.id JOIN dbo.hbtt_thong_bao n WITH(HOLDLOCK) ON n.id=i.thong_bao_tt_id
  WHERE (d.id IS NULL AND (i.phien_bo_sung<>0 OR i.trang_thai<>'DA_NOP' OR n.form_id<>i.form_id OR n.bat_dau_su_dung_luc IS NULL OR n.trang_thai<>'DANG_HIEN' OR i.nop_luc<n.mo_nhan_luc OR i.nop_luc>=n.han_nop_luc))
    OR n.thoi_diem_khoa_rut IS NOT NULL) THROW 52135,'HBTT_WITHDRAWAL_LOCKED_OR_NOT_ACCEPTING',1;
END;
GO
CREATE TRIGGER dbo.tr_hbtt_supplement_guard ON dbo.hbtt_yeu_cau_bo_sung AFTER INSERT,UPDATE,DELETE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM deleted d LEFT JOIN inserted i ON i.id=d.id WHERE i.id IS NULL OR d.trang_thai<>'CHO_BO_SUNG'
  OR EXISTS(SELECT i.ho_so_tt_id,i.lan_nop_can_cu_id,HASHBYTES('SHA2_256',i.noi_dung),i.han_bo_sung,i.nguoi_yeu_cau_id,i.tao_luc
     EXCEPT SELECT d.ho_so_tt_id,d.lan_nop_can_cu_id,HASHBYTES('SHA2_256',d.noi_dung),d.han_bo_sung,d.nguoi_yeu_cau_id,d.tao_luc)
  OR i.trang_thai NOT IN('DA_BO_SUNG','HET_HAN') OR (i.trang_thai='HET_HAN' AND SYSUTCDATETIME()<i.han_bo_sung)
  OR (i.trang_thai='DA_BO_SUNG' AND NOT EXISTS(SELECT 1 FROM dbo.hbtt_lan_nop_ho_so s WHERE s.yeu_cau_bo_sung_id=i.id AND s.ho_so_tt_id=i.ho_so_tt_id AND s.nop_luc=i.tra_loi_luc))) THROW 52135,'HBTT_SUPPLEMENT_IMMUTABLE',1;
 IF EXISTS(SELECT 1 FROM inserted i JOIN dbo.hbtt_ho_so a WITH(UPDLOCK,HOLDLOCK) ON a.id=i.ho_so_tt_id
  JOIN dbo.hbtt_thong_bao n WITH(HOLDLOCK) ON n.id=a.thong_bao_tt_id JOIN dbo.hbtt_lan_nop_ho_so s ON s.id=i.lan_nop_can_cu_id LEFT JOIN deleted d ON d.id=i.id
  WHERE a.trang_thai<>'DA_NOP' OR n.thoi_diem_khoa_rut IS NOT NULL OR s.ho_so_tt_id<>a.id
   OR (d.id IS NULL AND (i.trang_thai<>'CHO_BO_SUNG' OR s.lan_nop<>(SELECT MAX(x.lan_nop) FROM dbo.hbtt_lan_nop_ho_so x WHERE x.ho_so_tt_id=a.id)))) THROW 52135,'HBTT_SUPPLEMENT_MISMATCH',1;
END;
GO
CREATE OR ALTER TRIGGER dbo.tr_hbtt_submission_guard ON dbo.hbtt_lan_nop_ho_so AFTER INSERT,UPDATE,DELETE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM deleted) THROW 52135,'HBTT_SUBMISSION_IMMUTABLE',1;
 IF EXISTS(SELECT 1 FROM inserted i JOIN dbo.hbtt_ho_so a WITH(UPDLOCK,HOLDLOCK) ON a.id=i.ho_so_tt_id JOIN dbo.hbtt_thong_bao n WITH(HOLDLOCK) ON n.id=a.thong_bao_tt_id
  LEFT JOIN dbo.hbtt_yeu_cau_bo_sung r ON r.id=i.yeu_cau_bo_sung_id LEFT JOIN dbo.hbtt_lan_nop_ho_so b ON b.id=r.lan_nop_can_cu_id
  WHERE i.form_id<>a.form_id OR a.trang_thai<>'DA_NOP' OR n.thoi_diem_khoa_rut IS NOT NULL
   OR (i.lan_nop=1 AND i.nop_luc<>a.nop_luc)
   OR (i.lan_nop>1 AND (r.id IS NULL OR r.ho_so_tt_id<>a.id OR r.trang_thai<>'CHO_BO_SUNG' OR i.nop_luc<r.tao_luc OR i.nop_luc>=r.han_bo_sung OR i.lan_nop<>b.lan_nop+1
     OR EXISTS(SELECT 1 FROM dbo.hbtt_lan_nop_ho_so x WHERE x.ho_so_tt_id=a.id AND x.lan_nop>=i.lan_nop AND x.id<>i.id)))) THROW 52135,'HBTT_SUBMISSION_MISMATCH',1;
END;
GO
CREATE OR ALTER TRIGGER dbo.tr_hbtt_attachment_guard ON dbo.hbtt_tep_ho_so AFTER INSERT,UPDATE,DELETE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM deleted) THROW 52135,'HBTT_ATTACHMENT_IMMUTABLE',1;
 IF EXISTS(SELECT 1 FROM inserted i JOIN dbo.hbtt_lan_nop_ho_so s ON s.id=i.lan_nop_id JOIN dbo.hbtt_ho_so a ON a.id=s.ho_so_tt_id
  JOIN dbo.hb_form_phien_ban f ON f.id=s.form_id JOIN dbo.tep_dinh_kem t WITH(UPDLOCK,HOLDLOCK) ON t.id=i.tep_id
  WHERE a.trang_thai<>'DA_NOP' OR t.pham_vi_hien_thi<>N'module:hoc_bong' OR t.pham_vi_hien_thi IS NULL OR t.nguoi_so_huu_id<>a.nguoi_nop_id OR t.nguoi_so_huu_id IS NULL
   OR t.trang_thai_luu_tru<>'available' OR NOT EXISTS(SELECT 1 FROM dbo.luot_tai_tep l WHERE l.tep_id=t.id AND l.nguoi_dung_id=a.nguoi_nop_id AND l.loai_tep=N'evidence' AND l.trang_thai=N'committed')
   OR EXISTS(SELECT 1 FROM dbo.hbtt_tep_ho_so x JOIN dbo.hbtt_lan_nop_ho_so xs ON xs.id=x.lan_nop_id WHERE x.tep_id=i.tep_id AND xs.ho_so_tt_id<>s.ho_so_tt_id)
   OR NOT EXISTS(SELECT 1 FROM OPENJSON(f.dinh_nghia_truong_json,'$.fields') WITH(code varchar(64) '$.code',type varchar(32) '$.type') d WHERE d.code COLLATE Latin1_General_100_BIN2=i.ma_truong_form AND d.type='FILE')
   OR NOT EXISTS(SELECT 1 FROM OPENJSON(s.cau_tra_loi_json,'$.'+i.ma_truong_form) v WHERE v.type=1 AND v.value=CONVERT(nvarchar(32),i.tep_id))) THROW 52135,'HBTT_ATTACHMENT_MISMATCH',1;
END;
GO
CREATE TRIGGER dbo.tr_hbtt_supplement_receipt ON dbo.hb_nhat_ky AFTER UPDATE,DELETE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM deleted WHERE loai_doi_tuong=N'hbtt_supplement_command') THROW 52135,'HBTT_SUPPLEMENT_RECEIPT_IMMUTABLE',1;
END;

-- T11.3: sponsor catalogue and notices only. No applications/ledger/signing tables.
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
EXEC @lock=sys.sp_getapplock @Resource=N'ctsv:authz:admin-ctsv-guard',@LockMode=N'Exclusive',@LockOwner=N'Transaction',@LockTimeout=5000;
IF @lock<0 THROW 52133,'HBTT_CATALOG_UNAVAILABLE',1;
SELECT @catalog=catalog_version FROM dbo.authz_catalog_meta WITH(UPDLOCK,HOLDLOCK) WHERE id=1;
IF @catalog IS NULL THROW 52133,'HBTT_CATALOG_UNAVAILABLE',1;
IF EXISTS(SELECT 1 FROM dbo.quyen WHERE ma IN(N'hocbong.taitro.notice.publish',N'hocbong.taitro.self.read')
 AND (ma_phan_he<>N'HOC_BONG' OR la_quyen_bao_ve<>0 OR chi_doc<>CASE WHEN ma=N'hocbong.taitro.self.read' THEN 1 ELSE 0 END))
 THROW 52133,'HBTT_CATALOG_CONFLICT',1;
INSERT dbo.quyen(ma,ma_phan_he,chi_doc,la_quyen_bao_ve,dang_hoat_dong)
 SELECT v.ma,N'HOC_BONG',v.ro,0,1 FROM (VALUES(N'hocbong.taitro.notice.publish',0),(N'hocbong.taitro.self.read',1))v(ma,ro)
 WHERE NOT EXISTS(SELECT 1 FROM dbo.quyen q WHERE q.ma=v.ma);
INSERT dbo.vai_tro_tran_quyen(vai_tro_id,quyen_id,ma_phan_he_ap_dung,pham_vi_yeu_cau,la_bat_buoc)
 SELECT r.id,q.id,N'HOC_BONG',CASE WHEN r.ma=N'sinh_vien' THEN N'CA_NHAN' ELSE N'TOAN_TRUONG' END,0
 FROM dbo.vai_tro r CROSS JOIN dbo.quyen q WHERE ((r.ma=N'cv_ctsv' AND q.ma=N'hocbong.taitro.notice.publish') OR(r.ma=N'sinh_vien' AND q.ma=N'hocbong.taitro.self.read'))
 AND NOT EXISTS(SELECT 1 FROM dbo.vai_tro_tran_quyen c WHERE c.vai_tro_id=r.id AND c.quyen_id=q.id AND c.ma_phan_he_ap_dung=N'HOC_BONG');
INSERT dbo.vai_tro_quyen(vai_tro_id,quyen_id,ma_phan_he_ap_dung,pham_vi_yeu_cau)
 SELECT r.id,q.id,N'HOC_BONG',CASE WHEN r.ma=N'sinh_vien' THEN N'CA_NHAN' ELSE N'TOAN_TRUONG' END
 FROM dbo.vai_tro r CROSS JOIN dbo.quyen q WHERE ((r.ma=N'cv_ctsv' AND q.ma=N'hocbong.taitro.notice.publish') OR(r.ma=N'sinh_vien' AND q.ma=N'hocbong.taitro.self.read'))
 AND NOT EXISTS(SELECT 1 FROM dbo.vai_tro_quyen c WHERE c.vai_tro_id=r.id AND c.quyen_id=q.id AND c.ma_phan_he_ap_dung=N'HOC_BONG');
-- Existing users' selected grants are deliberately unchanged.
UPDATE dbo.authz_catalog_meta SET catalog_version=catalog_version+1,updated_at=SYSUTCDATETIME() WHERE id=1;
GO
CREATE TABLE dbo.hbtt_nha_tai_tro(
 id bigint IDENTITY(1,1) NOT NULL CONSTRAINT pk_hbtt_sponsor PRIMARY KEY,
 ten nvarchar(200) NOT NULL,thong_tin_lien_he nvarchar(2000) NOT NULL,dang_su_dung bit NOT NULL,
 nguoi_tao_id bigint NOT NULL,tao_luc datetimeoffset(7) NOT NULL,sua_luc datetimeoffset(7) NOT NULL,rowversion rowversion NOT NULL,
 CONSTRAINT fk_hbtt_sponsor_creator FOREIGN KEY(nguoi_tao_id) REFERENCES dbo.nguoi_dung(id),
 CONSTRAINT ck_hbtt_sponsor_name CHECK(LEN(LTRIM(RTRIM(ten)))>0),CONSTRAINT ck_hbtt_sponsor_time CHECK(sua_luc>=tao_luc)
);
CREATE TABLE dbo.hbtt_thong_bao(
 id bigint IDENTITY(1,1) NOT NULL CONSTRAINT pk_hbtt_notice PRIMARY KEY,
 nha_tai_tro_id bigint NOT NULL,ten_nha_tai_tro nvarchar(200) NOT NULL,ten_hb nvarchar(200) NOT NULL,
 noi_dung nvarchar(max) NOT NULL,dieu_kien_json nvarchar(max) NOT NULL,nam_hoc varchar(9) NOT NULL,
 gia_tri_hb decimal(19,0) NOT NULL,nguong_loc_trung decimal(19,0) NOT NULL,form_id bigint NOT NULL,
 mo_nhan_luc datetimeoffset(7) NOT NULL,han_nop_luc datetimeoffset(7) NOT NULL,trang_thai varchar(16) NOT NULL,
 dang_luc datetimeoffset(7) NULL,bat_dau_su_dung_luc datetimeoffset(7) NULL,
 nguoi_tao_id bigint NOT NULL,tao_luc datetimeoffset(7) NOT NULL,sua_luc datetimeoffset(7) NOT NULL,rowversion rowversion NOT NULL,
 CONSTRAINT fk_hbtt_notice_sponsor FOREIGN KEY(nha_tai_tro_id) REFERENCES dbo.hbtt_nha_tai_tro(id),
 CONSTRAINT fk_hbtt_notice_form FOREIGN KEY(form_id) REFERENCES dbo.hb_form_phien_ban(id),
 CONSTRAINT fk_hbtt_notice_creator FOREIGN KEY(nguoi_tao_id) REFERENCES dbo.nguoi_dung(id),
 CONSTRAINT ck_hbtt_notice_text CHECK(LEN(LTRIM(RTRIM(ten_hb)))>0 AND LEN(LTRIM(RTRIM(noi_dung)))>0 AND ISJSON(dieu_kien_json)=1),
 CONSTRAINT ck_hbtt_notice_money CHECK(gia_tri_hb>0 AND gia_tri_hb<=999999999999999 AND nguong_loc_trung>=0 AND nguong_loc_trung<=999999999999999),
 CONSTRAINT ck_hbtt_notice_year CHECK(nam_hoc LIKE '20[0-9][0-9]-20[0-9][0-9]' AND TRY_CONVERT(int,RIGHT(nam_hoc,4))=TRY_CONVERT(int,LEFT(nam_hoc,4))+1),
 CONSTRAINT ck_hbtt_notice_time CHECK(mo_nhan_luc<han_nop_luc AND sua_luc>=tao_luc AND (dang_luc IS NULL OR dang_luc>=tao_luc) AND (bat_dau_su_dung_luc IS NULL OR (bat_dau_su_dung_luc>=mo_nhan_luc AND bat_dau_su_dung_luc<han_nop_luc))),
 CONSTRAINT ck_hbtt_notice_state CHECK((trang_thai='NHAP' AND dang_luc IS NULL AND bat_dau_su_dung_luc IS NULL) OR (trang_thai IN('DANG_HIEN','DA_AN') AND dang_luc IS NOT NULL))
);
CREATE INDEX ix_hbtt_notice_visibility ON dbo.hbtt_thong_bao(trang_thai,id DESC);
CREATE INDEX ix_hbtt_notice_sponsor ON dbo.hbtt_thong_bao(nha_tai_tro_id);
CREATE UNIQUE INDEX uq_hbtt_notice_command ON dbo.hb_nhat_ky(nguoi_dung_id,correlation_id) WHERE loai_doi_tuong=N'hbtt_notice_command';
GO
CREATE TRIGGER dbo.tr_hbtt_notice_guard ON dbo.hbtt_thong_bao AFTER INSERT,UPDATE,DELETE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM deleted d LEFT JOIN inserted i ON i.id=d.id WHERE i.id IS NULL
  OR EXISTS(SELECT i.nguoi_tao_id,i.tao_luc EXCEPT SELECT d.nguoi_tao_id,d.tao_luc)
  OR(d.dang_luc IS NOT NULL AND (i.dang_luc IS NULL OR i.dang_luc<>d.dang_luc))
  OR(d.bat_dau_su_dung_luc IS NOT NULL AND EXISTS(
   SELECT i.nha_tai_tro_id,HASHBYTES('SHA2_256',i.ten_nha_tai_tro),HASHBYTES('SHA2_256',i.ten_hb),HASHBYTES('SHA2_256',i.noi_dung),HASHBYTES('SHA2_256',i.dieu_kien_json),i.nam_hoc,i.gia_tri_hb,i.nguong_loc_trung,i.form_id,i.mo_nhan_luc,i.han_nop_luc,i.bat_dau_su_dung_luc
   EXCEPT SELECT d.nha_tai_tro_id,HASHBYTES('SHA2_256',d.ten_nha_tai_tro),HASHBYTES('SHA2_256',d.ten_hb),HASHBYTES('SHA2_256',d.noi_dung),HASHBYTES('SHA2_256',d.dieu_kien_json),d.nam_hoc,d.gia_tri_hb,d.nguong_loc_trung,d.form_id,d.mo_nhan_luc,d.han_nop_luc,d.bat_dau_su_dung_luc)))
 THROW 52133,'HBTT_NOTICE_IMMUTABLE',1;
 IF EXISTS(SELECT 1 FROM inserted i WHERE NOT EXISTS(SELECT 1 FROM dbo.hb_form_phien_ban f WHERE f.id=i.form_id AND f.loai_form='TAI_TRO_HO_SO' AND f.trang_thai='PHAT_HANH'))
 THROW 52133,'HBTT_FORM_REQUIRED',1;
END;
GO
CREATE TRIGGER dbo.tr_hbtt_sponsor_guard ON dbo.hbtt_nha_tai_tro AFTER UPDATE,DELETE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM deleted d LEFT JOIN inserted i ON i.id=d.id WHERE i.id IS NULL OR EXISTS(SELECT i.nguoi_tao_id,i.tao_luc EXCEPT SELECT d.nguoi_tao_id,d.tao_luc))
 THROW 52133,'HBTT_SPONSOR_IMMUTABLE',1;
END;
GO
CREATE TRIGGER dbo.tr_hbtt_receipt_guard ON dbo.hb_nhat_ky AFTER UPDATE,DELETE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM deleted WHERE loai_doi_tuong=N'hbtt_notice_command') THROW 52133,'HBTT_RECEIPT_IMMUTABLE',1;
END;

-- T11.9/T11.10: additive review history; no change to existing submissions or V1..V135.
SET NOCOUNT ON;
SET XACT_ABORT ON;
SET ANSI_NULLS ON;
SET ANSI_PADDING ON;
SET ANSI_WARNINGS ON;
SET ARITHABORT ON;
SET CONCAT_NULL_YIELDS_NULL ON;
SET QUOTED_IDENTIFIER ON;
SET NUMERIC_ROUNDABORT OFF;
CREATE UNIQUE INDEX uq_hbtt_review_command ON dbo.hb_nhat_ky(nguoi_dung_id,correlation_id) WHERE loai_doi_tuong=N'hbtt_review_command';
ALTER TABLE dbo.hbtt_ho_so ADD so_duyet_lan_nop int NULL,so_duyet_noi_dung nvarchar(2000) NULL,nguoi_so_duyet_id bigint NULL,so_duyet_luc datetimeoffset(7) NULL;
ALTER TABLE dbo.hbtt_ho_so ADD CONSTRAINT fk_hbtt_review_user FOREIGN KEY(nguoi_so_duyet_id) REFERENCES dbo.nguoi_dung(id),
 CONSTRAINT ck_hbtt_review_complete CHECK((so_duyet_lan_nop IS NULL AND nguoi_so_duyet_id IS NULL AND so_duyet_luc IS NULL AND so_duyet_noi_dung IS NULL) OR(so_duyet_lan_nop IS NOT NULL AND so_duyet_lan_nop>0 AND nguoi_so_duyet_id IS NOT NULL AND so_duyet_luc IS NOT NULL));
CREATE TABLE dbo.hbtt_doi_chieu_ban_goc(
 id bigint IDENTITY PRIMARY KEY,ho_so_tt_id bigint NOT NULL,lan_nop_can_cu int NOT NULL,
 hen_luc datetimeoffset(7) NOT NULL,dia_diem nvarchar(500) NOT NULL,nguoi_hen_id bigint NOT NULL,tao_luc datetimeoffset(7) NOT NULL,
 ket_qua varchar(16) NULL,noi_dung_doi_chieu nvarchar(2000) NULL,nguoi_doi_chieu_id bigint NULL,xac_nhan_luc datetimeoffset(7) NULL,
 CONSTRAINT fk_hbtt_original_root FOREIGN KEY(ho_so_tt_id) REFERENCES dbo.hbtt_ho_so(id),
 CONSTRAINT fk_hbtt_original_scheduler FOREIGN KEY(nguoi_hen_id) REFERENCES dbo.nguoi_dung(id),
 CONSTRAINT fk_hbtt_original_reviewer FOREIGN KEY(nguoi_doi_chieu_id) REFERENCES dbo.nguoi_dung(id),
 CONSTRAINT ck_hbtt_original_values CHECK(lan_nop_can_cu>0 AND LEN(LTRIM(RTRIM(dia_diem)))>0 AND hen_luc>tao_luc AND
 ((ket_qua IS NULL AND noi_dung_doi_chieu IS NULL AND nguoi_doi_chieu_id IS NULL AND xac_nhan_luc IS NULL) OR
 (ket_qua IS NOT NULL AND ket_qua IN('KHOP','KHONG_KHOP') AND nguoi_doi_chieu_id IS NOT NULL AND xac_nhan_luc IS NOT NULL AND xac_nhan_luc>=tao_luc AND (ket_qua='KHOP' OR(noi_dung_doi_chieu IS NOT NULL AND LEN(LTRIM(RTRIM(noi_dung_doi_chieu)))>0)))))
);
CREATE INDEX ix_hbtt_original_root ON dbo.hbtt_doi_chieu_ban_goc(ho_so_tt_id,id DESC);
CREATE TABLE dbo.hbtt_ket_qua_du_kien(
 id bigint IDENTITY PRIMARY KEY,ho_so_tt_id bigint NOT NULL,phien_ban int NOT NULL,doi_chieu_id bigint NOT NULL,ket_qua varchar(32) NOT NULL,
 gia_tri_de_xuat decimal(19,0) NOT NULL,tong_da_nhan_nam_hoc decimal(19,0) NULL,nguong_da_dung decimal(19,0) NOT NULL,cho_hoi_dong bit NOT NULL,
 pham_vi_tong_da_nhan_json nvarchar(max) NOT NULL,can_cu_tong_da_nhan_json nvarchar(max) NOT NULL,can_cu_json nvarchar(max) NOT NULL,
 ly_do nvarchar(2000) NULL,nguoi_nhap_id bigint NOT NULL,nhap_luc datetimeoffset(7) NOT NULL,
 CONSTRAINT fk_hbtt_provisional_root FOREIGN KEY(ho_so_tt_id) REFERENCES dbo.hbtt_ho_so(id),
 CONSTRAINT fk_hbtt_provisional_comparison FOREIGN KEY(doi_chieu_id) REFERENCES dbo.hbtt_doi_chieu_ban_goc(id),
 CONSTRAINT fk_hbtt_provisional_user FOREIGN KEY(nguoi_nhap_id) REFERENCES dbo.nguoi_dung(id),
 CONSTRAINT uq_hbtt_provisional_version UNIQUE(ho_so_tt_id,phien_ban),
 CONSTRAINT ck_hbtt_provisional_values CHECK(phien_ban>0 AND ket_qua IN('TRUNG_TUYEN','KHONG_TRUNG_TUYEN','CHO_HOI_DONG') AND gia_tri_de_xuat>=0 AND nguong_da_dung>0
 AND(tong_da_nhan_nam_hoc IS NULL OR tong_da_nhan_nam_hoc>=0) AND(ket_qua='TRUNG_TUYEN' OR(ly_do IS NOT NULL AND LEN(LTRIM(RTRIM(ly_do)))>0))
 AND ISJSON(pham_vi_tong_da_nhan_json)=1 AND ISJSON(can_cu_tong_da_nhan_json)=1 AND ISJSON(can_cu_json)=1)
);
CREATE INDEX ix_hbtt_provisional_root ON dbo.hbtt_ket_qua_du_kien(ho_so_tt_id,phien_ban DESC);
GO
CREATE TRIGGER dbo.tr_hbtt_review_root ON dbo.hbtt_ho_so AFTER INSERT,UPDATE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM inserted i LEFT JOIN deleted d ON d.id=i.id
 WHERE (d.id IS NULL AND i.so_duyet_lan_nop IS NOT NULL) OR
 (d.id IS NOT NULL AND EXISTS(SELECT i.so_duyet_lan_nop,HASHBYTES('SHA2_256',i.so_duyet_noi_dung),i.nguoi_so_duyet_id,i.so_duyet_luc EXCEPT SELECT d.so_duyet_lan_nop,HASHBYTES('SHA2_256',d.so_duyet_noi_dung),d.nguoi_so_duyet_id,d.so_duyet_luc)
 AND(i.so_duyet_lan_nop IS NULL OR i.trang_thai<>'DA_NOP' OR i.so_duyet_lan_nop<>(SELECT MAX(s.lan_nop) FROM dbo.hbtt_lan_nop_ho_so s WHERE s.ho_so_tt_id=i.id)
 OR EXISTS(SELECT 1 FROM dbo.hbtt_thong_bao n WHERE n.id=i.thong_bao_tt_id AND n.thoi_diem_khoa_rut IS NOT NULL)
 OR EXISTS(SELECT 1 FROM dbo.hbtt_yeu_cau_bo_sung r WHERE r.ho_so_tt_id=i.id AND r.trang_thai='CHO_BO_SUNG')))) THROW 52136,'HBTT_REVIEW_INTEGRITY',1;
END;
GO
CREATE TRIGGER dbo.tr_hbtt_original_guard ON dbo.hbtt_doi_chieu_ban_goc AFTER INSERT,UPDATE,DELETE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM deleted d LEFT JOIN inserted i ON i.id=d.id WHERE i.id IS NULL OR d.ket_qua IS NOT NULL OR i.ket_qua IS NULL OR
 EXISTS(SELECT i.ho_so_tt_id,i.lan_nop_can_cu,i.hen_luc,HASHBYTES('SHA2_256',i.dia_diem),i.nguoi_hen_id,i.tao_luc EXCEPT SELECT d.ho_so_tt_id,d.lan_nop_can_cu,d.hen_luc,HASHBYTES('SHA2_256',d.dia_diem),d.nguoi_hen_id,d.tao_luc)) THROW 52136,'HBTT_ORIGINAL_IMMUTABLE',1;
 IF EXISTS(SELECT 1 FROM inserted i JOIN dbo.hbtt_ho_so a WITH(UPDLOCK,HOLDLOCK) ON a.id=i.ho_so_tt_id JOIN dbo.hbtt_thong_bao n WITH(HOLDLOCK) ON n.id=a.thong_bao_tt_id LEFT JOIN deleted d ON d.id=i.id
 WHERE a.trang_thai<>'DA_NOP' OR n.thoi_diem_khoa_rut IS NOT NULL OR a.so_duyet_lan_nop<>i.lan_nop_can_cu OR a.so_duyet_lan_nop IS NULL
 OR i.lan_nop_can_cu<>(SELECT MAX(s.lan_nop) FROM dbo.hbtt_lan_nop_ho_so s WHERE s.ho_so_tt_id=a.id)
 OR EXISTS(SELECT 1 FROM dbo.hbtt_yeu_cau_bo_sung r WHERE r.ho_so_tt_id=a.id AND r.trang_thai='CHO_BO_SUNG')
 OR(d.id IS NULL AND i.ket_qua IS NOT NULL) OR(d.id IS NOT NULL AND EXISTS(SELECT 1 FROM dbo.hbtt_doi_chieu_ban_goc x WHERE x.ho_so_tt_id=a.id AND x.id>i.id))) THROW 52136,'HBTT_ORIGINAL_SOURCE_CHANGED',1;
END;
GO
CREATE TRIGGER dbo.tr_hbtt_provisional_guard ON dbo.hbtt_ket_qua_du_kien AFTER INSERT,UPDATE,DELETE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM deleted) THROW 52136,'HBTT_PROVISIONAL_IMMUTABLE',1;
 IF EXISTS(SELECT 1 FROM inserted i JOIN dbo.hbtt_ho_so a WITH(UPDLOCK,HOLDLOCK) ON a.id=i.ho_so_tt_id JOIN dbo.hbtt_thong_bao n WITH(HOLDLOCK) ON n.id=a.thong_bao_tt_id
 JOIN dbo.hbtt_doi_chieu_ban_goc d ON d.id=i.doi_chieu_id
 OUTER APPLY(SELECT TOP(1) s.lan_nop,s.can_cu_json FROM dbo.hbtt_lan_nop_ho_so s WHERE s.ho_so_tt_id=a.id ORDER BY s.lan_nop DESC)s
 WHERE a.trang_thai<>'DA_NOP' OR n.thoi_diem_khoa_rut IS NOT NULL OR a.so_duyet_lan_nop<>s.lan_nop OR a.so_duyet_lan_nop IS NULL
 OR d.ho_so_tt_id<>a.id OR d.lan_nop_can_cu<>s.lan_nop OR d.ket_qua IS NULL OR(i.ket_qua='TRUNG_TUYEN' AND d.ket_qua<>'KHOP')
 OR EXISTS(SELECT 1 FROM dbo.hbtt_doi_chieu_ban_goc x WHERE x.ho_so_tt_id=a.id AND x.id>d.id)
 OR EXISTS(SELECT 1 FROM dbo.hbtt_yeu_cau_bo_sung r WHERE r.ho_so_tt_id=a.id AND r.trang_thai='CHO_BO_SUNG')
 OR TRY_CONVERT(int,JSON_VALUE(i.can_cu_json,'$.submissionNumber')) IS NULL OR TRY_CONVERT(int,JSON_VALUE(i.can_cu_json,'$.submissionNumber'))<>s.lan_nop
 OR TRY_CONVERT(decimal(19,0),JSON_VALUE(s.can_cu_json,'$.awardAmount')) IS NULL OR TRY_CONVERT(decimal(19,0),JSON_VALUE(s.can_cu_json,'$.annualThreshold')) IS NULL
 OR i.gia_tri_de_xuat<>TRY_CONVERT(decimal(19,0),JSON_VALUE(s.can_cu_json,'$.awardAmount')) OR i.nguong_da_dung<>TRY_CONVERT(decimal(19,0),JSON_VALUE(s.can_cu_json,'$.annualThreshold'))
 OR i.phien_ban<>1+ISNULL((SELECT MAX(x.phien_ban) FROM dbo.hbtt_ket_qua_du_kien x WHERE x.ho_so_tt_id=a.id AND x.id<>i.id),0)) THROW 52136,'HBTT_PROVISIONAL_SOURCE_CHANGED',1;
END;
GO
CREATE TRIGGER dbo.tr_hbtt_review_receipt ON dbo.hb_nhat_ky AFTER UPDATE,DELETE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM deleted WHERE loai_doi_tuong=N'hbtt_review_command') THROW 52136,'HBTT_REVIEW_RECEIPT_IMMUTABLE',1;
END;

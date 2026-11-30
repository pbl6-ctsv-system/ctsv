-- EL: post-publication evidence updates. Legacy roots, grants, hashes and PDFs are not rewritten.
GO
CREATE TABLE dbo.mghp_loai_minh_chung (
 id bigint IDENTITY PRIMARY KEY, ma nvarchar(128) NOT NULL UNIQUE, ten nvarchar(512) NOT NULL
);
GO
CREATE TABLE dbo.mghp_ngu_canh_cap_nhat_minh_chung (
 id bigint IDENTITY PRIMARY KEY,
 ho_so_id bigint NOT NULL REFERENCES dbo.mghp_ho_so(id),
 hoc_ky_id bigint NOT NULL REFERENCES dbo.hoc_ky(id), ma_pham_vi nvarchar(128) NOT NULL,
 phien_ban_chinh_sach_id bigint NOT NULL REFERENCES dbo.mghp_phien_ban_chinh_sach(id),
 dot_xet_id bigint NULL REFERENCES dbo.mghp_dot_xet(id),
 ngu_canh_truoc_id bigint NULL REFERENCES dbo.mghp_ngu_canh_cap_nhat_minh_chung(id), so_vong int NOT NULL CHECK(so_vong>0),
 trang_thai nvarchar(32) NOT NULL CHECK(trang_thai IN(N'planning',N'processing',N'resolved',N'sealed')),
 nguoi_tao_id bigint NOT NULL REFERENCES dbo.nguoi_dung(id), thoi_diem_tao datetimeoffset(7) NOT NULL,
 phien_ban_ky_thuat rowversion NOT NULL,
 CONSTRAINT uq_el_context_sequence UNIQUE(ho_so_id,hoc_ky_id,ma_pham_vi,so_vong),
 CONSTRAINT uq_el_context_root UNIQUE(id,ho_so_id), CONSTRAINT uq_el_context_term UNIQUE(id,hoc_ky_id)
);
GO
CREATE INDEX ix_el_context_round ON dbo.mghp_ngu_canh_cap_nhat_minh_chung(dot_xet_id,trang_thai);
GO
CREATE TABLE dbo.mghp_nghia_vu_minh_chung (
 id bigint IDENTITY PRIMARY KEY,
 ngu_canh_id bigint NOT NULL REFERENCES dbo.mghp_ngu_canh_cap_nhat_minh_chung(id),
 loai_minh_chung_id bigint NOT NULL REFERENCES dbo.mghp_loai_minh_chung(id),
 giay_to_bat_buoc_id bigint NOT NULL REFERENCES dbo.mghp_giay_to_bat_buoc(id),
 chu_the nvarchar(128) NOT NULL, ly_do nvarchar(4000) NOT NULL, quy_tac_ap_dung nvarchar(max) NOT NULL CHECK(ISJSON(quy_tac_ap_dung)=1),
 can_truoc_ngay date NULL,
 trang_thai nvarchar(32) NOT NULL CHECK(trang_thai IN(N'needed',N'waiting',N'verification',N'satisfied',N'unsatisfied')),
 nguoi_tao_id bigint NOT NULL REFERENCES dbo.nguoi_dung(id), thoi_diem_tao datetimeoffset(7) NOT NULL,
 phien_ban_ky_thuat rowversion NOT NULL,
 CONSTRAINT uq_el_duty_key UNIQUE(ngu_canh_id,loai_minh_chung_id,chu_the)
);
GO
CREATE INDEX ix_el_duty_work ON dbo.mghp_nghia_vu_minh_chung(trang_thai,can_truoc_ngay,id) INCLUDE(ngu_canh_id,loai_minh_chung_id);

GO
ALTER TABLE dbo.mghp_yeu_cau_bo_sung ADD ngu_canh_minh_chung_id bigint NULL,
 hoc_ky_minh_chung_id bigint NULL, phien_ban_noi_dung_id bigint NULL,
 ma_phat_hanh uniqueidentifier NULL, ket_qua_ket_thuc nvarchar(32) NULL;
GO
ALTER TABLE dbo.mghp_yeu_cau_bo_sung ADD CONSTRAINT fk_el_request_context_root
 FOREIGN KEY(ngu_canh_minh_chung_id,ho_so_id) REFERENCES dbo.mghp_ngu_canh_cap_nhat_minh_chung(id,ho_so_id),
 CONSTRAINT fk_el_request_context_term FOREIGN KEY(ngu_canh_minh_chung_id,hoc_ky_minh_chung_id)
 REFERENCES dbo.mghp_ngu_canh_cap_nhat_minh_chung(id,hoc_ky_id),
 CONSTRAINT ck_el_request_term CHECK(ngu_canh_minh_chung_id IS NULL OR hoc_ky_minh_chung_id IS NOT NULL);
GO
CREATE UNIQUE INDEX uq_el_dispatch ON dbo.mghp_yeu_cau_bo_sung(ma_phat_hanh) WHERE ma_phat_hanh IS NOT NULL;
GO
CREATE TABLE dbo.mghp_phien_ban_noi_dung_bo_sung (
 id bigint IDENTITY PRIMARY KEY, yeu_cau_id bigint NOT NULL REFERENCES dbo.mghp_yeu_cau_bo_sung(id),
 so_phien_ban int NOT NULL CHECK(so_phien_ban>0), ly_do nvarchar(4000) NOT NULL, han_nop datetimeoffset(7) NOT NULL,
 dot_xet_luc_gui_id bigint NULL REFERENCES dbo.mghp_dot_xet(id),
 nguoi_gui_id bigint NOT NULL REFERENCES dbo.nguoi_dung(id), thoi_diem_gui datetimeoffset(7) NOT NULL,
 CONSTRAINT uq_el_content_revision UNIQUE(yeu_cau_id,so_phien_ban), CONSTRAINT uq_el_content_request UNIQUE(id,yeu_cau_id)
);
GO
ALTER TABLE dbo.mghp_yeu_cau_bo_sung ADD CONSTRAINT fk_el_current_content
 FOREIGN KEY(phien_ban_noi_dung_id,id) REFERENCES dbo.mghp_phien_ban_noi_dung_bo_sung(id,yeu_cau_id);
GO
CREATE TABLE dbo.mghp_muc_phien_ban_bo_sung (
 id bigint IDENTITY PRIMARY KEY, phien_ban_id bigint NOT NULL REFERENCES dbo.mghp_phien_ban_noi_dung_bo_sung(id),
 nghia_vu_id bigint NOT NULL REFERENCES dbo.mghp_nghia_vu_minh_chung(id),
 quy_tac_ap_dung nvarchar(max) NOT NULL CHECK(ISJSON(quy_tac_ap_dung)=1), ly_do nvarchar(4000) NOT NULL,
 CONSTRAINT uq_el_revision_duty UNIQUE(phien_ban_id,nghia_vu_id)
);
GO
ALTER TABLE dbo.mghp_noi_dung_bo_sung ADD nghia_vu_id bigint NULL REFERENCES dbo.mghp_nghia_vu_minh_chung(id),
 muc_phien_ban_id bigint NULL REFERENCES dbo.mghp_muc_phien_ban_bo_sung(id), cach_phan_hoi nvarchar(32) NULL,
 giay_nguon_id bigint NULL REFERENCES dbo.mghp_giay_to_ho_so(id);
GO
CREATE UNIQUE INDEX uq_el_request_duty ON dbo.mghp_noi_dung_bo_sung(yeu_cau_bo_sung_id,nghia_vu_id) WHERE nghia_vu_id IS NOT NULL;
GO
ALTER TABLE dbo.mghp_phien_ban_ho_so ADD ngu_canh_minh_chung_id bigint NULL REFERENCES dbo.mghp_ngu_canh_cap_nhat_minh_chung(id),
 phien_ban_noi_dung_id bigint NULL REFERENCES dbo.mghp_phien_ban_noi_dung_bo_sung(id);
GO
ALTER TABLE dbo.mghp_giay_to_ho_so ADD loai_minh_chung_id bigint NULL REFERENCES dbo.mghp_loai_minh_chung(id),
 giay_nguon_id bigint NULL REFERENCES dbo.mghp_giay_to_ho_so(id), chu_the_minh_chung nvarchar(128) NULL;
GO
ALTER TABLE dbo.mghp_nhat_ky_ho_so ADD ngu_canh_minh_chung_id bigint NULL REFERENCES dbo.mghp_ngu_canh_cap_nhat_minh_chung(id),
 nghia_vu_minh_chung_id bigint NULL REFERENCES dbo.mghp_nghia_vu_minh_chung(id),
 phien_ban_noi_dung_id bigint NULL REFERENCES dbo.mghp_phien_ban_noi_dung_bo_sung(id);
GO
ALTER TABLE dbo.mghp_giay_to_bat_buoc ADD loai_minh_chung_id bigint NULL REFERENCES dbo.mghp_loai_minh_chung(id),
 quy_tac_minh_chung nvarchar(max) NULL CONSTRAINT ck_el_requirement_rules CHECK(quy_tac_minh_chung IS NULL OR ISJSON(quy_tac_minh_chung)=1);

GO
CREATE UNIQUE INDEX uq_el_document_version ON dbo.mghp_giay_to_ho_so(id,phien_ban_ho_so_id);
GO
CREATE UNIQUE INDEX uq_el_check_document ON dbo.mghp_ket_qua_kiem_tra_giay_to(id,giay_to_ho_so_id,loai_kiem_tra);
GO
CREATE TABLE dbo.mghp_xac_nhan_minh_chung (
 id bigint IDENTITY PRIMARY KEY,
 giay_to_id bigint NOT NULL, phien_ban_ho_so_id bigint NOT NULL,
 loai_minh_chung_id bigint NOT NULL REFERENCES dbo.mghp_loai_minh_chung(id), chu_the nvarchar(128) NOT NULL,
 ngu_canh_id bigint NOT NULL REFERENCES dbo.mghp_ngu_canh_cap_nhat_minh_chung(id),
 muc_bo_sung_id bigint NOT NULL REFERENCES dbo.mghp_noi_dung_bo_sung(id),
 ket_qua nvarchar(32) NOT NULL CHECK(ket_qua IN(N'satisfied',N'unsatisfied')),
 ly_do nvarchar(4000) NULL, loai_thoi_han nvarchar(32) NOT NULL CHECK(loai_thoi_han IN(N'dated',N'none',N'unknown')),
 ngay_cap date NULL, ngay_het_han date NULL, chung_minh_tu date NULL, chung_minh_den date NULL,
 quy_tac_ap_dung nvarchar(max) NOT NULL CHECK(ISJSON(quy_tac_ap_dung)=1),
 xac_nhan_nguon_id bigint NULL REFERENCES dbo.mghp_xac_nhan_minh_chung(id),
 thay_the_id bigint NULL REFERENCES dbo.mghp_xac_nhan_minh_chung(id),
 nguoi_xac_nhan_id bigint NOT NULL REFERENCES dbo.nguoi_dung(id), thoi_diem_xac_nhan datetimeoffset(7) NOT NULL,
 CONSTRAINT fk_el_confirmation_document FOREIGN KEY(giay_to_id,phien_ban_ho_so_id) REFERENCES dbo.mghp_giay_to_ho_so(id,phien_ban_ho_so_id),
 CONSTRAINT uq_el_confirmation_doc UNIQUE(id,giay_to_id),
 CONSTRAINT ck_el_confirmation_expiry CHECK((loai_thoi_han=N'dated' AND ngay_het_han IS NOT NULL) OR (loai_thoi_han IN(N'none',N'unknown') AND ngay_het_han IS NULL)),
 CONSTRAINT ck_el_confirmation_proof CHECK(chung_minh_tu IS NULL OR chung_minh_den IS NULL OR chung_minh_tu<=chung_minh_den)
);
GO
CREATE UNIQUE INDEX uq_el_confirmation_successor ON dbo.mghp_xac_nhan_minh_chung(thay_the_id) WHERE thay_the_id IS NOT NULL;
GO
CREATE INDEX ix_el_confirmation_expiry ON dbo.mghp_xac_nhan_minh_chung(loai_thoi_han,ngay_het_han) INCLUDE(giay_to_id,ngu_canh_id,ket_qua);
GO
CREATE TABLE dbo.mghp_can_cu_xac_nhan_minh_chung (
 id bigint IDENTITY PRIMARY KEY, xac_nhan_id bigint NOT NULL, giay_to_id bigint NOT NULL,
 kiem_tra_id bigint NOT NULL, loai_kiem_tra nvarchar(128) NOT NULL,
 CONSTRAINT fk_el_basis_confirmation_document FOREIGN KEY(xac_nhan_id,giay_to_id) REFERENCES dbo.mghp_xac_nhan_minh_chung(id,giay_to_id),
 CONSTRAINT fk_el_basis_check_document FOREIGN KEY(kiem_tra_id,giay_to_id,loai_kiem_tra) REFERENCES dbo.mghp_ket_qua_kiem_tra_giay_to(id,giay_to_ho_so_id,loai_kiem_tra),
 CONSTRAINT uq_el_confirmation_kind UNIQUE(xac_nhan_id,loai_kiem_tra)
);
GO
ALTER TABLE dbo.mghp_noi_dung_bo_sung ADD xac_nhan_nguon_id bigint NULL REFERENCES dbo.mghp_xac_nhan_minh_chung(id);
GO
ALTER TABLE dbo.mghp_can_cu_danh_gia ADD xac_nhan_minh_chung_id bigint NULL REFERENCES dbo.mghp_xac_nhan_minh_chung(id);
GO
ALTER TABLE dbo.mghp_danh_gia_dieu_kien ADD ngu_canh_minh_chung_id bigint NULL REFERENCES dbo.mghp_ngu_canh_cap_nhat_minh_chung(id);

GO
CREATE TABLE dbo.mghp_nguon_chot_dot (
 id bigint IDENTITY PRIMARY KEY, dot_xet_id bigint NOT NULL REFERENCES dbo.mghp_dot_xet(id),
 qua_trinh_hoc_id bigint NOT NULL REFERENCES dbo.qua_trinh_theo_hoc(id), hoc_ky_id bigint NOT NULL REFERENCES dbo.hoc_ky(id),
 ma_pham_vi nvarchar(128) NOT NULL, phien_ban_giao_thuc int NOT NULL CHECK(phien_ban_giao_thuc=2),
 du_lieu_nguon nvarchar(max) NOT NULL CHECK(ISJSON(du_lieu_nguon)=1), sha256 char(64) NOT NULL,
 nguoi_chot_id bigint NOT NULL REFERENCES dbo.nguoi_dung(id), thoi_diem_chot datetimeoffset(7) NOT NULL,
 CONSTRAINT uq_el_round_group UNIQUE(dot_xet_id,qua_trinh_hoc_id,hoc_ky_id,ma_pham_vi)
);
GO
CREATE TABLE dbo.mghp_thanh_phan_nguon_chot (
 id bigint IDENTITY PRIMARY KEY, nguon_chot_id bigint NOT NULL REFERENCES dbo.mghp_nguon_chot_dot(id),
 danh_gia_id bigint NOT NULL REFERENCES dbo.mghp_danh_gia_dieu_kien(id),
 ngu_canh_id bigint NULL REFERENCES dbo.mghp_ngu_canh_cap_nhat_minh_chung(id),
 xac_nhan_id bigint NULL REFERENCES dbo.mghp_xac_nhan_minh_chung(id), giay_to_id bigint NULL REFERENCES dbo.mghp_giay_to_ho_so(id),
 du_lieu_nguon nvarchar(max) NOT NULL CHECK(ISJSON(du_lieu_nguon)=1), sha256 char(64) NOT NULL
);
GO
CREATE INDEX ix_el_sealed_context ON dbo.mghp_thanh_phan_nguon_chot(ngu_canh_id) INCLUDE(nguon_chot_id,danh_gia_id);
GO
ALTER TABLE dbo.mghp_dot_xet ADD giao_thuc_nguon int NULL CONSTRAINT ck_el_source_protocol CHECK(giao_thuc_nguon IS NULL OR giao_thuc_nguon IN(1,2));

-- Append-only additions. Do not weaken existing V1/V2/decision/policy snapshot triggers.
GO
EXEC(N'CREATE TRIGGER dbo.tr_el_revision_immutable ON dbo.mghp_phien_ban_noi_dung_bo_sung AFTER UPDATE,DELETE AS BEGIN SET NOCOUNT ON; IF EXISTS(SELECT 1 FROM deleted) THROW 51141,N''Immutable EL content revision.'',1; END');
GO
EXEC(N'CREATE TRIGGER dbo.tr_el_revision_item_immutable ON dbo.mghp_muc_phien_ban_bo_sung AFTER UPDATE,DELETE AS BEGIN SET NOCOUNT ON; IF EXISTS(SELECT 1 FROM deleted) THROW 51141,N''Immutable EL content item.'',1; END');
GO
EXEC(N'CREATE TRIGGER dbo.tr_el_confirmation_immutable ON dbo.mghp_xac_nhan_minh_chung AFTER UPDATE,DELETE AS BEGIN SET NOCOUNT ON; IF EXISTS(SELECT 1 FROM deleted) THROW 51141,N''Immutable EL verification.'',1; END');
GO
EXEC(N'CREATE TRIGGER dbo.tr_el_basis_immutable ON dbo.mghp_can_cu_xac_nhan_minh_chung AFTER UPDATE,DELETE AS BEGIN SET NOCOUNT ON; IF EXISTS(SELECT 1 FROM deleted) THROW 51141,N''Immutable EL verification basis.'',1; END');
GO
EXEC(N'CREATE TRIGGER dbo.tr_el_source_immutable ON dbo.mghp_nguon_chot_dot AFTER UPDATE,DELETE AS BEGIN SET NOCOUNT ON; IF EXISTS(SELECT 1 FROM deleted) THROW 51141,N''Immutable EL source.'',1; END');
GO
EXEC(N'CREATE TRIGGER dbo.tr_el_member_immutable ON dbo.mghp_thanh_phan_nguon_chot AFTER UPDATE,DELETE AS BEGIN SET NOCOUNT ON; IF EXISTS(SELECT 1 FROM deleted) THROW 51141,N''Immutable EL source member.'',1; END');
GO
EXEC(N'CREATE TRIGGER dbo.tr_el_context_guard ON dbo.mghp_ngu_canh_cap_nhat_minh_chung AFTER UPDATE,DELETE AS BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM deleted d LEFT JOIN inserted i ON i.id=d.id WHERE i.id IS NULL OR d.trang_thai=N''sealed'' OR
  EXISTS(SELECT d.ho_so_id,d.hoc_ky_id,d.ma_pham_vi,d.phien_ban_chinh_sach_id,d.so_vong,d.ngu_canh_truoc_id EXCEPT SELECT i.ho_so_id,i.hoc_ky_id,i.ma_pham_vi,i.phien_ban_chinh_sach_id,i.so_vong,i.ngu_canh_truoc_id) OR
  (d.dot_xet_id IS NOT NULL AND (i.dot_xet_id IS NULL OR i.dot_xet_id<>d.dot_xet_id)))
 THROW 51142,N''EL context provenance is immutable.'',1;
 END');
GO
EXEC(N'CREATE TRIGGER dbo.tr_el_receipt_guard ON dbo.mghp_noi_dung_bo_sung AFTER UPDATE,DELETE AS BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM deleted d JOIN dbo.mghp_yeu_cau_bo_sung y ON y.id=d.yeu_cau_bo_sung_id LEFT JOIN inserted i ON i.id=d.id
  WHERE y.ngu_canh_minh_chung_id IS NOT NULL AND (i.id IS NULL OR
  EXISTS(SELECT d.nghia_vu_id,d.yeu_cau_bo_sung_id,d.giay_to_bat_buoc_id,d.hoc_ky_ap_dung_id EXCEPT SELECT i.nghia_vu_id,i.yeu_cau_bo_sung_id,i.giay_to_bat_buoc_id,i.hoc_ky_ap_dung_id) OR
  (d.cach_phan_hoi IS NOT NULL AND EXISTS(SELECT d.cach_phan_hoi,d.giay_to_tra_loi_id,d.giay_nguon_id,d.xac_nhan_nguon_id,d.muc_phien_ban_id EXCEPT SELECT i.cach_phan_hoi,i.giay_to_tra_loi_id,i.giay_nguon_id,i.xac_nhan_nguon_id,i.muc_phien_ban_id))))
 THROW 51143,N''EL response receipt is immutable.'',1;
 END');
GO
EXEC(N'CREATE TRIGGER dbo.tr_el_request_guard ON dbo.mghp_yeu_cau_bo_sung AFTER UPDATE,DELETE AS BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM deleted d LEFT JOIN inserted i ON i.id=d.id WHERE d.ngu_canh_minh_chung_id IS NOT NULL AND
  (i.id IS NULL OR EXISTS(SELECT d.ho_so_id,d.phien_ban_lam_co_so_id,d.ngu_canh_minh_chung_id,d.hoc_ky_minh_chung_id,d.dot_tiep_nhan_id,d.ma_phat_hanh EXCEPT
  SELECT i.ho_so_id,i.phien_ban_lam_co_so_id,i.ngu_canh_minh_chung_id,i.hoc_ky_minh_chung_id,i.dot_tiep_nhan_id,i.ma_phat_hanh) OR
  (d.thoi_diem_nhan_phan_hoi IS NOT NULL AND EXISTS(SELECT d.phien_ban_noi_dung_id,d.ly_do,d.han_xu_ly,d.thoi_diem_nhan_phan_hoi EXCEPT SELECT i.phien_ban_noi_dung_id,i.ly_do,i.han_xu_ly,i.thoi_diem_nhan_phan_hoi)) OR
  (d.trang_thai IN(N''completed'',N''cancelled'')))) THROW 51144,N''EL request transition cannot rewrite its history.'',1;
 END');
-- Existing snapshot triggers list legacy columns explicitly. Guard the new provenance columns too.
GO
EXEC(N'CREATE TRIGGER dbo.tr_el_submission_provenance ON dbo.mghp_phien_ban_ho_so AFTER UPDATE AS BEGIN
 IF EXISTS(SELECT i.ngu_canh_minh_chung_id,i.phien_ban_noi_dung_id FROM inserted i EXCEPT SELECT d.ngu_canh_minh_chung_id,d.phien_ban_noi_dung_id FROM deleted d)
 THROW 51145,N''Immutable submission provenance.'',1; END');
GO
EXEC(N'CREATE TRIGGER dbo.tr_el_document_provenance ON dbo.mghp_giay_to_ho_so AFTER UPDATE AS BEGIN
 IF EXISTS(SELECT i.id,i.loai_minh_chung_id,i.giay_nguon_id,i.chu_the_minh_chung FROM inserted i EXCEPT SELECT d.id,d.loai_minh_chung_id,d.giay_nguon_id,d.chu_the_minh_chung FROM deleted d)
 THROW 51145,N''Immutable document provenance.'',1; END');

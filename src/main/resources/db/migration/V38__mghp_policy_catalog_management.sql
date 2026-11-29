-- Owner28/11: direct-save catalog. Business version identity is distinct from immutable content revisions.
-- Existing physical IDs/FKs remain unchanged. No legal confirmation is fabricated for legacy draft data.
ALTER TABLE dbo.mghp_chinh_sach DROP CONSTRAINT ck_mghp_chinh_sach_ma_domain;
ALTER TABLE dbo.mghp_chinh_sach ADD CONSTRAINT ck_mghp_policy_code_nonblank CHECK(LEN(LTRIM(RTRIM(ma)))>0);
CREATE TABLE dbo.mghp_policy_catalog_root (
 policy_id bigint NOT NULL CONSTRAINT PK_mghp_policy_catalog_root PRIMARY KEY CONSTRAINT FK_policy_catalog_root REFERENCES dbo.mghp_chinh_sach(id),
 rule_code nvarchar(128) NOT NULL,
 next_business_number int NOT NULL CONSTRAINT CK_policy_business_counter CHECK(next_business_number>0),
 next_physical_number int NOT NULL CONSTRAINT CK_policy_physical_counter CHECK(next_physical_number>0),
 fence rowversion NOT NULL
);
CREATE TABLE dbo.mghp_policy_version_config (
 id bigint IDENTITY NOT NULL CONSTRAINT PK_mghp_policy_version_config PRIMARY KEY,
 policy_id bigint NOT NULL CONSTRAINT FK_policy_version_root REFERENCES dbo.mghp_policy_catalog_root(policy_id),
 business_number int NOT NULL CONSTRAINT CK_policy_business_number CHECK(business_number>0),
 current_physical_id bigint NOT NULL CONSTRAINT FK_policy_version_current REFERENCES dbo.mghp_phien_ban_chinh_sach(id),
 content_revision int NOT NULL CONSTRAINT CK_policy_content_revision CHECK(content_revision>0),
 active bit NOT NULL,
 fence rowversion NOT NULL,
 CONSTRAINT UQ_policy_business_version UNIQUE(policy_id,business_number),
 CONSTRAINT UQ_policy_current_revision UNIQUE(current_physical_id)
);
CREATE TABLE dbo.mghp_policy_content_revision (
 physical_id bigint NOT NULL CONSTRAINT PK_mghp_policy_content_revision PRIMARY KEY CONSTRAINT FK_policy_revision_physical REFERENCES dbo.mghp_phien_ban_chinh_sach(id),
 configuration_id bigint NOT NULL CONSTRAINT FK_policy_revision_configuration REFERENCES dbo.mghp_policy_version_config(id),
 content_revision int NOT NULL,
 code_snapshot nvarchar(128) NOT NULL,
 rule_code_snapshot nvarchar(128) NOT NULL,
 CONSTRAINT UQ_policy_revision_number UNIQUE(configuration_id,content_revision)
);
INSERT dbo.mghp_policy_catalog_root(policy_id,rule_code,next_business_number,next_physical_number)
SELECT p.id,p.ma,COALESCE(MAX(v.phien_ban),0)+1,COALESCE(MAX(v.phien_ban),0)+1
FROM dbo.mghp_chinh_sach p LEFT JOIN dbo.mghp_phien_ban_chinh_sach v ON v.chinh_sach_id=p.id GROUP BY p.id,p.ma;
INSERT dbo.mghp_policy_version_config(policy_id,business_number,current_physical_id,content_revision,active)
SELECT chinh_sach_id,phien_ban,id,1,1 FROM dbo.mghp_phien_ban_chinh_sach;
INSERT dbo.mghp_policy_content_revision(physical_id,configuration_id,content_revision,code_snapshot,rule_code_snapshot)
SELECT v.current_physical_id,v.id,1,p.ma,r.rule_code FROM dbo.mghp_policy_version_config v JOIN dbo.mghp_chinh_sach p ON p.id=v.policy_id JOIN dbo.mghp_policy_catalog_root r ON r.policy_id=p.id;
GO
-- Narrow the old guard: state still immutable; unused locked content may now be deleted.
-- All reference FKs remain enabled. The management service removes its own mapping only after checking external references.
CREATE OR ALTER TRIGGER dbo.tr_p05_policy_state_immutable ON dbo.mghp_phien_ban_chinh_sach AFTER UPDATE,DELETE AS
BEGIN SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM deleted d JOIN inserted i ON i.id=d.id WHERE (d.trang_thai=N'locked' OR d.thoi_diem_khoa IS NOT NULL) AND ISNULL(i.trang_thai,N'')<>ISNULL(d.trang_thai,N''))
 THROW 51706,N'Locked policy state is immutable.',1;
END;
GO
-- Physical content is immutable once published as a catalog revision (fence no-op updates remain legal).
CREATE TRIGGER dbo.tr_policy_revision_content ON dbo.mghp_phien_ban_chinh_sach AFTER UPDATE AS
BEGIN SET NOCOUNT ON;
 IF EXISTS(SELECT id,chinh_sach_id,phien_ban,ten_tai_thoi_diem_chot,ty_le_giam,ma_pham_vi,ngay_bat_dau_hieu_luc,ngay_ket_thuc_hieu_luc,can_cu_phap_ly,phien_ban_quy_tac_xet,thoi_han_huong,uu_tien_khi_cung_muc,so_van_ban_ap_dung,dieu_khoan_ap_dung,url_can_cu,che_do_cap_nhat_minh_chung,huong_dan_cap_nhat_minh_chung,tuoi_toi_thieu,tuoi_toi_da,quy_tac_moc_tuoi,yeu_cau_van_bang_thu_nhat,trang_thai,thoi_diem_khoa,tinh_trang_xac_nhan_quy_tac FROM inserted WHERE id IN(SELECT physical_id FROM dbo.mghp_policy_content_revision)
 EXCEPT SELECT id,chinh_sach_id,phien_ban,ten_tai_thoi_diem_chot,ty_le_giam,ma_pham_vi,ngay_bat_dau_hieu_luc,ngay_ket_thuc_hieu_luc,can_cu_phap_ly,phien_ban_quy_tac_xet,thoi_han_huong,uu_tien_khi_cung_muc,so_van_ban_ap_dung,dieu_khoan_ap_dung,url_can_cu,che_do_cap_nhat_minh_chung,huong_dan_cap_nhat_minh_chung,tuoi_toi_thieu,tuoi_toi_da,quy_tac_moc_tuoi,yeu_cau_van_bang_thu_nhat,trang_thai,thoi_diem_khoa,tinh_trang_xac_nhan_quy_tac FROM deleted)
 THROW 51138,N'Published policy content revisions are immutable.',1;
END;
GO
CREATE TRIGGER dbo.tr_policy_revision_criterion ON dbo.mghp_tieu_chi_chinh_sach AFTER INSERT,UPDATE,DELETE AS
BEGIN SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM dbo.mghp_policy_content_revision r JOIN (SELECT phien_ban_chinh_sach_id id FROM inserted UNION SELECT phien_ban_chinh_sach_id FROM deleted) d ON d.id=r.physical_id)
 THROW 51138,N'Published policy criteria are immutable.',1;
END;
GO
CREATE TRIGGER dbo.tr_policy_revision_group ON dbo.mghp_nhom_yeu_cau_giay_to AFTER INSERT,UPDATE,DELETE AS
BEGIN SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM dbo.mghp_policy_content_revision r JOIN (SELECT phien_ban_chinh_sach_id id FROM inserted UNION SELECT phien_ban_chinh_sach_id FROM deleted) d ON d.id=r.physical_id)
 THROW 51138,N'Published policy document groups are immutable.',1;
END;
GO
CREATE TRIGGER dbo.tr_policy_revision_requirement ON dbo.mghp_giay_to_bat_buoc AFTER INSERT,UPDATE,DELETE AS
BEGIN SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM dbo.mghp_policy_content_revision r JOIN dbo.mghp_nhom_yeu_cau_giay_to g ON g.phien_ban_chinh_sach_id=r.physical_id JOIN(SELECT nhom_id id FROM inserted UNION SELECT nhom_id FROM deleted) d ON d.id=g.id)
 THROW 51138,N'Published policy document requirements are immutable.',1;
END;
GO
CREATE TRIGGER dbo.tr_policy_revision_identity ON dbo.mghp_policy_content_revision AFTER UPDATE AS
BEGIN SET NOCOUNT ON; THROW 51138,N'Published policy revision identities are immutable.',1; END;
GO
-- V1 profile is stable even when a manager edits the display code.
CREATE OR ALTER TRIGGER dbo.tr_mghp_checklist_online_source ON dbo.mghp_checklist_online AFTER INSERT AS
BEGIN SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM inserted i JOIN dbo.mghp_phien_ban_ho_so s ON s.id=i.phien_ban_ho_so_id
 JOIN dbo.mghp_phien_ban_chinh_sach v ON v.id=i.phien_ban_chinh_sach_id JOIN dbo.mghp_chinh_sach p ON p.id=v.chinh_sach_id
 LEFT JOIN dbo.mghp_policy_content_revision cr ON cr.physical_id=v.id
 WHERE s.ho_so_id<>i.ho_so_id OR s.phien_ban_chinh_sach_ke_khai_id<>i.phien_ban_chinh_sach_id OR COALESCE(cr.rule_code_snapshot,p.ma)<>i.ma_dien)
 THROW 51136,N'Online checklist source mismatch.',1;
END;

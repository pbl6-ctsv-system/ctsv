-- DR: additive council result and immutable, same-semester continuation provenance.
ALTER TABLE dbo.mghp_ung_vien_phien_ban_qd DROP CONSTRAINT ck_mghp_ung_vien_phien_ban_qd_trang_thai_lua_chon_domain;
ALTER TABLE dbo.mghp_ung_vien_phien_ban_qd ADD CONSTRAINT ck_mghp_ung_vien_phien_ban_qd_trang_thai_lua_chon_domain
 CHECK(trang_thai_lua_chon IS NULL OR trang_thai_lua_chon COLLATE Latin1_General_100_BIN2 IN(N'undecided',N'fully_selected',N'partly_selected',N'not_selected',N'deferred'));
ALTER TABLE dbo.mghp_ung_vien_phien_ban_qd ADD CONSTRAINT ck_dr_deferred_reason CHECK(trang_thai_lua_chon<>N'deferred' OR NULLIF(LTRIM(RTRIM(ly_do)),N'') IS NOT NULL);
GO
CREATE TABLE dbo.mghp_luot_xet_tiep (
 id bigint IDENTITY PRIMARY KEY,
 ho_so_id bigint NOT NULL REFERENCES dbo.mghp_ho_so(id),
 ung_vien_nguon_id bigint NOT NULL REFERENCES dbo.mghp_ung_vien_phien_ban_qd(id),
 danh_gia_nguon_id bigint NOT NULL REFERENCES dbo.mghp_danh_gia_dieu_kien(id),
 phien_ban_qd_nguon_id bigint NOT NULL REFERENCES dbo.mghp_phien_ban_qd(id),
 dot_nguon_id bigint NOT NULL REFERENCES dbo.mghp_dot_xet(id), dot_dich_id bigint NOT NULL REFERENCES dbo.mghp_dot_xet(id),
 ngu_canh_dich_id bigint NOT NULL UNIQUE REFERENCES dbo.mghp_ngu_canh_cap_nhat_minh_chung(id),
 ma_thao_tac uniqueidentifier NOT NULL, sha256_lenh varchar(64) NOT NULL,
 nguoi_tiep_nhan_id bigint NOT NULL REFERENCES dbo.nguoi_dung(id), thoi_diem_tiep_nhan datetimeoffset(7) NOT NULL,
 CONSTRAINT uq_dr_source UNIQUE(phien_ban_qd_nguon_id,danh_gia_nguon_id),
 CONSTRAINT uq_dr_root_target UNIQUE(ho_so_id,dot_dich_id), CONSTRAINT ck_dr_different_round CHECK(dot_nguon_id<>dot_dich_id)
);
CREATE INDEX ix_dr_operation ON dbo.mghp_luot_xet_tiep(ma_thao_tac,id);
CREATE INDEX ix_dr_round ON dbo.mghp_luot_xet_tiep(dot_dich_id,ho_so_id);
GO
CREATE TRIGGER dbo.tr_dr_link_immutable ON dbo.mghp_luot_xet_tiep AFTER UPDATE,DELETE AS
BEGIN
 SET NOCOUNT ON;IF EXISTS(SELECT 1 FROM deleted) THROW 51170,N'Continuation provenance is immutable.',1;
END;
GO
CREATE TRIGGER dbo.tr_dr_link_context ON dbo.mghp_luot_xet_tiep AFTER INSERT AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM inserted x
 JOIN dbo.mghp_ung_vien_phien_ban_qd candidate ON candidate.id=x.ung_vien_nguon_id
 JOIN dbo.mghp_phien_ban_qd v ON v.id=x.phien_ban_qd_nguon_id
 JOIN dbo.mghp_quyet_dinh q ON q.id=v.quyet_dinh_id
 JOIN dbo.mghp_danh_gia_dieu_kien e ON e.id=x.danh_gia_nguon_id
 JOIN dbo.mghp_ngu_canh_cap_nhat_minh_chung c ON c.id=x.ngu_canh_dich_id
 JOIN dbo.mghp_dot_xet origin ON origin.id=x.dot_nguon_id JOIN dbo.mghp_dot_xet target ON target.id=x.dot_dich_id
 WHERE candidate.trang_thai_lua_chon<>N'deferred' OR candidate.danh_gia_dieu_kien_id<>e.id
 OR candidate.phien_ban_qd_id<>v.id OR q.dot_xet_id<>origin.id OR v.trang_thai<>N'locked'
 OR origin.trang_thai<>N'completed' OR origin.hoc_ky_id<>target.hoc_ky_id OR candidate.hoc_ky_id<>target.hoc_ky_id
 OR target.trang_thai<>N'open' OR target.thoi_diem_chot_online IS NOT NULL OR target.thoi_diem_dong_xet IS NOT NULL
 OR c.ho_so_id<>x.ho_so_id OR e.ho_so_nguon_id<>x.ho_so_id OR c.dot_xet_id<>target.id
 OR c.hoc_ky_id<>candidate.hoc_ky_id OR c.ma_pham_vi<>candidate.ma_pham_vi
 OR c.phien_ban_chinh_sach_id<>e.phien_ban_chinh_sach_id
 OR c.phien_ban_ho_so_nguon_id<>COALESCE(e.phien_ban_cap_nhat_minh_chung_id,e.phien_ban_ho_so_nguon_id)
 OR NOT EXISTS(SELECT 1 FROM dbo.mghp_cong_bo p WHERE p.phien_ban_qd_id=v.id AND p.thoi_diem_cong_bo IS NOT NULL)
 OR EXISTS(SELECT 1 FROM dbo.mghp_phien_ban_qd n WHERE n.quyet_dinh_id=v.quyet_dinh_id AND n.lan_sua_doi>v.lan_sua_doi)
 OR NOT EXISTS(SELECT 1 FROM dbo.mghp_chinh_sach_dot_xet p WHERE p.dot_xet_id=target.id AND p.phien_ban_chinh_sach_id=c.phien_ban_chinh_sach_id))
 THROW 51171,N'Continuation must pin a published deferred source and exact target context in the same semester.',1;
END;

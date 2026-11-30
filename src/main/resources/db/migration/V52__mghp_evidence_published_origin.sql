-- Pin recognition when opening a context; never reinterpret a later submission as its published origin.
ALTER TABLE dbo.mghp_ngu_canh_cap_nhat_minh_chung ADD cong_bo_nguon_id bigint NULL REFERENCES dbo.mghp_cong_bo(id),
 phien_ban_ho_so_nguon_id bigint NULL REFERENCES dbo.mghp_phien_ban_ho_so(id);
GO
CREATE TRIGGER dbo.tr_el_context_published_origin ON dbo.mghp_ngu_canh_cap_nhat_minh_chung AFTER INSERT,UPDATE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT i.id,i.cong_bo_nguon_id,i.phien_ban_ho_so_nguon_id FROM inserted i JOIN deleted d ON d.id=i.id
 EXCEPT SELECT d.id,d.cong_bo_nguon_id,d.phien_ban_ho_so_nguon_id FROM deleted d)
 THROW 51160,N'Published context origin is immutable.',1;
 IF EXISTS(SELECT 1 FROM inserted c WHERE c.cong_bo_nguon_id IS NOT NULL AND NOT EXISTS(
 SELECT 1 FROM dbo.mghp_cong_bo pub JOIN dbo.mghp_dong_qd l ON l.phien_ban_qd_id=pub.phien_ban_qd_id
 JOIN dbo.mghp_ket_qua_hoc_ky k ON k.dong_qd_id=l.id
 JOIN dbo.mghp_danh_gia_dieu_kien e ON e.id=k.danh_gia_dieu_kien_id
 JOIN dbo.mghp_phien_ban_ho_so s ON s.id=c.phien_ban_ho_so_nguon_id
 WHERE pub.id=c.cong_bo_nguon_id AND pub.thoi_diem_cong_bo IS NOT NULL AND s.ho_so_id=c.ho_so_id
 AND (e.phien_ban_ho_so_nguon_id=s.id OR e.phien_ban_cap_nhat_minh_chung_id=s.id)))
 THROW 51161,N'Context recognition must be a publication of the same application snapshot.',1;
END;

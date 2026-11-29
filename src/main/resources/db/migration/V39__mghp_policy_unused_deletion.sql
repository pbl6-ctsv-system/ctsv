-- Catalog direct-save deletion delta: preserve every existing UPDATE guard.
-- Unused deletion is allowed only after catalog mappings have been removed; all external FKs stay enabled.
EXEC (N'CREATE OR ALTER TRIGGER [dbo].[tr_mghp_phien_ban_chinh_sach_immutable] ON [dbo].[mghp_phien_ban_chinh_sach] AFTER UPDATE AS
BEGIN
SET NOCOUNT ON;
IF EXISTS (SELECT 1 FROM deleted x LEFT JOIN inserted i ON i.id=x.id WHERE (x.thoi_diem_khoa IS NOT NULL OR EXISTS (SELECT 1 FROM dbo.mghp_ho_so h WHERE h.phien_ban_chinh_sach_id=x.id) OR EXISTS (SELECT 1 FROM dbo.mghp_danh_gia_dieu_kien a WHERE a.phien_ban_chinh_sach_id=x.id)) AND (i.id IS NULL OR EXISTS (SELECT i.[id],i.[chinh_sach_id],i.[phien_ban],CONVERT(varbinary(max),i.[ten_tai_thoi_diem_chot]),i.[ty_le_giam],CONVERT(varbinary(max),i.[ma_pham_vi]),i.[ngay_bat_dau_hieu_luc],i.[ngay_ket_thuc_hieu_luc],CONVERT(varbinary(max),i.[can_cu_phap_ly]),CONVERT(varbinary(max),i.[phien_ban_quy_tac_xet]),CONVERT(varbinary(max),i.[thoi_han_huong]),i.[uu_tien_khi_cung_muc],i.[nguoi_tao_id],i.[thoi_diem_tao],i.[thoi_diem_khoa],CONVERT(varbinary(max),i.[so_van_ban_ap_dung]),CONVERT(varbinary(max),i.[dieu_khoan_ap_dung]),CONVERT(varbinary(max),i.[url_can_cu]),CONVERT(varbinary(max),i.[che_do_cap_nhat_minh_chung]),CONVERT(varbinary(max),i.[huong_dan_cap_nhat_minh_chung]),CONVERT(varbinary(max),i.[tinh_trang_xac_nhan_quy_tac]),i.[tuoi_toi_thieu],i.[tuoi_toi_da],CONVERT(varbinary(max),i.[quy_tac_moc_tuoi]),i.[yeu_cau_van_bang_thu_nhat] EXCEPT SELECT x.[id],x.[chinh_sach_id],x.[phien_ban],CONVERT(varbinary(max),x.[ten_tai_thoi_diem_chot]),x.[ty_le_giam],CONVERT(varbinary(max),x.[ma_pham_vi]),x.[ngay_bat_dau_hieu_luc],x.[ngay_ket_thuc_hieu_luc],CONVERT(varbinary(max),x.[can_cu_phap_ly]),CONVERT(varbinary(max),x.[phien_ban_quy_tac_xet]),CONVERT(varbinary(max),x.[thoi_han_huong]),x.[uu_tien_khi_cung_muc],x.[nguoi_tao_id],x.[thoi_diem_tao],x.[thoi_diem_khoa],CONVERT(varbinary(max),x.[so_van_ban_ap_dung]),CONVERT(varbinary(max),x.[dieu_khoan_ap_dung]),CONVERT(varbinary(max),x.[url_can_cu]),CONVERT(varbinary(max),x.[che_do_cap_nhat_minh_chung]),CONVERT(varbinary(max),x.[huong_dan_cap_nhat_minh_chung]),CONVERT(varbinary(max),x.[tinh_trang_xac_nhan_quy_tac]),x.[tuoi_toi_thieu],x.[tuoi_toi_da],CONVERT(varbinary(max),x.[quy_tac_moc_tuoi]),x.[yeu_cau_van_bang_thu_nhat]))) THROW 51053,N''Immutable business snapshot cannot be changed or deleted.'',1;
END;');

GO
EXEC (N'CREATE OR ALTER TRIGGER [dbo].[tr_mghp_tieu_chi_chinh_sach_locked_policy] ON [dbo].[mghp_tieu_chi_chinh_sach] AFTER INSERT, UPDATE AS
BEGIN
SET NOCOUNT ON;
IF EXISTS (SELECT 1 FROM (SELECT i.phien_ban_chinh_sach_id AS version_id FROM inserted i UNION SELECT i.phien_ban_chinh_sach_id AS version_id FROM deleted i) used JOIN dbo.mghp_phien_ban_chinh_sach p ON p.id=used.version_id WHERE p.thoi_diem_khoa IS NOT NULL OR EXISTS (SELECT 1 FROM dbo.mghp_ho_so h WHERE h.phien_ban_chinh_sach_id=p.id) OR EXISTS (SELECT 1 FROM dbo.mghp_chinh_sach_dot_xet b JOIN dbo.mghp_dot_xet d ON d.id=b.dot_xet_id WHERE b.phien_ban_chinh_sach_id=p.id AND d.thoi_diem_khoa_cau_hinh IS NOT NULL)) THROW 51052,N''Criteria/evidence configuration of a locked or used policy is immutable.'',1;
END;');

GO
EXEC (N'CREATE OR ALTER TRIGGER [dbo].[tr_mghp_giay_to_bat_buoc_locked_policy] ON [dbo].[mghp_giay_to_bat_buoc] AFTER INSERT, UPDATE AS
BEGIN
SET NOCOUNT ON;
IF EXISTS (SELECT 1 FROM (SELECT n.phien_ban_chinh_sach_id AS version_id FROM inserted i JOIN dbo.mghp_nhom_yeu_cau_giay_to n ON n.id=i.nhom_id UNION SELECT n.phien_ban_chinh_sach_id AS version_id FROM deleted i JOIN dbo.mghp_nhom_yeu_cau_giay_to n ON n.id=i.nhom_id) used JOIN dbo.mghp_phien_ban_chinh_sach p ON p.id=used.version_id WHERE p.thoi_diem_khoa IS NOT NULL OR EXISTS (SELECT 1 FROM dbo.mghp_ho_so h WHERE h.phien_ban_chinh_sach_id=p.id) OR EXISTS (SELECT 1 FROM dbo.mghp_chinh_sach_dot_xet b JOIN dbo.mghp_dot_xet d ON d.id=b.dot_xet_id WHERE b.phien_ban_chinh_sach_id=p.id AND d.thoi_diem_khoa_cau_hinh IS NOT NULL)) THROW 51052,N''Criteria/evidence configuration of a locked or used policy is immutable.'',1;
END;');

GO

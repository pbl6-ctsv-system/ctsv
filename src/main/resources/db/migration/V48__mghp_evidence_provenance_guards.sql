-- EL aggregate guards supplement V41. No legacy snapshot or migration checksum is changed.
ALTER TABLE dbo.mghp_nghia_vu_minh_chung ADD xac_nhan_su_dung_id bigint NULL REFERENCES dbo.mghp_xac_nhan_minh_chung(id);
GO
CREATE UNIQUE INDEX uq_el_confirmation_item ON dbo.mghp_xac_nhan_minh_chung(muc_bo_sung_id) WHERE thay_the_id IS NULL;
GO
CREATE TRIGGER dbo.tr_el_content_append_guard ON dbo.mghp_muc_phien_ban_bo_sung AFTER INSERT AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM inserted x JOIN dbo.mghp_phien_ban_noi_dung_bo_sung v ON v.id=x.phien_ban_id
 JOIN dbo.mghp_yeu_cau_bo_sung y ON y.id=v.yeu_cau_id
 LEFT JOIN dbo.mghp_phien_ban_noi_dung_bo_sung current_v ON current_v.id=y.phien_ban_noi_dung_id
 JOIN dbo.mghp_nghia_vu_minh_chung d ON d.id=x.nghia_vu_id
 WHERE d.ngu_canh_id<>y.ngu_canh_minh_chung_id OR y.thoi_diem_nhan_phan_hoi IS NOT NULL OR current_v.so_phien_ban>=v.so_phien_ban)
 THROW 51146,N'Cannot append to issued content or change its context.',1;
END;
GO
CREATE TRIGGER dbo.tr_el_item_chain_guard ON dbo.mghp_noi_dung_bo_sung AFTER INSERT,UPDATE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM inserted x JOIN dbo.mghp_yeu_cau_bo_sung y ON y.id=x.yeu_cau_bo_sung_id
 LEFT JOIN dbo.mghp_nghia_vu_minh_chung d ON d.id=x.nghia_vu_id
 LEFT JOIN dbo.mghp_muc_phien_ban_bo_sung m ON m.id=x.muc_phien_ban_id
 LEFT JOIN dbo.mghp_phien_ban_noi_dung_bo_sung rev ON rev.id=m.phien_ban_id
 LEFT JOIN dbo.mghp_giay_to_ho_so doc ON doc.id=x.giay_to_tra_loi_id
 LEFT JOIN dbo.mghp_phien_ban_ho_so sub ON sub.id=doc.phien_ban_ho_so_id
 WHERE y.ngu_canh_minh_chung_id IS NOT NULL AND
 (d.id IS NULL OR d.ngu_canh_id<>y.ngu_canh_minh_chung_id OR d.giay_to_bat_buoc_id<>x.giay_to_bat_buoc_id
 OR x.hoc_ky_ap_dung_id<>y.hoc_ky_minh_chung_id OR m.nghia_vu_id<>d.id OR rev.yeu_cau_id<>y.id
 OR x.cach_phan_hoi IS NOT NULL AND (x.cach_phan_hoi NOT IN(N'missing',N'provided',N'reused')
 OR x.cach_phan_hoi=N'missing' AND x.giay_to_tra_loi_id IS NOT NULL
 OR x.cach_phan_hoi<>N'missing' AND (doc.id IS NULL OR sub.yeu_cau_bo_sung_id<>y.id OR sub.phien_ban_noi_dung_id<>y.phien_ban_noi_dung_id))))
 THROW 51147,N'EL item/receipt must belong to its request, content and document snapshot.',1;
 IF EXISTS(SELECT 1 FROM inserted x JOIN dbo.mghp_yeu_cau_bo_sung y ON y.id=x.yeu_cau_bo_sung_id
 WHERE y.ngu_canh_minh_chung_id IS NOT NULL AND x.ket_qua_xu_ly=N'satisfied' AND NOT EXISTS(
 SELECT 1 FROM dbo.mghp_xac_nhan_minh_chung v WHERE v.muc_bo_sung_id=x.id AND v.giay_to_id=x.giay_to_tra_loi_id AND v.ket_qua=N'satisfied'
 AND 4=(SELECT COUNT(*) FROM dbo.mghp_can_cu_xac_nhan_minh_chung b JOIN dbo.mghp_ket_qua_kiem_tra_giay_to c ON c.id=b.kiem_tra_id
 WHERE b.xac_nhan_id=v.id AND b.loai_kiem_tra IN(N'form',N'content',N'validity',N'subject') AND c.ket_qua=N'pass')
 AND (JSON_VALUE(v.quy_tac_ap_dung,'$.hardCopy')<>N'true' OR EXISTS(SELECT 1 FROM dbo.mghp_can_cu_xac_nhan_minh_chung b
 JOIN dbo.mghp_ket_qua_kiem_tra_giay_to c ON c.id=b.kiem_tra_id WHERE b.xac_nhan_id=v.id AND b.loai_kiem_tra=N'hard_copy' AND c.ket_qua=N'pass'))))
 THROW 51148,N'Satisfied EL item requires its final verified document and exact checks.',1;
END;
GO
CREATE TRIGGER dbo.tr_el_basis_append_guard ON dbo.mghp_can_cu_xac_nhan_minh_chung AFTER INSERT AS
BEGIN
 IF EXISTS(SELECT 1 FROM inserted b JOIN dbo.mghp_xac_nhan_minh_chung v ON v.id=b.xac_nhan_id
 JOIN dbo.mghp_noi_dung_bo_sung x ON x.id=v.muc_bo_sung_id
 WHERE x.ket_qua_xu_ly IN(N'satisfied',N'unsatisfied') OR EXISTS(SELECT 1 FROM dbo.mghp_thanh_phan_nguon_chot s WHERE s.xac_nhan_id=v.id))
 THROW 51149,N'Cannot add checks to a finalized verification.',1;
END;
GO
CREATE TRIGGER dbo.tr_el_request_chain_guard ON dbo.mghp_yeu_cau_bo_sung AFTER INSERT,UPDATE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM inserted y JOIN dbo.mghp_phien_ban_ho_so base ON base.id=y.phien_ban_lam_co_so_id
 WHERE y.ngu_canh_minh_chung_id IS NOT NULL AND (base.ho_so_id<>y.ho_so_id OR y.trang_thai=N'responded' AND
 (NOT EXISTS(SELECT 1 FROM dbo.mghp_phien_ban_ho_so s WHERE s.yeu_cau_bo_sung_id=y.id AND s.ngu_canh_minh_chung_id=y.ngu_canh_minh_chung_id AND s.phien_ban_noi_dung_id=y.phien_ban_noi_dung_id)
 OR EXISTS(SELECT 1 FROM dbo.mghp_noi_dung_bo_sung x WHERE x.yeu_cau_bo_sung_id=y.id AND x.cach_phan_hoi IS NULL))))
 THROW 51150,N'EL response must pin its complete official receipt set.',1;
END;
GO
CREATE TRIGGER dbo.tr_el_seal_append_guard ON dbo.mghp_nguon_chot_dot AFTER INSERT AS
BEGIN
 IF EXISTS(SELECT 1 FROM inserted s JOIN dbo.mghp_dot_xet d ON d.id=s.dot_xet_id WHERE d.thoi_diem_dong_xet IS NOT NULL)
 THROW 51151,N'Cannot add sources to an already sealed round.',1;
END;
GO
CREATE TRIGGER dbo.tr_el_member_append_guard ON dbo.mghp_thanh_phan_nguon_chot AFTER INSERT AS
BEGIN
 IF EXISTS(SELECT 1 FROM inserted m JOIN dbo.mghp_nguon_chot_dot s ON s.id=m.nguon_chot_id JOIN dbo.mghp_dot_xet d ON d.id=s.dot_xet_id
 LEFT JOIN dbo.mghp_danh_gia_dieu_kien e ON e.id=m.danh_gia_id
 WHERE d.thoi_diem_dong_xet IS NOT NULL OR e.dot_xet_id<>s.dot_xet_id OR e.qua_trinh_hoc_id<>s.qua_trinh_hoc_id OR e.hoc_ky_ap_dung_id<>s.hoc_ky_id OR e.ma_pham_vi<>s.ma_pham_vi
 OR m.ngu_canh_id IS NOT NULL AND NOT EXISTS(SELECT 1 FROM dbo.mghp_ngu_canh_cap_nhat_minh_chung c WHERE c.id=m.ngu_canh_id AND c.dot_xet_id=s.dot_xet_id))
 THROW 51152,N'Sealed member must belong to the exact round and benefit group.',1;
END;

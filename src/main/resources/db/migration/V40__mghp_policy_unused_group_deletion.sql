-- Complete unused aggregate deletion; existing group INSERT/UPDATE protection remains unchanged.
EXEC (N'CREATE OR ALTER TRIGGER [dbo].[tr_mghp_nhom_yeu_cau_giay_to_locked_policy] ON [dbo].[mghp_nhom_yeu_cau_giay_to] AFTER INSERT, UPDATE AS
BEGIN
SET NOCOUNT ON;
IF EXISTS (SELECT 1 FROM (SELECT i.phien_ban_chinh_sach_id AS version_id FROM inserted i UNION SELECT i.phien_ban_chinh_sach_id AS version_id FROM deleted i) used JOIN dbo.mghp_phien_ban_chinh_sach p ON p.id=used.version_id WHERE p.thoi_diem_khoa IS NOT NULL OR EXISTS (SELECT 1 FROM dbo.mghp_ho_so h WHERE h.phien_ban_chinh_sach_id=p.id) OR EXISTS (SELECT 1 FROM dbo.mghp_chinh_sach_dot_xet b JOIN dbo.mghp_dot_xet d ON d.id=b.dot_xet_id WHERE b.phien_ban_chinh_sach_id=p.id AND d.thoi_diem_khoa_cau_hinh IS NOT NULL)) THROW 51052,N''Criteria/evidence configuration of a locked or used policy is immutable.'',1;
END;');


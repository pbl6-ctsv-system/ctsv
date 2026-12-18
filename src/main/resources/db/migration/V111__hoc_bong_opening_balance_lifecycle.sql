-- Opening balances remain in the existing per-group/per-semester fund root.
-- No backfill, rewrite of fund versions/results, or automatic carry-over.
CREATE OR ALTER TRIGGER dbo.tr_hb_opening_balance_lifecycle ON dbo.kkht_nhom_quy AFTER INSERT,UPDATE,DELETE AS
BEGIN
 SET NOCOUNT ON;
 -- Pointer publication does not edit an opening balance. Compare nullable values exactly.
 IF NOT EXISTS(
  SELECT 1 FROM inserted i FULL JOIN deleted d ON d.id=i.id
  WHERE COALESCE(i.nhom_ctdt_id,d.nhom_ctdt_id) IS NOT NULL AND
   (i.id IS NULL OR d.id IS NULL OR EXISTS(
    SELECT i.so_du_ky_truoc,CONVERT(varbinary(max),i.can_cu_so_du)
    EXCEPT SELECT d.so_du_ky_truoc,CONVERT(varbinary(max),d.can_cu_so_du)))) RETURN;
 IF EXISTS(
  SELECT 1 FROM inserted i FULL JOIN deleted d ON d.id=i.id
  JOIN dbo.kkht_dot_xet r ON r.hoc_ky_foundation_id=COALESCE(i.hoc_ky_id,d.hoc_ky_id)
  JOIN dbo.kkht_nhom_pham_vi s ON s.pham_vi_id=r.pham_vi_hien_tai_id AND s.nhom_ctdt_id=COALESCE(i.nhom_ctdt_id,d.nhom_ctdt_id)
  WHERE r.trang_thai IN(N'reviewing',N'confirmed') AND
   (i.id IS NULL OR d.id IS NULL OR EXISTS(
    SELECT i.so_du_ky_truoc,CONVERT(varbinary(max),i.can_cu_so_du)
    EXCEPT SELECT d.so_du_ky_truoc,CONVERT(varbinary(max),d.can_cu_so_du))))
  THROW 51998,'OPENING_BALANCE_REVIEW_OR_FINAL_LOCKED',1;
 IF EXISTS(
  SELECT 1 FROM inserted i FULL JOIN deleted d ON d.id=i.id
  JOIN dbo.kkht_lan_xet r ON r.hoc_ky_id=COALESCE(i.hoc_ky_id,d.hoc_ky_id) AND r.dang_hoat_dong=1
  CROSS APPLY OPENJSON(r.can_cu_du_lieu,'$.groups') WITH(groupId bigint '$.groupId') g
  WHERE g.groupId=COALESCE(i.nhom_ctdt_id,d.nhom_ctdt_id) AND
   (i.id IS NULL OR d.id IS NULL OR EXISTS(
    SELECT i.so_du_ky_truoc,CONVERT(varbinary(max),i.can_cu_so_du)
    EXCEPT SELECT d.so_du_ky_truoc,CONVERT(varbinary(max),d.can_cu_so_du))))
  THROW 51998,'OPENING_BALANCE_RUN_ACTIVE',1;
END;
GO

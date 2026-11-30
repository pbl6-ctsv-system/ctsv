-- Correct the error distinction without changing the already-applied V43 migration/history.
ALTER TRIGGER dbo.tr_kkht_rule_inheritance ON dbo.kkht_phien_ban_quy_tac
AFTER INSERT,UPDATE AS
BEGIN
    SET NOCOUNT ON;
    IF EXISTS(SELECT 1 FROM inserted i JOIN dbo.kkht_phien_ban_quy_tac p WITH(UPDLOCK,HOLDLOCK) ON p.id=i.ke_thua_tu_id
       WHERE i.dinh_dang_quy_tac<>2 OR p.dinh_dang_quy_tac<>2 OR p.phien_ban>=i.phien_ban OR p.id=i.id)
       THROW 51951,N'Invalid rule inheritance.',1;
    IF EXISTS(SELECT 1 FROM inserted i JOIN deleted d ON d.id=i.id
       WHERE i.dinh_dang_quy_tac<>d.dinh_dang_quy_tac OR EXISTS(
         SELECT CONVERT(varbinary(max),i.so_quyet_dinh),i.ke_thua_tu_id
         EXCEPT SELECT CONVERT(varbinary(max),d.so_quyet_dinh),d.ke_thua_tu_id))
       THROW 51951,N'Rule format, decision and parent identity are immutable.',1;
    DECLARE @content_changes TABLE(id bigint PRIMARY KEY,used bit NOT NULL);
    INSERT @content_changes(id,used)
    SELECT i.id,CASE WHEN d.da_su_dung_luc IS NOT NULL OR i.da_su_dung_luc IS NOT NULL THEN 1 ELSE 0 END
    FROM inserted i JOIN deleted d ON d.id=i.id WHERE EXISTS(
         SELECT CONVERT(varbinary(max),i.can_cu),i.hieu_luc_tu,i.hieu_luc_den,
           CONVERT(varbinary(max),i.dieu_kien_json),CONVERT(varbinary(max),i.muc_abc_json),
           CONVERT(varbinary(max),i.thu_tu_uu_tien_json),CONVERT(varbinary(max),i.can_cu_hoc_phi_json),
           CONVERT(varbinary(max),i.quy_tac_bang_diem_json),i.ty_le_suat_cuoi,CONVERT(varbinary(max),i.cach_cap_suat_cuoi)
         EXCEPT
         SELECT CONVERT(varbinary(max),d.can_cu),d.hieu_luc_tu,d.hieu_luc_den,
           CONVERT(varbinary(max),d.dieu_kien_json),CONVERT(varbinary(max),d.muc_abc_json),
           CONVERT(varbinary(max),d.thu_tu_uu_tien_json),CONVERT(varbinary(max),d.can_cu_hoc_phi_json),
           CONVERT(varbinary(max),d.quy_tac_bang_diem_json),d.ty_le_suat_cuoi,CONVERT(varbinary(max),d.cach_cap_suat_cuoi));
    IF EXISTS(SELECT 1 FROM @content_changes WHERE used=1)
       THROW 51950,N'Used rule versions and their first-use metadata are immutable.',1;
    IF EXISTS(SELECT 1 FROM @content_changes x JOIN dbo.kkht_phien_ban_quy_tac c WITH(UPDLOCK,HOLDLOCK) ON c.ke_thua_tu_id=x.id)
       THROW 51952,N'Parent rule content is immutable while descendants exist.',1;
END;
GO

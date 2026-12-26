-- Owner-approved draft deletion. Published forms, metadata and command receipts remain immutable.
-- No table, permission, account or historical migration changes.
SET NOCOUNT ON;
SET XACT_ABORT ON;
GO
ALTER TRIGGER dbo.tr_hb_form_immutable ON dbo.hb_form_phien_ban AFTER INSERT,UPDATE,DELETE AS
BEGIN
    SET NOCOUNT ON;
    IF EXISTS(SELECT 1 FROM deleted d LEFT JOIN inserted i ON i.id=d.id
        WHERE (i.id IS NULL AND d.trang_thai<>'NHAP') OR
          (i.id IS NOT NULL AND (d.trang_thai='PHAT_HANH' OR EXISTS(
            SELECT i.ma_form,i.loai_form,i.phien_ban,i.phien_cha_id,i.nguoi_tao_id,i.tao_luc
            EXCEPT SELECT d.ma_form,d.loai_form,d.phien_ban,d.phien_cha_id,d.nguoi_tao_id,d.tao_luc))))
        THROW 52132,'HB_FORM_IMMUTABLE',1;
    IF EXISTS(SELECT 1 FROM inserted i LEFT JOIN deleted d ON d.id=i.id
        WHERE (d.id IS NULL AND i.trang_thai<>'NHAP') OR
        (i.phien_cha_id IS NOT NULL AND NOT EXISTS(SELECT 1 FROM dbo.hb_form_phien_ban p
            WHERE p.id=i.phien_cha_id AND p.ma_form=i.ma_form AND p.loai_form=i.loai_form
              AND p.trang_thai='PHAT_HANH' AND p.phien_ban<i.phien_ban)))
        THROW 52132,'HB_FORM_PARENT_REQUIRED',1;
END;
GO

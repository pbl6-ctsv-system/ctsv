-- T03.3g: existing roots retain nullable choices and input revision0; no policy backfill.
ALTER TABLE dbo.kkht_dot_xet ADD ap_dung_dieu_kien_tot_nghiep bit NULL,loc_loai_ctdt nvarchar(16) NULL,
    phien_ban_dau_vao int NOT NULL CONSTRAINT df_kkht_round_input_revision DEFAULT(0);
GO
ALTER TABLE dbo.kkht_dot_xet WITH CHECK ADD CONSTRAINT ck_kkht_round_input_configuration CHECK(
    (phien_ban_dau_vao=0 AND ap_dung_dieu_kien_tot_nghiep IS NULL AND loc_loai_ctdt IS NULL) OR
    (phien_ban_dau_vao>=1 AND ap_dung_dieu_kien_tot_nghiep IS NOT NULL AND loc_loai_ctdt IS NOT NULL
      AND loc_loai_ctdt COLLATE Latin1_General_100_BIN2 IN(N'CN',N'KS',N'KHONG_LOC') AND quy_tac_id IS NOT NULL AND pham_vi_hien_tai_id IS NOT NULL));
GO
CREATE TRIGGER dbo.tr_kkht_round_input_configuration ON dbo.kkht_dot_xet
AFTER INSERT,UPDATE AS
BEGIN
    SET NOCOUNT ON;
    -- A root is staged at0 before its child snapshot exists, then finalized in the same TX.
    IF EXISTS(SELECT 1 FROM inserted i JOIN dbo.kkht_pham_vi_dot s WITH(HOLDLOCK) ON s.id=i.pham_vi_hien_tai_id
      WHERE (i.phien_ban_dau_vao>=1 AND (s.dinh_dang_pham_vi<>3 OR s.dot_xet_id<>i.id))
         OR (i.phien_ban_dau_vao=0 AND s.dinh_dang_pham_vi=3))
      THROW 51953,N'Round input requires its own programme scope and complete configuration.',1;
    IF EXISTS(SELECT 1 FROM inserted i JOIN dbo.kkht_phien_ban_quy_tac p WITH(HOLDLOCK) ON p.id=i.quy_tac_id
      WHERE i.phien_ban_dau_vao>=1 AND p.dinh_dang_quy_tac<>2)
      THROW 51953,N'Round input requires rule format2.',1;
    IF EXISTS(SELECT 1 FROM inserted i JOIN deleted d ON d.id=i.id
      WHERE i.phien_ban_dau_vao<d.phien_ban_dau_vao OR
       (EXISTS(SELECT i.pham_vi_hien_tai_id,i.quy_tac_id,i.ap_dung_dieu_kien_tot_nghiep,CONVERT(varbinary(max),i.loc_loai_ctdt)
          EXCEPT SELECT d.pham_vi_hien_tai_id,d.quy_tac_id,d.ap_dung_dieu_kien_tot_nghiep,CONVERT(varbinary(max),d.loc_loai_ctdt))
         AND (i.phien_ban_dau_vao>0 OR d.phien_ban_dau_vao>0)
         AND CONVERT(bigint,i.phien_ban_dau_vao)<>CONVERT(bigint,d.phien_ban_dau_vao)+1) OR
       (NOT EXISTS(SELECT i.pham_vi_hien_tai_id,i.quy_tac_id,i.ap_dung_dieu_kien_tot_nghiep,CONVERT(varbinary(max),i.loc_loai_ctdt)
          EXCEPT SELECT d.pham_vi_hien_tai_id,d.quy_tac_id,d.ap_dung_dieu_kien_tot_nghiep,CONVERT(varbinary(max),d.loc_loai_ctdt))
         AND i.phien_ban_dau_vao<>d.phien_ban_dau_vao))
      THROW 51954,N'Input revision must increase exactly once per input change.',1;
END;
GO

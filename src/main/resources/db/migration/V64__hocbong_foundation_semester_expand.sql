-- HSI-04 expand only: old IDs/aliases/rows/JSON/hash remain untouched.
ALTER TABLE dbo.kkht_dot_xet ADD hoc_ky_foundation_id bigint NULL;
GO
ALTER TABLE dbo.kkht_dot_xet DROP CONSTRAINT uq_kkht_dot_xet_hoc_ky_so_dot;
ALTER TABLE dbo.kkht_dot_xet ALTER COLUMN hoc_ky_id bigint NULL;
ALTER TABLE dbo.kkht_dot_xet ALTER COLUMN anh_xa_ky_nguon_id bigint NULL;
ALTER TABLE dbo.kkht_dot_xet WITH CHECK ADD
 CONSTRAINT fk_kkht_round_foundation_semester FOREIGN KEY(hoc_ky_foundation_id) REFERENCES dbo.hoc_ky(id),
 CONSTRAINT ck_kkht_round_semester_domain CHECK(
  (hoc_ky_foundation_id IS NULL AND hoc_ky_id IS NOT NULL AND anh_xa_ky_nguon_id IS NOT NULL) OR
  (hoc_ky_foundation_id IS NOT NULL AND hoc_ky_id IS NULL AND anh_xa_ky_nguon_id IS NULL AND bo_du_lieu_hien_tai_id IS NULL));
CREATE UNIQUE INDEX uq_kkht_dot_xet_hoc_ky_so_dot ON dbo.kkht_dot_xet(hoc_ky_id,so_dot) WHERE hoc_ky_id IS NOT NULL;
CREATE UNIQUE INDEX uq_kkht_round_foundation_number ON dbo.kkht_dot_xet(hoc_ky_foundation_id,so_dot) WHERE hoc_ky_foundation_id IS NOT NULL;
ALTER TABLE dbo.kkht_pham_vi_dot DROP CONSTRAINT ck_kkht_pham_vi_dot_format,ck_kkht_pham_vi_dot_membership;
ALTER TABLE dbo.kkht_pham_vi_dot WITH CHECK ADD
 CONSTRAINT ck_kkht_pham_vi_dot_format CHECK(dinh_dang_pham_vi IN(1,2,3,4)),
 CONSTRAINT ck_kkht_pham_vi_dot_membership CHECK(
  (dinh_dang_pham_vi IN(1,2,4) AND phien_thanh_vien_nguon IS NULL) OR
  (dinh_dang_pham_vi=3 AND phien_thanh_vien_nguon IS NOT NULL AND DATALENGTH(phien_thanh_vien_nguon)=43
    AND phien_thanh_vien_nguon COLLATE Latin1_General_100_BIN2 NOT LIKE '%[^A-Za-z0-9_-]%'));
ALTER TABLE dbo.kkht_nhom_pham_vi DROP CONSTRAINT ck_kkht_nhom_pham_vi_format,ck_kkht_nhom_pham_vi_identity,ck_kkht_nhom_pham_vi_count;
ALTER TABLE dbo.kkht_nhom_pham_vi ALTER COLUMN so_sv_nguon int NULL;
ALTER TABLE dbo.kkht_nhom_pham_vi WITH CHECK ADD
 CONSTRAINT ck_kkht_nhom_pham_vi_format CHECK(dinh_dang_pham_vi IN(1,2,3,4)),
 CONSTRAINT ck_kkht_nhom_pham_vi_count CHECK(
  (dinh_dang_pham_vi IN(1,2,3) AND so_sv_nguon IS NOT NULL AND so_sv_nguon>=0) OR
  (dinh_dang_pham_vi=4 AND so_sv_nguon IS NULL)),
 CONSTRAINT ck_kkht_nhom_pham_vi_identity CHECK(
  (dinh_dang_pham_vi=1 AND khoa_hoc_id IS NOT NULL AND nganh_noi_bo_id IS NOT NULL
    AND nganh_quoc_gia_id IS NULL AND chuong_trinh_dao_tao_id IS NULL
    AND loai_ctdt_snapshot IS NULL AND hoc_ky_bat_dau_ctdt_id IS NULL AND ma_ky_bat_dau_ctdt_snapshot IS NULL) OR
  (dinh_dang_pham_vi=2 AND khoa_hoc_id IS NOT NULL AND nganh_noi_bo_id IS NULL
    AND nganh_quoc_gia_id IS NOT NULL AND chuong_trinh_dao_tao_id IS NOT NULL
    AND loai_ctdt_snapshot IS NULL AND hoc_ky_bat_dau_ctdt_id IS NULL AND ma_ky_bat_dau_ctdt_snapshot IS NULL) OR
  (dinh_dang_pham_vi IN(3,4) AND khoa_hoc_id IS NULL AND ma_khoa_snapshot IS NULL AND nganh_noi_bo_id IS NULL
    AND nganh_quoc_gia_id IS NOT NULL AND chuong_trinh_dao_tao_id IS NOT NULL
    AND hoc_ky_bat_dau_ctdt_id IS NOT NULL AND ma_ky_bat_dau_ctdt_snapshot IS NOT NULL
    AND (ma_ky_bat_dau_ctdt_snapshot COLLATE Latin1_General_100_BIN2 LIKE '[0-9][0-9]10'
      OR ma_ky_bat_dau_ctdt_snapshot COLLATE Latin1_General_100_BIN2 LIKE '[0-9][0-9]20'
      OR ma_ky_bat_dau_ctdt_snapshot COLLATE Latin1_General_100_BIN2 LIKE '[0-9][0-9]21')
    AND (loai_ctdt_snapshot IS NULL OR loai_ctdt_snapshot COLLATE Latin1_General_100_BIN2 IN(N'CN',N'KS'))));
CREATE UNIQUE INDEX uq_kkht_nhom_pham_vi_v4 ON dbo.kkht_nhom_pham_vi(pham_vi_id,chuong_trinh_dao_tao_id) WHERE dinh_dang_pham_vi=4;
GO
CREATE OR ALTER TRIGGER dbo.tr_kkht_round_input_configuration ON dbo.kkht_dot_xet
AFTER INSERT,UPDATE AS
BEGIN
    SET NOCOUNT ON;
    -- A root is staged at0 before its child snapshot exists, then finalized in the same TX.
    IF EXISTS(SELECT 1 FROM inserted i JOIN dbo.kkht_pham_vi_dot s WITH(HOLDLOCK) ON s.id=i.pham_vi_hien_tai_id
      WHERE (i.phien_ban_dau_vao>=1 AND (s.dinh_dang_pham_vi<>CASE WHEN i.hoc_ky_foundation_id IS NULL THEN 3 ELSE 4 END OR s.dot_xet_id<>i.id))
         OR (i.phien_ban_dau_vao=0 AND s.dinh_dang_pham_vi IN(3,4)))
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

CREATE TRIGGER dbo.tr_kkht_round_semester_domain ON dbo.kkht_dot_xet AFTER UPDATE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM inserted i JOIN deleted d ON d.id=i.id WHERE
   EXISTS(SELECT i.hoc_ky_foundation_id EXCEPT SELECT d.hoc_ky_foundation_id))
  THROW 51961,N'Round semester domain and canonical semester are immutable.',1;
END;
GO

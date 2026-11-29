-- T03.3d-fix: new format3 is programme based; all format1/2 rows and Foundation DDL stay intact.
ALTER TABLE dbo.kkht_pham_vi_dot DROP CONSTRAINT ck_kkht_pham_vi_dot_format;
ALTER TABLE dbo.kkht_pham_vi_dot ADD phien_thanh_vien_nguon varchar(43) NULL;
ALTER TABLE dbo.kkht_nhom_pham_vi DROP CONSTRAINT ck_kkht_nhom_pham_vi_format,ck_kkht_nhom_pham_vi_identity;
ALTER TABLE dbo.kkht_nhom_pham_vi ALTER COLUMN khoa_hoc_id bigint NULL;
ALTER TABLE dbo.kkht_nhom_pham_vi ADD loai_ctdt_snapshot nvarchar(2) NULL,
    hoc_ky_bat_dau_ctdt_id bigint NULL,ma_ky_bat_dau_ctdt_snapshot varchar(4) NULL;
GO
ALTER TABLE dbo.kkht_pham_vi_dot WITH CHECK ADD
    CONSTRAINT ck_kkht_pham_vi_dot_format CHECK(dinh_dang_pham_vi IN(1,2,3)),
    CONSTRAINT ck_kkht_pham_vi_dot_membership CHECK(
        (dinh_dang_pham_vi IN(1,2) AND phien_thanh_vien_nguon IS NULL) OR
        (dinh_dang_pham_vi=3 AND phien_thanh_vien_nguon IS NOT NULL AND DATALENGTH(phien_thanh_vien_nguon)=43
          AND phien_thanh_vien_nguon COLLATE Latin1_General_100_BIN2 NOT LIKE '%[^A-Za-z0-9_-]%'));
ALTER TABLE dbo.kkht_nhom_pham_vi WITH CHECK ADD
    CONSTRAINT ck_kkht_nhom_pham_vi_format CHECK(dinh_dang_pham_vi IN(1,2,3)),
    CONSTRAINT ck_kkht_nhom_pham_vi_identity CHECK(
      (dinh_dang_pham_vi=1 AND khoa_hoc_id IS NOT NULL AND nganh_noi_bo_id IS NOT NULL
        AND nganh_quoc_gia_id IS NULL AND chuong_trinh_dao_tao_id IS NULL
        AND loai_ctdt_snapshot IS NULL AND hoc_ky_bat_dau_ctdt_id IS NULL AND ma_ky_bat_dau_ctdt_snapshot IS NULL) OR
      (dinh_dang_pham_vi=2 AND khoa_hoc_id IS NOT NULL AND nganh_noi_bo_id IS NULL
        AND nganh_quoc_gia_id IS NOT NULL AND chuong_trinh_dao_tao_id IS NOT NULL
        AND loai_ctdt_snapshot IS NULL AND hoc_ky_bat_dau_ctdt_id IS NULL AND ma_ky_bat_dau_ctdt_snapshot IS NULL) OR
      (dinh_dang_pham_vi=3 AND khoa_hoc_id IS NULL AND ma_khoa_snapshot IS NULL AND nganh_noi_bo_id IS NULL
        AND nganh_quoc_gia_id IS NOT NULL AND chuong_trinh_dao_tao_id IS NOT NULL
        AND hoc_ky_bat_dau_ctdt_id IS NOT NULL AND ma_ky_bat_dau_ctdt_snapshot IS NOT NULL
        AND (ma_ky_bat_dau_ctdt_snapshot COLLATE Latin1_General_100_BIN2 LIKE '[0-9][0-9]10'
          OR ma_ky_bat_dau_ctdt_snapshot COLLATE Latin1_General_100_BIN2 LIKE '[0-9][0-9]20'
          OR ma_ky_bat_dau_ctdt_snapshot COLLATE Latin1_General_100_BIN2 LIKE '[0-9][0-9]21')
        AND (loai_ctdt_snapshot IS NULL OR loai_ctdt_snapshot COLLATE Latin1_General_100_BIN2 IN(N'CN',N'KS')))),
    CONSTRAINT fk_kkht_nhom_pham_vi_programme_start FOREIGN KEY(hoc_ky_bat_dau_ctdt_id) REFERENCES dbo.hoc_ky(id);
CREATE UNIQUE INDEX uq_kkht_nhom_pham_vi_v3 ON dbo.kkht_nhom_pham_vi(pham_vi_id,chuong_trinh_dao_tao_id)
    WHERE dinh_dang_pham_vi=3;
-- Existing parent+format FK, legacy filtered indexes, root pointer, UTC/count and append-only stay.

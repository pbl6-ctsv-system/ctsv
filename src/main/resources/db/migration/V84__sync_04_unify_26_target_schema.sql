-- migrationBatch: SYNC-M1 finalization (SYNC-04 unification across all 25 synced target tables).
-- Keeps V1..V83 immutable. Unifies:
--   1. dbo.can_bo: fail-fast validation + backfill can_bo_ben_ngoai_id -> ma_dinh_danh_ben_ngoai,
--      then drops can_bo_ben_ngoai_id and 4 non-DaoTao columns (la_giang_vien, ma_gv, hoc_ham, so_dien_thoai).
--   2. dbo.phan_cong_co_van_lop: drops 3 non-DaoTao columns (vai_tro_co_van, hieu_luc_tu, hieu_luc_den).
--   3. dbo.don_vi: adds dang_hien_dien_nguon bit NOT NULL DEFAULT (1), backfills from
--      COALESCE(dang_hoat_dong_nguon, dang_hoat_dong, 1), and drops dang_hoat_dong & dang_hoat_dong_nguon.
SET NOCOUNT ON;
SET XACT_ABORT ON;

IF EXISTS (
    SELECT 1
    FROM dbo.can_bo WITH (UPDLOCK, HOLDLOCK)
    WHERE NULLIF(ma_dinh_danh_ben_ngoai, N'') IS NOT NULL
      AND NULLIF(can_bo_ben_ngoai_id, N'') IS NOT NULL
      AND ma_dinh_danh_ben_ngoai COLLATE Latin1_General_100_BIN2
          <> can_bo_ben_ngoai_id COLLATE Latin1_General_100_BIN2
)
    THROW 51401, N'V84 abort: dbo.can_bo has conflicting ma_dinh_danh_ben_ngoai and can_bo_ben_ngoai_id values.', 1;

IF EXISTS (
    SELECT he_thong_nguon_id,
           COALESCE(NULLIF(ma_dinh_danh_ben_ngoai, N''), NULLIF(can_bo_ben_ngoai_id, N'')) AS eff_id
    FROM dbo.can_bo WITH (UPDLOCK, HOLDLOCK)
    WHERE he_thong_nguon_id IS NOT NULL
      AND COALESCE(NULLIF(ma_dinh_danh_ben_ngoai, N''), NULLIF(can_bo_ben_ngoai_id, N'')) IS NOT NULL
    GROUP BY he_thong_nguon_id,
             COALESCE(NULLIF(ma_dinh_danh_ben_ngoai, N''), NULLIF(can_bo_ben_ngoai_id, N''))
    HAVING COUNT(*) > 1
)
    THROW 51402, N'V84 abort: dbo.can_bo has duplicate (he_thong_nguon_id, ma_dinh_danh_ben_ngoai) after backfill.', 1;

UPDATE dbo.can_bo
SET ma_dinh_danh_ben_ngoai = NULL
WHERE ma_dinh_danh_ben_ngoai = N'';

UPDATE dbo.can_bo
SET ma_dinh_danh_ben_ngoai = can_bo_ben_ngoai_id
WHERE ma_dinh_danh_ben_ngoai IS NULL
  AND can_bo_ben_ngoai_id IS NOT NULL
  AND can_bo_ben_ngoai_id <> N'';

ALTER TABLE dbo.can_bo
    DROP COLUMN [can_bo_ben_ngoai_id],
                [la_giang_vien],
                [ma_gv],
                [hoc_ham],
                [so_dien_thoai];

ALTER TABLE dbo.phan_cong_co_van_lop
    DROP CONSTRAINT [ck_phan_cong_co_van_lop_hieu_luc_tu_order];

ALTER TABLE dbo.phan_cong_co_van_lop
    DROP COLUMN [vai_tro_co_van],
                [hieu_luc_tu],
                [hieu_luc_den];

ALTER TABLE dbo.don_vi
    ADD [dang_hien_dien_nguon] bit NOT NULL
        CONSTRAINT [df_don_vi_dang_hien_dien_nguon] DEFAULT (1);
GO
UPDATE dbo.don_vi
SET [dang_hien_dien_nguon] = COALESCE([dang_hoat_dong_nguon], [dang_hoat_dong], 1);

ALTER TABLE dbo.don_vi
    DROP COLUMN [dang_hoat_dong],
                [dang_hoat_dong_nguon];
GO

-- Student positions now have an independent class/semester assignment.
ALTER TABLE dbo.sinh_vien DROP COLUMN ma_chuc_vu_nguon;
DROP TABLE dbo.diem_mien, dbo.tien_do_sinh_vien;

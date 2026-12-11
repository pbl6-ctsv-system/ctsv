-- SYNC-04 / migrationBatch: SYNC-M1.
-- Additive sync metadata & presence columns for dbo.can_bo and dbo.phan_cong_co_van_lop.
-- Preserves V1..V82, local columns (la_giang_vien, nguoi_dung_id, can_bo_ben_ngoai_id, ...)
-- and existing dbo.sinh_vien.ma_chuc_vu_nguon (V30). Five read indexes (section 5.3) belong to SYNC-06.

ALTER TABLE [dbo].[can_bo] ADD
    [ma_dinh_danh_ben_ngoai] nvarchar(128) NULL,
    [dang_hien_dien_nguon] bit NOT NULL CONSTRAINT [df_can_bo_source_presence] DEFAULT (1),
    [sha256_ban_ghi_nguon] varchar(64) NULL,
    [phien_ban_anh_xa] nvarchar(128) NULL,
    [trang_thai_chuan_hoa] nvarchar(128) NULL,
    [loi_chuan_hoa] nvarchar(max) NULL;
GO

CREATE UNIQUE NONCLUSTERED INDEX [uq_can_bo_he_thong_nguon_id_ma_dinh_danh_ben_ngoai_filtered]
    ON [dbo].[can_bo] ([he_thong_nguon_id], [ma_dinh_danh_ben_ngoai])
    WHERE [he_thong_nguon_id] IS NOT NULL AND [ma_dinh_danh_ben_ngoai] IS NOT NULL;
GO

ALTER TABLE [dbo].[phan_cong_co_van_lop] ADD
    [dang_hien_dien_nguon] bit NOT NULL CONSTRAINT [df_phan_cong_co_van_lop_source_presence] DEFAULT (1);
GO

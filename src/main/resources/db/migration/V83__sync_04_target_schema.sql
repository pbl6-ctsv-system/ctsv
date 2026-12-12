-- SYNC-04 / migrationBatch: SYNC-M1.
-- Additive sync metadata & presence columns for dbo.can_bo and dbo.phan_cong_co_van_lop.
-- Student positions move to independent class and semester assignments. V84 retires the V30 column.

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

CREATE TABLE dbo.phan_cong_lop (
    id bigint IDENTITY(1,1) NOT NULL CONSTRAINT pk_phan_cong_lop PRIMARY KEY,
    he_thong_nguon_id bigint NOT NULL CONSTRAINT fk_phan_cong_lop_nguon REFERENCES dbo.he_thong_ngoai(id),
    ma_dinh_danh_ben_ngoai nvarchar(128) NOT NULL,
    lop_id bigint NOT NULL CONSTRAINT fk_phan_cong_lop_lop REFERENCES dbo.lop_sinh_hoat(id),
    hoc_ky_id bigint NOT NULL CONSTRAINT fk_phan_cong_lop_hoc_ky REFERENCES dbo.hoc_ky(id),
    sinh_vien_id bigint NOT NULL CONSTRAINT fk_phan_cong_lop_sinh_vien REFERENCES dbo.sinh_vien(id),
    ma_chuc_vu_nguon nvarchar(64) NOT NULL,
    ngay_gan_nguon nvarchar(512) NULL,
    nguoi_gan_nguon nvarchar(512) NULL,
    lop_id_goc_nguon nvarchar(512) NULL,
    hoc_ky_id_goc_nguon nvarchar(512) NULL,
    sinh_vien_id_goc_nguon nvarchar(512) NULL,
    thoi_diem_cap_nhat_nguon datetimeoffset(7) NULL,
    thoi_diem_dong_bo datetimeoffset(7) NULL,
    thoi_diem_tao datetimeoffset(7) NULL,
    thoi_diem_cap_nhat datetimeoffset(7) NULL,
    sha256_ban_ghi_nguon varchar(64) NULL,
    phien_ban_anh_xa nvarchar(128) NULL,
    trang_thai_chuan_hoa nvarchar(128) NULL,
    loi_chuan_hoa nvarchar(max) NULL,
    dang_hien_dien_nguon bit NOT NULL CONSTRAINT df_phan_cong_lop_presence DEFAULT (1),
    CONSTRAINT ck_phan_cong_lop_chuc_vu CHECK (LEN(TRIM(NCHAR(9)+NCHAR(10)+NCHAR(11)+NCHAR(12)+NCHAR(13)+N' ' FROM ma_chuc_vu_nguon)) > 0),
    CONSTRAINT uq_phan_cong_lop_nguon UNIQUE (he_thong_nguon_id, ma_dinh_danh_ben_ngoai)
);

-- A deleted assignment remains addressable by source ID when the source creates a replacement.
CREATE UNIQUE NONCLUSTERED INDEX uq_phan_cong_lop_assignment
    ON dbo.phan_cong_lop (he_thong_nguon_id, lop_id, hoc_ky_id, sinh_vien_id, ma_chuc_vu_nguon)
    WHERE dang_hien_dien_nguon = 1;

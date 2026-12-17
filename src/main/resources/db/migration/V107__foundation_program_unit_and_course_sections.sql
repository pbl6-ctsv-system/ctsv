-- SYNC V10 alignment: add ChuongTrinhDaoTao.khoa_quan_ly_id, create Foundation dbo.lop_hoc_phan
-- for CT-26 resource #27 (course-sections), and extend sync group bounds from 26 to 27.
-- V1..V106 remain untouched; no existing checkpoints, runs, or history rows are rewritten.
SET NOCOUNT ON;
SET XACT_ABORT ON;

-- 1. dbo.chuong_trinh_dao_tao: management faculty FK from DaoTao V10 Nganh.KhoaQLID
ALTER TABLE [dbo].[chuong_trinh_dao_tao]
    ADD [khoa_quan_ly_id] bigint NULL,
        [khoa_quan_ly_id_goc_nguon] nvarchar(512) NULL;

ALTER TABLE [dbo].[chuong_trinh_dao_tao] WITH CHECK ADD
    CONSTRAINT [fk_chuong_trinh_dao_tao_khoa_quan_ly_id]
        FOREIGN KEY ([khoa_quan_ly_id]) REFERENCES [dbo].[don_vi] ([id])
        ON DELETE NO ACTION ON UPDATE NO ACTION;

CREATE NONCLUSTERED INDEX [ix_chuong_trinh_dao_tao_khoa_quan_ly_id]
    ON [dbo].[chuong_trinh_dao_tao] ([khoa_quan_ly_id]);

-- 2. dbo.lop_hoc_phan: Foundation target table for resource #27 (course-sections <- DaoTao dbo.LopHocPhan)
CREATE TABLE [dbo].[lop_hoc_phan] (
    [id] bigint IDENTITY(1,1) NOT NULL,
    [he_thong_nguon_id] bigint NOT NULL,
    [ma_dinh_danh_ben_ngoai] nvarchar(128) NOT NULL,
    [ma_lop_hoc_phan] varchar(128) NOT NULL,
    [ten_lop_hoc_phan] nvarchar(300) NULL,
    [hoc_ky_id] bigint NOT NULL,
    [hoc_ky_id_goc_nguon] nvarchar(512) NULL,
    [can_bo_id] bigint NULL,
    [can_bo_id_goc_nguon] nvarchar(512) NULL,
    [hoc_phan_id] bigint NULL,
    [hoc_phan_id_goc_nguon] nvarchar(512) NULL,
    [ngay_cap_nhat_nguon] datetimeoffset(7) NOT NULL,
    [thoi_diem_cap_nhat_nguon] datetimeoffset(7) NULL,
    [thoi_diem_dong_bo] datetimeoffset(7) NULL,
    [thoi_diem_tao] datetimeoffset(7) NULL
        CONSTRAINT [df_lop_hoc_phan_thoi_diem_tao] DEFAULT (TODATETIMEOFFSET(SYSUTCDATETIME(), '+00:00')),
    [thoi_diem_cap_nhat] datetimeoffset(7) NULL,
    [sha256_ban_ghi_nguon] varchar(64) NULL,
    [phien_ban_anh_xa] nvarchar(128) NULL,
    [trang_thai_chuan_hoa] nvarchar(128) NULL,
    [loi_chuan_hoa] nvarchar(max) NULL,
    [dang_hien_dien_nguon] bit NOT NULL
        CONSTRAINT [df_lop_hoc_phan_dang_hien_dien_nguon] DEFAULT (1),
    CONSTRAINT [pk_lop_hoc_phan] PRIMARY KEY CLUSTERED ([id]),
    CONSTRAINT [ck_lop_hoc_phan_ma_nonblank] CHECK (LEN(TRIM(CHAR(9)+CHAR(10)+CHAR(11)+CHAR(12)+CHAR(13)+' ' FROM [ma_lop_hoc_phan])) >= 11),
    CONSTRAINT [fk_lop_hoc_phan_he_thong_nguon_id] FOREIGN KEY ([he_thong_nguon_id])
        REFERENCES [dbo].[he_thong_ngoai] ([id]) ON DELETE NO ACTION ON UPDATE NO ACTION,
    CONSTRAINT [fk_lop_hoc_phan_hoc_ky_id] FOREIGN KEY ([hoc_ky_id])
        REFERENCES [dbo].[hoc_ky] ([id]) ON DELETE NO ACTION ON UPDATE NO ACTION,
    CONSTRAINT [fk_lop_hoc_phan_can_bo_id] FOREIGN KEY ([can_bo_id])
        REFERENCES [dbo].[can_bo] ([id]) ON DELETE NO ACTION ON UPDATE NO ACTION,
    CONSTRAINT [fk_lop_hoc_phan_hoc_phan_id] FOREIGN KEY ([hoc_phan_id])
        REFERENCES [dbo].[hoc_phan] ([id]) ON DELETE NO ACTION ON UPDATE NO ACTION
);

CREATE UNIQUE NONCLUSTERED INDEX [uq_lop_hoc_phan_he_thong_nguon_id_ma_dinh_danh_ben_ngoai]
    ON [dbo].[lop_hoc_phan] ([he_thong_nguon_id], [ma_dinh_danh_ben_ngoai]);

CREATE NONCLUSTERED INDEX [ix_lop_hoc_phan_hoc_ky_can_bo]
    ON [dbo].[lop_hoc_phan] ([hoc_ky_id], [can_bo_id])
    INCLUDE ([ma_lop_hoc_phan], [dang_hien_dien_nguon]);

CREATE NONCLUSTERED INDEX [ix_lop_hoc_phan_hoc_phan_id]
    ON [dbo].[lop_hoc_phan] ([hoc_phan_id]);

CREATE NONCLUSTERED INDEX [ix_lop_hoc_phan_ma_lop_hoc_phan]
    ON [dbo].[lop_hoc_phan] ([he_thong_nguon_id], [ma_lop_hoc_phan])
    WHERE [dang_hien_dien_nguon] = 1;

-- 3. Extend sync group item count and DAG order bounds for 27-resource catalogue (companion to V102/V103)
ALTER TABLE [dbo].[dong_bo_goi] DROP CONSTRAINT [ck_dong_bo_goi_tong_so_muc];
ALTER TABLE [dbo].[dong_bo_goi] WITH CHECK ADD CONSTRAINT [ck_dong_bo_goi_tong_so_muc]
    CHECK ([tong_so_muc] >= 1 AND [tong_so_muc] <= 27);

ALTER TABLE [dbo].[dong_bo_goi_muc] DROP CONSTRAINT [ck_dong_bo_goi_muc_thu_tu];
ALTER TABLE [dbo].[dong_bo_goi_muc] WITH CHECK ADD CONSTRAINT [ck_dong_bo_goi_muc_thu_tu]
    CHECK ([thu_tu] >= 1 AND [thu_tu] <= 27);

-- migrationBatch: SYNC-M2 (Part 1 — SYNC-05 orchestration, readiness, dirty tracking & crash recovery).
-- Keeps V1..V84 immutable. 6 Filtered Covering Indexes (§5.3) remain owned by SYNC-06.
SET NOCOUNT ON;
SET XACT_ABORT ON;
SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;

CREATE TABLE dbo.dong_bo_goi (
    id uniqueidentifier NOT NULL,
    he_thong_nguon_id bigint NOT NULL,
    pham_vi nvarchar(32) NOT NULL,
    tai_nguyen_yeu_cau_json nvarchar(2000) NOT NULL,
    trang_thai nvarchar(16) NOT NULL,
    chu_so_huu uniqueidentifier NOT NULL,
    nguoi_kich_hoat_id bigint NULL,
    goi_goc_id uniqueidentifier NULL,
    ly_do nvarchar(500) NULL,
    tong_so_muc int NOT NULL,
    so_muc_thanh_cong int NOT NULL CONSTRAINT df_dong_bo_goi_thanh_cong DEFAULT (0),
    so_muc_that_bai int NOT NULL CONSTRAINT df_dong_bo_goi_that_bai DEFAULT (0),
    so_muc_bo_qua int NOT NULL CONSTRAINT df_dong_bo_goi_bo_qua DEFAULT (0),
    so_muc_gian_doan int NOT NULL CONSTRAINT df_dong_bo_goi_gian_doan DEFAULT (0),
    ma_loi nvarchar(64) NULL,
    chi_tiet_loi nvarchar(500) NULL,
    thoi_diem_tao datetimeoffset(7) NOT NULL CONSTRAINT df_dong_bo_goi_tao DEFAULT (TODATETIMEOFFSET(SYSUTCDATETIME(), '+00:00')),
    thoi_diem_bat_dau datetimeoffset(7) NOT NULL CONSTRAINT df_dong_bo_goi_bat_dau DEFAULT (TODATETIMEOFFSET(SYSUTCDATETIME(), '+00:00')),
    thoi_diem_ket_thuc datetimeoffset(7) NULL,
    CONSTRAINT pk_dong_bo_goi PRIMARY KEY CLUSTERED (id),
    CONSTRAINT fk_dong_bo_goi_nguon FOREIGN KEY (he_thong_nguon_id) REFERENCES dbo.he_thong_ngoai (id) ON DELETE NO ACTION ON UPDATE NO ACTION,
    CONSTRAINT fk_dong_bo_goi_nguoi_kich_hoat FOREIGN KEY (nguoi_kich_hoat_id) REFERENCES dbo.nguoi_dung (id) ON DELETE NO ACTION ON UPDATE NO ACTION,
    CONSTRAINT fk_dong_bo_goi_goi_goc FOREIGN KEY (goi_goc_id) REFERENCES dbo.dong_bo_goi (id) ON DELETE NO ACTION ON UPDATE NO ACTION,
    CONSTRAINT ck_dong_bo_goi_pham_vi CHECK (pham_vi IN (N'ALL', N'CUSTOM')),
    CONSTRAINT ck_dong_bo_goi_tai_nguyen_json CHECK (ISJSON(tai_nguyen_yeu_cau_json) = 1),
    CONSTRAINT ck_dong_bo_goi_trang_thai CHECK (trang_thai IN (N'RUNNING', N'SUCCESS', N'PARTIAL', N'FAILED', N'INTERRUPTED')),
    CONSTRAINT ck_dong_bo_goi_tong_so_muc CHECK (tong_so_muc >= 1 AND tong_so_muc <= 25),
    CONSTRAINT ck_dong_bo_goi_so_dem CHECK (
        so_muc_thanh_cong >= 0
        AND so_muc_that_bai >= 0
        AND so_muc_bo_qua >= 0
        AND so_muc_gian_doan >= 0
        AND (
            (trang_thai = N'RUNNING'
             AND (so_muc_thanh_cong + so_muc_that_bai + so_muc_bo_qua + so_muc_gian_doan) <= tong_so_muc)
            OR (trang_thai <> N'RUNNING'
                AND (so_muc_thanh_cong + so_muc_that_bai + so_muc_bo_qua + so_muc_gian_doan) = tong_so_muc)
        )
    ),
    CONSTRAINT ck_dong_bo_goi_ket_thuc CHECK (
        (trang_thai = N'RUNNING' AND thoi_diem_ket_thuc IS NULL)
        OR (trang_thai <> N'RUNNING' AND thoi_diem_ket_thuc IS NOT NULL)
    )
);

CREATE NONCLUSTERED INDEX ix_dong_bo_goi_active
    ON dbo.dong_bo_goi (he_thong_nguon_id)
    INCLUDE (id, tai_nguyen_yeu_cau_json)
    WHERE trang_thai = N'RUNNING';

CREATE NONCLUSTERED INDEX ix_dong_bo_goi_history
    ON dbo.dong_bo_goi (he_thong_nguon_id, thoi_diem_tao DESC, id DESC);

CREATE TABLE dbo.dong_bo_goi_muc (
    goi_id uniqueidentifier NOT NULL,
    tai_nguyen nvarchar(64) NOT NULL,
    thu_tu int NOT NULL,
    trang_thai nvarchar(16) NOT NULL,
    dong_bo_luot_id uniqueidentifier NULL,
    dot_dong_bo_id bigint NULL,
    so_ban_ghi bigint NOT NULL CONSTRAINT df_dong_bo_goi_muc_so_ban_ghi DEFAULT (0),
    ma_loi nvarchar(64) NULL,
    chi_tiet_loi nvarchar(500) NULL,
    thoi_diem_bat_dau datetimeoffset(7) NULL,
    thoi_diem_ket_thuc datetimeoffset(7) NULL,
    CONSTRAINT pk_dong_bo_goi_muc PRIMARY KEY CLUSTERED (goi_id, tai_nguyen),
    CONSTRAINT uq_dong_bo_goi_muc_thu_tu UNIQUE (goi_id, thu_tu),
    CONSTRAINT fk_dong_bo_goi_muc_goi FOREIGN KEY (goi_id) REFERENCES dbo.dong_bo_goi (id) ON DELETE NO ACTION ON UPDATE NO ACTION,
    CONSTRAINT fk_dong_bo_goi_muc_luot FOREIGN KEY (dong_bo_luot_id) REFERENCES dbo.dong_bo_luot (id) ON DELETE NO ACTION ON UPDATE NO ACTION,
    CONSTRAINT fk_dong_bo_goi_muc_dot FOREIGN KEY (dot_dong_bo_id) REFERENCES dbo.dot_dong_bo (id) ON DELETE NO ACTION ON UPDATE NO ACTION,
    CONSTRAINT ck_dong_bo_goi_muc_thu_tu CHECK (thu_tu >= 1 AND thu_tu <= 25),
    CONSTRAINT ck_dong_bo_goi_muc_trang_thai CHECK (trang_thai IN (N'PENDING', N'RUNNING', N'SUCCESS', N'FAILED', N'SKIPPED', N'INTERRUPTED')),
    CONSTRAINT ck_dong_bo_goi_muc_so_ban_ghi CHECK (so_ban_ghi >= 0),
    CONSTRAINT ck_dong_bo_goi_muc_run_ref CHECK (NOT (dong_bo_luot_id IS NOT NULL AND dot_dong_bo_id IS NOT NULL))
);

CREATE NONCLUSTERED INDEX ix_dong_bo_goi_muc_dot
    ON dbo.dong_bo_goi_muc (dot_dong_bo_id)
    WHERE dot_dong_bo_id IS NOT NULL;

ALTER TABLE dbo.dong_bo_luot
    ADD goi_id uniqueidentifier NULL CONSTRAINT fk_dong_bo_luot_goi FOREIGN KEY REFERENCES dbo.dong_bo_goi (id) ON DELETE NO ACTION ON UPDATE NO ACTION,
        ma_loi nvarchar(64) NULL,
        chi_tiet_loi nvarchar(500) NULL;

CREATE NONCLUSTERED INDEX ix_dong_bo_luot_running
    ON dbo.dong_bo_luot (he_thong_nguon_id, tai_nguyen, id)
    WHERE trang_thai = 'RUNNING';

ALTER TABLE dbo.dong_bo_trang_thai
    ADD dang_ghi_do bit NOT NULL CONSTRAINT df_dong_bo_trang_thai_dang_ghi_do DEFAULT (0),
        bootstrap_source_epoch uniqueidentifier NULL,
        thoi_diem_thanh_cong_cuoi datetimeoffset(7) NULL,
        ma_loi_cuoi nvarchar(64) NULL,
        chi_tiet_loi_cuoi nvarchar(500) NULL,
        thoi_diem_loi_cuoi datetimeoffset(7) NULL,
        goi_loi_cuoi_id uniqueidentifier NULL CONSTRAINT fk_dong_bo_trang_thai_goi_loi FOREIGN KEY REFERENCES dbo.dong_bo_goi (id) ON DELETE NO ACTION ON UPDATE NO ACTION;

ALTER TABLE dbo.dot_dong_bo
    ADD bootstrap_source_epoch uniqueidentifier NULL;
GO

CREATE NONCLUSTERED INDEX ix_dot_dong_bo_units_state
    ON dbo.dot_dong_bo (he_thong_nguon_id, id DESC)
    INCLUDE (
        trang_thai,
        con_tro_sau,
        so_ban_ghi_thanh_cong,
        du_lieu_nguon_tinh_den,
        noi_dung_loi,
        thoi_diem_ket_thuc,
        bootstrap_source_epoch
    )
    WHERE loai_doi_tuong = N'units';
GO

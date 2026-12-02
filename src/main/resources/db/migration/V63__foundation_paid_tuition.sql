-- HSI-01. Owner: one total SoTien per student/semester, unique upstream ID.
-- No data imported/backfilled; this is Foundation source data, not an HB fee version.
CREATE TABLE dbo.hoc_phi_sinh_vien_ky (
    id bigint IDENTITY(1,1) NOT NULL CONSTRAINT pk_hoc_phi_sinh_vien_ky PRIMARY KEY,
    sinh_vien_id bigint NOT NULL,
    hoc_ky_id bigint NOT NULL,
    hoc_phi_da_nop decimal(28,10) NOT NULL,
    hoc_ky_ma_goc_nguon nvarchar(4) NOT NULL,
    ma_ho_so_goc_nguon nvarchar(128) NOT NULL,
    he_thong_nguon_id bigint NOT NULL,
    ma_dinh_danh_ben_ngoai nvarchar(128) NOT NULL,
    thoi_diem_cap_nhat_nguon datetimeoffset(7) NULL,
    thoi_diem_dong_bo datetimeoffset(7) NULL,
    thoi_diem_tao datetimeoffset(7) NOT NULL,
    thoi_diem_cap_nhat datetimeoffset(7) NOT NULL,
    sha256_ban_ghi_nguon char(64) NOT NULL,
    phien_ban_anh_xa nvarchar(128) NOT NULL,
    trang_thai_chuan_hoa nvarchar(128) NOT NULL,
    loi_chuan_hoa nvarchar(max) NULL,
    dang_hien_dien_nguon bit NOT NULL CONSTRAINT df_hoc_phi_nguon_presence DEFAULT(1),
    CONSTRAINT fk_hoc_phi_nguon_sv FOREIGN KEY(sinh_vien_id) REFERENCES dbo.sinh_vien(id),
    CONSTRAINT fk_hoc_phi_nguon_ky FOREIGN KEY(hoc_ky_id) REFERENCES dbo.hoc_ky(id),
    CONSTRAINT fk_hoc_phi_nguon_system FOREIGN KEY(he_thong_nguon_id) REFERENCES dbo.he_thong_ngoai(id),
    CONSTRAINT uq_hoc_phi_nguon_id UNIQUE(he_thong_nguon_id,ma_dinh_danh_ben_ngoai),
    CONSTRAINT ck_hoc_phi_nguon_tien CHECK(hoc_phi_da_nop>=0)
);
CREATE UNIQUE INDEX uq_hoc_phi_nguon_sv_ky ON dbo.hoc_phi_sinh_vien_ky(sinh_vien_id,hoc_ky_id)
    WHERE dang_hien_dien_nguon=1;

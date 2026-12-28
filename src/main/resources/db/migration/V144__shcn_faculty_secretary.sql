-- Local business assignments. No SIS writes, environment identities or grants.
CREATE TABLE shcn.shcn_phan_cong_thu_ky_khoa (
    id bigint IDENTITY(1,1) NOT NULL CONSTRAINT pk_shcn_thu_ky PRIMARY KEY,
    don_vi_id bigint NOT NULL REFERENCES dbo.don_vi(id),
    can_bo_id bigint NOT NULL REFERENCES dbo.can_bo(id),
    nguoi_dung_id bigint NOT NULL REFERENCES dbo.nguoi_dung(id),
    hieu_luc_tu datetimeoffset(7) NOT NULL,
    hieu_luc_den datetimeoffset(7) NOT NULL,
    nguoi_phan_cong_id bigint NOT NULL REFERENCES dbo.nguoi_dung(id),
    ngay_tao datetimeoffset(7) NOT NULL DEFAULT SYSUTCDATETIME(),
    ly_do nvarchar(512) NOT NULL,
    thu_hoi_luc datetimeoffset(7) NULL,
    nguoi_thu_hoi_id bigint NULL REFERENCES dbo.nguoi_dung(id),
    ly_do_thu_hoi nvarchar(512) NULL,
    CONSTRAINT ck_shcn_thu_ky_hieu_luc CHECK (hieu_luc_tu < hieu_luc_den AND LEN(TRIM(ly_do)) > 0),
    CONSTRAINT ck_shcn_thu_ky_thu_hoi CHECK (
        (thu_hoi_luc IS NULL AND nguoi_thu_hoi_id IS NULL AND ly_do_thu_hoi IS NULL)
        OR (thu_hoi_luc IS NOT NULL AND thu_hoi_luc >= ngay_tao AND nguoi_thu_hoi_id IS NOT NULL
            AND ly_do_thu_hoi IS NOT NULL AND LEN(TRIM(ly_do_thu_hoi)) > 0))
);
-- The only writer serializes interval checks. Also reject duplicate starts.
CREATE UNIQUE INDEX ux_shcn_thu_ky_khoa ON shcn.shcn_phan_cong_thu_ky_khoa(don_vi_id,hieu_luc_tu) WHERE thu_hoi_luc IS NULL;
CREATE UNIQUE INDEX ux_shcn_thu_ky_cb ON shcn.shcn_phan_cong_thu_ky_khoa(can_bo_id,hieu_luc_tu) WHERE thu_hoi_luc IS NULL;
CREATE UNIQUE INDEX ux_shcn_thu_ky_user ON shcn.shcn_phan_cong_thu_ky_khoa(nguoi_dung_id,hieu_luc_tu) WHERE thu_hoi_luc IS NULL;

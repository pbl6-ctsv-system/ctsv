-- SYNC-M2, part 2. All current reads also constrain the authoritative source.
SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
SET ANSI_PADDING ON;
SET ANSI_WARNINGS ON;
SET ARITHABORT ON;
SET CONCAT_NULL_YIELDS_NULL ON;
SET NUMERIC_ROUNDABORT OFF;

CREATE NONCLUSTERED INDEX ix_sync_read_academic_results
    ON dbo.du_lieu_hoc_vu_dong_bo (hoc_ky_id, sinh_vien_id)
    INCLUDE (hp_dang_ky, thoi_hoc_nguon, ngung_hoc_nguon, dung_hoc_nguon, he_thong_nguon_id)
    WHERE dang_hien_dien_nguon = 1;

CREATE NONCLUSTERED INDEX ix_sync_read_class_assignments
    ON dbo.phan_lop_ren_luyen (hoc_ky_id, sinh_vien_id, lop_ren_luyen_id)
    INCLUDE (he_thong_nguon_id)
    WHERE dang_hien_dien_nguon = 1;

CREATE NONCLUSTERED INDEX ix_sync_read_students
    ON dbo.sinh_vien (lop_hien_tai_id, khoa_hoc_hien_tai_id, chuong_trinh_hien_tai_id)
    INCLUDE (mssv, ho_ten, nguoi_dung_id, he_thong_nguon_id)
    WHERE dang_hien_dien_nguon = 1;

CREATE NONCLUSTERED INDEX ix_sync_read_class_advisors
    ON dbo.phan_cong_co_van_lop (hoc_ky_id, lop_id)
    INCLUDE (can_bo_chu_nhiem_id, he_thong_nguon_id)
    WHERE dang_hien_dien_nguon = 1;

CREATE NONCLUSTERED INDEX ix_sync_read_staff
    ON dbo.can_bo (don_vi_nguon_id)
    INCLUDE (ma_cb, ho_ten, nguoi_dung_id, ma_chuc_vu_nguon, huu_tri_nguon, ma_bo_phan_nguon, he_thong_nguon_id)
    WHERE dang_hien_dien_nguon = 1;

CREATE NONCLUSTERED INDEX ix_sync_read_class_officers
    ON dbo.phan_cong_lop (hoc_ky_id, lop_id, ma_chuc_vu_nguon)
    INCLUDE (sinh_vien_id, he_thong_nguon_id)
    WHERE dang_hien_dien_nguon = 1;

-- V100/V101 are already applied. Extend the original V85 group bound for the 26-resource catalogue.
-- No data, checkpoint, lease, status, or historical group is rewritten.
ALTER TABLE dbo.dong_bo_goi DROP CONSTRAINT ck_dong_bo_goi_tong_so_muc;
ALTER TABLE dbo.dong_bo_goi WITH CHECK ADD CONSTRAINT ck_dong_bo_goi_tong_so_muc
    CHECK(tong_so_muc >= 1 AND tong_so_muc <= 26);

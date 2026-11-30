-- SQL Server unique indexes include NULL. Existing-paper verifications use a duty key instead of a response-item key.
DROP INDEX uq_el_confirmation_item ON dbo.mghp_xac_nhan_minh_chung;
CREATE UNIQUE INDEX uq_el_confirmation_item ON dbo.mghp_xac_nhan_minh_chung(muc_bo_sung_id)
 WHERE muc_bo_sung_id IS NOT NULL AND thay_the_id IS NULL;

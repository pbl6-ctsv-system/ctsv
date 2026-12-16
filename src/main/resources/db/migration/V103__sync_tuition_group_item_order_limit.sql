-- Companion to V102: the persisted DAG order must also allow the 26th resource.
-- V102 is already applied on DEV; retain its checksum and all existing group history.
ALTER TABLE dbo.dong_bo_goi_muc DROP CONSTRAINT ck_dong_bo_goi_muc_thu_tu;
ALTER TABLE dbo.dong_bo_goi_muc WITH CHECK ADD CONSTRAINT ck_dong_bo_goi_muc_thu_tu
    CHECK(thu_tu >= 1 AND thu_tu <= 26);

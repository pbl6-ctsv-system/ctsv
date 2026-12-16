-- No backfill, adoption, merging or historical HB rewrite. Full-pair writer owns new rows only.
ALTER TABLE dbo.hoc_phi_sinh_vien_ky DROP CONSTRAINT ck_hoc_phi_nguon_tien;
ALTER TABLE dbo.hoc_phi_sinh_vien_ky WITH CHECK ADD CONSTRAINT ck_hoc_phi_nguon_tien
    CHECK(hoc_phi_da_nop>=0 OR phien_ban_anh_xa=N'tuition-full-sum-21-to-20-1');
-- Synchronize signed totals on BOTH sides. Award calculation retains its separate nonnegative domain.
ALTER TABLE dbo.hoc_phi_sinh_vien_ky DROP CONSTRAINT ck_hpts_hoc_phi_sinh_vien_ky_due;
ALTER TABLE dbo.hoc_phi_sinh_vien_ky WITH CHECK ADD CONSTRAINT ck_hpts_hoc_phi_sinh_vien_ky_due
    CHECK(hoc_phi IS NULL OR hoc_phi>=0 OR phien_ban_anh_xa=N'tuition-full-sum-21-to-20-1');
ALTER TABLE dbo.hoc_phi_sinh_vien_ky ADD
    luot_thuc_nop_id uniqueidentifier NULL,
    luot_phai_nop_id uniqueidentifier NULL;
GO
ALTER TABLE dbo.hoc_phi_sinh_vien_ky ADD
    CONSTRAINT fk_hoc_phi_paid_run FOREIGN KEY(luot_thuc_nop_id) REFERENCES dbo.dong_bo_luot(id),
    CONSTRAINT fk_hoc_phi_due_run FOREIGN KEY(luot_phai_nop_id) REFERENCES dbo.dong_bo_luot(id);
ALTER TABLE dbo.dong_bo_luot ADD doi_chieu_json nvarchar(max) NULL;
GO
ALTER TABLE dbo.dong_bo_luot ADD CONSTRAINT ck_sync_reconciliation_json
    CHECK(doi_chieu_json IS NULL OR ISJSON(doi_chieu_json)=1);

-- HSI-01: owner-approved destination only. The SIS source mapping is not finalized yet.
-- No backfill or default: NULL means that eligibility has not been supplied.
ALTER TABLE dbo.du_lieu_hoc_vu_dong_bo ADD du_dieu_kien_tot_nghiep bit NULL;

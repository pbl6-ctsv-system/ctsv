-- V58 is already applied to the guarded test database; do not rewrite its checksum.
-- Sealing/count/provenance checks select tuition by its owning batch, not by student/version.
CREATE INDEX ix_kkht_tuition_batch ON dbo.kkht_hoc_phi_sinh_vien_ky(lan_dong_bo_id,id);

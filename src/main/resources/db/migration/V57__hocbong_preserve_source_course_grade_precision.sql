-- V56 is already applied to the guarded test DB; preserve its checksum/history.
-- Retain the entire Foundation decimal(28,10) domain even when the course condition
-- is absent or a NULL academic average bypasses course validation. No data rewrite.
ALTER TABLE dbo.kkht_snapshot_hoc_phan ALTER COLUMN diem decimal(28,10) NULL;

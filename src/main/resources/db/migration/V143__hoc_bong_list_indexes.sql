-- Keep V142's uniqueness and predicate. Cover the page projection and status filter.
CREATE UNIQUE INDEX ux_kkht_result_position ON dbo.kkht_ket_qua_xet
 (lan_xet_id,generation,khoa_hoc_id,nhom_ctdt_id,thu_tu_hien_thi)
 INCLUDE (thu_hang,trang_thai)
 WHERE thu_tu_hien_thi IS NOT NULL
 WITH (DROP_EXISTING = ON);
GO
-- The staff ledger opens newest first across years. Student lookups retain
-- ix_hbtt_ledger_student_year for their separate equality predicates.
CREATE INDEX ix_hbtt_ledger_confirmed_time ON dbo.hbtt_hoc_bong_da_nhan
 (ghi_nhan_luc DESC,id DESC)
 INCLUDE (nam_hoc,xac_nhan_luc)
 WHERE trang_thai_xac_nhan='DA_XAC_NHAN';
GO

-- A final verification may adopt an existing checked paper without inventing a student response.
-- Existing EL confirmations were produced by the V42 aggregate guard; no legacy MGHP paper is auto-verified.
ALTER TABLE dbo.mghp_xac_nhan_minh_chung ALTER COLUMN muc_bo_sung_id bigint NULL;
ALTER TABLE dbo.mghp_xac_nhan_minh_chung ADD nghia_vu_id bigint NULL REFERENCES dbo.mghp_nghia_vu_minh_chung(id),
 da_hoan_tat bit NOT NULL CONSTRAINT df_el_confirmation_finalized DEFAULT(1);
GO
CREATE UNIQUE INDEX uq_el_adopted_duty ON dbo.mghp_xac_nhan_minh_chung(nghia_vu_id) WHERE muc_bo_sung_id IS NULL AND nghia_vu_id IS NOT NULL;
GO
CREATE OR ALTER TRIGGER dbo.tr_el_confirmation_immutable ON dbo.mghp_xac_nhan_minh_chung AFTER UPDATE,DELETE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM deleted d LEFT JOIN inserted i ON i.id=d.id WHERE i.id IS NULL OR d.da_hoan_tat=1
 OR i.da_hoan_tat<>1 OR EXISTS(
 SELECT d.giay_to_id,d.phien_ban_ho_so_id,d.loai_minh_chung_id,d.chu_the,d.ngu_canh_id,d.muc_bo_sung_id,d.ket_qua,d.ly_do,d.loai_thoi_han,
 d.ngay_cap,d.ngay_het_han,d.chung_minh_tu,d.chung_minh_den,d.quy_tac_ap_dung,d.xac_nhan_nguon_id,d.thay_the_id,d.nguoi_xac_nhan_id,d.thoi_diem_xac_nhan,d.nghia_vu_id
 EXCEPT
 SELECT i.giay_to_id,i.phien_ban_ho_so_id,i.loai_minh_chung_id,i.chu_the,i.ngu_canh_id,i.muc_bo_sung_id,i.ket_qua,i.ly_do,i.loai_thoi_han,
 i.ngay_cap,i.ngay_het_han,i.chung_minh_tu,i.chung_minh_den,i.quy_tac_ap_dung,i.xac_nhan_nguon_id,i.thay_the_id,i.nguoi_xac_nhan_id,i.thoi_diem_xac_nhan,i.nghia_vu_id))
 THROW 51153,N'Final verification is immutable; only assembly may be finalized once.',1;
END;
GO
CREATE OR ALTER TRIGGER dbo.tr_el_basis_append_guard ON dbo.mghp_can_cu_xac_nhan_minh_chung AFTER INSERT AS
BEGIN
 IF EXISTS(SELECT 1 FROM inserted b JOIN dbo.mghp_xac_nhan_minh_chung v ON v.id=b.xac_nhan_id WHERE v.da_hoan_tat=1)
 THROW 51149,N'Cannot add checks to a finalized verification.',1;
END;
GO
CREATE TRIGGER dbo.tr_el_confirmation_finalize ON dbo.mghp_xac_nhan_minh_chung AFTER INSERT,UPDATE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM inserted v JOIN dbo.mghp_ngu_canh_cap_nhat_minh_chung ctx ON ctx.id=v.ngu_canh_id
 JOIN dbo.mghp_phien_ban_ho_so sub ON sub.id=v.phien_ban_ho_so_id
 LEFT JOIN dbo.mghp_nghia_vu_minh_chung duty ON duty.id=v.nghia_vu_id
 LEFT JOIN dbo.mghp_noi_dung_bo_sung item ON item.id=v.muc_bo_sung_id
 WHERE ctx.ho_so_id<>sub.ho_so_id OR v.nghia_vu_id IS NOT NULL AND (duty.ngu_canh_id<>ctx.id OR duty.loai_minh_chung_id<>v.loai_minh_chung_id OR duty.chu_the<>v.chu_the)
 OR v.muc_bo_sung_id IS NOT NULL AND (item.giay_to_tra_loi_id<>v.giay_to_id OR item.nghia_vu_id<>v.nghia_vu_id))
 THROW 51154,N'Verification must refer to its exact root, context, duty and response paper.',1;
 IF EXISTS(SELECT 1 FROM inserted v JOIN dbo.mghp_ngu_canh_cap_nhat_minh_chung ctx ON ctx.id=v.ngu_canh_id
 JOIN dbo.hoc_ky term ON term.id=ctx.hoc_ky_id WHERE v.da_hoan_tat=1 AND v.ket_qua=N'satisfied' AND (
 v.loai_thoi_han=N'unknown' OR v.chung_minh_tu IS NULL OR v.chung_minh_den IS NULL OR term.ngay_bat_dau IS NULL OR term.ngay_ket_thuc IS NULL
 OR v.chung_minh_tu>term.ngay_bat_dau OR v.chung_minh_den<term.ngay_ket_thuc OR v.ngay_het_han<term.ngay_ket_thuc
 OR 4<>(SELECT COUNT(*) FROM dbo.mghp_can_cu_xac_nhan_minh_chung b JOIN dbo.mghp_ket_qua_kiem_tra_giay_to k ON k.id=b.kiem_tra_id
 WHERE b.xac_nhan_id=v.id AND b.loai_kiem_tra IN(N'form',N'content',N'validity',N'subject') AND k.ket_qua=N'pass')
 OR JSON_VALUE(v.quy_tac_ap_dung,'$.hardCopy')=N'true' AND NOT EXISTS(SELECT 1 FROM dbo.mghp_can_cu_xac_nhan_minh_chung b
 JOIN dbo.mghp_ket_qua_kiem_tra_giay_to k ON k.id=b.kiem_tra_id WHERE b.xac_nhan_id=v.id AND b.loai_kiem_tra=N'hard_copy' AND k.ket_qua IN(N'pass',N'received'))))
 THROW 51155,N'Final verification requires complete checks and verified period metadata.',1;
END;
GO
-- Keep existing source indexes for legacy; independent processing contexts own their new chains.
DECLARE @index sysname,@filter nvarchar(max),@keys nvarchar(max),@ddl nvarchar(max),@count int=0;
DECLARE legacy_indexes CURSOR LOCAL FAST_FORWARD FOR
 SELECT ix.name,ix.filter_definition FROM sys.indexes ix
 JOIN sys.index_columns ic ON ic.object_id=ix.object_id AND ic.index_id=ix.index_id AND ic.key_ordinal=1
 JOIN sys.columns c ON c.object_id=ic.object_id AND c.column_id=ic.column_id
 WHERE ix.object_id=OBJECT_ID(N'dbo.mghp_danh_gia_dieu_kien') AND ix.is_unique=1 AND ix.is_primary_key=0
 AND c.name IN(N'ho_so_nguon_id',N'quyen_huong_nguon_id');
OPEN legacy_indexes;FETCH NEXT FROM legacy_indexes INTO @index,@filter;
WHILE @@FETCH_STATUS=0
BEGIN
 SELECT @keys=STRING_AGG(CONVERT(nvarchar(max),QUOTENAME(c.name)+CASE WHEN ic.is_descending_key=1 THEN N' DESC' ELSE N' ASC' END),N',') WITHIN GROUP(ORDER BY ic.key_ordinal)
 FROM sys.indexes ix JOIN sys.index_columns ic ON ic.object_id=ix.object_id AND ic.index_id=ix.index_id
 JOIN sys.columns c ON c.object_id=ic.object_id AND c.column_id=ic.column_id
 WHERE ix.object_id=OBJECT_ID(N'dbo.mghp_danh_gia_dieu_kien') AND ix.name=@index AND ic.key_ordinal>0;
 SET @ddl=N'DROP INDEX '+QUOTENAME(@index)+N' ON dbo.mghp_danh_gia_dieu_kien; CREATE UNIQUE INDEX '+QUOTENAME(@index)
 +N' ON dbo.mghp_danh_gia_dieu_kien('+@keys+N') WHERE '+COALESCE(@filter+N' AND ',N'')+N'ngu_canh_minh_chung_id IS NULL;';
 EXEC sys.sp_executesql @ddl;SET @count+=1;FETCH NEXT FROM legacy_indexes INTO @index,@filter;
END;
CLOSE legacy_indexes;DEALLOCATE legacy_indexes;
IF @count<>6 THROW 51156,N'Unexpected legacy evaluation index shape; stop reconciliation.',1;
GO
CREATE UNIQUE INDEX uq_el_evaluation_revision ON dbo.mghp_danh_gia_dieu_kien(ngu_canh_minh_chung_id,so_phien_ban_danh_gia) WHERE ngu_canh_minh_chung_id IS NOT NULL;
CREATE UNIQUE INDEX uq_el_evaluation_draft ON dbo.mghp_danh_gia_dieu_kien(ngu_canh_minh_chung_id) WHERE ngu_canh_minh_chung_id IS NOT NULL AND trang_thai_xu_ly=N'draft';
CREATE UNIQUE INDEX uq_el_evaluation_current ON dbo.mghp_danh_gia_dieu_kien(ngu_canh_minh_chung_id) WHERE ngu_canh_minh_chung_id IS NOT NULL AND la_ban_hien_hanh=1;
GO
CREATE TRIGGER dbo.tr_el_evaluation_provenance ON dbo.mghp_danh_gia_dieu_kien AFTER UPDATE AS
BEGIN
 IF EXISTS(SELECT i.id,i.ngu_canh_minh_chung_id FROM inserted i EXCEPT SELECT d.id,d.ngu_canh_minh_chung_id FROM deleted d)
 THROW 51157,N'Evaluation context provenance is immutable.',1;
END;

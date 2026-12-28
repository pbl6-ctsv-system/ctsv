-- Existing publications remain immutable and use their original JSON order.
ALTER TABLE dbo.kkht_ket_qua_xet ADD thu_tu_hien_thi int NULL, thu_hang int NULL;
GO
ALTER TABLE dbo.kkht_ket_qua_xet ADD CONSTRAINT ck_kkht_result_order CHECK (
 (thu_tu_hien_thi IS NULL AND thu_hang IS NULL) OR
 (thu_tu_hien_thi IS NOT NULL AND thu_tu_hien_thi>0 AND
  ((trang_thai='DAT' AND thu_hang IS NOT NULL AND thu_hang>0)
   OR (trang_thai<>'DAT' AND thu_hang IS NULL)))
);
CREATE UNIQUE INDEX ux_kkht_result_position ON dbo.kkht_ket_qua_xet
 (lan_xet_id,generation,khoa_hoc_id,nhom_ctdt_id,thu_tu_hien_thi) WHERE thu_tu_hien_thi IS NOT NULL;
CREATE UNIQUE INDEX ux_kkht_result_rank ON dbo.kkht_ket_qua_xet
 (lan_xet_id,generation,khoa_hoc_id,nhom_ctdt_id,thu_hang) WHERE thu_hang IS NOT NULL;
GO
CREATE OR ALTER TRIGGER dbo.tr_kkht_result_append ON dbo.kkht_ket_qua_xet AFTER INSERT,UPDATE,DELETE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM deleted)
 BEGIN
  -- Allow exactly the two projection columns, once, under the active publication fence.
  IF NOT UPDATE(thu_tu_hien_thi) OR NOT UPDATE(thu_hang) THROW 51973,'RESULT_APPEND_ONLY',1;
  DECLARE @mask varbinary(128)=COLUMNS_UPDATED();
  IF EXISTS(SELECT 1 FROM sys.columns
    WHERE object_id=OBJECT_ID('dbo.kkht_ket_qua_xet') AND name NOT IN ('thu_tu_hien_thi','thu_hang')
    AND (CONVERT(int,SUBSTRING(@mask,(column_id-1)/8+1,1)) & POWER(2,(column_id-1)%8))<>0)
   THROW 51973,'RESULT_APPEND_ONLY',1;
  IF EXISTS(SELECT 1 FROM deleted d LEFT JOIN inserted i ON i.id=d.id
    LEFT JOIN dbo.kkht_lan_xet l WITH(UPDLOCK,HOLDLOCK) ON l.id=d.lan_xet_id
    WHERE i.id IS NULL OR d.thu_tu_hien_thi IS NOT NULL OR i.thu_tu_hien_thi IS NULL
     OR l.phase IS NULL OR l.phase<>'publishing' OR l.worker_owner IS NULL OR l.processed<>l.total
     OR l.lease_until IS NULL OR l.attempt_deadline IS NULL)
   THROW 51973,'RESULT_APPEND_ONLY',1;
 END
 ELSE IF EXISTS(SELECT 1 FROM inserted WHERE thu_tu_hien_thi IS NOT NULL OR thu_hang IS NOT NULL)
  THROW 51973,'RESULT_APPEND_ONLY',1;
 IF EXISTS(SELECT 1 FROM inserted i LEFT JOIN dbo.kkht_lan_xet r WITH(UPDLOCK,HOLDLOCK) ON r.id=i.lan_xet_id
   LEFT JOIN dbo.kkht_phien_quy p ON p.id=i.phien_quy_id LEFT JOIN dbo.kkht_nhom_quy q ON q.id=p.nhom_quy_id
   WHERE r.id IS NULL OR r.trang_thai<>'running' OR r.generation<>i.generation OR r.hoc_ky_id<>i.hoc_ky_id
    OR r.lease_until<=SYSUTCDATETIME() OR r.attempt_deadline<=SYSUTCDATETIME()
    OR q.hoc_ky_id<>i.hoc_ky_id OR q.khoa_hoc_id<>i.khoa_hoc_id OR q.nhom_ctdt_id<>i.nhom_ctdt_id)
  THROW 51973,'RUN_FENCE_LOST',1;
END;
GO

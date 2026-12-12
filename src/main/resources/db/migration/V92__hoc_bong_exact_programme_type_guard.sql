-- Keep the configured-scope guard identical to Foundation's exact CN/KS mapping.
-- SQL string equality ignores trailing spaces even with BIN2; never trim unknown source values.
SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
SET XACT_ABORT ON;
GO
ALTER TRIGGER dbo.tr_hb_configured_scope_programme_type ON dbo.kkht_nhom_pham_vi AFTER INSERT AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM inserted i
  CROSS APPLY OPENJSON(i.ctdt_json) WITH(id bigint,programType nvarchar(512)) p
  JOIN dbo.chuong_trinh_dao_tao c WITH(HOLDLOCK) ON c.id=p.id
  WHERE EXISTS(
   SELECT CONVERT(varbinary(1024),p.programType)
   EXCEPT
   SELECT CONVERT(varbinary(1024),CASE
    WHEN CONVERT(varbinary(1024),c.loai_ctdt_nguon) IN(CONVERT(varbinary(1024),N'CN'),CONVERT(varbinary(1024),N'KS'))
    THEN c.loai_ctdt_nguon ELSE NULL END)))
  THROW 51988,'GROUP_SOURCE_CHANGED',1;
END;
GO

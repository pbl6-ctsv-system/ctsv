-- NCTDT-07. Retire internal majors, legacy HB scope columns and the obsolete HB tuition copy.
-- Owner-authorized Foundation/SYNC transition must ship with this migration.
-- Never replays old migrations or deletes application/source/history rows.
-- Unassigned opening roots keep their original scalar identifier as inactive provenance;
-- no automatic mapping, transfer, zeroing or alteration of their money/basis is allowed.
SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
SET XACT_ABORT ON;
SET NOCOUNT ON;

-- Serialize with standalone leases and group dispatch, using the existing protocol.
-- No SQL history/checkpoint is rewritten. Operators must stop old binaries before rollout.
-- HOLDLOCK on the source catalogue also prevents a new source identity racing this inventory.
DECLARE @source bigint,@resource nvarchar(255),@lockResult int;
DECLARE sources CURSOR LOCAL FAST_FORWARD FOR SELECT id FROM dbo.he_thong_ngoai WITH(HOLDLOCK) ORDER BY id;
OPEN sources; FETCH NEXT FROM sources INTO @source;
WHILE @@FETCH_STATUS=0
BEGIN
 SET @resource=CONCAT(N'ctsv.foundation.ct26:',@source,N':internal-majors');
 EXEC @lockResult=sys.sp_getapplock @Resource=@resource,@LockMode='Exclusive',@LockOwner='Transaction',@LockTimeout=0;
 IF @lockResult<0 THROW 51993,N'An internal-major source lease is active; stop synchronization before retirement.',1;
 SET @resource=CONCAT(N'ctsv.foundation.ct26:',@source,N':programs');
 EXEC @lockResult=sys.sp_getapplock @Resource=@resource,@LockMode='Exclusive',@LockOwner='Transaction',@LockTimeout=0;
 IF @lockResult<0 THROW 51993,N'A programme source lease is active; stop synchronization before retirement.',1;
 SET @resource=CONCAT(N'ctsv:sync:dispatch:',@source);
 EXEC @lockResult=sys.sp_getapplock @Resource=@resource,@LockMode='Exclusive',@LockOwner='Transaction',@LockTimeout=0;
 IF @lockResult<0 THROW 51993,N'A synchronization dispatch is active; stop synchronization before retirement.',1;
 FETCH NEXT FROM sources INTO @source;
END;
CLOSE sources; DEALLOCATE sources;

IF OBJECT_ID(N'dbo.nganh_noi_bo',N'U') IS NULL OR OBJECT_ID(N'dbo.kkht_hoc_phi_sinh_vien_ky',N'U') IS NULL
 THROW 51993,N'NCTDT-07 requires the unchanged V92 schema.',1;
IF EXISTS(SELECT 1 FROM dbo.kkht_pham_vi_dot WHERE dinh_dang_pham_vi<>5)
 OR EXISTS(SELECT 1 FROM dbo.kkht_nhom_pham_vi WHERE dinh_dang_pham_vi<>5 OR nhom_ctdt_id IS NULL)
 OR EXISTS(SELECT 1 FROM dbo.kkht_ket_qua_xet WHERE nhom_ctdt_id IS NULL)
 THROW 51993,N'Owner must remove legacy KKHT operations before retirement. Configured-group operations are preserved.',1;
IF EXISTS(SELECT 1 FROM dbo.kkht_hoc_phi_sinh_vien_ky)
 OR EXISTS(SELECT 1 FROM dbo.hb_lan_dong_bo)
 OR EXISTS(SELECT 1 FROM dbo.kkht_snapshot_sinh_vien)
 OR EXISTS(SELECT 1 FROM dbo.kkht_snapshot_hoc_phan)
 THROW 51993,N'Legacy prepared-input rows still exist; retirement does not delete them.',1;
IF EXISTS(SELECT 1 FROM sys.foreign_keys f WHERE f.referenced_object_id=OBJECT_ID(N'dbo.kkht_hoc_phi_sinh_vien_ky')
 AND f.parent_object_id<>OBJECT_ID(N'dbo.kkht_snapshot_sinh_vien'))
 THROW 51993,N'Unreviewed consumer references the legacy HB tuition copy; retirement refused.',1;
IF EXISTS(SELECT 1 FROM dbo.dong_bo_goi WHERE trang_thai=N'RUNNING')
 THROW 51993,N'Drain synchronization groups before retiring an active resource.',1;
IF EXISTS(SELECT 1 FROM dbo.dong_bo_luot WHERE trang_thai=N'RUNNING' AND tai_nguyen IN(N'internal-majors',N'programs'))
 THROW 51993,N'Drain standalone source runs before retiring an active resource.',1;
IF EXISTS(SELECT 1 FROM sys.foreign_keys f WHERE f.referenced_object_id=OBJECT_ID(N'dbo.nganh_noi_bo')
 AND f.parent_object_id NOT IN(OBJECT_ID(N'dbo.chuong_trinh_dao_tao'),OBJECT_ID(N'dbo.hb_to_hop_dao_tao'),
 OBJECT_ID(N'dbo.kkht_nhom_pham_vi'),OBJECT_ID(N'dbo.kkht_nhom_quy'),OBJECT_ID(N'dbo.kkht_ket_qua_xet')))
 THROW 51993,N'Unreviewed consumer references internal majors; retirement refused.',1;
GO
-- This legacy HB input table has no supported writer after retirement.
ALTER TRIGGER dbo.tr_hb_batch_immutable ON dbo.hb_lan_dong_bo AFTER INSERT,UPDATE,DELETE AS
BEGIN SET NOCOUNT ON; THROW 51960,N'Legacy prepared-input lane is retired.',1; END;
GO
-- Historical combination records retain their original identifiers, but cannot be written again.
ALTER TRIGGER dbo.tr_hb_to_hop_no_overlap ON dbo.hb_to_hop_dao_tao AFTER INSERT,UPDATE,DELETE AS
BEGIN SET NOCOUNT ON; THROW 51940,N'Legacy training-combination cache is retired.',1; END;
GO
ALTER TRIGGER dbo.tr_kkht_group_metadata ON dbo.kkht_nhom_pham_vi AFTER INSERT AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM inserted i WHERE 
   (SELECT COUNT_BIG(*) FROM OPENJSON(CASE WHEN ISJSON(i.ctdt_json)=1 THEN i.ctdt_json ELSE N'[]' END)) NOT BETWEEN 1 AND 2000)
   THROW 51962,N'Group requires its complete nonempty programme metadata.',1;
 IF EXISTS(SELECT 1 FROM inserted i CROSS APPLY OPENJSON(CASE WHEN ISJSON(i.ctdt_json)=1 THEN i.ctdt_json ELSE N'[]' END) j
   WHERE  (j.type<>5 OR
     (SELECT COUNT_BIG(*) FROM OPENJSON(CASE WHEN j.type=5 THEN j.value ELSE N'{}' END))<>6 OR
     EXISTS(SELECT 1 FROM OPENJSON(CASE WHEN j.type=5 THEN j.value ELSE N'{}' END) p WHERE p.[key] COLLATE Latin1_General_100_BIN2 NOT IN(N'id',N'code',N'name',N'programType',N'startSemesterId',N'startSemesterCode')) OR
     EXISTS(SELECT p.[key] FROM OPENJSON(CASE WHEN j.type=5 THEN j.value ELSE N'{}' END) p GROUP BY p.[key] HAVING COUNT_BIG(*)<>1) OR
     EXISTS(SELECT 1 FROM OPENJSON(CASE WHEN j.type=5 THEN j.value ELSE N'{}' END) p WHERE
       (p.[key] IN(N'id',N'startSemesterId',N'startSemesterCode') AND p.type<>1) OR
       (p.[key] IN(N'code',N'name',N'programType') AND p.type NOT IN(0,1)) OR
       (p.[key] IN(N'id',N'startSemesterId') AND DATALENGTH(p.value) NOT BETWEEN 2 AND 38) OR
       (p.[key]=N'startSemesterCode' AND DATALENGTH(p.value)<>8) OR
       (p.[key]=N'code' AND DATALENGTH(p.value)>256) OR (p.[key]=N'name' AND DATALENGTH(p.value)>1024) OR
       (p.[key]=N'programType' AND p.type=1 AND p.value COLLATE Latin1_General_100_BIN2 NOT IN(N'CN',N'KS')))))
   THROW 51962,N'Only programme catalogue metadata belongs in a group.',1;
 IF EXISTS(SELECT 1 FROM inserted i CROSS APPLY OPENJSON(CASE WHEN ISJSON(i.ctdt_json)=1 THEN i.ctdt_json ELSE N'[]' END)
   WITH(id nvarchar(128) '$.id') p WHERE 
   (TRY_CONVERT(bigint,p.id) IS NULL OR TRY_CONVERT(bigint,p.id)<1 OR CONVERT(varbinary(max),CONVERT(nvarchar(20),TRY_CONVERT(bigint,p.id)))<>CONVERT(varbinary(max),p.id)))
   THROW 51962,N'Programme identity must be canonical.',1;
 IF EXISTS(SELECT i.id FROM inserted i CROSS APPLY OPENJSON(CASE WHEN ISJSON(i.ctdt_json)=1 THEN i.ctdt_json ELSE N'[]' END)
   WITH(id nvarchar(128) '$.id') p GROUP BY i.id,p.id HAVING COUNT_BIG(*)>1)
   THROW 51962,N'Duplicate programme in a group.',1;
 IF COALESCE(APPLOCK_MODE('public',N'hocbong:configured-groups:1','Transaction'),'NoLock') NOT IN('Shared','Exclusive') THROW 51988,'GROUP_FENCE_REQUIRED',1;
 IF EXISTS(SELECT 1 FROM inserted i LEFT JOIN dbo.hb_nhom_ctdt g WITH(HOLDLOCK) ON g.id=i.nhom_ctdt_id
  LEFT JOIN dbo.nganh_quoc_gia n WITH(HOLDLOCK) ON n.id=g.nganh_quoc_gia_id
  LEFT JOIN dbo.khoa_hoc k WITH(HOLDLOCK) ON k.id=g.khoa_hoc_id WHERE g.id IS NULL OR g.da_xoa=1 OR g.phien_thanh_vien<>i.phien_thanh_vien
   OR g.khoa_hoc_id<>i.khoa_hoc_id OR g.nganh_quoc_gia_id<>i.nganh_quoc_gia_id OR n.don_vi_id IS NULL OR n.don_vi_id<>i.don_vi_id
   OR TRY_CONVERT(int,k.nam_tuyen_sinh_nguon) IS NULL OR TRY_CONVERT(int,k.nam_tuyen_sinh_nguon)<>i.nam_tuyen_sinh_snapshot
   OR g.ten COLLATE Latin1_General_100_BIN2<>i.ten_nhom_snapshot COLLATE Latin1_General_100_BIN2) THROW 51988,'GROUP_MEMBERSHIP_CHANGED',1;
 IF EXISTS(SELECT 1 FROM inserted i WHERE EXISTS(
   SELECT TRY_CONVERT(bigint,JSON_VALUE(p.value,'$.id')) FROM OPENJSON(i.ctdt_json) p
   EXCEPT SELECT m.chuong_trinh_dao_tao_id FROM dbo.hb_nhom_ctdt_thanh_vien m WITH(HOLDLOCK) WHERE m.nhom_ctdt_id=i.nhom_ctdt_id)
  OR EXISTS(SELECT m.chuong_trinh_dao_tao_id FROM dbo.hb_nhom_ctdt_thanh_vien m WITH(HOLDLOCK) WHERE m.nhom_ctdt_id=i.nhom_ctdt_id
   EXCEPT SELECT TRY_CONVERT(bigint,JSON_VALUE(p.value,'$.id')) FROM OPENJSON(i.ctdt_json) p)) THROW 51988,'GROUP_MEMBERSHIP_CHANGED',1;
 IF EXISTS(SELECT 1 FROM inserted i CROSS APPLY OPENJSON(i.ctdt_json) WITH(id bigint,code nvarchar(128),name nvarchar(512),programType nvarchar(2),startSemesterId bigint,startSemesterCode nvarchar(4)) p
  LEFT JOIN dbo.chuong_trinh_dao_tao c WITH(HOLDLOCK) ON c.id=p.id LEFT JOIN dbo.hoc_ky h WITH(HOLDLOCK) ON h.id=c.hoc_ky_bat_dau_id
  JOIN dbo.kkht_pham_vi_dot scope ON scope.id=i.pham_vi_id JOIN dbo.kkht_dot_xet r ON r.id=scope.dot_xet_id LEFT JOIN dbo.hoc_ky term WITH(HOLDLOCK) ON term.id=r.hoc_ky_foundation_id
  WHERE c.id IS NULL OR c.dang_hien_dien_nguon<>1 OR c.nganh_quoc_gia_id IS NULL OR c.nganh_quoc_gia_id<>i.nganh_quoc_gia_id
   OR TRY_CONVERT(int,c.bat_dau_nguon) IS NULL OR TRY_CONVERT(int,c.bat_dau_nguon)<>i.nam_tuyen_sinh_snapshot
   OR h.id IS NULL OR h.dang_hien_dien_nguon<>1 OR h.ma IS NULL OR term.ma IS NULL OR h.ma>term.ma
   OR EXISTS(SELECT p.startSemesterId,p.startSemesterCode COLLATE Latin1_General_100_BIN2,p.code COLLATE Latin1_General_100_BIN2,p.name COLLATE Latin1_General_100_BIN2
      EXCEPT SELECT h.id,h.ma COLLATE Latin1_General_100_BIN2,c.ma COLLATE Latin1_General_100_BIN2,c.ten COLLATE Latin1_General_100_BIN2)) THROW 51988,'GROUP_SOURCE_CHANGED',1;
END;
GO
ALTER TRIGGER dbo.tr_kkht_round_input_configuration ON dbo.kkht_dot_xet
AFTER INSERT,UPDATE AS
BEGIN
    SET NOCOUNT ON;
    -- A root is staged at0 before its child snapshot exists, then finalized in the same TX.
    IF EXISTS(SELECT 1 FROM inserted i JOIN dbo.kkht_pham_vi_dot s WITH(HOLDLOCK) ON s.id=i.pham_vi_hien_tai_id
      WHERE i.hoc_ky_foundation_id IS NULL OR s.dot_xet_id<>i.id OR i.phien_ban_dau_vao<1)
      THROW 51953,N'Round input requires its own configured scope and complete configuration.',1;
    IF EXISTS(SELECT 1 FROM inserted i JOIN dbo.kkht_phien_ban_quy_tac p WITH(HOLDLOCK) ON p.id=i.quy_tac_id
      WHERE i.phien_ban_dau_vao>=1 AND p.dinh_dang_quy_tac<>2)
      THROW 51953,N'Round input requires rule format2.',1;
    IF EXISTS(SELECT 1 FROM inserted i JOIN deleted d ON d.id=i.id
      WHERE i.phien_ban_dau_vao<d.phien_ban_dau_vao OR
       (EXISTS(SELECT i.pham_vi_hien_tai_id,i.quy_tac_id,i.ap_dung_dieu_kien_tot_nghiep,CONVERT(varbinary(max),i.loc_loai_ctdt)
          EXCEPT SELECT d.pham_vi_hien_tai_id,d.quy_tac_id,d.ap_dung_dieu_kien_tot_nghiep,CONVERT(varbinary(max),d.loc_loai_ctdt))
         AND (i.phien_ban_dau_vao>0 OR d.phien_ban_dau_vao>0)
         AND CONVERT(bigint,i.phien_ban_dau_vao)<>CONVERT(bigint,d.phien_ban_dau_vao)+1) OR
       (NOT EXISTS(SELECT i.pham_vi_hien_tai_id,i.quy_tac_id,i.ap_dung_dieu_kien_tot_nghiep,CONVERT(varbinary(max),i.loc_loai_ctdt)
          EXCEPT SELECT d.pham_vi_hien_tai_id,d.quy_tac_id,d.ap_dung_dieu_kien_tot_nghiep,CONVERT(varbinary(max),d.loc_loai_ctdt))
         AND i.phien_ban_dau_vao<>d.phien_ban_dau_vao))
      THROW 51954,N'Input revision must increase exactly once per input change.',1;
END;
GO

-- Only explicitly retired columns and their constraints/indexes are removed.
DECLARE @retired TABLE(table_name sysname NOT NULL,column_name sysname NOT NULL);
INSERT @retired VALUES
 (N'chuong_trinh_dao_tao',N'nganh_noi_bo_id'),(N'chuong_trinh_dao_tao',N'nganh_noi_bo_id_goc_nguon'),
 (N'kkht_ket_qua_xet',N'nganh_noi_bo_id'),
 (N'kkht_pham_vi_dot',N'dinh_dang_pham_vi'),(N'kkht_nhom_pham_vi',N'dinh_dang_pham_vi'),
 (N'kkht_nhom_pham_vi',N'nganh_noi_bo_id'),(N'kkht_nhom_pham_vi',N'chuong_trinh_dao_tao_id'),
 (N'kkht_nhom_pham_vi',N'ma_nganh_snapshot'),(N'kkht_nhom_pham_vi',N'ten_nganh_snapshot'),
 (N'kkht_nhom_pham_vi',N'ma_ctdt_snapshot'),(N'kkht_nhom_pham_vi',N'ten_ctdt_snapshot'),
 (N'kkht_nhom_pham_vi',N'loai_ctdt_snapshot'),(N'kkht_nhom_pham_vi',N'hoc_ky_bat_dau_ctdt_id'),
 (N'kkht_nhom_pham_vi',N'ma_ky_bat_dau_ctdt_snapshot'),(N'kkht_nhom_pham_vi',N'so_sv_nguon');
DECLARE @ddl nvarchar(max)=N'';
SELECT @ddl=@ddl+N'ALTER TABLE '+QUOTENAME(OBJECT_SCHEMA_NAME(f.parent_object_id))+N'.'+QUOTENAME(OBJECT_NAME(f.parent_object_id))+N' DROP CONSTRAINT '+QUOTENAME(f.name)+N';'
FROM sys.foreign_keys f WHERE f.referenced_object_id IN(OBJECT_ID(N'dbo.kkht_hoc_phi_sinh_vien_ky'),OBJECT_ID(N'dbo.nganh_noi_bo'))
 OR EXISTS(SELECT 1 FROM sys.foreign_key_columns k JOIN sys.columns c ON c.object_id=k.parent_object_id AND c.column_id=k.parent_column_id
  JOIN @retired r ON r.table_name=OBJECT_NAME(c.object_id) AND r.column_name=c.name WHERE k.constraint_object_id=f.object_id);
EXEC sys.sp_executesql @ddl;
ALTER TABLE dbo.kkht_nhom_pham_vi DROP CONSTRAINT ck_hb_configured_scope_member;
ALTER TABLE dbo.kkht_pham_vi_dot DROP CONSTRAINT ck_hb_configured_scope;
SET @ddl=N'';
SELECT @ddl=@ddl+CASE WHEN i.is_unique_constraint=1 THEN N'ALTER TABLE dbo.'+QUOTENAME(t.name)+N' DROP CONSTRAINT '+QUOTENAME(i.name)+N';'
 ELSE N'DROP INDEX '+QUOTENAME(i.name)+N' ON dbo.'+QUOTENAME(t.name)+N';' END
FROM sys.tables t JOIN sys.indexes i ON i.object_id=t.object_id WHERE i.is_primary_key=0 AND i.name IS NOT NULL AND
 (EXISTS(SELECT 1 FROM sys.index_columns ic JOIN sys.columns c ON c.object_id=ic.object_id AND c.column_id=ic.column_id
   JOIN @retired r ON r.table_name=t.name AND r.column_name=c.name WHERE ic.object_id=i.object_id AND ic.index_id=i.index_id)
  OR (t.name=N'kkht_nhom_pham_vi' AND i.filter_definition LIKE N'%dinh_dang_pham_vi%'));
EXEC sys.sp_executesql @ddl;
SET @ddl=N'';
SELECT @ddl=@ddl+N'ALTER TABLE dbo.'+QUOTENAME(r.table_name)+N' DROP CONSTRAINT '+QUOTENAME(d.name)+N';'
FROM @retired r JOIN sys.columns c ON c.object_id=OBJECT_ID(N'dbo.'+r.table_name) AND c.name=r.column_name
 JOIN sys.default_constraints d ON d.object_id=c.default_object_id;
EXEC sys.sp_executesql @ddl;
SET @ddl=N'';
SELECT @ddl=@ddl+N'ALTER TABLE dbo.'+QUOTENAME(r.table_name)+N' DROP COLUMN '+QUOTENAME(r.column_name)+N';' FROM @retired r;
EXEC sys.sp_executesql @ddl;
ALTER TABLE dbo.kkht_pham_vi_dot WITH CHECK ADD CONSTRAINT ck_hb_configured_scope CHECK
 (cach_chon=N'groups' AND phien_thanh_vien_nguon IS NOT NULL AND DATALENGTH(phien_thanh_vien_nguon)=43
  AND phien_thanh_vien_nguon COLLATE Latin1_General_100_BIN2 NOT LIKE '%[^A-Za-z0-9_-]%');
ALTER TABLE dbo.kkht_nhom_pham_vi WITH CHECK ADD CONSTRAINT ck_hb_configured_scope_member CHECK
 (nhom_ctdt_id IS NOT NULL AND phien_thanh_vien>0 AND LEN(TRIM(ten_nhom_snapshot))>0
  AND khoa_hoc_id IS NOT NULL AND nganh_quoc_gia_id IS NOT NULL AND don_vi_id IS NOT NULL
  AND nam_tuyen_sinh_snapshot IS NOT NULL AND nam_tuyen_sinh_snapshot BETWEEN 1000 AND 9999
  AND ctdt_json IS NOT NULL AND ISJSON(ctdt_json)=1 AND LEFT(LTRIM(ctdt_json),1)=N'[');
-- fk_kkht_nhom_pham_vi_scope still protects parent identity after the obsolete composite format FK is removed.
DROP TABLE dbo.kkht_hoc_phi_sinh_vien_ky;
DROP TABLE dbo.nganh_noi_bo;
GO

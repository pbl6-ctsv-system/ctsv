-- NCTDT-08: direct faculty ownership for configured programme groups.
-- Old national-major values, receipts, balances and immutable scope/result history are retained.
-- Run through Flyway (one transaction); no DEV data cleanup or migration-history repair.
SET NOCOUNT ON;
SET XACT_ABORT ON;

ALTER TABLE dbo.hb_nhom_ctdt ADD don_vi_id bigint NULL;
ALTER TABLE dbo.hb_nhom_ctdt ALTER COLUMN nganh_quoc_gia_id bigint NULL;
GO
ALTER TABLE dbo.hb_nhom_ctdt WITH CHECK ADD CONSTRAINT fk_hb_group_faculty
 FOREIGN KEY(don_vi_id) REFERENCES dbo.don_vi(id);
GO
DECLARE @groupLock int;
EXEC @groupLock=sys.sp_getapplock @Resource=N'hocbong:configured-groups:1',@LockMode='Exclusive',@LockOwner='Transaction',@LockTimeout=5000;
IF @groupLock<0 THROW 51989,'GROUP_FENCE_REQUIRED',1;

-- Prefer the group's previously saved faculty identity, never a national-major lookup.
-- Without a saved identity, use current source only if every member has the same present faculty.
-- Ambiguous/missing evidence stays NULL. A later explicit member save can resolve an unlocked group.
;WITH historical AS(
 SELECT nhom_ctdt_id,MIN(don_vi_id) faculty,COUNT(DISTINCT don_vi_id) faculty_count
 FROM dbo.kkht_nhom_pham_vi WHERE nhom_ctdt_id IS NOT NULL GROUP BY nhom_ctdt_id
), members AS(
 SELECT m.nhom_ctdt_id,MIN(c.khoa_quan_ly_id) faculty,
  COUNT_BIG(*) total,COUNT_BIG(c.khoa_quan_ly_id) mapped,
  COUNT(DISTINCT c.khoa_quan_ly_id) faculty_count,
  SUM(CASE WHEN c.dang_hien_dien_nguon=1 AND d.dang_hien_dien_nguon=1 THEN CONVERT(bigint,1) ELSE 0 END) present
 FROM dbo.hb_nhom_ctdt_thanh_vien m
 LEFT JOIN dbo.chuong_trinh_dao_tao c ON c.id=m.chuong_trinh_dao_tao_id
 LEFT JOIN dbo.don_vi d ON d.id=c.khoa_quan_ly_id
 GROUP BY m.nhom_ctdt_id
)
UPDATE g SET don_vi_id=CASE WHEN h.faculty_count=1 THEN h.faculty
 WHEN h.nhom_ctdt_id IS NULL AND m.total=m.mapped AND m.total=m.present AND m.faculty_count=1 THEN m.faculty END
FROM dbo.hb_nhom_ctdt g LEFT JOIN historical h ON h.nhom_ctdt_id=g.id LEFT JOIN members m ON m.nhom_ctdt_id=g.id
WHERE g.da_xoa=0 AND (h.faculty_count=1 OR
 (h.nhom_ctdt_id IS NULL AND m.total=m.mapped AND m.total=m.present AND m.faculty_count=1));
GO
ALTER TABLE dbo.hb_nhom_ctdt WITH CHECK ADD CONSTRAINT ck_hb_group_faculty_or_legacy
 CHECK(don_vi_id IS NOT NULL OR nganh_quoc_gia_id IS NOT NULL);
CREATE INDEX ix_hb_group_faculty_filter ON dbo.hb_nhom_ctdt(khoa_hoc_id,don_vi_id,da_xoa,id);
GO
-- BatDau is source_start (ISO date), not an integer year. Keep the original four-digit form readable.
CREATE FUNCTION dbo.fn_hb_programme_start_year(@raw nvarchar(512)) RETURNS int WITH SCHEMABINDING AS
BEGIN
 DECLARE @value nvarchar(512)=TRIM(@raw);
 IF LEN(@value)=4 AND @value COLLATE Latin1_General_100_BIN2 LIKE '[1-9][0-9][0-9][0-9]' RETURN TRY_CONVERT(int,@value);
 IF LEN(@value)=10 AND @value COLLATE Latin1_General_100_BIN2 LIKE '[1-9][0-9][0-9][0-9]-[0-9][0-9]-[0-9][0-9]' RETURN YEAR(TRY_CONVERT(date,@value,23));
 RETURN NULL;
END;
GO
ALTER TRIGGER dbo.tr_hb_group_configuration ON dbo.hb_nhom_ctdt AFTER INSERT,UPDATE,DELETE AS
BEGIN
 SET NOCOUNT ON;
 IF COALESCE(APPLOCK_MODE('public',N'hocbong:configured-groups:1','Transaction'),'NoLock')<>'Exclusive' THROW 51987,'GROUP_FENCE_REQUIRED',1;
 IF EXISTS(SELECT 1 FROM deleted d LEFT JOIN inserted i ON i.id=d.id WHERE i.id IS NULL) THROW 51987,'GROUP_SOFT_DELETE_REQUIRED',1;
 IF EXISTS(SELECT 1 FROM inserted i LEFT JOIN deleted d ON d.id=i.id
  WHERE d.id IS NULL AND (i.don_vi_id IS NULL OR i.nganh_quoc_gia_id IS NOT NULL))
  THROW 51987,'GROUP_FACULTY_REQUIRED',1;
 IF EXISTS(SELECT 1 FROM inserted i JOIN deleted d ON d.id=i.id WHERE
  EXISTS(SELECT i.ten,i.khoa_hoc_id,i.nganh_quoc_gia_id,i.nguoi_tao_id,i.tao_luc,i.request_id,i.request_hash
    EXCEPT SELECT d.ten,d.khoa_hoc_id,d.nganh_quoc_gia_id,d.nguoi_tao_id,d.tao_luc,d.request_id,d.request_hash)
  OR(d.don_vi_id IS NOT NULL AND EXISTS(SELECT i.don_vi_id EXCEPT SELECT d.don_vi_id))
  OR(d.don_vi_id IS NULL AND i.don_vi_id IS NOT NULL AND
     (d.khoa_thanh_vien_luc IS NOT NULL OR CONVERT(bigint,i.phien_thanh_vien)<>CONVERT(bigint,d.phien_thanh_vien)+1))
  OR d.da_xoa=1 OR (d.khoa_thanh_vien_luc IS NOT NULL AND
    (i.da_xoa<>d.da_xoa OR i.phien_thanh_vien<>d.phien_thanh_vien OR i.khoa_thanh_vien_luc IS NULL))
  OR i.phien_thanh_vien<d.phien_thanh_vien OR CONVERT(bigint,i.phien_thanh_vien)>CONVERT(bigint,d.phien_thanh_vien)+1
  OR(i.da_xoa<>d.da_xoa AND CONVERT(bigint,i.phien_thanh_vien)<>CONVERT(bigint,d.phien_thanh_vien)+1))
  THROW 51987,'GROUP_CONFIGURATION_IMMUTABLE_OR_LOCKED',1;
END;
GO
ALTER TRIGGER dbo.tr_hb_group_members ON dbo.hb_nhom_ctdt_thanh_vien AFTER INSERT,UPDATE,DELETE AS
BEGIN
 SET NOCOUNT ON;
 IF COALESCE(APPLOCK_MODE('public',N'hocbong:configured-groups:1','Transaction'),'NoLock')<>'Exclusive' THROW 51987,'GROUP_FENCE_REQUIRED',1;
 IF EXISTS(SELECT 1 FROM deleted m JOIN dbo.hb_nhom_ctdt g WITH(UPDLOCK,HOLDLOCK) ON g.id=m.nhom_ctdt_id WHERE g.khoa_thanh_vien_luc IS NOT NULL)
  OR EXISTS(SELECT 1 FROM inserted m JOIN dbo.hb_nhom_ctdt g WITH(UPDLOCK,HOLDLOCK) ON g.id=m.nhom_ctdt_id WHERE g.khoa_thanh_vien_luc IS NOT NULL OR g.da_xoa=1)
  THROW 51987,'GROUP_MEMBERSHIP_LOCKED',1;
 IF EXISTS(SELECT 1 FROM inserted m JOIN dbo.hb_nhom_ctdt g ON g.id=m.nhom_ctdt_id
  JOIN dbo.khoa_hoc k ON k.id=g.khoa_hoc_id LEFT JOIN dbo.chuong_trinh_dao_tao c ON c.id=m.chuong_trinh_dao_tao_id
  LEFT JOIN dbo.don_vi d ON d.id=g.don_vi_id LEFT JOIN dbo.hoc_ky h ON h.id=c.hoc_ky_bat_dau_id
  WHERE c.id IS NULL OR c.dang_hien_dien_nguon<>1 OR k.dang_hien_dien_nguon<>1
   OR g.don_vi_id IS NULL OR c.khoa_quan_ly_id IS NULL OR c.khoa_quan_ly_id<>g.don_vi_id OR d.id IS NULL OR d.dang_hien_dien_nguon<>1
   OR k.nam_tuyen_sinh_nguon IS NULL OR LEN(TRIM(k.nam_tuyen_sinh_nguon))<>4 OR TRY_CONVERT(int,k.nam_tuyen_sinh_nguon) IS NULL OR TRY_CONVERT(int,k.nam_tuyen_sinh_nguon) NOT BETWEEN 1000 AND 9999
   OR dbo.fn_hb_programme_start_year(c.bat_dau_nguon) IS NULL
   OR TRY_CONVERT(int,k.nam_tuyen_sinh_nguon)<>dbo.fn_hb_programme_start_year(c.bat_dau_nguon)
   OR h.id IS NULL OR h.dang_hien_dien_nguon<>1 OR h.ma IS NULL OR DATALENGTH(h.ma)<>8 OR h.ma COLLATE Latin1_General_100_BIN2 NOT LIKE '[0-9][0-9][12][012]'
   OR RIGHT(h.ma,2) NOT IN('10','20','21') OR TRY_CONVERT(int,LEFT(h.ma,2))<>dbo.fn_hb_programme_start_year(c.bat_dau_nguon)%100)
  THROW 51987,'GROUP_SOURCE_INVALID',1;
END;
GO
ALTER TABLE dbo.kkht_nhom_pham_vi DROP CONSTRAINT ck_hb_configured_scope_member;
ALTER TABLE dbo.kkht_nhom_pham_vi WITH CHECK ADD CONSTRAINT ck_hb_configured_scope_member CHECK
 (nhom_ctdt_id IS NOT NULL AND phien_thanh_vien>0 AND LEN(TRIM(ten_nhom_snapshot))>0
  AND khoa_hoc_id IS NOT NULL AND don_vi_id IS NOT NULL
  AND nam_tuyen_sinh_snapshot IS NOT NULL AND nam_tuyen_sinh_snapshot BETWEEN 1000 AND 9999
  AND ctdt_json IS NOT NULL AND ISJSON(ctdt_json)=1 AND LEFT(LTRIM(ctdt_json),1)=N'[');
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
  LEFT JOIN dbo.don_vi d WITH(HOLDLOCK) ON d.id=g.don_vi_id
  LEFT JOIN dbo.khoa_hoc k WITH(HOLDLOCK) ON k.id=g.khoa_hoc_id WHERE g.id IS NULL OR g.da_xoa=1 OR g.phien_thanh_vien<>i.phien_thanh_vien
   OR g.khoa_hoc_id<>i.khoa_hoc_id OR g.don_vi_id IS NULL OR g.don_vi_id<>i.don_vi_id OR d.dang_hien_dien_nguon<>1
   OR EXISTS(SELECT g.nganh_quoc_gia_id EXCEPT SELECT i.nganh_quoc_gia_id)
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
  WHERE c.id IS NULL OR c.dang_hien_dien_nguon<>1 OR c.khoa_quan_ly_id IS NULL OR c.khoa_quan_ly_id<>i.don_vi_id
   OR dbo.fn_hb_programme_start_year(c.bat_dau_nguon) IS NULL OR dbo.fn_hb_programme_start_year(c.bat_dau_nguon)<>i.nam_tuyen_sinh_snapshot
   OR h.id IS NULL OR h.dang_hien_dien_nguon<>1 OR h.ma IS NULL OR term.ma IS NULL OR h.ma>term.ma
   OR EXISTS(SELECT p.startSemesterId,p.startSemesterCode COLLATE Latin1_General_100_BIN2,p.code COLLATE Latin1_General_100_BIN2,p.name COLLATE Latin1_General_100_BIN2
      EXCEPT SELECT h.id,h.ma COLLATE Latin1_General_100_BIN2,c.ma COLLATE Latin1_General_100_BIN2,c.ten COLLATE Latin1_General_100_BIN2)) THROW 51988,'GROUP_SOURCE_CHANGED',1;
END;
GO

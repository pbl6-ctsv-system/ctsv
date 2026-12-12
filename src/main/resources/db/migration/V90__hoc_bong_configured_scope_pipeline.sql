-- NCTDT core cutover. Requires owner-cleaned operations; never deletes or maps existing money.
-- V89 config/opening roots remain. Physical retirement of legacy source tables/columns is NCTDT-07.
SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
SET XACT_ABORT ON;
IF EXISTS(SELECT 1 FROM dbo.kkht_dot_xet) OR EXISTS(SELECT 1 FROM dbo.kkht_lan_xet)
 OR EXISTS(SELECT 1 FROM dbo.kkht_pham_vi_dot) OR EXISTS(SELECT 1 FROM dbo.kkht_nhom_pham_vi)
 OR EXISTS(SELECT 1 FROM dbo.kkht_ket_qua_xet) OR EXISTS(SELECT 1 FROM dbo.kkht_phien_quy)
 OR EXISTS(SELECT 1 FROM dbo.kkht_lua_chon_xuat) OR EXISTS(SELECT 1 FROM dbo.hb_ban_xuat)
 THROW 51988,'NCTDT_OWNER_OPERATION_CLEANUP_REQUIRED',1;
ALTER TABLE dbo.kkht_nhom_pham_vi ADD nhom_ctdt_id bigint NULL REFERENCES dbo.hb_nhom_ctdt(id),phien_thanh_vien int NULL,ten_nhom_snapshot nvarchar(256) NULL;
ALTER TABLE dbo.kkht_ket_qua_xet ADD nhom_ctdt_id bigint NULL REFERENCES dbo.hb_nhom_ctdt(id);
GO
ALTER TABLE dbo.kkht_ket_qua_xet ALTER COLUMN nganh_noi_bo_id bigint NULL;
ALTER TABLE dbo.kkht_ket_qua_xet ALTER COLUMN nhom_ctdt_id bigint NOT NULL;
CREATE INDEX ix_hb_result_configured_group ON dbo.kkht_ket_qua_xet(lan_xet_id,generation,nhom_ctdt_id,id);
ALTER TABLE dbo.kkht_pham_vi_dot DROP CONSTRAINT ck_kkht_pham_vi_dot_format,ck_kkht_pham_vi_dot_membership,ck_kkht_pham_vi_dot_group_mode;
ALTER TABLE dbo.kkht_pham_vi_dot WITH CHECK ADD CONSTRAINT ck_hb_configured_scope CHECK(dinh_dang_pham_vi=5 AND cach_chon=N'groups'
 AND phien_thanh_vien_nguon IS NOT NULL AND DATALENGTH(phien_thanh_vien_nguon)=43 AND phien_thanh_vien_nguon COLLATE Latin1_General_100_BIN2 NOT LIKE '%[^A-Za-z0-9_-]%');
ALTER TABLE dbo.kkht_nhom_pham_vi DROP CONSTRAINT ck_kkht_nhom_pham_vi_format,ck_kkht_nhom_pham_vi_identity,ck_kkht_nhom_pham_vi_count,ck_kkht_nhom_pham_vi_group_extra;
ALTER TABLE dbo.kkht_nhom_pham_vi ALTER COLUMN nhom_ctdt_id bigint NOT NULL;
ALTER TABLE dbo.kkht_nhom_pham_vi ALTER COLUMN phien_thanh_vien int NOT NULL;
ALTER TABLE dbo.kkht_nhom_pham_vi ALTER COLUMN ten_nhom_snapshot nvarchar(256) NOT NULL;
ALTER TABLE dbo.kkht_nhom_pham_vi WITH CHECK ADD CONSTRAINT ck_hb_configured_scope_member CHECK(dinh_dang_pham_vi=5
 AND phien_thanh_vien>0 AND LEN(TRIM(ten_nhom_snapshot))>0 AND khoa_hoc_id IS NOT NULL AND nganh_noi_bo_id IS NULL
 AND nganh_quoc_gia_id IS NOT NULL AND don_vi_id IS NOT NULL AND nam_tuyen_sinh_snapshot BETWEEN 1000 AND 9999
 AND nam_tuyen_sinh_snapshot IS NOT NULL AND chuong_trinh_dao_tao_id IS NULL AND so_sv_nguon IS NULL
 AND ctdt_json IS NOT NULL AND ISJSON(ctdt_json)=1 AND LEFT(LTRIM(ctdt_json),1)=N'[');
CREATE UNIQUE INDEX uq_hb_configured_scope_group ON dbo.kkht_nhom_pham_vi(pham_vi_id,nhom_ctdt_id);
DROP INDEX uq_kkht_nhom_pham_vi_v5 ON dbo.kkht_nhom_pham_vi;
GO
CREATE OR ALTER TRIGGER dbo.tr_hb_phien_quy_publish ON dbo.kkht_phien_quy AFTER INSERT AS
BEGIN
    SET NOCOUNT ON;
    IF (SELECT COUNT_BIG(*) FROM inserted)<>1 THROW 51961,'FUND_SINGLE_APPEND_REQUIRED',1;
    DECLARE @id bigint,@root bigint,@previous bigint,@number int,@version binary(8),@opening decimal(37,12),@resource nvarchar(255);
    SELECT @id=i.id,@root=i.nhom_quy_id,@previous=i.phien_truoc_id,@number=i.phien_ban,@version=i.phien_ban_goc,@opening=i.so_du_ky_truoc,
        @resource=CONCAT(N'hocbong:configured-fund:',r.hoc_ky_id,N':',r.khoa_hoc_id,N':',r.nhom_ctdt_id)
        FROM inserted i JOIN dbo.kkht_nhom_quy r WITH(UPDLOCK,HOLDLOCK) ON r.id=i.nhom_quy_id;
    IF APPLOCK_MODE('public',@resource,'Transaction')<>'Exclusive' THROW 51961,'FUND_FENCE_REQUIRED',1;
    UPDATE r SET phien_quy_hien_tai_id=@id FROM dbo.kkht_nhom_quy r
        LEFT JOIN dbo.kkht_phien_quy p ON p.id=r.phien_quy_hien_tai_id
        WHERE r.id=@root AND r.phien_ban_ky_thuat=@version AND r.so_du_ky_truoc=@opening
          AND ISNULL(r.phien_quy_hien_tai_id,0)=ISNULL(@previous,0) AND @number=ISNULL(p.phien_ban,0)+1;
    IF @@ROWCOUNT<>1 THROW 51962,'FUND_VERSION_CONFLICT',1;
END;
GO
CREATE OR ALTER TRIGGER dbo.tr_kkht_result_append ON dbo.kkht_ket_qua_xet AFTER INSERT,UPDATE,DELETE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM deleted) THROW 51973,'RESULT_APPEND_ONLY',1;
 IF EXISTS(SELECT 1 FROM inserted i LEFT JOIN dbo.kkht_lan_xet r WITH(UPDLOCK,HOLDLOCK) ON r.id=i.lan_xet_id
   LEFT JOIN dbo.kkht_phien_quy p ON p.id=i.phien_quy_id LEFT JOIN dbo.kkht_nhom_quy q ON q.id=p.nhom_quy_id
   WHERE r.id IS NULL OR r.trang_thai<>'running' OR r.generation<>i.generation OR r.hoc_ky_id<>i.hoc_ky_id
    OR r.lease_until<=SYSUTCDATETIME() OR r.attempt_deadline<=SYSUTCDATETIME()
    OR q.hoc_ky_id<>i.hoc_ky_id OR q.khoa_hoc_id<>i.khoa_hoc_id OR q.nhom_ctdt_id<>i.nhom_ctdt_id)
  THROW 51973,'RUN_FENCE_LOST',1;
END;
GO
CREATE OR ALTER TRIGGER dbo.tr_kkht_full_publish ON dbo.kkht_lan_xet AFTER INSERT,UPDATE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM inserted i LEFT JOIN deleted d ON d.id=i.id WHERE d.id IS NULL AND i.pipeline_version IN('KKHT-GROUPS-FULL-1','KKHT-GROUPS-FULL-2')
  AND(i.trang_thai<>'queued' OR i.attempt<>0 OR i.generation<>0)) THROW 51976,'RESULT_INTEGRITY_FAILED',1;
 IF EXISTS(SELECT 1 FROM inserted i JOIN deleted d ON d.id=i.id WHERE i.pipeline_version IN('KKHT-GROUPS-FULL-1','KKHT-GROUPS-FULL-2') AND i.trang_thai='succeeded'
  AND(d.trang_thai<>'running' OR d.generation<>i.generation OR d.worker_owner IS NULL OR d.lease_until<=SYSUTCDATETIME() OR d.attempt_deadline<=SYSUTCDATETIME()
   OR i.result_hash<>dbo.fn_hb_json_sha256(i.ket_qua_cong_bo_json)
   OR ISNULL(TRY_CONVERT(int,JSON_VALUE(i.ket_qua_cong_bo_json,'$.formatVersion')),0)<>1
   OR ISNULL(LEN(JSON_VALUE(i.ket_qua_cong_bo_json,'$.dataHash')),0)<>43
   OR(SELECT COUNT_BIG(*) FROM dbo.kkht_ket_qua_xet k WHERE k.lan_xet_id=i.id AND k.generation=i.generation)<>i.total
   OR(SELECT COUNT(*) FROM OPENJSON(i.can_cu_du_lieu,'$.studentIds'))<>i.total
   OR EXISTS(SELECT k.sinh_vien_id FROM dbo.kkht_ket_qua_xet k WHERE k.lan_xet_id=i.id AND k.generation=i.generation
    EXCEPT SELECT TRY_CONVERT(bigint,j.value) FROM OPENJSON(i.can_cu_du_lieu,'$.studentIds') j)
   OR EXISTS(SELECT TRY_CONVERT(bigint,j.value) FROM OPENJSON(i.can_cu_du_lieu,'$.studentIds') j
    EXCEPT SELECT k.sinh_vien_id FROM dbo.kkht_ket_qua_xet k WHERE k.lan_xet_id=i.id AND k.generation=i.generation)
   OR EXISTS(SELECT 1 FROM dbo.kkht_ket_qua_xet k WHERE k.lan_xet_id=i.id AND k.generation=i.generation AND(k.dinh_dang_ket_qua<>CASE i.pipeline_version WHEN 'KKHT-GROUPS-FULL-2' THEN 3 ELSE 2 END OR k.hoc_ky_id<>i.hoc_ky_id
    OR NOT EXISTS(SELECT 1 FROM OPENJSON(i.can_cu_du_lieu,'$.groups') WITH(cohortId bigint,groupId bigint,fundVersionId bigint,programmeIds nvarchar(max) AS JSON) g
     CROSS APPLY OPENJSON(g.programmeIds) p WHERE g.cohortId=k.khoa_hoc_id AND g.groupId=k.nhom_ctdt_id AND g.fundVersionId=k.phien_quy_id AND TRY_CONVERT(bigint,p.value)=k.chuong_trinh_id)
    OR(k.trang_thai='KHONG_XET' AND EXISTS(SELECT 1 FROM dbo.kkht_kiem_tra_dieu_kien c WHERE c.ket_qua_id=k.id))
    OR(k.trang_thai<>'KHONG_XET' AND((SELECT COUNT(*) FROM dbo.kkht_kiem_tra_dieu_kien c WHERE c.ket_qua_id=k.id)<>(SELECT COUNT(*) FROM OPENJSON(i.cau_hinh_ap_dung_json,'$.conditions'))
     OR EXISTS(SELECT c.ma_dieu_kien FROM dbo.kkht_kiem_tra_dieu_kien c WHERE c.ket_qua_id=k.id EXCEPT SELECT JSON_VALUE(j.value,'$.type') FROM OPENJSON(i.cau_hinh_ap_dung_json,'$.conditions') j)))))
   OR(SELECT COUNT(*) FROM OPENJSON(i.ket_qua_cong_bo_json,'$.groups'))<>(SELECT COUNT(*) FROM OPENJSON(i.can_cu_du_lieu,'$.groups'))
   OR(SELECT COUNT(*) FROM OPENJSON(i.ket_qua_cong_bo_json,'$.groups') g CROSS APPLY OPENJSON(g.value,'$.resultIds') j)<>i.total
   OR(SELECT COUNT(DISTINCT TRY_CONVERT(bigint,j.value)) FROM OPENJSON(i.ket_qua_cong_bo_json,'$.groups') g CROSS APPLY OPENJSON(g.value,'$.resultIds') j)<>i.total
   OR EXISTS(SELECT TRY_CONVERT(bigint,j.value) FROM OPENJSON(i.ket_qua_cong_bo_json,'$.groups') g CROSS APPLY OPENJSON(g.value,'$.resultIds') j
    EXCEPT SELECT k.id FROM dbo.kkht_ket_qua_xet k WHERE k.lan_xet_id=i.id AND k.generation=i.generation)))
  THROW 51976,'RESULT_INTEGRITY_FAILED',1;
 IF EXISTS(SELECT 1 FROM inserted i CROSS APPLY OPENJSON(i.ket_qua_cong_bo_json,'$.groups') WITH(fund nvarchar(max) AS JSON,resultIds nvarchar(max) AS JSON,eligibleResultIds nvarchar(max) AS JSON,studentCount int,eligibleCount int,failedCount int,notAssessedCount int,totalAmount nvarchar(128),remainingIfAllSelected nvarchar(128)) m
  OUTER APPLY OPENJSON(m.fund) WITH(rootId bigint,versionId bigint,cohortId bigint,groupId bigint,etag nvarchar(128),studentCount int) f
  LEFT JOIN dbo.kkht_phien_quy v ON v.id=f.versionId LEFT JOIN dbo.kkht_nhom_quy q ON q.id=v.nhom_quy_id
  WHERE i.pipeline_version IN('KKHT-GROUPS-FULL-1','KKHT-GROUPS-FULL-2') AND i.trang_thai='succeeded' AND(
   f.rootId IS NULL OR v.id IS NULL OR q.id<>f.rootId OR q.hoc_ky_id<>i.hoc_ky_id OR f.cohortId IS NULL OR f.groupId IS NULL OR q.khoa_hoc_id<>f.cohortId OR q.nhom_ctdt_id<>f.groupId
   OR m.resultIds IS NULL OR m.eligibleResultIds IS NULL OR m.totalAmount IS NULL OR m.remainingIfAllSelected IS NULL
   OR m.studentCount IS NULL OR m.studentCount<>v.so_sinh_vien OR f.studentCount IS NULL OR f.studentCount<>m.studentCount
   OR m.eligibleCount IS NULL OR m.failedCount IS NULL OR m.notAssessedCount IS NULL OR m.studentCount<>m.eligibleCount+m.failedCount+m.notAssessedCount
   OR NOT EXISTS(SELECT 1 FROM OPENJSON(i.can_cu_du_lieu,'$.funds') WITH(rootId bigint,versionId bigint,cohortId bigint,groupId bigint,etag nvarchar(128)) b
    WHERE b.rootId=f.rootId AND b.versionId=f.versionId AND b.cohortId=f.cohortId AND b.groupId=f.groupId AND b.etag=f.etag)
   OR(SELECT COUNT(*) FROM OPENJSON(m.resultIds))<>m.studentCount
   OR(SELECT COUNT(*) FROM OPENJSON(m.eligibleResultIds))<>m.eligibleCount
   OR(SELECT COUNT(DISTINCT TRY_CONVERT(bigint,j.value)) FROM OPENJSON(m.eligibleResultIds) j)<>m.eligibleCount
   OR EXISTS(SELECT 1 FROM OPENJSON(m.resultIds) j LEFT JOIN dbo.kkht_ket_qua_xet k ON k.id=TRY_CONVERT(bigint,j.value)
    WHERE k.id IS NULL OR k.lan_xet_id<>i.id OR k.generation<>i.generation OR k.khoa_hoc_id<>f.cohortId OR k.nhom_ctdt_id<>f.groupId OR k.phien_quy_id<>f.versionId)
   OR EXISTS(SELECT 1 FROM OPENJSON(m.eligibleResultIds) j LEFT JOIN dbo.kkht_ket_qua_xet k ON k.id=TRY_CONVERT(bigint,j.value)
    WHERE k.id IS NULL OR k.lan_xet_id<>i.id OR k.generation<>i.generation OR k.khoa_hoc_id<>f.cohortId OR k.nhom_ctdt_id<>f.groupId OR k.trang_thai<>'DAT')
   OR m.eligibleCount<>(SELECT COUNT(*) FROM dbo.kkht_ket_qua_xet k WHERE k.lan_xet_id=i.id AND k.generation=i.generation AND k.khoa_hoc_id=f.cohortId AND k.nhom_ctdt_id=f.groupId AND k.trang_thai='DAT')
   OR m.failedCount<>(SELECT COUNT(*) FROM dbo.kkht_ket_qua_xet k WHERE k.lan_xet_id=i.id AND k.generation=i.generation AND k.khoa_hoc_id=f.cohortId AND k.nhom_ctdt_id=f.groupId AND k.trang_thai='KHONG_DAT')
   OR m.notAssessedCount<>(SELECT COUNT(*) FROM dbo.kkht_ket_qua_xet k WHERE k.lan_xet_id=i.id AND k.generation=i.generation AND k.khoa_hoc_id=f.cohortId AND k.nhom_ctdt_id=f.groupId AND k.trang_thai='KHONG_XET')
  )) THROW 51976,'RESULT_INTEGRITY_FAILED',1;
 IF EXISTS(SELECT 1 FROM inserted i WHERE i.pipeline_version IN('KKHT-GROUPS-FULL-1','KKHT-GROUPS-FULL-2') AND i.trang_thai='succeeded'
  AND(SELECT COUNT(*) FROM OPENJSON(i.ket_qua_cong_bo_json,'$.groups'))<>(SELECT COUNT(DISTINCT JSON_VALUE(g.value,'$.fund.cohortId')+':'+JSON_VALUE(g.value,'$.fund.groupId')) FROM OPENJSON(i.ket_qua_cong_bo_json,'$.groups') g))
  THROW 51976,'RESULT_INTEGRITY_FAILED',1;
END;
GO
-- Independently reconcile actual paid tuition, including failed/non-assessed students.
CREATE OR ALTER TRIGGER dbo.tr_hpts_publish_paid ON dbo.kkht_lan_xet AFTER INSERT,UPDATE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM inserted i
  CROSS APPLY OPENJSON(i.ket_qua_cong_bo_json,'$.groups') WITH(fund nvarchar(max) AS JSON) g
  CROSS APPLY OPENJSON(g.fund) WITH(versionId bigint,cohortId bigint,groupId bigint) f
  JOIN dbo.kkht_phien_quy v ON v.id=f.versionId
  WHERE i.pipeline_version='KKHT-GROUPS-FULL-2' AND i.trang_thai='succeeded'
   AND v.tong_hoc_phi<>ISNULL((SELECT SUM(k.hoc_phi_da_nop) FROM dbo.kkht_ket_qua_xet k
    WHERE k.lan_xet_id=i.id AND k.generation=i.generation AND k.khoa_hoc_id=f.cohortId AND k.nhom_ctdt_id=f.groupId),0))
  THROW 51976,'RESULT_INTEGRITY_FAILED',1;
END;
GO
CREATE OR ALTER TRIGGER dbo.tr_hb_quy_identity_pointer ON dbo.kkht_nhom_quy AFTER UPDATE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM inserted i JOIN deleted d ON d.id=i.id WHERE EXISTS(
  SELECT i.hoc_ky_id,i.khoa_hoc_id,i.nganh_noi_bo_id,i.nhom_ctdt_id EXCEPT SELECT d.hoc_ky_id,d.khoa_hoc_id,d.nganh_noi_bo_id,d.nhom_ctdt_id)) THROW 51961,'FUND_IDENTITY_IMMUTABLE',1;
 IF EXISTS(SELECT 1 FROM inserted i JOIN deleted d ON d.id=i.id LEFT JOIN dbo.kkht_phien_quy v ON v.id=i.phien_quy_hien_tai_id AND v.nhom_quy_id=i.id
  WHERE ISNULL(i.phien_quy_hien_tai_id,0)<>ISNULL(d.phien_quy_hien_tai_id,0) AND(v.id IS NULL OR ISNULL(v.phien_truoc_id,0)<>ISNULL(d.phien_quy_hien_tai_id,0)
   OR v.so_du_ky_truoc<>i.so_du_ky_truoc OR i.so_du_ky_truoc IS NULL)) THROW 51961,'FUND_POINTER_INVALID',1;
END;
GO

CREATE OR ALTER TRIGGER dbo.tr_kkht_group_metadata ON dbo.kkht_nhom_pham_vi AFTER INSERT AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM inserted i WHERE i.dinh_dang_pham_vi=5 AND
   (SELECT COUNT_BIG(*) FROM OPENJSON(CASE WHEN ISJSON(i.ctdt_json)=1 THEN i.ctdt_json ELSE N'[]' END)) NOT BETWEEN 1 AND 2000)
   THROW 51962,N'Group requires its complete nonempty programme metadata.',1;
 IF EXISTS(SELECT 1 FROM inserted i CROSS APPLY OPENJSON(CASE WHEN ISJSON(i.ctdt_json)=1 THEN i.ctdt_json ELSE N'[]' END) j
   WHERE i.dinh_dang_pham_vi=5 AND (j.type<>5 OR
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
   WITH(id nvarchar(128) '$.id') p WHERE i.dinh_dang_pham_vi=5 AND
   (TRY_CONVERT(bigint,p.id) IS NULL OR TRY_CONVERT(bigint,p.id)<1 OR CONVERT(varbinary(max),CONVERT(nvarchar(20),TRY_CONVERT(bigint,p.id)))<>CONVERT(varbinary(max),p.id)))
   THROW 51962,N'Programme identity must be canonical.',1;
 IF EXISTS(SELECT i.id FROM inserted i CROSS APPLY OPENJSON(CASE WHEN ISJSON(i.ctdt_json)=1 THEN i.ctdt_json ELSE N'[]' END)
   WITH(id nvarchar(128) '$.id') p WHERE i.dinh_dang_pham_vi=5 GROUP BY i.id,p.id HAVING COUNT_BIG(*)>1)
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
-- No mutable group may cross acceptance/publication boundaries with an old scope revision.
CREATE OR ALTER TRIGGER dbo.tr_hb_configured_run_scope ON dbo.kkht_lan_xet AFTER INSERT,UPDATE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM inserted r LEFT JOIN deleted old ON old.id=r.id WHERE (old.id IS NULL OR r.trang_thai='succeeded') AND(
  COALESCE(APPLOCK_MODE('public',N'hocbong:configured-groups:1','Transaction'),'NoLock') NOT IN('Shared','Exclusive')
  OR EXISTS(SELECT 1 FROM dbo.kkht_nhom_pham_vi s JOIN dbo.hb_nhom_ctdt g WITH(HOLDLOCK) ON g.id=s.nhom_ctdt_id
   WHERE s.pham_vi_id=r.pham_vi_id AND(g.da_xoa=1 OR g.phien_thanh_vien<>s.phien_thanh_vien)))) THROW 51988,'GROUP_MEMBERSHIP_CHANGED',1;
END;
GO

-- T06.2/T05.1.4: immutable output manifest and independent versioned export selections.
SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
SET XACT_ABORT ON;
ALTER TABLE dbo.kkht_lan_xet ADD ket_qua_cong_bo_json nvarchar(max) NULL;
GO
ALTER TABLE dbo.kkht_lan_xet WITH CHECK ADD CONSTRAINT ck_kkht_run_manifest CHECK(
 (pipeline_version<>'KKHT-GROUPS-FULL-1' AND ket_qua_cong_bo_json IS NULL)
 OR(pipeline_version='KKHT-GROUPS-FULL-1' AND((trang_thai='succeeded' AND ket_qua_cong_bo_json IS NOT NULL AND ISJSON(ket_qua_cong_bo_json)=1)
 OR(trang_thai<>'succeeded' AND ket_qua_cong_bo_json IS NULL))));
GO
CREATE FUNCTION dbo.fn_hb_json_sha256(@json nvarchar(max)) RETURNS varchar(43) AS
BEGIN
 DECLARE @digest varbinary(32)=HASHBYTES('SHA2_256',CONVERT(varchar(max),@json COLLATE Latin1_General_100_BIN2_UTF8));
 RETURN REPLACE(REPLACE(LEFT(CAST(N'' AS xml).value('xs:base64Binary(sql:variable("@digest"))','varchar(44)'),43),'+','-'),'/','_');
END;
GO
CREATE TRIGGER dbo.tr_kkht_full_publish ON dbo.kkht_lan_xet AFTER INSERT,UPDATE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM inserted i LEFT JOIN deleted d ON d.id=i.id WHERE d.id IS NULL AND i.pipeline_version='KKHT-GROUPS-FULL-1'
  AND(i.trang_thai<>'queued' OR i.attempt<>0 OR i.generation<>0)) THROW 51976,'RESULT_INTEGRITY_FAILED',1;
 IF EXISTS(SELECT 1 FROM inserted i JOIN deleted d ON d.id=i.id WHERE i.pipeline_version='KKHT-GROUPS-FULL-1' AND i.trang_thai='succeeded'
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
   OR EXISTS(SELECT 1 FROM dbo.kkht_ket_qua_xet k WHERE k.lan_xet_id=i.id AND k.generation=i.generation AND(k.dinh_dang_ket_qua<>2 OR k.hoc_ky_id<>i.hoc_ky_id
    OR NOT EXISTS(SELECT 1 FROM OPENJSON(i.can_cu_du_lieu,'$.groups') WITH(cohortId bigint,internalMajorId bigint,fundVersionId bigint,programmeIds nvarchar(max) AS JSON) g
     CROSS APPLY OPENJSON(g.programmeIds) p WHERE g.cohortId=k.khoa_hoc_id AND g.internalMajorId=k.nganh_noi_bo_id AND g.fundVersionId=k.phien_quy_id AND TRY_CONVERT(bigint,p.value)=k.chuong_trinh_id)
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
  OUTER APPLY OPENJSON(m.fund) WITH(rootId bigint,versionId bigint,cohortId bigint,internalMajorId bigint,etag nvarchar(128),studentCount int) f
  LEFT JOIN dbo.kkht_phien_quy v ON v.id=f.versionId LEFT JOIN dbo.kkht_nhom_quy q ON q.id=v.nhom_quy_id
  WHERE i.pipeline_version='KKHT-GROUPS-FULL-1' AND i.trang_thai='succeeded' AND(
   f.rootId IS NULL OR v.id IS NULL OR q.id<>f.rootId OR q.hoc_ky_id<>i.hoc_ky_id OR f.cohortId IS NULL OR f.internalMajorId IS NULL OR q.khoa_hoc_id<>f.cohortId OR q.nganh_noi_bo_id<>f.internalMajorId
   OR m.resultIds IS NULL OR m.eligibleResultIds IS NULL OR m.totalAmount IS NULL OR m.remainingIfAllSelected IS NULL
   OR m.studentCount IS NULL OR m.studentCount<>v.so_sinh_vien OR f.studentCount IS NULL OR f.studentCount<>m.studentCount
   OR m.eligibleCount IS NULL OR m.failedCount IS NULL OR m.notAssessedCount IS NULL OR m.studentCount<>m.eligibleCount+m.failedCount+m.notAssessedCount
   OR NOT EXISTS(SELECT 1 FROM OPENJSON(i.can_cu_du_lieu,'$.funds') WITH(rootId bigint,versionId bigint,cohortId bigint,internalMajorId bigint,etag nvarchar(128)) b
    WHERE b.rootId=f.rootId AND b.versionId=f.versionId AND b.cohortId=f.cohortId AND b.internalMajorId=f.internalMajorId AND b.etag=f.etag)
   OR(SELECT COUNT(*) FROM OPENJSON(m.resultIds))<>m.studentCount
   OR(SELECT COUNT(*) FROM OPENJSON(m.eligibleResultIds))<>m.eligibleCount
   OR(SELECT COUNT(DISTINCT TRY_CONVERT(bigint,j.value)) FROM OPENJSON(m.eligibleResultIds) j)<>m.eligibleCount
   OR EXISTS(SELECT 1 FROM OPENJSON(m.resultIds) j LEFT JOIN dbo.kkht_ket_qua_xet k ON k.id=TRY_CONVERT(bigint,j.value)
    WHERE k.id IS NULL OR k.lan_xet_id<>i.id OR k.generation<>i.generation OR k.khoa_hoc_id<>f.cohortId OR k.nganh_noi_bo_id<>f.internalMajorId OR k.phien_quy_id<>f.versionId)
   OR EXISTS(SELECT 1 FROM OPENJSON(m.eligibleResultIds) j LEFT JOIN dbo.kkht_ket_qua_xet k ON k.id=TRY_CONVERT(bigint,j.value)
    WHERE k.id IS NULL OR k.lan_xet_id<>i.id OR k.generation<>i.generation OR k.khoa_hoc_id<>f.cohortId OR k.nganh_noi_bo_id<>f.internalMajorId OR k.trang_thai<>'DAT')
   OR m.eligibleCount<>(SELECT COUNT(*) FROM dbo.kkht_ket_qua_xet k WHERE k.lan_xet_id=i.id AND k.generation=i.generation AND k.khoa_hoc_id=f.cohortId AND k.nganh_noi_bo_id=f.internalMajorId AND k.trang_thai='DAT')
   OR m.failedCount<>(SELECT COUNT(*) FROM dbo.kkht_ket_qua_xet k WHERE k.lan_xet_id=i.id AND k.generation=i.generation AND k.khoa_hoc_id=f.cohortId AND k.nganh_noi_bo_id=f.internalMajorId AND k.trang_thai='KHONG_DAT')
   OR m.notAssessedCount<>(SELECT COUNT(*) FROM dbo.kkht_ket_qua_xet k WHERE k.lan_xet_id=i.id AND k.generation=i.generation AND k.khoa_hoc_id=f.cohortId AND k.nganh_noi_bo_id=f.internalMajorId AND k.trang_thai='KHONG_XET')
  )) THROW 51976,'RESULT_INTEGRITY_FAILED',1;
 IF EXISTS(SELECT 1 FROM inserted i WHERE i.pipeline_version='KKHT-GROUPS-FULL-1' AND i.trang_thai='succeeded'
  AND(SELECT COUNT(*) FROM OPENJSON(i.ket_qua_cong_bo_json,'$.groups'))<>(SELECT COUNT(DISTINCT JSON_VALUE(g.value,'$.fund.cohortId')+':'+JSON_VALUE(g.value,'$.fund.internalMajorId')) FROM OPENJSON(i.ket_qua_cong_bo_json,'$.groups') g))
  THROW 51976,'RESULT_INTEGRITY_FAILED',1;
END;
GO
CREATE TABLE dbo.kkht_lua_chon_xuat (
 id bigint IDENTITY PRIMARY KEY,
 dot_xet_id bigint NOT NULL REFERENCES dbo.kkht_dot_xet(id),
 lan_xet_id bigint NOT NULL REFERENCES dbo.kkht_lan_xet(id),
 phien_ban int NOT NULL,
 nguoi_tao_id bigint NOT NULL REFERENCES dbo.nguoi_dung(id),
 request_id uniqueidentifier NOT NULL,
 request_hash varchar(43) NOT NULL,
 result_hash varchar(43) NOT NULL,
 result_ids_json nvarchar(max) NOT NULL,
 tong_hop_json nvarchar(max) NOT NULL,
 tao_luc datetimeoffset(7) NOT NULL,
 CONSTRAINT uq_kkht_selection_version UNIQUE(lan_xet_id,phien_ban),
 CONSTRAINT uq_kkht_selection_receipt UNIQUE(nguoi_tao_id,request_id),
 CONSTRAINT ck_kkht_selection CHECK(phien_ban>0 AND ISJSON(result_ids_json)=1 AND LEFT(LTRIM(result_ids_json),1)='[' AND ISJSON(tong_hop_json)=1 AND DATEPART(TZOFFSET,tao_luc)=0)
);
GO
CREATE TRIGGER dbo.tr_kkht_selection_append ON dbo.kkht_lua_chon_xuat AFTER INSERT,UPDATE,DELETE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM deleted) THROW 51977,'SELECTION_APPEND_ONLY',1;
 IF EXISTS(SELECT 1 FROM inserted i LEFT JOIN dbo.kkht_lan_xet r WITH(UPDLOCK,HOLDLOCK) ON r.id=i.lan_xet_id
  LEFT JOIN dbo.kkht_dot_xet d ON d.id=i.dot_xet_id
  WHERE r.id IS NULL OR r.dot_xet_id<>i.dot_xet_id OR r.trang_thai<>'succeeded' OR r.pipeline_version<>'KKHT-GROUPS-FULL-1' OR r.result_hash<>i.result_hash
   OR d.trang_thai<>N'draft' OR d.phien_ban_dau_vao<>r.input_revision OR d.pham_vi_hien_tai_id<>r.pham_vi_id
   OR EXISTS(SELECT 1 FROM dbo.kkht_lan_xet newer WHERE newer.dot_xet_id=r.dot_xet_id AND newer.lan_chay>r.lan_chay)
   OR(SELECT COUNT(*) FROM OPENJSON(i.result_ids_json))<>(SELECT COUNT(DISTINCT TRY_CONVERT(bigint,j.value)) FROM OPENJSON(i.result_ids_json) j)
   OR EXISTS(SELECT 1 FROM OPENJSON(i.result_ids_json) j LEFT JOIN dbo.kkht_ket_qua_xet k ON k.id=TRY_CONVERT(bigint,j.value)
    WHERE k.id IS NULL OR k.lan_xet_id<>r.id OR k.generation<>r.published_generation OR k.trang_thai<>'DAT'))
  THROW 51977,'SELECTION_RESULT_INVALID',1;
END;

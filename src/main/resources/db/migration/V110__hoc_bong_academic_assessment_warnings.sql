-- Owner18/12: FULL-5/result6 individual academic warnings. Preserve all legacy lanes.
-- Extend versioned guards only; no history/input rewrites or new tables.
SET ANSI_NULLS ON;
SET QUOTED_IDENTIFIER ON;
SET XACT_ABORT ON;
GO
ALTER TABLE dbo.kkht_ket_qua_xet DROP CONSTRAINT ck_kkht_result_derived;
GO
ALTER TABLE dbo.kkht_ket_qua_xet WITH CHECK ADD CONSTRAINT ck_kkht_result_derived CHECK(
 (dinh_dang_ket_qua=1 AND ket_qua_dieu_kien IS NULL AND loai_hoc_bong IS NULL AND he_so_hoc_phi IS NULL
  AND so_tien_chua_lam_tron IS NULL AND so_tien_tu_dong IS NULL AND phan_loai_json IS NULL AND can_cu_tien_json IS NULL)
 OR(dinh_dang_ket_qua IN(2,3,4,5,6) AND ket_qua_dieu_kien IS NOT NULL AND ket_qua_dieu_kien COLLATE Latin1_General_100_BIN2 IN('DAT','KHONG_DAT','KHONG_XET')
  AND phan_loai_json IS NOT NULL AND ISJSON(phan_loai_json)=1 AND LEFT(LTRIM(phan_loai_json),1)='['
  AND((ket_qua_dieu_kien='KHONG_XET' AND trang_thai='KHONG_XET')
   OR(ket_qua_dieu_kien='KHONG_DAT' AND trang_thai='KHONG_DAT')
   OR(ket_qua_dieu_kien='DAT' AND trang_thai IN('DAT','KHONG_DAT')))
  AND((trang_thai='DAT' AND loai_hoc_bong IS NOT NULL AND loai_hoc_bong COLLATE Latin1_General_100_BIN2 IN('A','B','C')
    AND he_so_hoc_phi IS NOT NULL AND he_so_hoc_phi>0 AND can_cu_tien_json IS NOT NULL AND ISJSON(can_cu_tien_json)=1
    AND((dinh_dang_ket_qua IN(5,6) AND(hoc_phi IS NULL OR hoc_phi<=0) AND so_tien_chua_lam_tron IS NULL AND so_tien_tu_dong IS NULL)
     OR((dinh_dang_ket_qua NOT IN(5,6) OR(hoc_phi IS NOT NULL AND hoc_phi>0)) AND so_tien_chua_lam_tron IS NOT NULL AND so_tien_tu_dong IS NOT NULL AND so_tien_tu_dong>=0)))
   OR(trang_thai IN('KHONG_DAT','KHONG_XET') AND loai_hoc_bong IS NULL AND he_so_hoc_phi IS NULL
    AND so_tien_chua_lam_tron IS NULL AND so_tien_tu_dong IS NULL AND can_cu_tien_json IS NULL)))
);

GO
ALTER TABLE dbo.kkht_ket_qua_xet DROP CONSTRAINT ck_hpts_result_due;
GO
ALTER TABLE dbo.kkht_ket_qua_xet WITH CHECK ADD CONSTRAINT ck_hpts_result_due CHECK(
 (dinh_dang_ket_qua IN(1,2) AND hoc_phi IS NULL)
 OR(dinh_dang_ket_qua IN(3,4) AND(trang_thai<>'DAT' OR hoc_phi IS NOT NULL)) OR dinh_dang_ket_qua IN(5,6));

GO
ALTER TABLE dbo.kkht_lan_xet DROP CONSTRAINT ck_kkht_run_manifest;
GO
ALTER TABLE dbo.kkht_lan_xet WITH CHECK ADD CONSTRAINT ck_kkht_run_manifest CHECK(
 (pipeline_version NOT IN('KKHT-GROUPS-FULL-1','KKHT-GROUPS-FULL-2','KKHT-GROUPS-FULL-3','KKHT-GROUPS-FULL-4','KKHT-GROUPS-FULL-5') AND ket_qua_cong_bo_json IS NULL)
 OR(pipeline_version IN('KKHT-GROUPS-FULL-1','KKHT-GROUPS-FULL-2','KKHT-GROUPS-FULL-3','KKHT-GROUPS-FULL-4','KKHT-GROUPS-FULL-5') AND((trang_thai='succeeded' AND ket_qua_cong_bo_json IS NOT NULL AND ISJSON(ket_qua_cong_bo_json)=1)
 OR(trang_thai<>'succeeded' AND ket_qua_cong_bo_json IS NULL))));

GO
ALTER TABLE dbo.kkht_ket_qua_xet DROP CONSTRAINT ck_kkht_result;
GO
ALTER TABLE dbo.kkht_ket_qua_xet WITH CHECK ADD CONSTRAINT ck_kkht_result CHECK(generation>0 AND (hoc_phi_da_nop>=0 OR dinh_dang_ket_qua IN(4,5,6)) AND ISJSON(can_cu_json)=1
  AND((trang_thai='KHONG_XET' AND(dinh_dang_ket_qua=6 OR diem_tb_hoc_bong IS NULL) AND ly_do IS NOT NULL)
   OR(trang_thai IN('DAT','KHONG_DAT') AND diem_tb_hoc_bong IS NOT NULL AND diem_tb_hoc_bong BETWEEN 0 AND 10
    AND diem_ren_luyen IS NOT NULL AND diem_ren_luyen BETWEEN 0 AND 100)));
GO
-- Source tuition already permits signed due/paid (V100). Results open signed due only in result5.
ALTER TABLE dbo.kkht_ket_qua_xet DROP CONSTRAINT ck_hpts_kkht_ket_qua_xet_due;
ALTER TABLE dbo.kkht_ket_qua_xet WITH CHECK ADD CONSTRAINT ck_hpts_kkht_ket_qua_xet_due CHECK(hoc_phi IS NULL OR hoc_phi>=0 OR dinh_dang_ket_qua IN(5,6));
GO
-- Extend V109 guards to FULL-5/result6 without changing earlier result meanings.
CREATE OR ALTER TRIGGER dbo.tr_kkht_result_derived ON dbo.kkht_ket_qua_xet AFTER INSERT AS
BEGIN
 SET NOCOUNT ON;
 -- A non-evaluated or failed gate has no fabricated level comparisons.
 IF EXISTS(SELECT 1 FROM inserted k WHERE k.dinh_dang_ket_qua IN(2,3,4,5,6) AND k.ket_qua_dieu_kien<>'DAT'
   AND EXISTS(SELECT 1 FROM OPENJSON(k.phan_loai_json))) THROW 51975,'DERIVED_OUTPUT_INVALID',1;

 IF EXISTS(SELECT 1 FROM inserted k JOIN dbo.kkht_lan_xet r ON r.id=k.lan_xet_id
  CROSS APPLY(VALUES(
   TRY_CONVERT(decimal(4,2),JSON_VALUE(r.cau_hinh_ap_dung_json,'$.levels.A.academicAverageMin')),
   TRY_CONVERT(int,JSON_VALUE(r.cau_hinh_ap_dung_json,'$.levels.A.conductScoreMin')),
   TRY_CONVERT(decimal(19,4),JSON_VALUE(r.cau_hinh_ap_dung_json,'$.levels.A.tuitionMultiplier')),
   TRY_CONVERT(decimal(4,2),JSON_VALUE(r.cau_hinh_ap_dung_json,'$.levels.B.academicAverageMin')),
   TRY_CONVERT(int,JSON_VALUE(r.cau_hinh_ap_dung_json,'$.levels.B.conductScoreMin')),
   TRY_CONVERT(decimal(19,4),JSON_VALUE(r.cau_hinh_ap_dung_json,'$.levels.B.tuitionMultiplier')),
   TRY_CONVERT(decimal(4,2),JSON_VALUE(r.cau_hinh_ap_dung_json,'$.levels.C.academicAverageMin')),
   TRY_CONVERT(int,JSON_VALUE(r.cau_hinh_ap_dung_json,'$.levels.C.conductScoreMin')),
   TRY_CONVERT(decimal(19,4),JSON_VALUE(r.cau_hinh_ap_dung_json,'$.levels.C.tuitionMultiplier')))) v(a,ad,am,b,bd,bm,c,cd,cm)
  CROSS APPLY(VALUES(CASE WHEN k.diem_tb_hoc_bong>=v.a AND k.diem_ren_luyen>=v.ad THEN 'A'
    WHEN k.diem_tb_hoc_bong>=v.b AND k.diem_ren_luyen>=v.bd THEN 'B'
    WHEN k.diem_tb_hoc_bong>=v.c AND k.diem_ren_luyen>=v.cd THEN 'C' END)) chosen(level)
  WHERE k.dinh_dang_ket_qua IN(2,3,4,5,6) AND k.ket_qua_dieu_kien='DAT' AND(
   v.a IS NULL OR v.ad IS NULL OR v.am IS NULL OR v.b IS NULL OR v.bd IS NULL OR v.bm IS NULL
   OR v.c IS NULL OR v.cd IS NULL OR v.cm IS NULL OR k.diem_tb_hoc_bong IS NULL OR k.diem_ren_luyen IS NULL
   OR NOT(v.a>v.b AND v.b>v.c AND v.ad>v.bd AND v.bd>v.cd AND v.am>=v.bm AND v.bm>=v.cm AND v.cm>0)
   OR EXISTS(SELECT k.loai_hoc_bong COLLATE Latin1_General_100_BIN2 EXCEPT SELECT chosen.level COLLATE Latin1_General_100_BIN2)
   OR k.trang_thai<>CASE WHEN chosen.level IS NULL THEN 'KHONG_DAT' ELSE 'DAT' END
   OR(chosen.level IS NOT NULL AND k.he_so_hoc_phi<>CASE chosen.level WHEN 'A' THEN v.am WHEN 'B' THEN v.bm ELSE v.cm END)
   OR(SELECT COUNT(*) FROM OPENJSON(k.phan_loai_json))<>CASE chosen.level WHEN 'A' THEN 1 WHEN 'B' THEN 2 ELSE 3 END
   OR EXISTS(SELECT 1 FROM OPENJSON(k.phan_loai_json) j
    OUTER APPLY OPENJSON(j.[value]) WITH(loai varchar(1),diemHocBongToiThieu nvarchar(128),diemRenLuyenToiThieu int,dat bit) x
    WHERE x.loai IS NULL OR x.loai<>CASE j.[key] WHEN '0' THEN 'A' WHEN '1' THEN 'B' WHEN '2' THEN 'C' ELSE '?' END
     OR x.dat IS NULL OR x.dat<>CASE WHEN x.loai=chosen.level THEN 1 ELSE 0 END
     OR TRY_CONVERT(decimal(4,2),x.diemHocBongToiThieu) IS NULL
     OR TRY_CONVERT(decimal(4,2),x.diemHocBongToiThieu)<>CASE x.loai WHEN 'A' THEN v.a WHEN 'B' THEN v.b ELSE v.c END
     OR x.diemRenLuyenToiThieu IS NULL OR x.diemRenLuyenToiThieu<>CASE x.loai WHEN 'A' THEN v.ad WHEN 'B' THEN v.bd ELSE v.cd END)
  )) THROW 51975,'DERIVED_CLASSIFICATION_INVALID',1;

 IF EXISTS(SELECT 1 FROM inserted k CROSS APPLY dbo.fn_hb_kkht_tien(CASE WHEN k.dinh_dang_ket_qua IN(5,6) THEN CASE WHEN k.hoc_phi>0 THEN k.hoc_phi END WHEN k.dinh_dang_ket_qua IN(3,4) THEN k.hoc_phi ELSE k.hoc_phi_da_nop END,k.he_so_hoc_phi) m
  WHERE k.dinh_dang_ket_qua IN(2,3,4,5,6) AND k.trang_thai='DAT' AND(k.dinh_dang_ket_qua NOT IN(5,6) OR k.hoc_phi>0) AND(
   m.chua_lam_tron IS NULL OR m.tu_dong IS NULL OR k.so_tien_tu_dong<>m.tu_dong
   OR k.so_tien_chua_lam_tron COLLATE Latin1_General_100_BIN2<>m.chua_lam_tron COLLATE Latin1_General_100_BIN2
   OR DATALENGTH(k.so_tien_chua_lam_tron)<>DATALENGTH(m.chua_lam_tron)
   OR ISNULL(JSON_VALUE(k.can_cu_tien_json,'$.formula'),'') COLLATE Latin1_General_100_BIN2<>CASE WHEN k.dinh_dang_ket_qua IN(3,4,5,6) THEN 'TUITION_DUE' ELSE 'ACTUAL_PAID_TUITION' END
   OR ISNULL(JSON_VALUE(k.can_cu_tien_json,'$.rounding'),'') COLLATE Latin1_General_100_BIN2<>'HALF_UP'
   OR ISNULL(JSON_VALUE(k.can_cu_tien_json,'$.stage'),'') COLLATE Latin1_General_100_BIN2<>'FINAL_AMOUNT'
   OR ISNULL(TRY_CONVERT(int,JSON_VALUE(k.can_cu_tien_json,'$.scale')),-1)<>0
   OR TRY_CONVERT(decimal(28,10),JSON_VALUE(k.can_cu_tien_json,'$.tuition')) IS NULL
   OR TRY_CONVERT(decimal(28,10),JSON_VALUE(k.can_cu_tien_json,'$.tuition'))<>CASE WHEN k.dinh_dang_ket_qua IN(3,4,5,6) THEN k.hoc_phi ELSE k.hoc_phi_da_nop END
   OR TRY_CONVERT(decimal(19,4),JSON_VALUE(k.can_cu_tien_json,'$.multiplier')) IS NULL
   OR TRY_CONVERT(decimal(19,4),JSON_VALUE(k.can_cu_tien_json,'$.multiplier'))<>k.he_so_hoc_phi
   OR ISNULL(JSON_VALUE(k.can_cu_tien_json,'$.unrounded'),'') COLLATE Latin1_General_100_BIN2<>m.chua_lam_tron COLLATE Latin1_General_100_BIN2
   OR ISNULL(DATALENGTH(JSON_VALUE(k.can_cu_tien_json,'$.unrounded')),-1)<>2*DATALENGTH(m.chua_lam_tron)
   OR ISNULL(JSON_VALUE(k.can_cu_tien_json,'$.rounded'),'') COLLATE Latin1_General_100_BIN2<>CONVERT(varchar(38),m.tu_dong) COLLATE Latin1_General_100_BIN2
   OR ISNULL(DATALENGTH(JSON_VALUE(k.can_cu_tien_json,'$.rounded')),-1)<>2*DATALENGTH(CONVERT(varchar(38),m.tu_dong))
  )) THROW 51975,'DERIVED_AMOUNT_INVALID',1;
END;
GO
-- Previous definition V101; preserve configured group fences.
CREATE OR ALTER TRIGGER dbo.tr_kkht_full_publish ON dbo.kkht_lan_xet AFTER INSERT,UPDATE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM inserted i LEFT JOIN deleted d ON d.id=i.id WHERE d.id IS NULL AND i.pipeline_version IN('KKHT-GROUPS-FULL-1','KKHT-GROUPS-FULL-2','KKHT-GROUPS-FULL-3','KKHT-GROUPS-FULL-4','KKHT-GROUPS-FULL-5')
  AND(i.trang_thai<>'queued' OR i.attempt<>0 OR i.generation<>0)) THROW 51976,'RESULT_INTEGRITY_FAILED',1;
 IF EXISTS(SELECT 1 FROM inserted i JOIN deleted d ON d.id=i.id WHERE i.pipeline_version IN('KKHT-GROUPS-FULL-1','KKHT-GROUPS-FULL-2','KKHT-GROUPS-FULL-3','KKHT-GROUPS-FULL-4','KKHT-GROUPS-FULL-5') AND i.trang_thai='succeeded'
  AND(d.trang_thai<>'running' OR d.generation<>i.generation OR d.worker_owner IS NULL OR d.lease_until<=SYSUTCDATETIME() OR d.attempt_deadline<=SYSUTCDATETIME()
   OR i.result_hash<>dbo.fn_hb_json_sha256(i.ket_qua_cong_bo_json)
   OR ISNULL(TRY_CONVERT(int,JSON_VALUE(i.ket_qua_cong_bo_json,'$.formatVersion')),0)<>CASE WHEN i.pipeline_version IN('KKHT-GROUPS-FULL-4','KKHT-GROUPS-FULL-5') THEN 2 ELSE 1 END
   OR ISNULL(LEN(JSON_VALUE(i.ket_qua_cong_bo_json,'$.dataHash')),0)<>43
   OR(SELECT COUNT_BIG(*) FROM dbo.kkht_ket_qua_xet k WHERE k.lan_xet_id=i.id AND k.generation=i.generation)<>i.total
   OR(SELECT COUNT(*) FROM OPENJSON(i.can_cu_du_lieu,'$.studentIds'))<>i.total
   OR EXISTS(SELECT k.sinh_vien_id FROM dbo.kkht_ket_qua_xet k WHERE k.lan_xet_id=i.id AND k.generation=i.generation
    EXCEPT SELECT TRY_CONVERT(bigint,j.value) FROM OPENJSON(i.can_cu_du_lieu,'$.studentIds') j)
   OR EXISTS(SELECT TRY_CONVERT(bigint,j.value) FROM OPENJSON(i.can_cu_du_lieu,'$.studentIds') j
    EXCEPT SELECT k.sinh_vien_id FROM dbo.kkht_ket_qua_xet k WHERE k.lan_xet_id=i.id AND k.generation=i.generation)
   OR EXISTS(SELECT 1 FROM dbo.kkht_ket_qua_xet k WHERE k.lan_xet_id=i.id AND k.generation=i.generation AND(k.dinh_dang_ket_qua<>CASE i.pipeline_version WHEN 'KKHT-GROUPS-FULL-5' THEN 6 WHEN 'KKHT-GROUPS-FULL-4' THEN 5 WHEN 'KKHT-GROUPS-FULL-3' THEN 4 WHEN 'KKHT-GROUPS-FULL-2' THEN 3 ELSE 2 END OR k.hoc_ky_id<>i.hoc_ky_id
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
  WHERE i.pipeline_version IN('KKHT-GROUPS-FULL-1','KKHT-GROUPS-FULL-2','KKHT-GROUPS-FULL-3','KKHT-GROUPS-FULL-4','KKHT-GROUPS-FULL-5') AND i.trang_thai='succeeded' AND(
   f.rootId IS NULL OR v.id IS NULL OR q.id<>f.rootId OR q.hoc_ky_id<>i.hoc_ky_id OR f.cohortId IS NULL OR f.groupId IS NULL OR q.khoa_hoc_id<>f.cohortId OR q.nhom_ctdt_id<>f.groupId
   OR m.resultIds IS NULL OR m.eligibleResultIds IS NULL OR(i.pipeline_version NOT IN('KKHT-GROUPS-FULL-4','KKHT-GROUPS-FULL-5') AND(m.totalAmount IS NULL OR m.remainingIfAllSelected IS NULL))
   OR m.studentCount IS NULL OR f.studentCount IS NULL OR f.studentCount<>v.so_sinh_vien
   OR(i.pipeline_version NOT IN('KKHT-GROUPS-FULL-4','KKHT-GROUPS-FULL-5') AND m.studentCount<>v.so_sinh_vien)
   OR(i.pipeline_version IN('KKHT-GROUPS-FULL-4','KKHT-GROUPS-FULL-5') AND(m.studentCount<f.studentCount OR m.studentCount<>(SELECT COUNT(*) FROM dbo.kkht_ket_qua_xet k WHERE k.lan_xet_id=i.id AND k.generation=i.generation AND k.khoa_hoc_id=f.cohortId AND k.nhom_ctdt_id=f.groupId)))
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
 IF EXISTS(SELECT 1 FROM inserted i WHERE i.pipeline_version IN('KKHT-GROUPS-FULL-1','KKHT-GROUPS-FULL-2','KKHT-GROUPS-FULL-3','KKHT-GROUPS-FULL-4','KKHT-GROUPS-FULL-5') AND i.trang_thai='succeeded'
  AND(SELECT COUNT(*) FROM OPENJSON(i.ket_qua_cong_bo_json,'$.groups'))<>(SELECT COUNT(DISTINCT JSON_VALUE(g.value,'$.fund.cohortId')+':'+JSON_VALUE(g.value,'$.fund.groupId')) FROM OPENJSON(i.ket_qua_cong_bo_json,'$.groups') g))
  THROW 51976,'RESULT_INTEGRITY_FAILED',1;
END;
GO
-- Extend V109 guards to FULL-5/result6 without changing earlier result meanings.
CREATE OR ALTER TRIGGER dbo.tr_kkht_selection_append ON dbo.kkht_lua_chon_xuat AFTER INSERT,UPDATE,DELETE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM deleted) THROW 51977,'SELECTION_APPEND_ONLY',1;
 IF EXISTS(SELECT 1 FROM inserted i LEFT JOIN dbo.kkht_lan_xet r WITH(UPDLOCK,HOLDLOCK) ON r.id=i.lan_xet_id
  LEFT JOIN dbo.kkht_dot_xet d ON d.id=i.dot_xet_id
  WHERE r.id IS NULL OR r.dot_xet_id<>i.dot_xet_id OR r.trang_thai<>'succeeded' OR r.pipeline_version NOT IN('KKHT-GROUPS-FULL-1','KKHT-GROUPS-FULL-2','KKHT-GROUPS-FULL-3','KKHT-GROUPS-FULL-4','KKHT-GROUPS-FULL-5') OR r.result_hash<>i.result_hash
   OR d.trang_thai<>N'draft' OR d.phien_ban_dau_vao<>r.input_revision OR d.pham_vi_hien_tai_id<>r.pham_vi_id
   OR EXISTS(SELECT 1 FROM dbo.kkht_lan_xet newer WHERE newer.dot_xet_id=r.dot_xet_id AND newer.lan_chay>r.lan_chay)
   OR(SELECT COUNT(*) FROM OPENJSON(i.result_ids_json))<>(SELECT COUNT(DISTINCT TRY_CONVERT(bigint,j.value)) FROM OPENJSON(i.result_ids_json) j)
   OR EXISTS(SELECT 1 FROM OPENJSON(i.result_ids_json) j LEFT JOIN dbo.kkht_ket_qua_xet k ON k.id=TRY_CONVERT(bigint,j.value)
    WHERE k.id IS NULL OR k.lan_xet_id<>r.id OR k.generation<>r.published_generation OR k.trang_thai<>'DAT'))
  THROW 51977,'SELECTION_RESULT_INVALID',1;
END;
GO
-- Extend V109 guards to FULL-5/result6 without changing earlier result meanings.
CREATE OR ALTER TRIGGER dbo.tr_kkht_publish_hash_exact ON dbo.kkht_lan_xet AFTER INSERT,UPDATE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM inserted i WHERE i.pipeline_version IN('KKHT-GROUPS-FULL-1','KKHT-GROUPS-FULL-2','KKHT-GROUPS-FULL-3','KKHT-GROUPS-FULL-4','KKHT-GROUPS-FULL-5') AND i.trang_thai='succeeded'
  AND(i.result_hash IS NULL OR i.ket_qua_cong_bo_json IS NULL
   OR i.result_hash COLLATE Latin1_General_100_BIN2<>dbo.fn_hb_json_sha256(i.ket_qua_cong_bo_json) COLLATE Latin1_General_100_BIN2))
  THROW 51976,'RESULT_INTEGRITY_FAILED',1;
END;
GO
-- Extend V109 guards to FULL-5/result6 without changing earlier result meanings.
CREATE OR ALTER TRIGGER dbo.tr_hb_export_immutable ON dbo.hb_ban_xuat AFTER INSERT,UPDATE,DELETE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM deleted) THROW 51985,'EXPORT_APPEND_ONLY',1;
 IF EXISTS(
  SELECT 1 FROM inserted e
  LEFT JOIN dbo.kkht_lua_chon_xuat s ON s.id=e.lua_chon_xuat_id
  LEFT JOIN dbo.kkht_lan_xet r WITH(UPDLOCK,HOLDLOCK) ON r.id=e.lan_xet_id
  LEFT JOIN dbo.kkht_dot_xet d ON d.id=r.dot_xet_id
  WHERE s.id IS NULL OR r.id IS NULL OR d.id IS NULL OR s.lan_xet_id<>r.id OR s.dot_xet_id<>r.dot_xet_id
   OR r.trang_thai<>'succeeded' OR r.pipeline_version NOT IN('KKHT-GROUPS-FULL-1','KKHT-GROUPS-FULL-2','KKHT-GROUPS-FULL-3','KKHT-GROUPS-FULL-4','KKHT-GROUPS-FULL-5')
   OR r.published_generation IS NULL OR r.published_generation<>r.generation
   OR r.result_hash IS NULL OR s.result_hash COLLATE Latin1_General_100_BIN2<>r.result_hash COLLATE Latin1_General_100_BIN2
   OR d.trang_thai<>N'draft' OR d.phien_ban_dau_vao<>r.input_revision OR d.pham_vi_hien_tai_id<>r.pham_vi_id
   OR d.quy_tac_id<>r.quy_tac_id
   OR EXISTS(SELECT 1 FROM dbo.kkht_lan_xet n WHERE n.dot_xet_id=r.dot_xet_id AND n.lan_chay>r.lan_chay)
 ) THROW 51984,'EXPORT_REFERENCE_INVALID',1;
END;
GO
-- Previous definition V101; preserve configured group fences.
CREATE OR ALTER TRIGGER dbo.tr_hpts_publish_paid ON dbo.kkht_lan_xet AFTER INSERT,UPDATE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM inserted i
  CROSS APPLY OPENJSON(i.ket_qua_cong_bo_json,'$.groups') WITH(fund nvarchar(max) AS JSON) g
  CROSS APPLY OPENJSON(g.fund) WITH(versionId bigint,cohortId bigint,groupId bigint) f
  JOIN dbo.kkht_phien_quy v ON v.id=f.versionId
  WHERE i.pipeline_version IN('KKHT-GROUPS-FULL-2','KKHT-GROUPS-FULL-3','KKHT-GROUPS-FULL-4','KKHT-GROUPS-FULL-5') AND i.trang_thai='succeeded'
   AND v.tong_hoc_phi<>ISNULL((SELECT SUM(k.hoc_phi_da_nop) FROM dbo.kkht_ket_qua_xet k
    WHERE k.lan_xet_id=i.id AND k.generation=i.generation AND k.khoa_hoc_id=f.cohortId AND k.nhom_ctdt_id=f.groupId),0))
  THROW 51976,'RESULT_INTEGRITY_FAILED',1;
END;
GO

CREATE OR ALTER TRIGGER dbo.tr_hb_signed_paid_format ON dbo.kkht_ket_qua_xet AFTER INSERT AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM inserted i JOIN dbo.kkht_lan_xet r ON r.id=i.lan_xet_id
  WHERE (i.dinh_dang_ket_qua=4 AND r.pipeline_version<>'KKHT-GROUPS-FULL-3')
     OR (r.pipeline_version='KKHT-GROUPS-FULL-3' AND i.dinh_dang_ket_qua<>4)
     OR (i.dinh_dang_ket_qua=5 AND r.pipeline_version<>'KKHT-GROUPS-FULL-4')
     OR (r.pipeline_version='KKHT-GROUPS-FULL-4' AND i.dinh_dang_ket_qua<>5)
     OR (i.dinh_dang_ket_qua=6 AND r.pipeline_version<>'KKHT-GROUPS-FULL-5')
     OR (r.pipeline_version='KKHT-GROUPS-FULL-5' AND i.dinh_dang_ket_qua<>6))
  THROW 51987,'SIGNED_PAID_VERSION_MISMATCH',1;
END;
GO

-- Previous definition V97; final money, append-only and effectivity fences unchanged.
CREATE OR ALTER TRIGGER dbo.tr_hb_council_rows ON dbo.hb_ket_qua_cuoi AFTER INSERT,UPDATE,DELETE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM deleted d LEFT JOIN inserted i ON i.id=d.id WHERE i.id IS NULL OR d.dang_hieu_luc<>0 OR i.dang_hieu_luc<>1 OR EXISTS(
  SELECT i.id,i.phien_id,i.ket_qua_kkht_id,i.sinh_vien_id,i.hoc_ky_id,CONVERT(varbinary(max),i.quyet_dinh),i.muc_hb_cuoi,CONVERT(varbinary(max),i.ly_do)
  EXCEPT SELECT d.id,d.phien_id,d.ket_qua_kkht_id,d.sinh_vien_id,d.hoc_ky_id,CONVERT(varbinary(max),d.quyet_dinh),d.muc_hb_cuoi,CONVERT(varbinary(max),d.ly_do))) THROW 51996,'COUNCIL_ROWS_APPEND_ONLY',1;
 IF EXISTS(SELECT 1 FROM inserted i JOIN deleted d ON d.id=i.id JOIN dbo.hb_phien_ket_qua_hoi_dong h ON h.id=i.phien_id WHERE
  NOT EXISTS(SELECT 1 FROM dbo.hb_kiem_tra_ket_qua v WHERE v.phien_id=i.phien_id AND v.trang_thai='confirmed') OR
  COALESCE(APPLOCK_MODE('public',CONCAT(N'hocbong:council:run:',h.lan_xet_kkht_id),'Transaction'),'NoLock')<>N'Exclusive' OR
  COALESCE(APPLOCK_MODE('public',N'ctsv.hocbong.kkht.rounds','Transaction'),'NoLock')<>N'Exclusive') THROW 51997,'EFFECTIVITY_CONFIRMATION_REQUIRED',1;
 IF EXISTS(SELECT 1 FROM inserted i LEFT JOIN deleted old ON old.id=i.id LEFT JOIN dbo.hb_phien_ket_qua_hoi_dong h ON h.id=i.phien_id LEFT JOIN dbo.kkht_ket_qua_xet k ON k.id=i.ket_qua_kkht_id WHERE old.id IS NULL AND(
  i.dang_hieu_luc<>0 OR h.id IS NULL OR h.hoan_tat<>0 OR k.id IS NULL OR k.ket_qua_dieu_kien<>'DAT' OR(k.so_tien_tu_dong IS NULL AND k.dinh_dang_ket_qua NOT IN(5,6)) OR k.trang_thai<>'DAT' OR k.loai_hoc_bong IS NULL
  OR k.lan_xet_id<>h.lan_xet_kkht_id OR k.generation<>h.generation OR k.sinh_vien_id<>i.sinh_vien_id OR k.hoc_ky_id<>i.hoc_ky_id OR i.hoc_ky_id<>h.hoc_ky_id
  OR COALESCE(APPLOCK_MODE('public',CONCAT(N'hocbong:council:run:',h.lan_xet_kkht_id),'Transaction'),'NoLock')<>N'Exclusive'
  OR(i.quyet_dinh='CAP' AND(k.so_tien_tu_dong IS NULL OR i.muc_hb_cuoi<>k.so_tien_tu_dong) AND NULLIF(LTRIM(RTRIM(i.ly_do)),N'') IS NULL))) THROW 51996,'COUNCIL_ROW_INVALID',1;
END;
GO

-- Missing evidence is explicit; no invented tuition IDs or a zero award in place of unknown money.
CREATE OR ALTER TRIGGER dbo.tr_hpkx_result_evidence ON dbo.kkht_ket_qua_xet AFTER INSERT AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM inserted k WHERE k.dinh_dang_ket_qua IN(5,6) AND(
  JSON_QUERY(k.can_cu_json,'$.tuition') IS NULL OR JSON_QUERY(k.can_cu_json,'$.tuition.issues') IS NULL
  OR EXISTS(SELECT JSON_VALUE(k.can_cu_json,'$.tuitionId') EXCEPT SELECT JSON_VALUE(k.can_cu_json,'$.tuition.rowId'))
  OR(JSON_VALUE(k.can_cu_json,'$.tuition.rowId') IS NULL AND(k.hoc_phi_da_nop<>0 OR k.hoc_phi IS NOT NULL OR JSON_VALUE(k.can_cu_json,'$.tuition.actualPaid') IS NOT NULL OR JSON_VALUE(k.can_cu_json,'$.tuition.tuitionDue') IS NOT NULL))
  OR(JSON_VALUE(k.can_cu_json,'$.tuition.rowId') IS NOT NULL AND ISNULL(TRY_CONVERT(bigint,JSON_VALUE(k.can_cu_json,'$.tuition.rowId')),0)<1)
  OR(JSON_VALUE(k.can_cu_json,'$.tuition.actualPaid') IS NOT NULL AND TRY_CONVERT(decimal(28,10),JSON_VALUE(k.can_cu_json,'$.tuition.actualPaid')) IS NULL)
  OR k.hoc_phi_da_nop<>CASE WHEN k.dinh_dang_ket_qua=6 AND JSON_VALUE(k.can_cu_json,'$.fundContribution.included')='false' THEN 0 ELSE ISNULL(TRY_CONVERT(decimal(28,10),JSON_VALUE(k.can_cu_json,'$.tuition.actualPaid')),0) END
  OR(JSON_VALUE(k.can_cu_json,'$.tuition.tuitionDue') IS NOT NULL AND TRY_CONVERT(decimal(28,10),JSON_VALUE(k.can_cu_json,'$.tuition.tuitionDue')) IS NULL)
  OR EXISTS(SELECT k.hoc_phi EXCEPT SELECT TRY_CONVERT(decimal(28,10),JSON_VALUE(k.can_cu_json,'$.tuition.tuitionDue')))
  OR ISNULL(JSON_QUERY(k.can_cu_json,'$.tuition.issues'),N'') COLLATE Latin1_General_100_BIN2<>
   CASE WHEN JSON_VALUE(k.can_cu_json,'$.tuition.rowId') IS NULL THEN N'["MISSING_TUITION"]' ELSE
    N'['+ISNULL(STUFF(CONCAT(CASE WHEN JSON_VALUE(k.can_cu_json,'$.tuition.actualPaid') IS NULL THEN N',"NULL_PAID_TUITION"' ELSE N'' END,
     CASE WHEN k.hoc_phi IS NULL THEN N',"NULL_DUE_TUITION"' WHEN k.hoc_phi=0 THEN N',"ZERO_DUE_TUITION"' WHEN k.hoc_phi<0 THEN N',"NEGATIVE_DUE_TUITION"' ELSE N'' END),1,1,N''),N'')+N']' END COLLATE Latin1_General_100_BIN2
 )) THROW 52009,'TUITION_EVIDENCE_INVALID',1;
 IF EXISTS(SELECT 1 FROM inserted k WHERE k.dinh_dang_ket_qua IN(5,6) AND k.trang_thai='DAT' AND(k.hoc_phi IS NULL OR k.hoc_phi<=0) AND(
  ISNULL(JSON_VALUE(k.can_cu_tien_json,'$.formula'),'') COLLATE Latin1_General_100_BIN2<>'TUITION_DUE'
  OR ISNULL(JSON_VALUE(k.can_cu_tien_json,'$.stage'),'') COLLATE Latin1_General_100_BIN2<>'AMOUNT_UNAVAILABLE'
  OR ISNULL(JSON_VALUE(k.can_cu_tien_json,'$.rounding'),'') COLLATE Latin1_General_100_BIN2<>'HALF_UP'
  OR ISNULL(TRY_CONVERT(int,JSON_VALUE(k.can_cu_tien_json,'$.scale')),-1)<>0
  OR JSON_VALUE(k.can_cu_tien_json,'$.unrounded') IS NOT NULL OR JSON_VALUE(k.can_cu_tien_json,'$.rounded') IS NOT NULL
  OR EXISTS(SELECT k.hoc_phi EXCEPT SELECT TRY_CONVERT(decimal(28,10),JSON_VALUE(k.can_cu_tien_json,'$.tuition')))
  OR(JSON_VALUE(k.can_cu_tien_json,'$.tuition') IS NOT NULL AND TRY_CONVERT(decimal(28,10),JSON_VALUE(k.can_cu_tien_json,'$.tuition')) IS NULL)
  OR TRY_CONVERT(decimal(19,4),JSON_VALUE(k.can_cu_tien_json,'$.multiplier')) IS NULL
  OR TRY_CONVERT(decimal(19,4),JSON_VALUE(k.can_cu_tien_json,'$.multiplier'))<>k.he_so_hoc_phi
 )) THROW 51975,'DERIVED_AMOUNT_INVALID',1;
END;
GO

-- NULL is a complete-sum state, not SUM's usual "ignore NULL" behavior.
CREATE OR ALTER TRIGGER dbo.tr_hpkx_publish_totals ON dbo.kkht_lan_xet AFTER INSERT,UPDATE AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM inserted i
  CROSS APPLY OPENJSON(i.ket_qua_cong_bo_json,'$.groups') WITH(fund nvarchar(max) AS JSON,totalAmount nvarchar(128),remainingIfAllSelected nvarchar(128)) g
  CROSS APPLY OPENJSON(g.fund) WITH(versionId bigint,cohortId bigint,groupId bigint,studentCount int) f
  CROSS APPLY(SELECT COUNT(CASE WHEN k.trang_thai='DAT' AND k.so_tien_tu_dong IS NULL THEN 1 END) unknowns,
   ISNULL(SUM(CASE WHEN k.trang_thai='DAT' THEN k.so_tien_tu_dong ELSE 0 END),0) total,
   COUNT(CASE WHEN JSON_VALUE(k.can_cu_json,'$.fundContribution.included')='true' THEN 1 END) validContributors,
   COUNT(CASE WHEN JSON_VALUE(k.can_cu_json,'$.tuition.actualPaid') IS NOT NULL THEN 1 END) paidContributors
   FROM dbo.kkht_ket_qua_xet k WHERE k.lan_xet_id=i.id AND k.generation=i.generation AND k.khoa_hoc_id=f.cohortId AND k.nhom_ctdt_id=f.groupId) a
  WHERE i.pipeline_version IN('KKHT-GROUPS-FULL-4','KKHT-GROUPS-FULL-5') AND i.trang_thai='succeeded' AND(
   f.studentCount<>CASE WHEN i.pipeline_version='KKHT-GROUPS-FULL-5' THEN a.validContributors ELSE a.paidContributors END
   OR(a.unknowns>0 AND(g.totalAmount IS NOT NULL OR g.remainingIfAllSelected IS NOT NULL))
   OR(a.unknowns=0 AND(g.totalAmount IS NULL OR g.remainingIfAllSelected IS NULL
    OR g.totalAmount COLLATE Latin1_General_100_BIN2<>CONVERT(varchar(38),a.total) COLLATE Latin1_General_100_BIN2
    OR DATALENGTH(g.totalAmount)<>2*DATALENGTH(CONVERT(varchar(38),a.total))
    OR g.remainingIfAllSelected COLLATE Latin1_General_100_BIN2<>dbo.fn_hpkx_remaining((SELECT v.quy_su_dung FROM dbo.kkht_phien_quy v WHERE v.id=f.versionId),a.total) COLLATE Latin1_General_100_BIN2
    OR DATALENGTH(g.remainingIfAllSelected)<>2*DATALENGTH(dbo.fn_hpkx_remaining((SELECT v.quy_su_dung FROM dbo.kkht_phien_quy v WHERE v.id=f.versionId),a.total))))
  )) THROW 51976,'RESULT_INTEGRITY_FAILED',1;
END;
GO

ALTER TABLE dbo.kkht_kiem_tra_dieu_kien DROP CONSTRAINT ck_kkht_condition_value;
ALTER TABLE dbo.kkht_kiem_tra_dieu_kien WITH CHECK ADD CONSTRAINT ck_kkht_condition_value CHECK(
 (ket_qua='KHONG_AP_DUNG' AND thuc_te IS NULL AND nguong IS NULL)
 OR(ket_qua IN('DAT','KHONG_DAT') AND thuc_te IS NOT NULL AND nguong IS NOT NULL)
 OR(ket_qua='CANH_BAO' AND ma_dieu_kien='COURSE_FINAL_GRADE_MIN' AND nguong IS NOT NULL));
GO
CREATE TRIGGER dbo.tr_hb_academic_warning_evidence ON dbo.kkht_ket_qua_xet AFTER INSERT AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM inserted k WHERE k.dinh_dang_ket_qua=6 AND(
  ISNULL(JSON_VALUE(k.can_cu_json,'$.academic.version'),'') COLLATE Latin1_General_100_BIN2<>'ACADEMIC_WARNINGS_1'
  OR JSON_QUERY(k.can_cu_json,'$.academic.issues') IS NULL
  OR LEFT(LTRIM(JSON_QUERY(k.can_cu_json,'$.academic.issues')),1)<>'['
  OR JSON_QUERY(k.can_cu_json,'$.academic.academicRows') IS NULL
  OR JSON_QUERY(k.can_cu_json,'$.academic.missingCourseRows') IS NULL
  OR ISNULL(TRY_CONVERT(bigint,JSON_VALUE(k.can_cu_json,'$.academic.assignedProgrammeId')),0)<>k.chuong_trinh_id
  OR ISNULL(JSON_VALUE(k.can_cu_json,'$.academic.profileStatus'),'') NOT IN('PRESENT','NOT_PRESENT','MISSING','AMBIGUOUS')
  OR ISNULL(JSON_VALUE(k.can_cu_json,'$.fundContribution.included'),'') NOT IN('true','false')
  OR JSON_QUERY(k.can_cu_json,'$.fundContribution.reasons') IS NULL
  OR ISNULL(TRY_CONVERT(decimal(28,10),JSON_VALUE(k.can_cu_json,'$.fundContribution.contribution')),0)<>k.hoc_phi_da_nop
  OR(JSON_VALUE(k.can_cu_json,'$.fundContribution.included')='false' AND k.hoc_phi_da_nop<>0)
  OR EXISTS(SELECT 1 FROM OPENJSON(k.can_cu_json,'$.academic.issues') x WHERE x.type<>1 OR x.value COLLATE Latin1_General_100_BIN2 NOT IN(
   'MISSING_STUDENT','AMBIGUOUS_STUDENT','SOURCE_NOT_PRESENT','MISSING_ACADEMIC','AMBIGUOUS_ACADEMIC','MISSING_PERIOD_PROGRAMME','MISMATCHED_PERIOD_PROGRAMME','MISSING_ACADEMIC_AVERAGE','INVALID_ACADEMIC_AVERAGE','MISSING_CONDUCT_SCORE','INVALID_CONDUCT_SCORE','MISSING_COURSE_GRADES','NULL_COURSE_GRADE'))
  OR(SELECT COUNT(*) FROM OPENJSON(k.can_cu_json,'$.academic.issues'))<>(SELECT COUNT(DISTINCT value) FROM OPENJSON(k.can_cu_json,'$.academic.issues'))
  OR(k.trang_thai='KHONG_XET' AND NOT EXISTS(SELECT 1 FROM OPENJSON(k.can_cu_json,'$.academic.issues') x WHERE x.value NOT IN('MISSING_COURSE_GRADES','NULL_COURSE_GRADE')))
  OR(k.trang_thai<>'KHONG_XET' AND EXISTS(SELECT 1 FROM OPENJSON(k.can_cu_json,'$.academic.issues') x WHERE x.value NOT IN('MISSING_COURSE_GRADES','NULL_COURSE_GRADE')))
 )) THROW 52010,'ACADEMIC_WARNING_EVIDENCE_INVALID',1;
END;
GO
CREATE TRIGGER dbo.tr_hb_academic_warning_condition ON dbo.kkht_kiem_tra_dieu_kien AFTER INSERT AS
BEGIN
 SET NOCOUNT ON;
 IF EXISTS(SELECT 1 FROM inserted c JOIN dbo.kkht_ket_qua_xet k ON k.id=c.ket_qua_id WHERE c.ket_qua='CANH_BAO' AND(
  k.dinh_dang_ket_qua<>6 OR k.trang_thai='KHONG_XET'
  OR NOT EXISTS(SELECT 1 FROM OPENJSON(k.can_cu_json,'$.academic.issues') x WHERE x.value IN('MISSING_COURSE_GRADES','NULL_COURSE_GRADE'))
 )) THROW 52010,'ACADEMIC_WARNING_CONDITION_INVALID',1;
END;
GO

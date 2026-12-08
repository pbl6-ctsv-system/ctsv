-- Owner02/12: remove MGHP operational data only; retain cloud bytes, policy/certificate catalogs, accounts and other modules.
-- Maintenance executes with the application stopped, backup+VERIFYONLY performed by wrapper. No DROP/TRUNCATE/RESEED/repair.
SET NOCOUNT ON;SET XACT_ABORT ON;SET QUOTED_IDENTIFIER ON;SET ANSI_NULLS ON;SET ANSI_WARNINGS ON;SET ARITHABORT ON;SET CONCAT_NULL_YIELDS_NULL ON;SET NUMERIC_ROUNDABORT OFF;
IF DB_NAME()<>N'ctsv_dev' OR CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName'))<>N'DEV2022' THROW 51990,N'Wrong DEV target',1;
IF NOT EXISTS(SELECT 1 FROM sys.extended_properties WHERE class=0 AND name=N'ctsv_dev_owner' AND CONVERT(nvarchar(128),value)=N'ctsv-local-dev-v1') THROW 51990,N'DEV marker missing',1;
IF (SELECT MAX(TRY_CONVERT(int,version)) FROM dbo.flyway_schema_history WHERE success=1)<>55 THROW 51990,N'Expected current V55',1;
IF (SELECT COUNT(*) FROM dbo.mghp_dot_xet)<>5 OR (SELECT COUNT(*) FROM dbo.mghp_ho_so)<>7 THROW 51990,N'Data changed since FR00 inventory; stop and re-inspect',1;
SELECT id INTO #doc FROM dbo.van_ban WHERE ma_phan_he=N'MGHP';
SELECT id INTO #ver FROM dbo.phien_ban_van_ban WHERE van_ban_id IN(SELECT id FROM #doc);
SELECT id INTO #req FROM dbo.yeu_cau_ky WHERE phien_ban_van_ban_id IN(SELECT id FROM #ver);
SELECT id INTO #step FROM dbo.buoc_ky WHERE yeu_cau_ky_id IN(SELECT id FROM #req);
SELECT id INTO #notice FROM dbo.thong_bao WHERE ma_phan_he=N'MGHP';
SELECT id INTO #pub FROM dbo.mghp_cong_bo;
SELECT id INTO #result FROM dbo.mghp_ket_qua_hoc_ky;
IF EXISTS(SELECT 1 FROM shcn.shcn_lien_ket_van_ban_khoa WHERE phien_ban_van_ban_id IN(SELECT id FROM #ver)) OR EXISTS(SELECT 1 FROM dbo.RLVanBanKy WHERE PhienBanVanBanID IN(SELECT id FROM #ver)) THROW 51990,N'MGHP document shared by another module; stop',1;
CREATE TABLE #scope(name sysname COLLATE DATABASE_DEFAULT PRIMARY KEY,predicateSql nvarchar(4000) COLLATE DATABASE_DEFAULT);
INSERT #scope VALUES(N'mghp_ban_tin_ke_toan_nhan',N'1=1');
INSERT #scope VALUES(N'mghp_bien_ban',N'1=1');
INSERT #scope VALUES(N'mghp_bien_dong_quyen_huong',N'1=1');
INSERT #scope VALUES(N'mghp_can_cu_danh_gia',N'1=1');
INSERT #scope VALUES(N'mghp_can_cu_xac_nhan_minh_chung',N'1=1');
INSERT #scope VALUES(N'mghp_cong_bo',N'1=1');
INSERT #scope VALUES(N'mghp_checklist_online',N'1=1');
INSERT #scope VALUES(N'mghp_chinh_sach_dot_xet',N'1=1');
INSERT #scope VALUES(N'mghp_danh_gia_dieu_kien',N'1=1');
INSERT #scope VALUES(N'mghp_doi_chieu_ke_khai',N'1=1');
INSERT #scope VALUES(N'mghp_dong_gui_ke_toan',N'1=1');
INSERT #scope VALUES(N'mghp_dong_qd',N'1=1');
INSERT #scope VALUES(N'mghp_dot_gui_ke_toan',N'1=1');
INSERT #scope VALUES(N'mghp_dot_xet',N'1=1');
INSERT #scope VALUES(N'mghp_giay_to_ho_so',N'1=1');
INSERT #scope VALUES(N'mghp_ho_so',N'1=1');
INSERT #scope VALUES(N'mghp_hoc_ky_de_nghi',N'1=1');
INSERT #scope VALUES(N'mghp_ket_qua_hoc_ky',N'1=1');
INSERT #scope VALUES(N'mghp_ket_qua_kiem_tra_giay_to',N'1=1');
INSERT #scope VALUES(N'mghp_ket_qua_tieu_chi',N'1=1');
INSERT #scope VALUES(N'mghp_khoang_du_dieu_kien',N'1=1');
INSERT #scope VALUES(N'mghp_khoang_huong',N'1=1');
INSERT #scope VALUES(N'mghp_lich_su_lich_trinh',N'1=1');
INSERT #scope VALUES(N'mghp_lien_ket_phien_ban_van_ban',N'1=1');
INSERT #scope VALUES(N'mghp_luot_xet_tiep',N'1=1');
INSERT #scope VALUES(N'mghp_muc_phien_ban_bo_sung',N'1=1');
INSERT #scope VALUES(N'mghp_noi_dung_bo_sung',N'1=1');
INSERT #scope VALUES(N'mghp_nghia_vu_minh_chung',N'1=1');
INSERT #scope VALUES(N'mghp_ngu_canh_cap_nhat_minh_chung',N'1=1');
INSERT #scope VALUES(N'mghp_nguoi_lien_quan',N'1=1');
INSERT #scope VALUES(N'mghp_nguon_chot_dot',N'1=1');
INSERT #scope VALUES(N'mghp_nhat_ky_ho_so',N'1=1');
INSERT #scope VALUES(N'mghp_phien_ban_ho_so',N'1=1');
INSERT #scope VALUES(N'mghp_phien_ban_noi_dung_bo_sung',N'1=1');
INSERT #scope VALUES(N'mghp_phien_ban_qd',N'1=1');
INSERT #scope VALUES(N'mghp_quyen_huong',N'1=1');
INSERT #scope VALUES(N'mghp_quyet_dinh',N'1=1');
INSERT #scope VALUES(N'mghp_su_co_ky',N'1=1');
INSERT #scope VALUES(N'mghp_su_co_ky_lich_su',N'1=1');
INSERT #scope VALUES(N'mghp_tep_minh_chung',N'1=1');
INSERT #scope VALUES(N'mghp_thanh_phan_nguon_chot',N'1=1');
INSERT #scope VALUES(N'mghp_ung_vien_phien_ban_qd',N'1=1');
INSERT #scope VALUES(N'mghp_xac_nhan_ke_toan',N'1=1');
INSERT #scope VALUES(N'mghp_xac_nhan_minh_chung',N'1=1');
INSERT #scope VALUES(N'mghp_yeu_cau_bo_sung',N'1=1');
INSERT #scope VALUES(N'van_ban',N'id IN(SELECT id FROM #doc)');
INSERT #scope VALUES(N'phien_ban_van_ban',N'id IN(SELECT id FROM #ver)');
INSERT #scope VALUES(N'yeu_cau_ky',N'id IN(SELECT id FROM #req)');
INSERT #scope VALUES(N'buoc_ky',N'id IN(SELECT id FROM #step)');
INSERT #scope VALUES(N'lan_goi_dich_vu_ky',N'yeu_cau_ky_id IN(SELECT id FROM #req)');
INSERT #scope VALUES(N'bien_nhan_ky',N'yeu_cau_ky_id IN(SELECT id FROM #req)');
INSERT #scope VALUES(N'tep_ket_qua_ky',N'yeu_cau_ky_id IN(SELECT id FROM #req)');
INSERT #scope VALUES(N'lan_kiem_tra_chung_thu',N'buoc_ky_id IN(SELECT id FROM #step)');
INSERT #scope VALUES(N'yeu_cau_chung_thu_ca',N'buoc_ky_id IN(SELECT id FROM #step)');
INSERT #scope VALUES(N'uy_quyen_ky',N'buoc_ky_id IN(SELECT id FROM #step)');
INSERT #scope VALUES(N'ghi_nhan_xem_van_ban',N'phien_ban_van_ban_id IN(SELECT id FROM #ver)');
INSERT #scope VALUES(N'thong_bao',N'id IN(SELECT id FROM #notice)');
INSERT #scope VALUES(N'nguoi_nhan_thong_bao',N'thong_bao_id IN(SELECT id FROM #notice)');
INSERT #scope VALUES(N'doi_tuong_nhan_thong_bao',N'thong_bao_id IN(SELECT id FROM #notice)');
INSERT #scope VALUES(N'cong_sv_su_kien_cap_nhat',N'cong_bo_id IN(SELECT id FROM #pub) OR ket_qua_hoc_ky_nguon_id IN(SELECT id FROM #result)');
INSERT #scope VALUES(N'cong_sv_ket_qua_mghp',N'cong_bo_id IN(SELECT id FROM #pub) OR ket_qua_hoc_ky_id IN(SELECT id FROM #result)');
-- DELETE always uses dbo + this fixed whitelist. The shcn schema is read ONLY by the ownership guard above.
IF EXISTS(SELECT 1 FROM #scope WHERE OBJECT_ID(N'dbo.'+QUOTENAME(name),N'U') IS NULL) THROW 51990,N'Only explicitly listed dbo tables may be cleaned',1;
IF EXISTS(SELECT 1 FROM #scope WHERE name NOT LIKE N'mghp[_]%' AND predicateSql=N'1=1') THROW 51990,N'Shared tables must have an MGHP-ID predicate',1;

-- Hash every retained row, including retained rows of partially cleaned shared tables. Use actual PK for ordering.
CREATE TABLE #proof(name sysname COLLATE DATABASE_DEFAULT PRIMARY KEY,predicateSql nvarchar(4000) COLLATE DATABASE_DEFAULT,orderSql nvarchar(4000),beforeHash varchar(64),beforeCount bigint);
INSERT #proof(name,predicateSql,orderSql)
 SELECT t.name,CASE WHEN s.name IS NULL THEN N'1=1' ELSE N'CASE WHEN ('+s.predicateSql+N') THEN 0 ELSE 1 END=1' END,
 (SELECT STRING_AGG(CONVERT(nvarchar(max),QUOTENAME(c.name)),N',') WITHIN GROUP(ORDER BY ic.key_ordinal) FROM sys.indexes ix JOIN sys.index_columns ic ON ic.object_id=ix.object_id AND ic.index_id=ix.index_id JOIN sys.columns c ON c.object_id=ic.object_id AND c.column_id=ic.column_id WHERE ix.is_primary_key=1 AND ix.object_id=t.object_id)
 FROM sys.tables t LEFT JOIN #scope s ON s.name=t.name WHERE SCHEMA_NAME(t.schema_id)=N'dbo' AND (s.name IS NULL OR s.predicateSql<>N'1=1');
IF EXISTS(SELECT 1 FROM #proof WHERE orderSql IS NULL) THROW 51990,N'Cannot order retained table proof',1;
DECLARE @name sysname,@predicate nvarchar(4000),@order nvarchar(4000),@sql nvarchar(max),@hash varchar(64),@count bigint;
DECLARE proof CURSOR LOCAL FAST_FORWARD FOR SELECT name,predicateSql,orderSql FROM #proof;OPEN proof;FETCH NEXT FROM proof INTO @name,@predicate,@order;
WHILE @@FETCH_STATUS=0 BEGIN
 SET @sql=N'SELECT @h=CONVERT(varchar(64),HASHBYTES(''SHA2_256'',CONVERT(varbinary(max),(SELECT * FROM dbo.'+QUOTENAME(@name)+N' WHERE '+@predicate+N' ORDER BY '+@order+N' FOR JSON PATH))),2),@n=(SELECT COUNT_BIG(*) FROM dbo.'+QUOTENAME(@name)+N' WHERE '+@predicate+N')';
 EXEC sp_executesql @sql,N'@h varchar(64) OUTPUT,@n bigint OUTPUT',@h=@hash OUTPUT,@n=@count OUTPUT;UPDATE #proof SET beforeHash=@hash,beforeCount=@count WHERE name=@name;
 FETCH NEXT FROM proof INTO @name,@predicate,@order;END;CLOSE proof;DEALLOCATE proof;
SELECT fk.name,OBJECT_NAME(fk.parent_object_id) tableName,fk.is_not_trusted INTO #fk FROM sys.foreign_keys fk WHERE fk.is_disabled=0 AND OBJECT_SCHEMA_NAME(fk.parent_object_id)=N'dbo' AND OBJECT_SCHEMA_NAME(fk.referenced_object_id)=N'dbo' AND EXISTS(SELECT 1 FROM #scope WHERE name=OBJECT_NAME(fk.parent_object_id)) AND EXISTS(SELECT 1 FROM #scope WHERE name=OBJECT_NAME(fk.referenced_object_id));
SELECT tr.name,OBJECT_NAME(tr.parent_id) tableName INTO #tr FROM sys.triggers tr WHERE tr.is_disabled=0 AND OBJECT_SCHEMA_NAME(tr.parent_id)=N'dbo' AND EXISTS(SELECT 1 FROM #scope WHERE name=OBJECT_NAME(tr.parent_id));
CREATE TABLE #deleted(name sysname COLLATE DATABASE_DEFAULT,rowsDeleted bigint);
BEGIN TRY
 BEGIN TRAN;
 DECLARE op CURSOR LOCAL FAST_FORWARD FOR SELECT N'DISABLE TRIGGER '+QUOTENAME(name)+N' ON dbo.'+QUOTENAME(tableName) FROM #tr UNION ALL SELECT N'ALTER TABLE dbo.'+QUOTENAME(tableName)+N' NOCHECK CONSTRAINT '+QUOTENAME(name) FROM #fk;OPEN op;FETCH NEXT FROM op INTO @sql;
 WHILE @@FETCH_STATUS=0 BEGIN EXEC sp_executesql @sql;FETCH NEXT FROM op INTO @sql;END;CLOSE op;DEALLOCATE op;
 DECLARE del CURSOR LOCAL FAST_FORWARD FOR SELECT name,predicateSql FROM #scope;OPEN del;FETCH NEXT FROM del INTO @name,@predicate;
 WHILE @@FETCH_STATUS=0 BEGIN
 SET @sql=N'DELETE FROM dbo.'+QUOTENAME(@name)+N' WHERE '+@predicate+N';SET @n=@@ROWCOUNT';EXEC sp_executesql @sql,N'@n bigint OUTPUT',@n=@count OUTPUT;INSERT #deleted VALUES(@name,@count);FETCH NEXT FROM del INTO @name,@predicate;END;CLOSE del;DEALLOCATE del;
 DECLARE restoreState CURSOR LOCAL FAST_FORWARD FOR SELECT N'ALTER TABLE dbo.'+QUOTENAME(tableName)+CASE WHEN is_not_trusted=0 THEN N' WITH CHECK CHECK CONSTRAINT ' ELSE N' CHECK CONSTRAINT ' END+QUOTENAME(name) FROM #fk UNION ALL SELECT N'ENABLE TRIGGER '+QUOTENAME(name)+N' ON dbo.'+QUOTENAME(tableName) FROM #tr;OPEN restoreState;FETCH NEXT FROM restoreState INTO @sql;
 WHILE @@FETCH_STATUS=0 BEGIN EXEC sp_executesql @sql;FETCH NEXT FROM restoreState INTO @sql;END;CLOSE restoreState;DEALLOCATE restoreState;
 IF EXISTS(SELECT 1 FROM #fk old JOIN sys.foreign_keys f ON f.name=old.name AND OBJECT_NAME(f.parent_object_id)=old.tableName WHERE f.is_disabled<>0 OR f.is_not_trusted<>old.is_not_trusted) OR EXISTS(SELECT 1 FROM #tr old JOIN sys.triggers t ON t.name=old.name AND OBJECT_NAME(t.parent_id)=old.tableName WHERE t.is_disabled<>0) THROW 51990,N'Integrity guards not restored',1;
 DECLARE postflight CURSOR LOCAL FAST_FORWARD FOR SELECT name,predicateSql,orderSql FROM #proof;OPEN postflight;FETCH NEXT FROM postflight INTO @name,@predicate,@order;
 WHILE @@FETCH_STATUS=0 BEGIN
 SET @sql=N'SELECT @h=CONVERT(varchar(64),HASHBYTES(''SHA2_256'',CONVERT(varbinary(max),(SELECT * FROM dbo.'+QUOTENAME(@name)+N' WHERE '+@predicate+N' ORDER BY '+@order+N' FOR JSON PATH))),2),@n=(SELECT COUNT_BIG(*) FROM dbo.'+QUOTENAME(@name)+N' WHERE '+@predicate+N')';
 EXEC sp_executesql @sql,N'@h varchar(64) OUTPUT,@n bigint OUTPUT',@h=@hash OUTPUT,@n=@count OUTPUT;
 IF NOT EXISTS(SELECT 1 FROM #proof WHERE name=@name AND beforeCount=@count AND ISNULL(beforeHash,'')=ISNULL(@hash,'')) THROW 51990,N'Retained rows changed; rolling back cleanup',1;
 FETCH NEXT FROM postflight INTO @name,@predicate,@order;END;CLOSE postflight;DEALLOCATE postflight;
 COMMIT;
 SELECT name,rowsDeleted FROM #deleted ORDER BY name;
 SELECT COUNT(*) retainedTablesVerified FROM #proof;
END TRY BEGIN CATCH IF @@TRANCOUNT>0 ROLLBACK;THROW;END CATCH;

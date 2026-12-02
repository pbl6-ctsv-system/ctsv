-- HB-GROUP-SCOPE. V66 is reserved by owner for another contributor; do not add a placeholder.
-- Additive metadata/group representation only. No backfill, source freeze, new table or row deletion.
ALTER TABLE dbo.nganh_quoc_gia ADD don_vi_id bigint NULL;
ALTER TABLE dbo.nganh_quoc_gia WITH CHECK ADD CONSTRAINT fk_nganh_quoc_gia_don_vi
    FOREIGN KEY(don_vi_id) REFERENCES dbo.don_vi(id);
CREATE INDEX ix_nganh_quoc_gia_don_vi ON dbo.nganh_quoc_gia(don_vi_id);
ALTER TABLE dbo.kkht_nhom_pham_vi ADD don_vi_id bigint NULL,ma_don_vi_snapshot nvarchar(128) NULL,
    ten_don_vi_snapshot nvarchar(512) NULL,ma_nganh_quoc_gia_snapshot nvarchar(128) NULL,
    ten_nganh_quoc_gia_snapshot nvarchar(512) NULL,nam_tuyen_sinh_snapshot int NULL,ctdt_json nvarchar(max) NULL;
ALTER TABLE dbo.kkht_nhom_pham_vi WITH CHECK ADD CONSTRAINT fk_kkht_nhom_pham_vi_don_vi
    FOREIGN KEY(don_vi_id) REFERENCES dbo.don_vi(id);
GO
ALTER TABLE dbo.kkht_pham_vi_dot DROP CONSTRAINT ck_kkht_pham_vi_dot_format,ck_kkht_pham_vi_dot_membership;
ALTER TABLE dbo.kkht_pham_vi_dot WITH CHECK ADD
 CONSTRAINT ck_kkht_pham_vi_dot_format CHECK(dinh_dang_pham_vi IN(1,2,3,4,5)),
 CONSTRAINT ck_kkht_pham_vi_dot_membership CHECK(
   (dinh_dang_pham_vi IN(1,2,4,5) AND phien_thanh_vien_nguon IS NULL) OR
   (dinh_dang_pham_vi=3 AND phien_thanh_vien_nguon IS NOT NULL AND DATALENGTH(phien_thanh_vien_nguon)=43
    AND phien_thanh_vien_nguon COLLATE Latin1_General_100_BIN2 NOT LIKE '%[^A-Za-z0-9_-]%')),
 CONSTRAINT ck_kkht_pham_vi_dot_group_mode CHECK(dinh_dang_pham_vi<>5 OR cach_chon COLLATE Latin1_General_100_BIN2=N'groups');
ALTER TABLE dbo.kkht_nhom_pham_vi DROP CONSTRAINT ck_kkht_nhom_pham_vi_format,ck_kkht_nhom_pham_vi_identity,ck_kkht_nhom_pham_vi_count;
ALTER TABLE dbo.kkht_nhom_pham_vi WITH CHECK ADD
 CONSTRAINT ck_kkht_nhom_pham_vi_format CHECK(dinh_dang_pham_vi IN(1,2,3,4,5)),
 CONSTRAINT ck_kkht_nhom_pham_vi_count CHECK(
   (dinh_dang_pham_vi IN(1,2,3) AND so_sv_nguon IS NOT NULL AND so_sv_nguon>=0) OR
   (dinh_dang_pham_vi IN(4,5) AND so_sv_nguon IS NULL)),
 CONSTRAINT ck_kkht_nhom_pham_vi_identity CHECK(
  (dinh_dang_pham_vi=1 AND khoa_hoc_id IS NOT NULL AND nganh_noi_bo_id IS NOT NULL
    AND nganh_quoc_gia_id IS NULL AND chuong_trinh_dao_tao_id IS NULL
    AND loai_ctdt_snapshot IS NULL AND hoc_ky_bat_dau_ctdt_id IS NULL AND ma_ky_bat_dau_ctdt_snapshot IS NULL) OR
  (dinh_dang_pham_vi=2 AND khoa_hoc_id IS NOT NULL AND nganh_noi_bo_id IS NULL
    AND nganh_quoc_gia_id IS NOT NULL AND chuong_trinh_dao_tao_id IS NOT NULL
    AND loai_ctdt_snapshot IS NULL AND hoc_ky_bat_dau_ctdt_id IS NULL AND ma_ky_bat_dau_ctdt_snapshot IS NULL) OR
  (dinh_dang_pham_vi IN(3,4) AND khoa_hoc_id IS NULL AND ma_khoa_snapshot IS NULL AND nganh_noi_bo_id IS NULL
    AND nganh_quoc_gia_id IS NOT NULL AND chuong_trinh_dao_tao_id IS NOT NULL
    AND hoc_ky_bat_dau_ctdt_id IS NOT NULL AND ma_ky_bat_dau_ctdt_snapshot IS NOT NULL
    AND (ma_ky_bat_dau_ctdt_snapshot COLLATE Latin1_General_100_BIN2 LIKE '[0-9][0-9]10'
      OR ma_ky_bat_dau_ctdt_snapshot COLLATE Latin1_General_100_BIN2 LIKE '[0-9][0-9]20'
      OR ma_ky_bat_dau_ctdt_snapshot COLLATE Latin1_General_100_BIN2 LIKE '[0-9][0-9]21')
    AND (loai_ctdt_snapshot IS NULL OR loai_ctdt_snapshot COLLATE Latin1_General_100_BIN2 IN(N'CN',N'KS'))) OR
   (dinh_dang_pham_vi=5 AND khoa_hoc_id IS NOT NULL AND nganh_noi_bo_id IS NOT NULL
    AND nganh_quoc_gia_id IS NOT NULL AND don_vi_id IS NOT NULL AND nam_tuyen_sinh_snapshot IS NOT NULL
    AND nam_tuyen_sinh_snapshot BETWEEN 1000 AND 9999 AND chuong_trinh_dao_tao_id IS NULL
    AND ma_ctdt_snapshot IS NULL AND ten_ctdt_snapshot IS NULL AND loai_ctdt_snapshot IS NULL
    AND hoc_ky_bat_dau_ctdt_id IS NULL AND ma_ky_bat_dau_ctdt_snapshot IS NULL
    AND ctdt_json IS NOT NULL AND ISJSON(ctdt_json)=1 AND LEFT(LTRIM(ctdt_json),1)=N'[')),
 CONSTRAINT ck_kkht_nhom_pham_vi_group_extra CHECK(dinh_dang_pham_vi=5 OR
   (don_vi_id IS NULL AND ma_don_vi_snapshot IS NULL AND ten_don_vi_snapshot IS NULL
    AND ma_nganh_quoc_gia_snapshot IS NULL AND ten_nganh_quoc_gia_snapshot IS NULL
    AND nam_tuyen_sinh_snapshot IS NULL AND ctdt_json IS NULL));
CREATE UNIQUE INDEX uq_kkht_nhom_pham_vi_v5 ON dbo.kkht_nhom_pham_vi(pham_vi_id,khoa_hoc_id,nganh_noi_bo_id) WHERE dinh_dang_pham_vi=5;
GO
CREATE OR ALTER TRIGGER dbo.tr_kkht_round_input_configuration ON dbo.kkht_dot_xet
AFTER INSERT,UPDATE AS
BEGIN
    SET NOCOUNT ON;
    -- A root is staged at0 before its child snapshot exists, then finalized in the same TX.
    IF EXISTS(SELECT 1 FROM inserted i JOIN dbo.kkht_pham_vi_dot s WITH(HOLDLOCK) ON s.id=i.pham_vi_hien_tai_id
      WHERE (i.phien_ban_dau_vao>=1 AND (((i.hoc_ky_foundation_id IS NULL AND s.dinh_dang_pham_vi<>3) OR (i.hoc_ky_foundation_id IS NOT NULL AND s.dinh_dang_pham_vi NOT IN(4,5))) OR s.dot_xet_id<>i.id))
         OR (i.phien_ban_dau_vao=0 AND s.dinh_dang_pham_vi IN(3,4,5)))
      THROW 51953,N'Round input requires its own programme scope and complete configuration.',1;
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
GO
CREATE TRIGGER dbo.tr_kkht_group_metadata ON dbo.kkht_nhom_pham_vi AFTER INSERT AS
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
 IF EXISTS(SELECT 1 FROM inserted i LEFT JOIN dbo.nganh_noi_bo n WITH(HOLDLOCK) ON n.id=i.nganh_noi_bo_id
   LEFT JOIN dbo.nganh_quoc_gia q WITH(HOLDLOCK) ON q.id=n.nganh_quoc_gia_id
   LEFT JOIN dbo.khoa_hoc k WITH(HOLDLOCK) ON k.id=i.khoa_hoc_id
   WHERE i.dinh_dang_pham_vi=5 AND
     (n.nganh_quoc_gia_id IS NULL OR n.nganh_quoc_gia_id<>i.nganh_quoc_gia_id OR q.don_vi_id IS NULL OR q.don_vi_id<>i.don_vi_id
      OR TRY_CONVERT(int,k.nam_tuyen_sinh_nguon) IS NULL OR TRY_CONVERT(int,k.nam_tuyen_sinh_nguon)<>i.nam_tuyen_sinh_snapshot))
   THROW 51962,N'Group hierarchy or cohort mismatch.',1;
 IF EXISTS(SELECT 1 FROM inserted i CROSS APPLY OPENJSON(CASE WHEN ISJSON(i.ctdt_json)=1 THEN i.ctdt_json ELSE N'[]' END)
   WITH(id nvarchar(128) '$.id',startId nvarchar(128) '$.startSemesterId',startCode nvarchar(128) '$.startSemesterCode') p
   LEFT JOIN dbo.chuong_trinh_dao_tao c WITH(HOLDLOCK) ON c.id=TRY_CONVERT(bigint,p.id)
   LEFT JOIN dbo.hoc_ky h WITH(HOLDLOCK) ON h.id=c.hoc_ky_bat_dau_id
   JOIN dbo.kkht_pham_vi_dot s ON s.id=i.pham_vi_id JOIN dbo.kkht_dot_xet r ON r.id=s.dot_xet_id
   LEFT JOIN dbo.hoc_ky term WITH(HOLDLOCK) ON term.id=r.hoc_ky_foundation_id
   WHERE i.dinh_dang_pham_vi=5 AND (c.id IS NULL OR c.nganh_noi_bo_id IS NULL OR c.nganh_noi_bo_id<>i.nganh_noi_bo_id
      OR c.dang_hien_dien_nguon<>1 OR TRY_CONVERT(int,c.bat_dau_nguon) IS NULL OR TRY_CONVERT(int,c.bat_dau_nguon)<>i.nam_tuyen_sinh_snapshot
      OR term.id IS NULL OR term.ma IS NULL OR h.id IS NULL OR h.ma IS NULL OR h.dang_hien_dien_nguon<>1
      OR term.ma COLLATE Latin1_General_100_BIN2 NOT LIKE '[0-9][0-9][12][01]'
      OR term.ma NOT IN(LEFT(term.ma,2)+'10',LEFT(term.ma,2)+'20',LEFT(term.ma,2)+'21')
      OR h.ma COLLATE Latin1_General_100_BIN2 NOT LIKE '[0-9][0-9][12][01]'
      OR h.ma NOT IN(LEFT(h.ma,2)+'10',LEFT(h.ma,2)+'20',LEFT(h.ma,2)+'21') OR h.ma>term.ma
      OR p.startId IS NULL OR TRY_CONVERT(bigint,p.startId) IS NULL OR TRY_CONVERT(bigint,p.startId)<>h.id
      OR CONVERT(varbinary(max),CONVERT(nvarchar(20),h.id))<>CONVERT(varbinary(max),p.startId)
      OR p.startCode IS NULL OR p.startCode COLLATE Latin1_General_100_BIN2<>h.ma COLLATE Latin1_General_100_BIN2))
   THROW 51962,N'Group programme is outside its cohort and internal major.',1;
 IF EXISTS(SELECT 1 FROM inserted i JOIN dbo.kkht_pham_vi_dot s ON s.id=i.pham_vi_id
   JOIN dbo.kkht_dot_xet r ON r.id=s.dot_xet_id JOIN dbo.hoc_ky term WITH(HOLDLOCK) ON term.id=r.hoc_ky_foundation_id
   WHERE i.dinh_dang_pham_vi=5 AND
    (SELECT COUNT_BIG(*) FROM OPENJSON(i.ctdt_json))<>(SELECT COUNT_BIG(*) FROM dbo.chuong_trinh_dao_tao c WITH(HOLDLOCK)
      JOIN dbo.hoc_ky h WITH(HOLDLOCK) ON h.id=c.hoc_ky_bat_dau_id
      WHERE c.nganh_noi_bo_id=i.nganh_noi_bo_id AND TRY_CONVERT(int,c.bat_dau_nguon)=i.nam_tuyen_sinh_snapshot
        AND c.dang_hien_dien_nguon=1 AND h.dang_hien_dien_nguon=1 AND h.ma COLLATE Latin1_General_100_BIN2 LIKE '[0-9][0-9][12][01]'
        AND h.ma IN(LEFT(h.ma,2)+'10',LEFT(h.ma,2)+'20',LEFT(h.ma,2)+'21') AND h.ma<=term.ma))
   THROW 51962,N'Group must contain every available programme of its cohort and internal major.',1;
END;
GO

-- Parameterized local DEV operation, not a Flyway data migration.
-- @pairs JSON array of {faculty,code}, @issuer, @source, @epoch, @actor (verified admin user ID),
-- @until exclusive, @reason, @database and @databaseId are supplied by the operator.
SET NOCOUNT ON;
SET QUOTED_IDENTIFIER ON;
SET ANSI_NULLS ON;
SET ANSI_WARNINGS ON;
SET ARITHABORT ON;
SET XACT_ABORT ON;
SET LOCK_TIMEOUT 10000;
IF ISNULL(CONVERT(sysname,SERVERPROPERTY('InstanceName')),N'')<>N'DEV2022'
 OR DB_NAME()<>N'ctsv_dev'
 OR DB_NAME()<>ISNULL(@database,N'') OR DB_ID()<>ISNULL(@databaseId,-1)
 OR NOT EXISTS (SELECT 1 FROM sys.databases WHERE database_id=DB_ID() AND owner_sid=SUSER_SID()
     AND compatibility_level=160 AND collation_name='Vietnamese_100_CI_AS_SC')
 OR NOT EXISTS (SELECT 1 FROM sys.extended_properties WHERE class=0 AND name=N'ctsv_dev_owner'
     AND CONVERT(sysname,value)=N'ctsv-local-dev-v1')
 OR NOT EXISTS (SELECT 1 FROM dbo.flyway_schema_history WHERE version='144' AND success=1)
 OR ISJSON(@pairs)<>1 OR @pairs IS NULL OR NULLIF(TRIM(@reason),N'') IS NULL
 THROW 52910,'Invalid target or parameters.',1;

BEGIN TRANSACTION;
DECLARE @now datetimeoffset(7)=SYSUTCDATETIME(), @sourceId bigint;
IF @until IS NULL OR @until<=@now THROW 52911,'Invalid term.',1;
SET @sourceId=(SELECT id FROM dbo.he_thong_ngoai WITH(HOLDLOCK)
    WHERE ma=@source AND loai_he_thong='SIS' AND dang_hoat_dong=1);
IF @sourceId IS NULL OR (SELECT COUNT(*) FROM dbo.dong_bo_trang_thai WITH(HOLDLOCK)
    WHERE he_thong_nguon_id=@sourceId AND source_epoch=@epoch AND dang_ghi_do=0
    AND ma_loi_cuoi IS NULL AND luot_thanh_cong IS NOT NULL)<>27
    THROW 52912,'Incomplete source.',1;

DECLARE @selected TABLE (unit_id bigint PRIMARY KEY, staff_id bigint UNIQUE, user_id bigint UNIQUE);
WITH bindings AS (
    SELECT u.id FROM dbo.nguoi_dung u WITH(HOLDLOCK)
    JOIN dbo.dinh_danh_dang_nhap d WITH(HOLDLOCK) ON d.nguoi_dung_id=u.id
    JOIN dbo.TaiKhoan a WITH(HOLDLOCK) ON CONVERT(varchar(36),a.ID)=d.ma_chu_the_dang_nhap
    WHERE u.dang_hoat_dong=1 AND u.thoi_diem_xoa IS NULL AND d.ma_nha_cung_cap=@issuer
      AND d.thoi_diem_xac_minh IS NOT NULL AND a.TrangThai=1
)
INSERT @selected
SELECT f.id,c.id,u.id
FROM OPENJSON(@pairs) WITH (faculty nvarchar(256),code nvarchar(256)) p
JOIN dbo.don_vi f WITH(HOLDLOCK) ON f.ma=p.faculty AND f.he_thong_nguon_id=@sourceId
JOIN dbo.can_bo c WITH(HOLDLOCK) ON c.ma_cb=p.code AND c.don_vi_nguon_id=f.id AND c.he_thong_nguon_id=@sourceId
JOIN bindings u ON u.id=c.nguoi_dung_id
WHERE f.dang_hien_dien_nguon=1 AND TRIM(f.ma_bo_phan_nguon)='199'
  AND c.dang_hien_dien_nguon=1 AND COALESCE(TRIM(c.huu_tri_nguon),'') IN('','0')
  AND COALESCE(TRIM(c.het_hieu_luc_nguon),'') IN('','0')
  AND COALESCE(TRIM(c.ma_bo_phan_nguon),'')<>'990' AND COALESCE(c.ma_chuc_vu_nguon,'') NOT LIKE '%CV1209%'
  AND EXISTS (SELECT 1 FROM bindings b JOIN dbo.phan_quyen_nguoi_dung q ON q.nguoi_dung_id=b.id
       JOIN dbo.vai_tro r ON r.id=q.vai_tro_id
       WHERE b.id=@actor AND r.ma='admin_ctsv' AND r.dang_hoat_dong=1 AND q.ma_phan_he='CTSV'
         AND q.la_grant_chuan=1
         AND q.hieu_luc_tu<=@now AND (q.hieu_luc_den IS NULL OR q.hieu_luc_den>@now));
IF (SELECT COUNT(*) FROM @selected)<>9 OR (SELECT COUNT(*) FROM OPENJSON(@pairs))<>9
    THROW 52913,'Expected nine eligible staff, faculties and users and an active administrator.',1;

-- Serialize the rare operator write on this small table only. No rewrite of an existing term.
IF EXISTS (SELECT 1 FROM shcn.shcn_phan_cong_thu_ky_khoa p WITH(TABLOCKX,HOLDLOCK)
    JOIN @selected s ON s.unit_id=p.don_vi_id OR s.staff_id=p.can_bo_id OR s.user_id=p.nguoi_dung_id
    WHERE p.thu_hoi_luc IS NULL AND p.hieu_luc_tu<@until AND p.hieu_luc_den>@now
      AND (s.unit_id<>p.don_vi_id OR s.staff_id<>p.can_bo_id OR s.user_id<>p.nguoi_dung_id
           OR p.hieu_luc_den<>@until OR p.hieu_luc_tu>@now))
    THROW 52914,'Conflicting secretary assignment.',1;
IF EXISTS (SELECT 1 FROM shcn.shcn_phan_cong_thu_ky_khoa p JOIN @selected s ON s.unit_id=p.don_vi_id
    WHERE p.hieu_luc_den=@until AND p.thu_hoi_luc IS NOT NULL AND p.can_bo_id=s.staff_id)
    THROW 52915,'Do not restore a revoked assignment.',1;

INSERT shcn.shcn_phan_cong_thu_ky_khoa(don_vi_id,can_bo_id,nguoi_dung_id,hieu_luc_tu,hieu_luc_den,nguoi_phan_cong_id,ly_do)
SELECT unit_id,staff_id,user_id,@now,@until,@actor,@reason FROM @selected s
WHERE NOT EXISTS(SELECT 1 FROM shcn.shcn_phan_cong_thu_ky_khoa p WHERE p.don_vi_id=s.unit_id
  AND p.thu_hoi_luc IS NULL AND p.hieu_luc_tu<=@now AND @now<p.hieu_luc_den);
DECLARE @added int=@@ROWCOUNT;
IF (SELECT COUNT(*) FROM shcn.shcn_phan_cong_thu_ky_khoa p JOIN @selected s
    ON s.unit_id=p.don_vi_id AND s.staff_id=p.can_bo_id AND s.user_id=p.nguoi_dung_id
    WHERE p.thu_hoi_luc IS NULL AND p.hieu_luc_tu<=@now AND @now<p.hieu_luc_den)<>9
    THROW 52916,'Assignment count mismatch.',1;
COMMIT;
SELECT @added AS added;

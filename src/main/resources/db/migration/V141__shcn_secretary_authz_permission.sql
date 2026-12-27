-- Catalogue only. Faculty duty evidence remains owned by SHCN. No user/account grants.
SET NOCOUNT ON;
SET XACT_ABORT ON;
IF @@TRANCOUNT=0 THROW 59150,N'SHCN secretary catalogue requires a Flyway transaction.',1;
IF (SELECT COUNT(*) FROM dbo.flyway_schema_history WHERE version IN(N'135',N'136',N'137',N'138',N'139',N'140') AND success=1)<>6
    THROW 59157,N'Synchronize main and apply V135 through V140 before the SHCN secretary catalogue.',1;
DECLARE @lock int,@version bigint,@role bigint,@permission bigint;
EXEC @lock=sys.sp_getapplock @Resource=N'ctsv:authz:admin-ctsv-guard',
    @LockMode=N'Exclusive',@LockOwner=N'Transaction',@LockTimeout=5000;
IF @lock IS NULL OR @lock<0 THROW 59151,N'Could not lock the AUTHZ catalogue.',1;
SELECT @version=catalog_version FROM dbo.authz_catalog_meta WITH(UPDLOCK,HOLDLOCK) WHERE id=1;
IF @version IS NULL THROW 59152,N'Missing AUTHZ catalogue revision.',1;
SELECT @role=id FROM dbo.vai_tro WITH(UPDLOCK,HOLDLOCK)
WHERE ma COLLATE Latin1_General_100_BIN2=N'khoa' AND DATALENGTH(ma)=DATALENGTH(N'khoa')
    AND cach_gan=N'SUY_DIEN_DONG' AND pham_vi_mac_dinh=N'DON_VI';
IF @role IS NULL THROW 59153,N'Expected the shared dynamic faculty role.',1;
IF EXISTS(SELECT 1 FROM dbo.quyen WHERE ma=N'shcn.baoCaoKhoa.manage'
    AND (ma COLLATE Latin1_General_100_BIN2<>N'shcn.baoCaoKhoa.manage'
        OR DATALENGTH(ma)<>DATALENGTH(N'shcn.baoCaoKhoa.manage')
        OR ma_phan_he<>N'SHCN' OR chi_doc<>0 OR la_quyen_bao_ve<>0))
    THROW 59154,N'Conflicting SHCN secretary permission metadata.',1;
-- Preserve an administrator's disabled permission and any deliberately removed template entry.
INSERT dbo.quyen(ma,ma_phan_he,chi_doc,la_quyen_bao_ve,dang_hoat_dong)
SELECT N'shcn.baoCaoKhoa.manage',N'SHCN',0,0,1
WHERE NOT EXISTS(SELECT 1 FROM dbo.quyen WHERE ma=N'shcn.baoCaoKhoa.manage');
SELECT @permission=id FROM dbo.quyen WHERE ma=N'shcn.baoCaoKhoa.manage';
IF EXISTS(SELECT 1 FROM dbo.vai_tro_tran_quyen
    WHERE vai_tro_id=@role AND quyen_id=@permission AND ma_phan_he_ap_dung=N'SHCN'
      AND (pham_vi_yeu_cau<>N'DON_VI' OR la_bat_buoc<>0))
    THROW 59155,N'Conflicting SHCN secretary role ceiling.',1;
DECLARE @added TABLE(vai_tro_id bigint,quyen_id bigint);
INSERT dbo.vai_tro_tran_quyen(vai_tro_id,quyen_id,ma_phan_he_ap_dung,pham_vi_yeu_cau,la_bat_buoc)
OUTPUT inserted.vai_tro_id,inserted.quyen_id INTO @added
SELECT @role,@permission,N'SHCN',N'DON_VI',0
WHERE NOT EXISTS(SELECT 1 FROM dbo.vai_tro_tran_quyen
    WHERE vai_tro_id=@role AND quyen_id=@permission AND ma_phan_he_ap_dung=N'SHCN');
INSERT dbo.vai_tro_quyen(vai_tro_id,quyen_id,ma_phan_he_ap_dung,pham_vi_yeu_cau)
SELECT vai_tro_id,quyen_id,N'SHCN',N'DON_VI' FROM @added;
UPDATE dbo.authz_catalog_meta SET catalog_version=@version+1,updated_at=SYSUTCDATETIME()
WHERE id=1 AND catalog_version=@version;
IF @@ROWCOUNT<>1 THROW 59156,N'Could not advance the SHCN catalogue revision.',1;

-- SHCN catalogue only. No account grants, legacy role conversion or faculty duties.
SET NOCOUNT ON;
SET XACT_ABORT ON;

IF @@TRANCOUNT = 0 THROW 59140, N'SHCN catalogue requires a Flyway transaction.', 1;
DECLARE @lock int, @version bigint;
EXEC @lock = sys.sp_getapplock @Resource=N'ctsv:authz:admin-ctsv-guard',
    @LockMode=N'Exclusive', @LockOwner=N'Transaction', @LockTimeout=5000;
IF @lock IS NULL OR @lock < 0 THROW 59141, N'Could not lock the AUTHZ catalogue.', 1;
SELECT @version=catalog_version FROM dbo.authz_catalog_meta WITH (UPDLOCK,HOLDLOCK) WHERE id=1;
IF @version IS NULL THROW 59142, N'Missing AUTHZ catalogue revision.', 1;

DECLARE @roles TABLE (
    role_code nvarchar(100) PRIMARY KEY, assignment nvarchar(30), scope_code nvarchar(30)
);
INSERT @roles VALUES
    (N'cv_ctsv',          N'GAN_TRUC_TIEP', N'TOAN_TRUONG'),
    (N'pho_truong_phong', N'GAN_TRUC_TIEP', N'TOAN_TRUONG'),
    (N'pho_hieu_truong',  N'GAN_TRUC_TIEP', N'TOAN_TRUONG'),
    (N'khoa',             N'SUY_DIEN_DONG', N'DON_VI'),
    (N'gvcn',             N'SUY_DIEN_DONG', N'LOP'),
    (N'lop_truong',       N'SUY_DIEN_DONG', N'LOP'),
    (N'sinh_vien',        N'SUY_DIEN_DONG', N'CA_NHAN');

DECLARE @permissions TABLE (
    role_code nvarchar(100), code nvarchar(100) PRIMARY KEY, read_only_flag bit
);
INSERT @permissions VALUES
    (N'cv_ctsv',          N'shcn.phanCongTongHop.manage', 0),
    (N'cv_ctsv',          N'shcn.dot.manage',             0),
    (N'cv_ctsv',          N'shcn.lichHop.manage',         0),
    (N'cv_ctsv',          N'shcn.thongBaoDot.manage',     0),
    (N'cv_ctsv',          N'shcn.dot.publish',            0),
    (N'cv_ctsv',          N'shcn.kienNghi.manage',        0),
    (N'pho_truong_phong', N'shcn.phanCongTongHop.confirm',0),
    (N'pho_truong_phong', N'shcn.thongBaoDot.approveSign',0),
    (N'pho_hieu_truong',  N'shcn.phanCongTongHop.sign',   0),
    -- SHCN must verify the current faculty head and target unit before checking KHOA.
    (N'khoa',             N'shcn.phanCongKhoa.manage',        0),
    (N'khoa',             N'shcn.baoCaoKhoa.signTruongKhoa',  0),
    (N'gvcn',             N'shcn.lop.read',               1),
    (N'gvcn',             N'shcn.bienBanLop.signGvcn',    0),
    (N'lop_truong',       N'shcn.bienBanLop.manage',      0),
    (N'sinh_vien',        N'shcn.lichHop.readOwn',        1);

IF EXISTS (
    SELECT 1 FROM @permissions p
    LEFT JOIN @roles s ON s.role_code=p.role_code
    LEFT JOIN dbo.vai_tro r ON r.ma COLLATE Latin1_General_100_BIN2=s.role_code
        AND DATALENGTH(r.ma)=DATALENGTH(s.role_code)
        AND r.cach_gan=s.assignment AND r.pham_vi_mac_dinh=s.scope_code
    WHERE r.id IS NULL
) THROW 59143, N'SHCN role, assignment or scope does not match the shared catalogue.', 1;

IF EXISTS (
    SELECT 1 FROM @permissions p JOIN dbo.quyen q ON q.ma=p.code
    WHERE q.ma COLLATE Latin1_General_100_BIN2<>p.code OR DATALENGTH(q.ma)<>DATALENGTH(p.code)
       OR q.ma_phan_he<>N'SHCN' OR q.chi_doc<>p.read_only_flag OR q.la_quyen_bao_ve<>0
) THROW 59144, N'Conflicting SHCN permission metadata.', 1;

-- Never re-enable a disabled permission or restore an administrator's removed template entry.
INSERT dbo.quyen(ma,ma_phan_he,chi_doc,la_quyen_bao_ve,dang_hoat_dong)
SELECT p.code,N'SHCN',p.read_only_flag,0,1 FROM @permissions p
WHERE NOT EXISTS (SELECT 1 FROM dbo.quyen q WHERE q.ma=p.code);

IF EXISTS (
    SELECT 1 FROM @permissions p JOIN @roles s ON s.role_code=p.role_code
    JOIN dbo.vai_tro r ON r.ma=p.role_code JOIN dbo.quyen q ON q.ma=p.code
    JOIN dbo.vai_tro_tran_quyen c ON c.vai_tro_id=r.id AND c.quyen_id=q.id
    WHERE c.ma_phan_he_ap_dung=N'SHCN' AND (c.pham_vi_yeu_cau<>s.scope_code OR c.la_bat_buoc<>0)
) THROW 59145, N'Conflicting SHCN role ceiling.', 1;

DECLARE @added TABLE (role_id bigint, permission_id bigint, scope_code nvarchar(30));
INSERT dbo.vai_tro_tran_quyen(vai_tro_id,quyen_id,ma_phan_he_ap_dung,pham_vi_yeu_cau,la_bat_buoc)
OUTPUT inserted.vai_tro_id,inserted.quyen_id,inserted.pham_vi_yeu_cau INTO @added
SELECT r.id,q.id,N'SHCN',s.scope_code,0
FROM @permissions p JOIN @roles s ON s.role_code=p.role_code
JOIN dbo.vai_tro r ON r.ma=p.role_code JOIN dbo.quyen q ON q.ma=p.code
WHERE NOT EXISTS (SELECT 1 FROM dbo.vai_tro_tran_quyen c
    WHERE c.vai_tro_id=r.id AND c.quyen_id=q.id AND c.ma_phan_he_ap_dung=N'SHCN');

INSERT dbo.vai_tro_quyen(vai_tro_id,quyen_id,ma_phan_he_ap_dung,pham_vi_yeu_cau)
SELECT role_id,permission_id,N'SHCN',scope_code FROM @added;

UPDATE dbo.authz_catalog_meta SET catalog_version=@version+1, updated_at=SYSUTCDATETIME()
WHERE id=1 AND catalog_version=@version;
IF @@ROWCOUNT<>1 THROW 59146, N'Could not advance the SHCN catalogue revision.', 1;

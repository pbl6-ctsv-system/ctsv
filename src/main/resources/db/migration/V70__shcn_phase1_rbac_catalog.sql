-- SHCN-P0-02. Owner reserved V70 instead of the task document's V69.
-- Catalogue only: no DDL, business fixtures, accounts or account/scope grants.
SET XACT_ABORT ON;
SET NOCOUNT ON;

DECLARE @roles TABLE (
    code nvarchar(128) COLLATE Latin1_General_100_BIN2 PRIMARY KEY,
    label nvarchar(512) NOT NULL
);
INSERT @roles VALUES
    (N'shcn_pho_phong', N'Phó phòng CTSV — SHCN'),
    (N'shcn_pho_hieu_truong', N'Phó Hiệu trưởng — SHCN');

DECLARE @requiredRoles TABLE (code nvarchar(128) COLLATE Latin1_General_100_BIN2 PRIMARY KEY);
INSERT @requiredRoles VALUES (N'shcn_truong_khoa'), (N'shcn_giang_vien'), (N'shcn_chuyen_vien');
INSERT @requiredRoles SELECT code FROM @roles;

-- Detect case/trailing-space collisions before inserting; never adopt a noncanonical code.
IF EXISTS (
    SELECT 1 FROM dbo.VaiTro a JOIN @requiredRoles r
        ON a.MaVaiTro COLLATE Latin1_General_100_CI_AS = r.code COLLATE Latin1_General_100_CI_AS
    WHERE a.MaVaiTro COLLATE Latin1_General_100_BIN2 <> r.code OR DATALENGTH(a.MaVaiTro) <> DATALENGTH(r.code)
) OR EXISTS (
    SELECT 1 FROM dbo.vai_tro f JOIN @requiredRoles r
        ON f.ma COLLATE Latin1_General_100_CI_AS = r.code COLLATE Latin1_General_100_CI_AS
    WHERE f.ma COLLATE Latin1_General_100_BIN2 <> r.code OR DATALENGTH(f.ma) <> DATALENGTH(r.code)
)
    THROW 52010, N'SHCN role code is not canonical; review the existing catalogue.', 1;

INSERT dbo.VaiTro(MaVaiTro, TenVaiTro, TrangThai)
SELECT r.code, r.label, 1 FROM @roles r
WHERE NOT EXISTS (SELECT 1 FROM dbo.VaiTro a WHERE a.MaVaiTro = r.code);

INSERT dbo.vai_tro(ma, ten, dang_hoat_dong)
SELECT r.code, r.label, 1 FROM @roles r
WHERE NOT EXISTS (SELECT 1 FROM dbo.vai_tro f WHERE f.ma COLLATE Latin1_General_100_BIN2 = r.code);

IF EXISTS (
    SELECT 1 FROM @requiredRoles r
    WHERE NOT EXISTS (SELECT 1 FROM dbo.VaiTro a WHERE a.MaVaiTro = r.code AND a.TrangThai = 1)
       OR NOT EXISTS (SELECT 1 FROM dbo.vai_tro f WHERE f.ma COLLATE Latin1_General_100_BIN2 = r.code AND f.dang_hoat_dong = 1)
)
    THROW 52010, N'SHCN requires the active canonical V15/V18 roles; no automatic reactivation.', 1;

DECLARE @permissions TABLE (
    code nvarchar(128) COLLATE Latin1_General_100_BIN2 PRIMARY KEY,
    label nvarchar(512) NOT NULL
);
INSERT @permissions VALUES
    (N'shcn.phanCongTongHop.read', N'Xem phân công GVCN tổng hợp toàn trường'),
    (N'shcn.phanCongTongHop.prepare', N'Lập và sửa nháp phân công GVCN tổng hợp'),
    (N'shcn.phanCongTongHop.submit', N'Trình Phó phòng xác nhận phân công GVCN tổng hợp'),
    (N'shcn.phanCongTongHop.confirm', N'Xác nhận hoặc trả lại phân công GVCN tổng hợp'),
    (N'shcn.phanCongTongHop.sign', N'BGH ký số phân công GVCN tổng hợp'),
    (N'shcn.lichHop.read', N'Xem lịch họp SHCN toàn trường'),
    (N'shcn.lichHop.schedule', N'Xếp lịch và xếp phòng SHCN toàn trường');

IF EXISTS (
    SELECT 1 FROM dbo.ChucNang c JOIN @permissions p
        ON c.MaChucNang COLLATE Latin1_General_100_CI_AS = p.code COLLATE Latin1_General_100_CI_AS
    WHERE c.MaChucNang COLLATE Latin1_General_100_BIN2 <> p.code
       OR DATALENGTH(c.MaChucNang) <> DATALENGTH(p.code)
)
    THROW 52010, N'SHCN permission code is not canonical; review the existing catalogue.', 1;

INSERT dbo.ChucNang(MaChucNang, TenChucNang, TrangThai)
SELECT p.code, p.label, 1 FROM @permissions p
WHERE NOT EXISTS (SELECT 1 FROM dbo.ChucNang c WHERE c.MaChucNang = p.code);

DECLARE @assignments TABLE (
    role_code nvarchar(128) COLLATE Latin1_General_100_BIN2 NOT NULL,
    permission_code nvarchar(128) COLLATE Latin1_General_100_BIN2 NOT NULL,
    PRIMARY KEY(role_code, permission_code)
);
INSERT @assignments VALUES
    (N'shcn_chuyen_vien', N'shcn.phanCongTongHop.read'),
    (N'shcn_chuyen_vien', N'shcn.phanCongTongHop.prepare'),
    (N'shcn_chuyen_vien', N'shcn.phanCongTongHop.submit'),
    (N'shcn_chuyen_vien', N'shcn.lichHop.read'),
    (N'shcn_chuyen_vien', N'shcn.lichHop.schedule'),
    (N'shcn_pho_phong', N'shcn.phanCongTongHop.read'),
    (N'shcn_pho_phong', N'shcn.phanCongTongHop.confirm'),
    (N'shcn_pho_phong', N'shcn.lichHop.read'),
    (N'shcn_pho_phong', N'shcn.dot.read'),
    (N'shcn_pho_hieu_truong', N'shcn.phanCongTongHop.read'),
    (N'shcn_pho_hieu_truong', N'shcn.phanCongTongHop.sign');

IF EXISTS (
    SELECT 1 FROM @assignments a
    WHERE NOT EXISTS (SELECT 1 FROM dbo.ChucNang c WHERE c.MaChucNang = a.permission_code AND c.TrangThai = 1)
)
    THROW 52010, N'SHCN requires active canonical permissions, including V18 shcn.dot.read.', 1;

INSERT dbo.VaiTro_ChucNang(VaiTroID, ChucNangID)
SELECT r.ID, c.ID FROM @assignments a
JOIN dbo.VaiTro r ON r.MaVaiTro = a.role_code
JOIN dbo.ChucNang c ON c.MaChucNang = a.permission_code
WHERE NOT EXISTS (
    SELECT 1 FROM dbo.VaiTro_ChucNang existing
    WHERE existing.VaiTroID = r.ID AND existing.ChucNangID = c.ID
);

-- Retire only the faculty-head signing assignment; preserve the permission catalogue row.
DELETE mapping FROM dbo.VaiTro_ChucNang mapping
JOIN dbo.VaiTro r ON r.ID = mapping.VaiTroID
JOIN dbo.ChucNang c ON c.ID = mapping.ChucNangID
WHERE r.MaVaiTro = N'shcn_truong_khoa' COLLATE Latin1_General_100_BIN2
  AND c.MaChucNang = N'shcn.phanCongKhoa.sign' COLLATE Latin1_General_100_BIN2;

INSERT dbo.NhatKyAuth(SuKienID, MaTuongQuan, TacNhanHeThong, HanhDong, LyDo)
VALUES(NEWID(), NEWID(), 'migration', 'RBAC_SEEDED', N'SHCN-P0-02 V70 Phase 1 role/permission catalogue; no account grants');

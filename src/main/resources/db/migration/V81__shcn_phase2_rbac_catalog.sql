-- SHCN-P2-02. Catalog only: no DDL, accounts, scope grants or business seed.
-- Keep V1-V80 immutable, including AUTHZ standby/catalogue tables.
SET XACT_ABORT ON;
SET NOCOUNT ON;

DECLARE @roles TABLE(code nvarchar(128) COLLATE Latin1_General_100_BIN2 PRIMARY KEY,label nvarchar(512) NOT NULL);
INSERT @roles VALUES
    (N'shcn_lop_truong', N'Lớp trưởng — SHCN'),
    (N'shcn_thu_ky_khoa', N'Thư ký Khoa — SHCN');
DECLARE @requiredRoles TABLE(code nvarchar(128) COLLATE Latin1_General_100_BIN2 PRIMARY KEY);
INSERT @requiredRoles VALUES
    (N'shcn_truong_khoa'),
    (N'shcn_giang_vien'),
    (N'shcn_chuyen_vien'),
    (N'shcn_pho_phong'),
    (N'shcn_pho_hieu_truong'),
    (N'shcn_lop_truong'),
    (N'shcn_thu_ky_khoa');
IF EXISTS(
 SELECT 1 FROM dbo.VaiTro a JOIN @requiredRoles r ON a.MaVaiTro COLLATE Latin1_General_100_CI_AS=r.code COLLATE Latin1_General_100_CI_AS
 WHERE a.MaVaiTro COLLATE Latin1_General_100_BIN2<>r.code OR DATALENGTH(a.MaVaiTro)<>DATALENGTH(r.code)
) OR EXISTS(
 SELECT 1 FROM dbo.vai_tro a JOIN @requiredRoles r ON a.ma COLLATE Latin1_General_100_CI_AS=r.code COLLATE Latin1_General_100_CI_AS
 WHERE a.ma COLLATE Latin1_General_100_BIN2<>r.code OR DATALENGTH(a.ma)<>DATALENGTH(r.code)
)
 THROW 52020,N'SHCN Phase 2 role codes must be canonical; no adoption or reactivation.',1;

INSERT dbo.VaiTro(MaVaiTro,TenVaiTro,TrangThai)
 SELECT r.code,r.label,1 FROM @roles r WHERE NOT EXISTS(SELECT 1 FROM dbo.VaiTro a WHERE a.MaVaiTro=r.code);
INSERT dbo.vai_tro(ma,ten,dang_hoat_dong)
 SELECT r.code,r.label,1 FROM @roles r WHERE NOT EXISTS(SELECT 1 FROM dbo.vai_tro a WHERE a.ma COLLATE Latin1_General_100_BIN2=r.code);
IF EXISTS(
 SELECT 1 FROM @requiredRoles r
 WHERE NOT EXISTS(SELECT 1 FROM dbo.VaiTro a WHERE a.MaVaiTro=r.code AND a.TrangThai=1)
    OR NOT EXISTS(SELECT 1 FROM dbo.vai_tro a WHERE a.ma COLLATE Latin1_General_100_BIN2=r.code AND a.dang_hoat_dong=1)
)
 THROW 52020,N'SHCN Phase 2 requires active canonical Phase 1 roles; no automatic reactivation.',1;

DECLARE @permissions TABLE(code nvarchar(128) COLLATE Latin1_General_100_BIN2 PRIMARY KEY,label nvarchar(512) NOT NULL);
INSERT @permissions VALUES
    (N'shcn.thongBaoDot.read', N'Xem thông báo đợt SHCN'),
    (N'shcn.thongBaoDot.prepare', N'Chuẩn bị thông báo đợt SHCN'),
    (N'shcn.thongBaoDot.submit', N'Trình ký thông báo đợt SHCN'),
    (N'shcn.thongBaoDot.approveSign', N'Phó phòng duyệt và ký thông báo SHCN'),
    (N'shcn.dot.publish', N'Phát hành đợt SHCN'),
    (N'shcn.lichHop.readOwn', N'Xem lịch họp SHCN phụ trách'),
    (N'shcn.bienBanLop.read', N'Xem biên bản lớp SHCN'),
    (N'shcn.bienBanLop.prepare', N'Soạn biên bản lớp SHCN'),
    (N'shcn.bienBanLop.signLopTruong', N'Lớp trưởng ký biên bản SHCN'),
    (N'shcn.bienBanLop.signGvcn', N'GVCN ký biên bản SHCN'),
    (N'shcn.baoCaoKhoa.read', N'Xem báo cáo Khoa SHCN'),
    (N'shcn.baoCaoKhoa.prepare', N'Soạn báo cáo Khoa SHCN'),
    (N'shcn.baoCaoKhoa.signThuKy', N'Thư ký ký báo cáo Khoa SHCN'),
    (N'shcn.baoCaoKhoa.signTruongKhoa', N'Trưởng khoa ký báo cáo SHCN'),
    (N'shcn.kienNghi.read', N'Xem kiến nghị SHCN'),
    (N'shcn.kienNghi.manage', N'Phân loại và gộp kiến nghị SHCN'),
    (N'shcn.kienNghi.export', N'Xuất Excel kiến nghị SHCN');
IF EXISTS(
 SELECT 1 FROM dbo.ChucNang c JOIN @permissions p ON c.MaChucNang COLLATE Latin1_General_100_CI_AS=p.code COLLATE Latin1_General_100_CI_AS
 WHERE c.MaChucNang COLLATE Latin1_General_100_BIN2<>p.code OR DATALENGTH(c.MaChucNang)<>DATALENGTH(p.code)
)
 THROW 52020,N'SHCN Phase 2 permission codes must be canonical.',1;
INSERT dbo.ChucNang(MaChucNang,TenChucNang,TrangThai)
 SELECT p.code,p.label,1 FROM @permissions p WHERE NOT EXISTS(SELECT 1 FROM dbo.ChucNang c WHERE c.MaChucNang=p.code);
IF EXISTS(SELECT 1 FROM @permissions p WHERE NOT EXISTS(SELECT 1 FROM dbo.ChucNang c WHERE c.MaChucNang=p.code AND c.TrangThai=1))
 THROW 52020,N'SHCN Phase 2 requires active permissions; no automatic reactivation.',1;

DECLARE @assignments TABLE(role_code nvarchar(128) COLLATE Latin1_General_100_BIN2 NOT NULL,
 permission_code nvarchar(128) COLLATE Latin1_General_100_BIN2 NOT NULL,PRIMARY KEY(role_code,permission_code));
INSERT @assignments VALUES
    (N'shcn_lop_truong', N'shcn.bienBanLop.read'),
    (N'shcn_lop_truong', N'shcn.bienBanLop.prepare'),
    (N'shcn_lop_truong', N'shcn.bienBanLop.signLopTruong'),
    (N'shcn_giang_vien', N'shcn.lichHop.readOwn'),
    (N'shcn_giang_vien', N'shcn.bienBanLop.read'),
    (N'shcn_giang_vien', N'shcn.bienBanLop.signGvcn'),
    (N'shcn_thu_ky_khoa', N'shcn.bienBanLop.read'),
    (N'shcn_thu_ky_khoa', N'shcn.baoCaoKhoa.read'),
    (N'shcn_thu_ky_khoa', N'shcn.baoCaoKhoa.prepare'),
    (N'shcn_thu_ky_khoa', N'shcn.baoCaoKhoa.signThuKy'),
    (N'shcn_truong_khoa', N'shcn.bienBanLop.read'),
    (N'shcn_truong_khoa', N'shcn.baoCaoKhoa.read'),
    (N'shcn_truong_khoa', N'shcn.baoCaoKhoa.signTruongKhoa'),
    (N'shcn_chuyen_vien', N'shcn.thongBaoDot.read'),
    (N'shcn_chuyen_vien', N'shcn.thongBaoDot.prepare'),
    (N'shcn_chuyen_vien', N'shcn.thongBaoDot.submit'),
    (N'shcn_chuyen_vien', N'shcn.dot.publish'),
    (N'shcn_chuyen_vien', N'shcn.bienBanLop.read'),
    (N'shcn_chuyen_vien', N'shcn.baoCaoKhoa.read'),
    (N'shcn_chuyen_vien', N'shcn.kienNghi.read'),
    (N'shcn_chuyen_vien', N'shcn.kienNghi.manage'),
    (N'shcn_chuyen_vien', N'shcn.kienNghi.export'),
    (N'shcn_pho_phong', N'shcn.thongBaoDot.read'),
    (N'shcn_pho_phong', N'shcn.thongBaoDot.approveSign');
INSERT dbo.VaiTro_ChucNang(VaiTroID,ChucNangID)
 SELECT r.ID,c.ID FROM @assignments a JOIN dbo.VaiTro r ON r.MaVaiTro=a.role_code JOIN dbo.ChucNang c ON c.MaChucNang=a.permission_code
 WHERE NOT EXISTS(SELECT 1 FROM dbo.VaiTro_ChucNang existing WHERE existing.VaiTroID=r.ID AND existing.ChucNangID=c.ID);

INSERT dbo.NhatKyAuth(SuKienID,MaTuongQuan,TacNhanHeThong,HanhDong,LyDo)
 VALUES(NEWID(),NEWID(),'migration','RBAC_SEEDED',N'SHCN-P2-02 V81 Phase 2 catalogue: two roles, 17 permissions; no account or scope grants');

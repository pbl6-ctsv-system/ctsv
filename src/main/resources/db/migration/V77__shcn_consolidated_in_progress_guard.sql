-- SHCN-CV-01 update 09/12/2026. File only; applying requires explicit owner authorization.
-- Preserve published/returned history and all existing business data. Never choose a survivor automatically.
SET XACT_ABORT ON;
SET ANSI_NULLS ON;
SET ANSI_PADDING ON;
SET ANSI_WARNINGS ON;
SET ARITHABORT ON;
SET CONCAT_NULL_YIELDS_NULL ON;
SET QUOTED_IDENTIFIER ON;
SET NUMERIC_ROUNDABORT OFF;
IF EXISTS (
    SELECT nam_hoc FROM shcn.shcn_danh_sach_phan_cong_tong_hop
    WHERE trang_thai IN ('NHAP','CHO_PHO_PHONG_XAC_NHAN','CHO_BGH_KY')
    GROUP BY nam_hoc HAVING COUNT_BIG(*) > 1
)
    THROW 51777, 'SHCN_MULTIPLE_IN_PROGRESS: back up and resolve duplicate in-progress versions per academic year before applying V77. No data was deleted.', 1;
GO
CREATE UNIQUE INDEX uq_shcn_pc_tong_hop_dang_xu_ly
    ON shcn.shcn_danh_sach_phan_cong_tong_hop(nam_hoc)
    WHERE trang_thai IN ('NHAP','CHO_PHO_PHONG_XAC_NHAN','CHO_BGH_KY');

export type ConsolidatedStatus =
  | 'NHAP'
  | 'CHO_PHO_PHONG_XAC_NHAN'
  | 'BI_TRA_LAI'
  | 'CHO_BGH_KY'
  | 'CO_HIEU_LUC'
  | 'DA_THAY_THE';
export type ConsolidatedCapabilities = {
  canRead: boolean;
  canPrepare: boolean;
  canSubmit: boolean;
  canConfirm: boolean;
  canSign: boolean;
};
export type ConsolidatedSummary = {
  id: string;
  version: string;
  namHoc: string;
  maHocKy: string | null;
  phienBan: number;
  trangThai: ConsolidatedStatus;
  ngayCoHieuLuc: string | null;
  lyDoTraLai: string | null;
  ngayTao: string;
  ngayCapNhat: string;
};
export type ConsolidatedPage = {
  items: ConsolidatedSummary[];
  page: number;
  size: number;
  totalElements: number;
  capabilities: ConsolidatedCapabilities;
};
export type ConsolidatedFile = {
  id: string;
  tenTep: string | null;
  kichThuoc: number;
  sha256: string | null;
  ready: boolean;
};
export type ConsolidatedFacultySource = {
  maDanhSachKhoa: string;
  maKhoa: string;
  tenKhoa: string | null;
  phienBan: number;
  trangThai: string;
  ngayGuiChuyenVien: string | null;
  coBanMoiHon: boolean;
};
export type ConsolidatedClass = {
  id: string;
  maKhoa: string;
  tenKhoa: string | null;
  maLop: string;
  tenLop: string | null;
  maGiaoVien: string;
  hoTenGvcn: string | null;
  ghiChu: string | null;
};
export type FacultyCoverage = {
  maKhoa: string;
  tenKhoa: string | null;
  soLopHoatDong: number;
  daGui: boolean;
  maDanhSachKhoaHienHanh: string | null;
  phienBanHienHanh: number | null;
  ngayGuiChuyenVien: string | null;
  coBanCapNhatMoi: boolean;
  soLopDaPhanCong: number;
  cacLopThieu: string[];
};
export type ConsolidatedCoverage = {
  namHoc: string;
  tongSoKhoaCoLop: number;
  soKhoaDaGui: number;
  tongSoLopToanTruong: number;
  soLopDaPhanCong: number;
  duDieuKienTrinh: boolean;
  cacKhoa: FacultyCoverage[];
  banDangXuLy: { id: string; phienBan: number; trangThai: ConsolidatedStatus } | null;
  coThayDoiSoVoiBanHieuLuc: boolean;
  duDieuKienTaoMoi: boolean;
  lyDoChanTaoMoi: string | null;
};
export type ConsolidatedDetail = ConsolidatedSummary & {
  maDanhSachTruoc: string | null;
  maNguoiTongHop: string;
  maNguoiXacNhan: string | null;
  ngayXacNhan: string | null;
  maHoSoTaiLieu: string | null;
  ghiChu: string | null;
  soKhoaDaGom: number;
  tongSoKhoaCoLop: number;
  soLopDaPhanCong: number;
  tongSoLopToanTruong: number;
  duDieuKienTrinh: boolean;
  cacKhoaThieu: string[];
  cacLopThieu: string[];
  nguonKhoa: ConsolidatedFacultySource[];
  tepGoc: ConsolidatedFile | null;
  tepDaKy: ConsolidatedFile | null;
  canEdit: boolean;
  canDelete: boolean;
  canSubmit: boolean;
  canConfirm: boolean;
  canReturn: boolean;
  canSign: boolean;
};
export type ConsolidatedCreate = {
  namHoc: string;
  maHocKy: string | null;
  maDanhSachTruoc: string | null;
  ghiChu: string | null;
};
export type ConsolidatedSave = { expectedVersion: string; maHocKy: string | null; ghiChu: string | null };
export type ConsolidatedFilters = { namHoc?: string; trangThai?: string; page?: number; size?: number };
export type ConsolidatedSnapshot = {
  detail: ConsolidatedDetail | null;
  list: ConsolidatedPage;
  draft: ConsolidatedSummary | null;
  coverage: ConsolidatedCoverage | null;
};
export type ConsolidatedSelection = { id: string | null; year: string; status: string; page: number };

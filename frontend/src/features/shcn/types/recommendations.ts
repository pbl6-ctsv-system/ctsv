export type ProcessingUnit = { ma: string; ten: string; nhom: 'PHONG_BAN' | 'KHOA' };
export type RecommendationAccess = { read: boolean; canManage: boolean; canExport: boolean };
export type RecommendationSource = {
  kienNghiId: string;
  maKhoa: string;
  tenKhoa: string;
  maLop: string;
  tenLop: string | null;
  loaiNguoiDeXuat: 'SINH_VIEN' | 'GVCN';
  noiDung: string;
};
export type Recommendation = {
  id: string;
  dotId: string;
  loaiBanGhi: 'GOC' | 'TONG_HOP';
  noiDung: string;
  trangThaiPhanLoai: 'CHUA_PHAN_LOAI' | 'DA_GAN_DON_VI' | 'DA_GOP';
  maKienNghiTongHop: string | null;
  dsMaDonVi: string[];
  dsDonViLienQuan: { ma: string; ten: string }[];
  nguon: RecommendationSource[];
};
export type RecommendationPage = {
  items: Recommendation[];
  page: number;
  size: number;
  totalElements: string;
  totalPages: number;
};
export type RecommendationFilters = {
  trangThaiPhanLoai?: string;
  maKhoa?: string;
  maDonVi?: string;
  loaiBanGhi?: string;
  q?: string;
};
export type FacultyReceipt = {
  maKhoa: string;
  tenKhoa: string;
  trangThai: 'CHUA_GUI' | 'HOAN_TAT_DA_GUI_CTSV';
  ngayGuiCtsv: string | null;
  soKienNghiGuiCtsv: number;
  tepPdfDaKyId: string | null;
};
export type ReceiptProgress = {
  dotId: string;
  tongSoKhoa: number;
  soKhoaDaGui: number;
  nhanTienDo: string;
  items: FacultyReceipt[];
};
export type RecommendationRound = { id: string; tenDot: string };

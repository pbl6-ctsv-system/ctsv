import type { TemplateWrite } from './minutes-templates';
import type { Page } from './assignments';
export type Period = { tietDau: number; tietCuoi: number };
export type Audience = {
  loaiDoiTuong: 'KHOA_HOC' | 'LOP';
  maDoiTuong: string;
  hinhThuc: 'OFFLINE' | 'ONLINE' | '';
  tuNgay: string;
  denNgay: string;
};
export type RoundGroups = {
  khoaHoc: { ma: string; ten: string; soLop: number }[];
  lopTreTienDo: { ma: string; ten: string; soSinhVien: number }[];
  soLopChuaCoKhoa: number;
  trangThaiLopTreTienDo: 'CO_DU_LIEU' | 'CHUA_CO_DU_LIEU';
  trangThaiDuLieuHocVu: 'CO_DU_LIEU' | 'CHUA_CO_DU_LIEU';
  trangThaiPhanNhom: 'CAN_XAC_MINH';
  canhBao: AudienceWarning[];
};
export type RoundInput = {
  maHocKy: string;
  tenDot: string;
  tietUuTienDau: number;
  tietUuTienCuoi: number;
  doiTuongApDung: Audience[];
  mauBienBan?: Omit<TemplateWrite, 'expectedVersion'>;
};
export type RoundPatch = Partial<Omit<RoundInput, 'maHocKy' | 'mauBienBan'>> & { expectedVersion: string };
export type RoundSummary = {
  id: string;
  version: string;
  maHocKy: string;
  tenHocKy: string | null;
  namHoc: string;
  tenDot: string;
  trangThai: string;
  tuNgayTongQuan: string | null;
  denNgayTongQuan: string | null;
  tongSoLop: number;
  soLopDaXepLich: number;
  trangThaiXepLichTongHop: string;
  tacVu: { xemLich: boolean; xepLich: boolean; thongBao: boolean; phatHanh: boolean };
};
type RoundConfiguration = RoundInput & {
  maDanhSachPhanCongTongHop: string;
  phienBanPhanCongApDung: number;
  soDoiTuong: number;
  soLopLoiXepLich: number;
  mauBienBanHopLe: boolean;
  ngayTao: string;
  ngayCapNhat: string;
};
export type Round = RoundSummary & Partial<RoundConfiguration>;
export type Semester = {
  ma: string;
  ten: string | null;
  namHoc: string | null;
  phanCongHieuLuc: { id: string; phienBan: number; ngayCoHieuLuc: string } | null;
  coDotDangMo: boolean;
};
export type RoundFilters = { q?: string; maHocKy?: string; maKhoa?: string; trangThai?: string };
export type RoundResult<T> = { value: T; canPrepare: boolean };
export type RoundPage = Page<Round>;

export type AudienceWarning = { ma: string; thongDiep: string };
export type AudienceClass = {
  ma: string;
  ten: string;
  loaiLop: string;
  maKhoaHoc: string | null;
  tenKhoaHoc: string | null;
  soSinhVien: number;
  soSinhVienCanXacMinh: number;
};
export type AudienceStudent = {
  id: string;
  maSinhVien: string;
  hoTen: string;
  maLop: string;
  tenLop: string;
  loaiLop: string;
  canCu: string;
  canCuLop: string;
  trangThaiXacMinh: string;
  duCanCuNguon: boolean;
};
export type AppliedClass = {
  maLop: string;
  tenLop: string;
  loaiLop: string;
  tenKhoaHoc: string | null;
  maKhoa: string | null;
  tenKhoa: string | null;
  maChuongTrinh: string | null;
  tenChuongTrinh: string | null;
  tuNgay: string;
  denNgay: string;
  hinhThuc: string;
  boChonNguon: { loaiDoiTuong: string; maDoiTuong: string }[];
  soSinhVien: number;
  soSinhVienCanXacMinh: number;
};
export type AudiencePreview = {
  dotId: string;
  dotVersion: string;
  items: Audience[];
  tongHop: { soBoChon: number; tongSoLop: number; soLopThuong: number; soLopTreTienDo: number };
  lopApDung: Page<AppliedClass>;
  trangThaiPhanNhom: string;
  canhBao: AudienceWarning[];
};

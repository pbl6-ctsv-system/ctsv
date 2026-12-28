export type Page<T> = { items: T[]; page: number; size: number; totalElements: number };
export type Faculty = {
  id: string;
  maKhoa: string;
  tenKhoa: string;
  duocDoc: boolean;
  duocLapNhap: boolean;
  duocGuiChuyenVien: boolean;
  soLopHoatDong: number | null;
  coTheChon: boolean;
  lyDoKhongTheChon: string | null;
};
export type SchoolClass = {
  id: string;
  maLop: string;
  tenLop: string;
  maKhoa: string;
  coTheChon: boolean;
  lyDoKhongTheChon: string | null;
};
export type Lecturer = {
  idCanBo: string;
  maGiaoVien: string;
  hoTen: string;
  maKhoaCongTac: string | null;
  coTheChon: boolean;
  lyDoKhongTheChon: string | null;
};
export type Assignment = {
  id?: string;
  maLop: string;
  maGiaoVien: string;
  ghiChu: string | null;
  lopHienTai: SchoolClass | null;
  giangVienHienTai: Lecturer | null;
};
export type AssignmentStatus = 'NHAP' | 'DA_GUI_CHUYEN_VIEN' | 'DA_THAY_THE';
export type Summary = {
  id: string;
  maKhoa: string;
  namHoc: string;
  phienBan: number;
  trangThai: AssignmentStatus;
  hieuLucTu: string;
  hieuLucDen: string | null;
  soLop: number;
  ngayTao: string;
  ngayCapNhat: string;
  ngayGuiChuyenVien: string | null;
};
export type Draft = Summary & {
  maDanhSachTruoc: string | null;
  maNguoiLap: string;
  lyDoDieuChinh: string | null;
  version: string;
  cacPhanCong: Assignment[];
  lopChuaPhanCong: SchoolClass[];
};
export type VersionPage = Page<Summary> & {
  phienBanLonNhat: number;
  coBanNhap: boolean;
  soLopHoatDong: number | null;
};
export type CreateRequest = {
  maKhoa: string;
  namHoc: string;
  maDanhSachTruoc: string | null;
  lyDoDieuChinh: string | null;
};
export type SaveRequest = {
  expectedVersion: string;
  lyDoDieuChinh: string | null;
  cacPhanCong: { maLop: string; maGiaoVien: string; ghiChu: string | null }[];
};

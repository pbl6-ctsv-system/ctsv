export type ScheduleMode = 'TAT_CA' | 'DANG_PHU_TRACH' | 'LICH_SU_DA_PHU_TRACH' | 'HO_SO_BAN_GIAO';
export interface MySchedulePermissions {
  xemLich: boolean;
  bienBanLop: boolean;
  baoCaoKhoa: boolean;
  kienNghi: boolean;
  dotSinhHoat: boolean;
  phanCongKhoa: boolean;
  phanCongTongHop: boolean;
  kyBaoCaoKhoa: boolean;
  vaiTroDongSanSang: boolean;
  vaiTro: 'SINH_VIEN' | 'LOP_TRUONG' | 'GVCN' | null;
}

export interface MySchedule {
  lichHopId: string;
  dotId: string;
  tenDot: string;
  maHocKy: string;
  tenHocKy: string;
  namHoc: string;
  trangThaiDot: string;
  maLop: string;
  tenLop: string;
  maKhoa: string;
  tenKhoa: string;
  maGiaoVien: string;
  tenGiaoVien: string;
  hinhThuc: 'ONLINE' | 'OFFLINE';
  ngayHop: string;
  tietDau: number;
  tietCuoi: number;
  maPhong: string | null;
  phongHienThi: string;
  tenMauBienBan: string;
  laLopTruong: boolean;
  loaiHienThiGvcn: Exclude<ScheduleMode, 'TAT_CA'> | null;
  cheDoBanGiao: boolean;
  duocKyBienBan: boolean;
  bienBanId: string | null;
  trangThaiBienBan: string | null;
}

export interface MySchedulePage {
  items: MySchedule[];
  page: number;
  size: number;
  totalElements: number;
  thongBao: string | null;
}

export interface MyScheduleFilters {
  dotId?: string;
  maHocKy?: string;
  cheDo?: ScheduleMode;
}

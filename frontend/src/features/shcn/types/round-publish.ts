export interface PublishClassIssue {
  maLop: string;
  tenLop: string;
  maKhoa: string;
  thieuTaiKhoanGvcn: boolean;
  thieuTaiKhoanLopTruong: boolean;
  trungLopTruong: boolean;
}

export interface PublishCheck {
  dotId: string;
  version: string;
  trangThai: string;
  duocPhatHanh: boolean;
  lyDo: string[];
  tongSoLop: number;
  soSinhVienChuaCoTaiKhoan: number;
  lopLoi: PublishClassIssue[];
}

export interface PublishResult {
  dotId: string;
  trangThai: string;
  ngayPhatHanh: string;
  maThongBaoPhatHanh: string;
  soThongBao: number;
  soNguoiNhan: number;
  soSinhVienChuaCoTaiKhoan: number;
}

export interface NotificationCounts {
  tongSoNguoiNhan: number;
  soDaChuyenThanhCong: number;
  soDaDoc: number;
}

export interface NotificationGroup extends NotificationCounts {
  nhom: 'GVCN' | 'LOP_TRUONG' | 'SINH_VIEN';
}

export interface NotificationProgress {
  dotId: string;
  trangThai: string;
  tong: NotificationCounts;
  theoNhom: NotificationGroup[];
  theoLop: {
    maLop: string;
    tenLop: string;
    maKhoa: string;
    tong: NotificationCounts;
    theoNhom: NotificationGroup[];
  }[];
}

export interface PublishState {
  check: PublishCheck | null;
  reading: boolean;
  busy: boolean;
  error: string;
  forbidden: boolean;
  blocked: boolean;
  complete: boolean;
  published: boolean;
}

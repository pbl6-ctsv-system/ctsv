import type { PdfGeometry } from '../../../shared/ui/pdf';
export type ReportStatus = 'DANG_SOAN' | 'CHO_THU_KY_KHOA_KY' | 'CHO_TRUONG_KHOA_KY' | 'HOAN_TAT_DA_GUI_CTSV';
export type ReportContent = {
  tinhHinhThucHien: string | null;
  yKienSvVoiKhoa: string | null;
  yKienSvVoiTruong: string | null;
  kienNghiGvcn: string | null;
  kienNghiKhoaVoiTruong: string | null;
  ketLuanChung: string | null;
};
export type ReportSectionKey = keyof ReportContent;
export type CopySection = 'yKienSvVoiKhoa' | 'yKienSvVoiTruong' | 'kienNghiGvcn';
export type ReportAccess = {
  read: boolean;
  canPrepare: boolean;
  canSignThuKy: boolean;
  canSignTruongKhoa: boolean;
};
export type ReportContext = { dotId: string; tenDot: string; maKhoa: string; tenKhoa: string };
export type ReportClass = {
  lichHopId: string;
  bienBanId: string | null;
  maLop: string;
  tenLop: string | null;
  trangThaiBienBan: string;
};
export type FacultyProgress = {
  dotId: string;
  maKhoa: string;
  tongSoLop: number;
  soLopHoanTat: number;
  tyLeHoanTat: string;
  nhanTienDo: string;
  duDieuKienLapBaoCao: boolean;
  danhSachLop: ReportClass[];
};
export type ReportSummaryRow = {
  tt: number;
  bienBanId: string;
  maLop: string;
  tenLop: string;
  tenGiaoVien: string;
  thoiGianSinhHoat: { ngayHop: string; tietDau: number; tietCuoi: number };
  tongSoSv: number;
  soSvCoMat: number;
  soSvVangMat: number;
  ghiChu: string;
};
export type ReportDetail = ReportContext & {
  id: string;
  maHocKy: string;
  tenHocKy: string;
  namHoc: string;
  maThuKyKhoa: string;
  maTruongKhoa: string | null;
  mucITongHop: {
    lanSinhHoat: string;
    canCuThongBao: string;
    tongSoLop: number;
    danhSachLop: ReportSummaryRow[];
  };
  mucIiNoiDung: ReportContent;
  trangThai: ReportStatus;
  version: string;
  maHoSoTaiLieu: string | null;
  ngayGuiCtsv: string | null;
  duocSua: boolean;
};
export type ReportRecommendation = {
  kienNghiId: string;
  bienBanId: string;
  maLop: string;
  tenLop: string;
  loaiNguoiDeXuat: 'SINH_VIEN' | 'GVCN';
  noiDung: string;
  duocChonGuiCtsv: boolean;
};
export type ReportOriginals = { baoCaoKhoaId: string; version: string; items: ReportRecommendation[] };
export type ReportFile = { id: string; tenTep: string | null; sha256: string | null; ready: boolean };
export type ReportDossier = {
  id: string;
  version: string;
  trangThai: ReportStatus;
  sha256TapDuLieu: string | null;
  tepGoc: ReportFile | null;
  tepSauBuoc1: ReportFile | null;
  tepHoanTat: ReportFile | null;
  yeuCauKyId: string | null;
  trangThaiKy: string | null;
  maLoi: string | null;
  choPhepKyThuKy: boolean;
  choPhepKyTruongKhoa: boolean;
  choPhepDoiSoat: boolean;
  buocKy: { thuTu: number; trangThai: string; tenNguoiKy: string | null; vungKy: PdfGeometry | null }[];
};
export type ReportSignBody = Omit<PdfGeometry, 'page'> & { version: string; soTrang: number };
export type ReportSigningState = {
  dossier: ReportDossier | null;
  reading: boolean;
  busy: boolean;
  blocked: boolean;
  error: string;
  errorStatus?: number;
};

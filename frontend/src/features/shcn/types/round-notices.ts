import type { PdfGeometry } from '../../../shared/ui/pdf';
export type RoundNotice = {
  id: string;
  version: string;
  phienBan: number;
  phienBanVanBan: number;
  trangThai: string;
  tepPdfId: string;
  soTrangThongBao: number;
  tongSoTrang: number | null;
  duLieuLichDaThayDoi: boolean;
  lyDoTraLai: string | null;
};
export type NoticeCapabilities = { canPrepare: boolean; canSubmit: boolean; canApproveSign: boolean };
export type NoticeListing = NoticeCapabilities & { hienHanh: RoundNotice | null; items: RoundNotice[] };
export type NoticeFile = { id: string; name: string; size: number; sha256: string; ready: boolean };
export type NoticeDossier = {
  dotId: string;
  id: string;
  version: string;
  trangThai: string;
  soTrangThongBao: number;
  choPhepKy: boolean;
  choPhepTraLai: boolean;
  choPhepDoiSoat: boolean;
  tepGoc: NoticeFile | null;
  tepDaKy: NoticeFile | null;
  yeuCauKy: {
    id: string;
    status: string;
    mode: string;
    errorCode: string | null;
    step: { signerName: string | null; signedAt: string | null } | null;
  } | null;
  lichSu: { id: string; hanhDong: string; lyDo: string | null; thoiDiem: string }[];
};
export type NoticeSignBody = Omit<PdfGeometry, 'page'> & { version: string; soTrang: number };
export type RoundNoticeState = {
  listing: NoticeListing | null;
  dossier: NoticeDossier | null;
  reading: boolean;
  busy: boolean;
  blocked: boolean;
  error: string;
  errorStatus?: number;
  epoch: number;
};

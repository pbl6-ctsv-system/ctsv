import type { PdfGeometry } from '../../../shared/ui/pdf';
import type { ConsolidatedFile, ConsolidatedStatus } from './consolidated-assignments';

export type BghSigningStep = {
  status: string;
  signerName: string | null;
  signerEmail: string | null;
  signedAt: string | null;
  certificateSerial: string | null;
  page: number | null;
  x: number | null;
  y: number | null;
  width: number | null;
  height: number | null;
};
export type BghSigningRequest = {
  id: string;
  status: string;
  mode: 'TEST' | 'PRODUCTION';
  errorCode: string | null;
  canSign: boolean;
  canReconcile: boolean;
  step: BghSigningStep;
};
export type BghSigningHistory = { id: string; hanhDong: string; lyDo: string | null; thoiDiem: string };
export type BghSigningDossier = {
  id: string;
  version: string;
  namHoc: string;
  trangThai: ConsolidatedStatus;
  tepGoc: ConsolidatedFile | null;
  tepDaKy: ConsolidatedFile | null;
  yeuCauKy: BghSigningRequest | null;
  lichSu: BghSigningHistory[];
};
export type BghSignBody = { expectedVersion: string; geometry: PdfGeometry };
export type BghReconcileBody = { expectedVersion: string; reason: string };
export type BghSigningState = {
  dossier: BghSigningDossier | null;
  reading: boolean;
  busy: boolean;
  blocked: boolean;
  synced: boolean;
  error: string;
  errorCode?: string;
  errorStatus?: number;
  errorSource?: 'read' | 'poll' | 'write';
  fields: string[];
};

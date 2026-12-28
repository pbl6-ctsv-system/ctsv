export type TemplateField = {
  maTruong: string;
  nhan: string;
  kieuDuLieu: string;
  batBuoc: boolean;
  nguonDien: string;
  maNguonHeThong: string | null;
};
export type TemplateSection = {
  maMuc: string;
  tieuDe: string;
  thuTuHienThi: number;
  loaiMuc: string;
  batBuoc: boolean;
  cauHinhTruong: TemplateField[];
  laMucHeThong: boolean;
};
export type TemplateDictionary = {
  kieuDuLieu: string[];
  nguonHeThong: { ma: string; nhan: string; kieuDuLieu: string }[];
  mucHeThong: TemplateSection[];
};
export type TemplateFormCode = 'BM_CNL_01' | 'BM_CNL_02';
export type TemplateAdministration = {
  maBieuMau: TemplateFormCode;
  tieuDe: string;
  lanSinhHoat: string;
  kinhGui: string;
  canCuThongBao: string;
};
export type TemplateDraft = {
  tenMau: string;
  muc: TemplateSection[];
  cauHinhHanhChinh?: TemplateAdministration;
};
export type MinutesTemplate = {
  id: string | null;
  dotId: string;
  dotVersion: string;
  daCoMau: boolean;
  duocSua: boolean;
  tenMau: string | null;
  trangThai: 'NHAP' | 'DA_KHOA' | null;
  muc: TemplateSection[];
  danhMuc: TemplateDictionary;
  cauHinhHanhChinh?: TemplateAdministration;
};
export type TemplateWrite = {
  expectedVersion: string;
  tenMau: string;
  muc: Omit<TemplateSection, 'laMucHeThong'>[];
  cauHinhHanhChinh?: TemplateAdministration;
};

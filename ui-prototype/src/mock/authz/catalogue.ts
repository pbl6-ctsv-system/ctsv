import type { GrantModuleCode, RoleCode } from '../../features/authz-admin/types.ts';
export const SUBSYSTEMS: GrantModuleCode[] = ['MGHP', 'HOC_BONG', 'SHCN', 'DRL'];
export const ROLES: { code: RoleCode; name: string; scope: string; direct: boolean; protected?: boolean }[] = [
  { code: 'admin_ctsv', name: 'Quản trị CTSV', scope: 'TOAN_TRUONG', direct: true, protected: true },
  { code: 'pho_hieu_truong', name: 'Phó Hiệu trưởng', scope: 'TOAN_TRUONG', direct: true },
  { code: 'pho_truong_phong', name: 'Phó Trưởng phòng', scope: 'TOAN_TRUONG', direct: true },
  { code: 'cv_ctsv', name: 'Chuyên viên CTSV', scope: 'TOAN_TRUONG', direct: true },
  { code: 'khoa', name: 'Đại diện Khoa', scope: 'DON_VI', direct: false },
  { code: 'gvcn', name: 'Giảng viên chủ nhiệm', scope: 'LOP', direct: false },
  { code: 'lop_truong', name: 'Lớp trưởng', scope: 'LOP', direct: false },
  { code: 'sinh_vien', name: 'Sinh viên', scope: 'CA_NHAN', direct: false },
];
export interface Binding { roleCode: RoleCode; moduleCode: GrantModuleCode; permissionCode: string; requiredScope: string; readOnly: boolean; locked: boolean; defaultDenied: boolean }
const platform = ['ctsv.roles.manage', 'ctsv.sync.manage', 'ctsv.student.read', 'ctsv.foundation.verify'];
const drl: Partial<Record<RoleCode, string[]>> = {
  cv_ctsv: ['ctsv.student.read', 'ctsv.foundation.verify', 'ctsv.files.uploadDocument', 'drl.config.manage', 'drl.round.manage', 'drl.round.read', 'drl.record.review', 'drl.record.adjust', 'drl.signing.reconcile'],
  pho_truong_phong: ['drl.round.read', 'drl.approval.read', 'drl.round.approve'],
  khoa: ['drl.unit.read', 'drl.unit.manage', 'drl.signing.sign'],
  gvcn: ['drl.class.read', 'drl.signing.sign'],
  lop_truong: ['drl.class.read', 'drl.class.manage', 'drl.signing.sign'],
  sinh_vien: ['drl.self.read', 'drl.self.interact'],
};
function generic(role: RoleCode, prefix: string): string[] {
  switch (role) {
    case 'cv_ctsv': return ['ctsv.student.read', 'ctsv.foundation.verify', 'ctsv.files.uploadDocument', ...['config.manage','round.manage','round.read','record.review','record.adjust','decision.manage','signing.sign'].map(p => `${prefix}.${p}`)];
    case 'pho_hieu_truong': case 'pho_truong_phong': return ['ctsv.student.read','ctsv.files.uploadDocument', ...['round.read','round.approve','signing.sign'].map(p => `${prefix}.${p}`)];
    case 'khoa': return ['ctsv.files.uploadDocument', `${prefix}.unit.read`, `${prefix}.unit.manage`, `${prefix}.signing.sign`];
    case 'gvcn': return [`${prefix}.class.read`, `${prefix}.class.manage`];
    case 'lop_truong': return [`${prefix}.class.read`, `${prefix}.class.manage`, `${prefix}.signing.sign`];
    case 'sinh_vien': return [...(prefix === 'mghp' ? ['ctsv.files.uploadEvidence'] : []), `${prefix}.self.read`, `${prefix}.self.interact`];
    default: return [];
  }
}
export function createBindings(): Binding[] {
  const result: Binding[] = [];
  for (const role of ROLES) for (const module of role.code === 'admin_ctsv' ? ['CTSV'] as GrantModuleCode[] : SUBSYSTEMS) {
    const prefix = module === 'HOC_BONG' ? 'hocbong' : module.toLowerCase();
    const permissions = module === 'CTSV' ? platform : module === 'DRL' ? drl[role.code] ?? [] : generic(role.code, prefix);
    for (const permissionCode of permissions) result.push({ roleCode: role.code, moduleCode: module, permissionCode, requiredScope: role.scope,
      readOnly: permissionCode.endsWith('.read') || permissionCode === 'ctsv.foundation.verify',
      locked: permissionCode === 'ctsv.roles.manage', defaultDenied: permissionCode === 'drl.signing.reconcile' });
  }
  return result;
}
export const permissionName = (code: string) => ({
  'ctsv.roles.manage': 'Quản trị phân quyền', 'ctsv.sync.manage': 'Quản trị đồng bộ', 'ctsv.student.read': 'Tra cứu sinh viên',
  'ctsv.foundation.verify': 'Xác minh dữ liệu nền', 'ctsv.files.uploadDocument': 'Tải văn bản', 'ctsv.files.uploadEvidence': 'Nộp minh chứng',
  'drl.signing.reconcile': 'Đối soát ký số C9',
}[code] ?? code);

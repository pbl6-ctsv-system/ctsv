import type {Session} from './session';

type Area = {mode:string; navPermissions:string[]; roleAccess:{roleCode:string;mode:string}[]};
type Snapshot = {
  identity:{studentId:string|null};
  degradedModules?: string[];
  contextualAreas:{DRL?:{CA_NHAN?:Area;LOP?:Area}};
};
type Page = {items:{readRoles?:string[]}[]};

export async function probe(session:Pick<Session,'get'|'accountId'>) {
  const account = await session.get<{accountId:string;active:boolean}>('/api/xac-thuc/toi');
  if (!account.active || account.accountId !== session.accountId) throw new Error('Phiên không khớp');
  const rights = await session.get<Snapshot>('/api/ctsv/nen-tang/toi/quyen-han');
  const student = Boolean(rights.identity.studentId);
  if (rights.degradedModules?.includes('DRL')) {
    return {student,drl:'Chưa tải được quyền',leader:'Chưa tải được quyền'};
  }
  const { CA_NHAN: self, LOP: group } = rights.contextualAreas.DRL ?? {};
  let drl = 'Không có quyền';
  let leader = 'Không có quyền';
  if (student && self?.navPermissions.includes('drl.self.read')) {
    const history = self.mode === 'HISTORY_ONLY';
    const page = await session.get<Page>('/api/ctsv/drl/ca-nhan/phieu?roundLifecycle=' + (history ? 'HISTORY' : 'ACTIVE'));
    drl = (history ? 'Lịch sử' : 'Hiện hành') + ' · ' + page.items.length + ' phiếu';
  }
  const role = group?.roleAccess.find(r=>r.roleCode === 'lop_truong');
  if (role && group?.navPermissions.includes('drl.class.read')) {
    const history = role.mode === 'HISTORY_ONLY' || group.mode === 'HISTORY_ONLY';
    const page = await session.get<Page>('/api/ctsv/drl/lop/lop-dot?roundLifecycle=' + (history ? 'HISTORY' : 'ACTIVE'));
    const verified = page.items.every(({readRoles}) => Array.isArray(readRoles) && readRoles.length > 0
      && readRoles.every(role => role === 'lop_truong' || role === 'gvcn'));
    leader = verified ? page.items.filter(item=>item.readRoles?.includes('lop_truong')).length + ' lớp được giao'
      : 'Chưa xác minh được vai trò trên lớp';
  }
  return {student,drl,leader};
}

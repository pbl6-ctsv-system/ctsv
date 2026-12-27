import type {Session} from './session';

import {access, type Rights} from './rights.ts';
type Page = {items:{readRoles?:string[]}[]};

export async function probe(session:Pick<Session,'get'>, rights:Rights) {
  const student = Boolean(rights.identity.studentId);
  if (rights.degradedModules?.includes('DRL')) {
    return {student,drl:'Chưa tải được quyền',leader:'Chưa tải được quyền'};
  }
  const self = access(rights,'DRL','CA_NHAN','drl.self.read');
  const group = access(rights,'DRL','LOP','drl.class.read');
  let drl = 'Không có quyền';
  let leader = 'Không có quyền';
  if (self === 'ACTIVE' || self === 'HISTORY_ONLY') {
    const history = self === 'HISTORY_ONLY';
    const page = await session.get<Page>('/api/ctsv/drl/ca-nhan/phieu?roundLifecycle=' + (history ? 'HISTORY' : 'ACTIVE'));
    drl = (history ? 'Lịch sử' : 'Hiện hành') + ' · ' + page.items.length + ' phiếu';
  }
  if (group === 'ACTIVE' || group === 'HISTORY_ONLY') {
    const history = group === 'HISTORY_ONLY';
    const page = await session.get<Page>('/api/ctsv/drl/lop/lop-dot?roundLifecycle=' + (history ? 'HISTORY' : 'ACTIVE'));
    const verified = page.items.every(({readRoles}) => Array.isArray(readRoles) && readRoles.length > 0
      && readRoles.every(role => role === 'lop_truong' || role === 'gvcn'));
    leader = verified ? page.items.filter(item=>item.readRoles?.includes('lop_truong')).length + ' lớp được giao'
      : 'Chưa xác minh được vai trò trên lớp';
  }
  return {student,drl,leader};
}

import type {Rights} from '../auth/rights';
import type {Session} from '../auth/session';

export async function scheduleAccess(session:Pick<Session,'get'>,rights:Rights){
  if(!rights.identity.studentId||rights.degradedModules.includes('SHCN'))return false;
  const result=await session.get<{xemLich:boolean;vaiTro:string|null;vaiTroDongSanSang:boolean}>('/api/shcn/lich-cua-toi/quyen');
  // Readiness also covers faculty roles, independently of the verified student menu.
  if(result.xemLich===true&&(result.vaiTro==='SINH_VIEN'||result.vaiTro==='LOP_TRUONG'))return true;
  if(result.vaiTroDongSanSang!==true||typeof result.xemLich!=='boolean')throw Error('SCHEDULE_ACCESS_UNAVAILABLE');
  return false;
}

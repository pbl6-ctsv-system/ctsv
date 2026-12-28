import {access, type Rights} from '../auth/rights.ts';
import type {Session} from '../auth/session';

export type Destination = 'personal' | 'class' | 'shcn' | 'mghp' | 'scholarship';

export function destinations(rights: Rights, schedule?:boolean) {
  const links: {id: Destination; title: string; history: boolean}[] = [];
  function add(id: Destination, title: string, ...modes: ReturnType<typeof access>[]) {
    if (modes.includes('ACTIVE')) links.push({id,title,history:false});
    else if (modes.includes('HISTORY_ONLY')) links.push({id,title,history:true});
  }
  add('personal','Điểm rèn luyện',access(rights,'DRL','CA_NHAN','drl.self.read'));
  add('class','Lớp phụ trách',access(rights,'DRL','LOP','drl.class.read'));
  if(schedule===undefined)add('shcn','Sinh hoạt chủ nhiệm',access(rights,'SHCN','CA_NHAN','shcn.lichHop.readOwn'));
  else if(schedule&&rights.identity.studentId&&!rights.degradedModules.includes('SHCN'))add('shcn','Sinh hoạt chủ nhiệm','ACTIVE');
  add('mghp','Miễn giảm học phí',access(rights,'MGHP','CA_NHAN','mghp.self.read'));
  add('scholarship','Học bổng',access(rights,'HOC_BONG','CA_NHAN','hocbong.kkht.result.read'),
    access(rights,'HOC_BONG','CA_NHAN','hocbong.taitro.self.read'));
  return links;
}

type Item = {
  ballotId:string; roundName:string; roundStatus:string; selfConfirmed:boolean; classLockedAt:string|null;
  selfStartAt:string; effectiveSelfDeadline:string; allowedActions:string[];
};
type PersonalPage = {
  items:Item[];
  page:{number:number; size:number; totalElements:number; totalPages:number};
  meta:{moduleCode:string; scope:string};
};
type Task = {id:string; title:string; due:string; destination:Destination};

function time(value:unknown) {
  return typeof value === 'string' && Number.isFinite(Date.parse(value));
}

function valid(item:Item) {
  return typeof item?.ballotId === 'string' && /^[1-9]\d*$/.test(item.ballotId)
    && item.roundStatus === 'OPEN' && typeof item.roundName === 'string' && item.roundName.trim()
    && typeof item.selfConfirmed === 'boolean' && (item.classLockedAt === null || time(item.classLockedAt))
    && time(item.selfStartAt) && time(item.effectiveSelfDeadline)
    && Array.isArray(item.allowedActions) && item.allowedActions.every(action=>typeof action === 'string');
}

export async function tasks(client: Pick<Session,'get'>, rights: Rights): Promise<Task[]> {
  const mode = access(rights,'DRL','CA_NHAN','drl.self.read');
  if (mode === 'DEGRADED') throw new Error('DRL_UNAVAILABLE');
  if (mode !== 'ACTIVE') return [];
  const result: Task[] = [];
  const seen = new Set<string>();
  const size = 20;
  let number = 0;
  let total: number | undefined;
  do {
    const data = await client.get<PersonalPage>('/api/ctsv/drl/ca-nhan/phieu?roundLifecycle=ACTIVE&page='+number+'&size='+size);
    const page = data?.page;
    if (data?.meta?.moduleCode !== 'DRL' || data.meta.scope !== 'CA_NHAN'
      || page?.number !== number || page.size !== size
      || !Number.isSafeInteger(page.totalElements) || page.totalElements < 0
      || page.totalPages !== Math.ceil(page.totalElements / size)
      || (total !== undefined && page.totalElements !== total)
      || !Array.isArray(data.items) || data.items.length !== Math.min(size,page.totalElements-number*size)) {
      throw new Error('INVALID_PERSONAL_PAGE');
    }
    total = page.totalElements;
    for (const item of data.items) {
      if (!valid(item) || seen.has(item.ballotId)) throw new Error('INVALID_PERSONAL_PAGE');
      seen.add(item.ballotId);
      // The list has no serverTime. Only the server evaluates the submission window.
      if (item.selfConfirmed || item.classLockedAt
        || !item.allowedActions.some(action=>action === 'update' || action === 'submit')) continue;
      result.push({id:item.ballotId,title:'Tự đánh giá · '+item.roundName,due:item.effectiveSelfDeadline,destination:'personal'});
    }
    number++;
  } while (number * size < total);
  return result.sort((a,b)=>Date.parse(a.due)-Date.parse(b.due));
}

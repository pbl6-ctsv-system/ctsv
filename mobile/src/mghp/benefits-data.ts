import type {Session} from '../auth/session';

type Reader=Pick<Session,'get'>;
type Entitlement={
  id:string;code:string;status:string;rate:string|null;
  recognizedFrom:string|null;recognizedUntil:string|null;revokedOn:string|null;
};
type Policy={policyCode:string;policyName:string};
type Item=Entitlement&Policy;
type Detail=Entitlement&{nextReviewOn:string|null;events:{id:string;revision:number;type:string;effectiveOn:string|null}[]};
type Result={
  policyName:string|null;policyCode:string|null;
  benefitCode:string;semesterCode:string;semesterName:string|null;year:string|null;roundName:string;
  revision:number;current:boolean;rate:string|null;operation:string|null;decisionCode:string|null;
  decisionNumber:string|null;decisionDate:string|null;publishedAt:string;publicNote:string|null;
  periods:{from:string;to:string;rate:string}[];
};
const root='/api/ctsv/mghp/ca-nhan';
const id=(s:string)=>typeof s==='string'&&/^[1-9]\d{0,18}$/.test(s);
const text=(s:string)=>typeof s==='string'&&!!s.trim();
const date=(s:string)=>/^\d{4}-\d{2}-\d{2}$/.test(s)&&Number.isFinite(Date.parse(s))
  &&new Date(s).toISOString().slice(0,10)===s;
// PortalReads serializes SQL decimal(12,9) via BigDecimal.toString(), including 0E-9.
const rate=(s:string)=>typeof s==='string'&&/^(0(\.\d+)?|1(\.0+)?|\d(\.\d+)?E-[789])$/.test(s);
const revision=(n:number)=>Number.isSafeInteger(n)&&n>0;
function valid(row:Entitlement){
  return row&&id(row.id)&&text(row.code)&&text(row.status)&&(row.rate===null||rate(row.rate))
    &&[row.recognizedFrom,row.recognizedUntil,row.revokedOn].every(s=>s===null||date(s));
}

export function percent(value:string|null){
  return value===null?'Chưa xác minh tỷ lệ':new Intl.NumberFormat('vi-VN',{style:'percent',maximumFractionDigits:7}).format(Number(value));
}

export async function benefitPage(session:Reader,page:number){
  const size=20;
  if(!Number.isSafeInteger(page)||page<0||page*size>2147483647)throw Error('INVALID_PAGE');
  const data=await session.get<{items:Item[];page:number;size:number;totalElements:string}>(
    root+'/toi/quyen-huong?page='+page+'&size='+size);
  const total=Number(data?.totalElements);
  if(!data||data.page!==page||data.size!==size||!/^(0|[1-9]\d*)$/.test(data.totalElements)
    ||!Number.isSafeInteger(total)||!Array.isArray(data.items)
    ||data.items.length!==Math.max(0,Math.min(size,total-size*page))
    ||!data.items.every(item=>valid(item)&&text(item.policyCode)&&text(item.policyName))
    ||new Set(data.items.map(item=>item.id)).size!==data.items.length)throw Error('INVALID_BENEFITS');
  return {items:data.items,total,size};
}

export async function benefitDetail(session:Reader,key:string){
  if(!id(key))throw Error('INVALID_ID');
  const data=await session.get<Detail>(root+'/quyen-huong/'+key);
  if(!valid(data)||data.id!==key||(data.nextReviewOn!==null&&!date(data.nextReviewOn))
    ||!Array.isArray(data.events)||!data.events.every(e=>e&&id(e.id)&&revision(e.revision)&&text(e.type)
      &&(e.effectiveOn===null||date(e.effectiveOn))&&!('reason' in e)&&!('decisionLineId' in e))
    ||new Set(data.events.map(e=>e.id)).size!==data.events.length)throw Error('INVALID_BENEFIT_DETAIL');
  return data;
}

export async function publicResults(session:Reader){
  const rows=await session.get<Result[]>(root+'/cong-sinh-vien/ket-qua-mghp');
  if(!Array.isArray(rows)||!rows.every(r=>r&&[r.benefitCode,r.semesterCode,r.roundName].every(text)
    &&[r.semesterName,r.year,r.publicNote,r.decisionNumber,r.operation,r.policyCode,r.policyName,r.decisionCode].every(s=>s===null||typeof s==='string')
    &&revision(r.revision)&&typeof r.current==='boolean'&&(r.rate===null||rate(r.rate))
    &&(r.decisionDate===null||date(r.decisionDate))&&text(r.publishedAt)&&Number.isFinite(Date.parse(r.publishedAt))
    &&Array.isArray(r.periods)&&r.periods.every(p=>p&&date(p.from)&&date(p.to)&&p.from<=p.to&&rate(p.rate)))
    ||new Set(rows.map(r=>r.benefitCode+'/'+r.revision)).size!==rows.length)throw Error('INVALID_PUBLIC_RESULTS');
  return rows;
}

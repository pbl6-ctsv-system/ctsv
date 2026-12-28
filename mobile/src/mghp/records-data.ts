import type {Session} from '../auth/session';

type Reader=Pick<Session,'get'>;
type Summary={
  id:string; code:string; status:string|null; submittedAt:string|null;
  studentId?:string; rejectionReason?:string|null;
};
export type Request={
  id:string; roundNumber:number; reason:string; deadline:string|null;
  status:string; evidenceContextId:string|null;
};
type Detail=Summary&{
  roundName:string; semesterName:string; policyName:string;
  submittedVersions:{id:string;revision:number;submittedAt:string;documents:unknown[];evidenceContextId:string|null}[];
  supplementRequests:Request[];
  documentRequirements:{id:string;name:string}[];
};
type Supplement=Request&{
  applicationId:string;
  items:{id:string;type:string;reason:string;requirementId:string|null}[];
};
type Page={items:Summary[];page:number;size:number;totalElements:number};
const base='/api/ctsv/mghp/ca-nhan/';
function check(value:unknown):asserts value{
  if(!value)throw Error('INVALID_MGHP_RECORD');
}
function id(value:string){return typeof value==='string'&&/^[1-9]\d{0,18}$/.test(value)}
function text(value:unknown){return typeof value==='string'&&!!value.trim()}
function date(value:string|null){return value===null||(text(value)&&Number.isFinite(Date.parse(value!)))}
function unique(rows:{id:string}[]){
  return Array.isArray(rows)&&rows.every(row=>row&&id(row.id))&&new Set(rows.map(row=>row.id)).size===rows.length;
}
function own(row:Summary,student:string){
  return row&&id(row.id)&&text(row.code)&&date(row.submittedAt)&&
    (row.studentId===undefined||row.studentId===student)&&!('intakeSealed' in row||'fullName' in row||'studentCode' in row)&&
    (row.status===null||['submitted','processing','rejected','withdrawn','approved','supplementing'].includes(row.status))&&
    (row.rejectionReason==null||typeof row.rejectionReason==='string');
}

export async function records(session:Reader,student:string,page:number){
  const size=20;
  check(id(student)&&Number.isInteger(page)&&page>=0&&page<=2147483647);
  const data=await session.get<Page>(base+'ho-so?page='+page+'&size='+size);
  check(data&&data.page===page&&data.size===size&&Number.isSafeInteger(data.totalElements)&&data.totalElements>=0&&
    unique(data.items)&&data.items.length===Math.max(0,Math.min(size,data.totalElements-page*size))&&
    data.items.every(row=>own(row,student)));
  return data;
}

function validRequest(r:Request){
  return text(r.reason)&&text(r.status)&&date(r.deadline)&&Number.isSafeInteger(r.roundNumber)&&r.roundNumber>0;
}

export async function recordDetail(session:Reader,student:string,key:string){
  check(id(student)&&id(key));
  const data=await session.get<Detail>(base+'ho-so/'+key);
  check(own(data,student)&&data.id===key&&[data.policyName,data.roundName,data.semesterName].every(text)&&
    unique(data.supplementRequests)&&data.supplementRequests.every(r=>validRequest(r)&&(r.evidenceContextId==null||id(r.evidenceContextId)))&&
    unique(data.submittedVersions)&&data.submittedVersions.every(v=>Number.isSafeInteger(v.revision)&&date(v.submittedAt)&&Array.isArray(v.documents))&&
    unique(data.documentRequirements)&&data.documentRequirements.every(r=>text(r.name)));
  return data;
}

export async function supplement(session:Reader,key:string,request:Request){
  check(id(key)&&id(request.id)&&request.evidenceContextId==null);
  const data=await session.get<Supplement>(base+'yeu-cau-bo-sung/'+request.id);
  check(data&&data.applicationId===key&&data.id===request.id&&validRequest(data)&&data.roundNumber===request.roundNumber&&
    unique(data.items)&&data.items.every(item=>text(item.type)&&text(item.reason)));
  return data;
}

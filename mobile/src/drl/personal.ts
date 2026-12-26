import type {Session} from '../auth/session';

type Client = Pick<Session,'get'|'write'>;
export type Lifecycle = 'ACTIVE' | 'HISTORY';
export interface PersonalItem {
  ballotId:string; roundId:string; semesterId:string;
  roundCode:string; roundName:string; semesterName:string|null; semesterCode?:string|null;
  adjustmentReason:string|null; adjustedAt:string|null;
  extendedDeadline:boolean; selfTotal:string|null; roundStatus:'OPEN'|'PUBLISHED';
  classTotal:string|null; officeTotal:string|null; finalScore:string|null; published:boolean;
  classRating:string|null; finalRating:string|null;
  lockedClassTotal:string|null; lockedClassScoreSource:'LT_CHAM'|'KHONG_TU_DANH_GIA'|null;
  selfStartAt:string; effectiveSelfDeadline:string; selfConfirmed:boolean;
  selfConfirmedAt:string|null; classLockedAt:string|null;
  draftState:'HIDDEN'|'NOT_SAVED'|'SAVED'|'CONFIRMED'; allowedActions:string[];
}
export interface PersonalPage {
  items:PersonalItem[];
  page:{number:number;size:number;totalElements:number;totalPages:number};
  allowedActions:string[];
  meta:{moduleCode:'DRL';scope:'CA_NHAN'};
}
export interface FormCriterion {
  criterionId:string; criterionCode:string; kind:'SCORING'|'GUIDANCE'; displayOrder:number;
  content:string; outlineLabel:string|null; maxScore:string|null; parentCriterionId:string|null;
}
export interface FormGroup {
  groupId:string; displayOrder:number; name:string; maxScore:string; criteria:FormCriterion[];
}
export interface PinnedForm {
  formVersionId:string; formCode:string; formVersion:number; title:string; maxScore:string;
  baseFormVersionId?:string|null; baseFormVersion?:number|null; generalInstructions:string|null;
  groups:FormGroup[]; ratingThresholds:{minScore:string;label:string}[];
}
export type PersonalPayload = {scores:{criterionId:string;selfScore:string|null}[]};
export interface PersonalDetail extends PersonalItem,PersonalPayload {
  form:PinnedForm; draftTotal:string|null; studentName:string|null; studentCode:string|null;
  className:string|null; serverTime:string;
}

const endpoint='/api/ctsv/drl/ca-nhan/phieu';
const isId=(x:unknown)=>typeof x==='string' && /^[1-9]\d{0,18}$/.test(x) && BigInt(x)<=9223372036854775807n;
const label=(x:unknown)=>x===null || typeof x==='string';
const decimal=(x:unknown)=>typeof x==='string' && /^\d+(?:\.\d{1,2})?$/.test(x);
const score=(x:unknown)=>x===null || typeof x==='string' && /^\d+\.\d$/.test(x);
const time=(x:unknown)=>typeof x==='string' && Number.isFinite(Date.parse(x));
const nullableTime=(x:unknown)=>x===null || time(x);

function validItem(row:PersonalItem){
  return isId(row?.ballotId) && isId(row.roundId) && isId(row.semesterId)
    && typeof row.roundCode==='string' && typeof row.roundName==='string' && label(row.semesterName)
    && (row.semesterCode===undefined || label(row.semesterCode))
    && typeof row.extendedDeadline==='boolean' && typeof row.selfConfirmed==='boolean'
    && ['OPEN','PUBLISHED'].includes(row.roundStatus) && row.published===(row.roundStatus==='PUBLISHED')
    && time(row.selfStartAt) && time(row.effectiveSelfDeadline)
    && nullableTime(row.selfConfirmedAt) && nullableTime(row.classLockedAt)
    && ['HIDDEN','NOT_SAVED','SAVED','CONFIRMED'].includes(row.draftState)
    && [row.selfTotal,row.classTotal,row.lockedClassTotal,row.officeTotal,row.finalScore].every(score)
    && (row.lockedClassScoreSource===null || ['LT_CHAM','KHONG_TU_DANH_GIA'].includes(row.lockedClassScoreSource))
    && label(row.classRating) && label(row.finalRating) && label(row.adjustmentReason) && nullableTime(row.adjustedAt)
    && Array.isArray(row.allowedActions) && row.allowedActions.every(action=>action==='update'||action==='submit')
    && (!row.allowedActions.length || (!row.published && !row.selfConfirmed && !row.classLockedAt && row.draftState!=='HIDDEN'));
}

export async function listPersonal(client:Pick<Client,'get'>,lifecycle:Lifecycle,page=0,size=20):Promise<PersonalPage>{
  if(!['ACTIVE','HISTORY'].includes(lifecycle) || !Number.isInteger(page) || page<0 || page>2147483647
    || !Number.isInteger(size) || size<1 || size>100) throw new Error('Trang phiếu không hợp lệ.');
  const data=await client.get<PersonalPage>(endpoint+'?roundLifecycle='+lifecycle+'&page='+page+'&size='+size);
  const paging=data?.page;
  const status=lifecycle==='ACTIVE'?'OPEN':'PUBLISHED';
  if(data?.meta?.moduleCode!=='DRL' || data.meta.scope!=='CA_NHAN' || !Array.isArray(data.allowedActions)
    || data.allowedActions.length || paging?.number!==page || paging.size!==size
    || !Number.isSafeInteger(paging.totalElements) || paging.totalElements<0
    || paging.totalPages!==Math.ceil(paging.totalElements/size) || !Array.isArray(data.items)
    || data.items.length!==Math.max(0,Math.min(size,paging.totalElements-page*size))
    || data.items.some(row=>!validItem(row)||row.roundStatus!==status)
    || new Set(data.items.map(row=>row.ballotId)).size!==data.items.length){
    throw new Error('Dữ liệu danh sách phiếu chưa đầy đủ. Hãy thử lại.');
  }
  return data;
}

function scoringIds(form:PinnedForm){
  const invalid=new Error('Mẫu đánh giá không hợp lệ. Hãy thử đọc lại phiếu.');
  if(!isId(form?.formVersionId) || typeof form.title!=='string' || typeof form.formCode!=='string'
    || !Number.isInteger(form.formVersion) || !decimal(form.maxScore) || !label(form.generalInstructions)
    || !Array.isArray(form.groups) || !Array.isArray(form.ratingThresholds)
    || form.ratingThresholds.some(r=>!decimal(r?.minScore)||typeof r.label!=='string')) throw invalid;
  const groups=new Set<string>();
  const all=new Set<string>();
  const scoring=new Set<string>();
  for(const group of form.groups){
    if(!isId(group?.groupId) || groups.has(group.groupId) || !decimal(group.maxScore)
      || typeof group.name!=='string' || !Number.isInteger(group.displayOrder) || !Array.isArray(group.criteria)) throw invalid;
    groups.add(group.groupId);
    const parents=new Set(group.criteria.filter(row=>row?.kind==='SCORING').map(row=>row.criterionId));
    for(const row of group.criteria){
      if(!isId(row?.criterionId) || all.has(row.criterionId) || typeof row.content!=='string'
        || typeof row.criterionCode!=='string' || !Number.isInteger(row.displayOrder) || !label(row.outlineLabel)) throw invalid;
      all.add(row.criterionId);
      if(row.kind==='SCORING'){
        if(!decimal(row.maxScore) || row.parentCriterionId!==null) throw invalid;
        scoring.add(row.criterionId);
      }else if(row.kind!=='GUIDANCE'||row.maxScore!==null||!parents.has(row.parentCriterionId??'')) throw invalid;
    }
  }
  if(!scoring.size) throw invalid;
  return scoring;
}

function ballotPath(id:string){
  if(!isId(id))throw new Error('Mã phiếu không hợp lệ.');
  return endpoint+'/'+id;
}

export async function getPersonal(client:Pick<Client,'get'>,id:string):Promise<PersonalDetail>{
  const data=await client.get<PersonalDetail>(ballotPath(id));
  if(!validItem(data) || data.ballotId!==id || !time(data.serverTime) || !score(data.draftTotal)
    || !label(data.studentName) || !label(data.studentCode) || !label(data.className) || !Array.isArray(data.scores)){
    throw new Error('Dữ liệu phiếu chưa đầy đủ. Hãy thử đọc lại.');
  }
  const expected=scoringIds(data.form);
  const hidden=data.draftState==='HIDDEN';
  if((hidden && data.draftTotal!==null) || data.scores.length!==expected.size
    || data.scores.some(row=>!expected.delete(row?.criterionId)||!score(row.selfScore)||(hidden&&row.selfScore!==null))){
    throw new Error('Dữ liệu điểm không khớp với mẫu đã ghim.');
  }
  return data;
}

export async function writePersonal(client:Pick<Client,'write'>,id:string,confirm:boolean,body:PersonalPayload):Promise<void>{
  const path=ballotPath(id)+(confirm?'/xac-nhan':'/nhap');
  if(!Array.isArray(body?.scores)||!body.scores.length)throw new Error('Thiếu danh sách điểm.');
  const seen=new Set<string>();
  const scores=body.scores.map(row=>{
    if(!isId(row?.criterionId)||seen.has(row.criterionId)||(row.selfScore!==null&&!decimal(row.selfScore))){
      throw new Error('Hãy kiểm tra lại tiêu chí và điểm đã nhập.');
    }
    seen.add(row.criterionId);
    return {criterionId:row.criterionId,selfScore:row.selfScore};
  });
  const response=await client.write(path,confirm?'POST':'PUT',{scores});
  if(response.status!==204)throw new Error('Chưa xác minh được kết quả ghi. Hãy đọc lại phiếu.');
}

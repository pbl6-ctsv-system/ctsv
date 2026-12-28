import type {PersonalDetail} from './personal';

export function reconcile(old:PersonalDetail|undefined,next:PersonalDetail,dirty:boolean){
  if(!old||!dirty||next.draftState==='HIDDEN'||next.selfConfirmed||next.published)return 'replace';
  const previous=new Map(old.scores.map(row=>[row.criterionId,row.selfScore]));
  return old.draftState!==next.draftState||previous.size!==next.scores.length||
    next.scores.some(row=>previous.get(row.criterionId)!==row.selfScore)?'review':'keep';
}

export function semester(code?:string|null) {
  const m=/^(\d{2})([12])0$/.exec(code??'');
  if(!m)return {year:'Học kỳ khác',half:''};
  const year=2000+Number(m[1]);
  return {year:year+'–'+(year+1),half:m[2]==='1'?'I':'II'};
}

export function canEdit(item:PersonalDetail,now:number,action:'update'|'submit',active:boolean){
  return active && item.roundStatus==='OPEN' && !item.classLockedAt && !item.selfConfirmed
    && item.draftState!=='HIDDEN' && item.allowedActions.includes(action)
    && now>=Date.parse(item.selfStartAt) && now<Date.parse(item.effectiveSelfDeadline);
}

type Outcome<T>={kind:'saved'|'uncertain'|'conflict'|'invalid'|'denied';detail?:T;error?:unknown};
export async function saveAndCheck<T>(write:()=>Promise<void>,read:()=>Promise<T>):Promise<Outcome<T>> {
  let kind:Outcome<T>['kind']='saved';
  try{await write()}catch(error){
    const status=(error as {status?:number})?.status;
    if(status===400||status===422)return {kind:'invalid',error};
    if(status===401||status===404)return {kind:'denied'};
    kind=status===403||status===409?'conflict':'uncertain';
  }
  try{return {kind,detail:await read()}}catch(error){
    if([401,403,404].includes((error as {status:number})?.status))return {kind:'denied'};
    return {kind};
  }
}

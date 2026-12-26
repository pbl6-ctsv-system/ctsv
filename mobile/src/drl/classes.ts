import type {Session} from '../auth/session';
import type {Lifecycle} from './personal';

type Client=Pick<Session,'get'>;
export type ClassStatus='ALL'|'WAITING_SELF'|'WAITING_CLASS'|'CLASS_SAVED'|'BLOCKING';
type SigningState='SIGNED'|'PREPARED'|'IN_PROGRESS'|'PENDING_SAVE'|'PENDING_RECONCILIATION'|null;
export type ClassItem={
  classRoundId:string; roundId:string; readRoles:('lop_truong'|'gvcn')[];
  classCode:string|null; className:string|null; roundName:string; roundCode:string;
  semesterName:string|null; semesterCode:string|null; roundStatus:'OPEN'|'PUBLISHED';
  selfStartAt:string; commonSelfDeadline:string; classStartAt:string; classDeadline:string;
  classLockedAt:string|null; publishedAt:string|null; serverTime:string;
  studentCount:number; selfConfirmedCount:number; scoreVisible:boolean;
  classScoredCount:number|null; expiredUnconfirmedCount:number|null; completedCount:number|null; blockerCount:number|null;
  handover:{dossierCreatedAt:string|null; submittedAt:string|null; facultySignedAt:string|null;
    advisorMinutes:SigningState; advisorSummary:SigningState; leaderMinutes:SigningState; leaderSummary:SigningState}|null;
};
export type ClassBallot={
  ballotId:string; classRoundId:string; studentName:string|null; studentCode:string|null;
  selfConfirmed:boolean; selfConfirmedAt:string|null; effectiveSelfDeadline:string; extendedDeadline:boolean;
  classScored:boolean|null; classScoredAt:string|null; blockingReasons:string[];
};
type Page={number:number;size:number;totalElements:number;totalPages:number};
type Collection<T>={items:T[];page:Page;meta:{moduleCode:string;scope:string};allowedActions:string[]};
const root='/api/ctsv/drl/lop/lop-dot';
const size=20;
const count=(value:number)=>Number.isSafeInteger(value)&&value>=0;
const id=(value:string)=>typeof value==='string'&&/^[1-9]\d{0,18}$/.test(value)&&BigInt(value)<=9223372036854775807n;
function check(condition:unknown):asserts condition{
  if(!condition)throw new Error('Thông tin lớp không hợp lệ. Hãy tải lại.');
}
function collection<T>(data:Collection<T>,number:number){
  const page=data?.page;
  check(data?.meta?.moduleCode==='DRL'&&data.meta.scope==='LOP'&&page?.number===number&&page.size===size
    &&count(page.totalElements)&&page.totalPages===Math.ceil(page.totalElements/size)
    &&Array.isArray(data.allowedActions)&&data.allowedActions.length===0&&Array.isArray(data.items)
    &&data.items.length===Math.max(0,Math.min(size,page.totalElements-number*size)));
}
const label=(value:unknown)=>value===null||typeof value==='string';
const time=(value:unknown)=>typeof value==='string'&&Number.isFinite(Date.parse(value));
const maybeTime=(value:unknown)=>value===null||time(value);

function classroom(item:ClassItem):ClassItem{
  check(id(item?.classRoundId)&&id(item.roundId)&&Array.isArray(item.readRoles)&&item.readRoles.length>0
    &&item.readRoles.every(role=>role==='lop_truong'||role==='gvcn')
    &&new Set(item.readRoles).size===item.readRoles.length);
  const {classRoundId,roundId,readRoles,classCode,className,roundName,roundCode,semesterName,semesterCode,roundStatus,
    selfStartAt,commonSelfDeadline,classStartAt,classDeadline,classLockedAt,publishedAt,serverTime,
    studentCount,selfConfirmedCount,scoreVisible,classScoredCount,expiredUnconfirmedCount,completedCount,blockerCount}=item;
  check([classCode,className,semesterName,semesterCode].every(label)&&typeof roundName==='string'&&typeof roundCode==='string'
    &&(roundStatus==='OPEN'||roundStatus==='PUBLISHED')&&[selfStartAt,commonSelfDeadline,classStartAt,classDeadline,serverTime].every(time)
    &&maybeTime(classLockedAt)&&maybeTime(publishedAt)&&count(studentCount)&&count(selfConfirmedCount)
    &&selfConfirmedCount<=studentCount&&typeof scoreVisible==='boolean');
  check([classScoredCount,expiredUnconfirmedCount,completedCount,blockerCount].every(n=>
    scoreVisible?n!==null&&count(n)&&n<=studentCount:n===null));
  let handover:ClassItem['handover']=null;
  if(item.handover!==null){
    check(scoreVisible&&item.handover);
    const {dossierCreatedAt,submittedAt,facultySignedAt,advisorMinutes,advisorSummary,leaderMinutes,leaderSummary}=item.handover;
    check([dossierCreatedAt,submittedAt,facultySignedAt].every(maybeTime)&&(!submittedAt||dossierCreatedAt)
      &&(!facultySignedAt||submittedAt)&&[advisorMinutes,advisorSummary,leaderMinutes,leaderSummary].every(state=>
        state===null||['SIGNED','PREPARED','IN_PROGRESS','PENDING_SAVE','PENDING_RECONCILIATION'].includes(state)));
    handover={dossierCreatedAt,submittedAt,facultySignedAt,advisorMinutes,advisorSummary,leaderMinutes,leaderSummary};
  }
  return {classRoundId,roundId,readRoles:[...readRoles],classCode,className,roundName,roundCode,semesterName,semesterCode,roundStatus,
    selfStartAt,commonSelfDeadline,classStartAt,classDeadline,classLockedAt,publishedAt,serverTime,
    studentCount,selfConfirmedCount,scoreVisible,classScoredCount,expiredUnconfirmedCount,completedCount,blockerCount,handover};
}

export async function getClass(client:Client,classRoundId:string):Promise<ClassItem>{
  check(id(classRoundId));
  const item=classroom(await client.get<ClassItem>(root+'/'+classRoundId));
  check(item.classRoundId===classRoundId);
  if(!item.readRoles.includes('lop_truong'))throw Object.assign(new Error('CLASS_ACCESS_LOST'),{status:403});
  return item;
}

export async function currentRoster(client:Client,item:ClassItem,status:ClassStatus,keyword:string,number:number){
  const fresh=await getClass(client,item.classRoundId);
  if(fresh.scoreVisible!==item.scoreVisible||fresh.roundStatus!==item.roundStatus){
    throw Object.assign(new Error('CLASS_STATE_CHANGED'),{status:403});
  }
  return roster(client,fresh,status,keyword,number);
}

export async function listClasses(client:Client,life:Lifecycle):Promise<ClassItem[]>{
  check(life==='ACTIVE'||life==='HISTORY');
  const rows:ClassItem[]=[];
  const seen=new Set<string>();
  let total:number|undefined;
  let number=0;
  do{
    const data=await client.get<Collection<ClassItem>>(root+'?roundLifecycle='+life+'&page='+number+'&size='+size);
    collection(data,number);
    check(total===undefined||total===data.page.totalElements);
    total=data.page.totalElements;
    for(const raw of data.items){
      const item=classroom(raw);
      check(!seen.has(item.classRoundId)&&item.roundStatus===(life==='ACTIVE'?'OPEN':'PUBLISHED'));
      seen.add(item.classRoundId);
      if(item.readRoles.includes('lop_truong'))rows.push(item);
    }
    number++;
  }while(number*size<total);
  return rows;
}

export async function roster(client:Client,item:ClassItem,status:ClassStatus,keyword:string,number:number){
  const {classRoundId,scoreVisible,readRoles}=classroom(item);
  check(readRoles.includes('lop_truong')&&count(number)&&number<=2147483647
    &&typeof keyword==='string'&&keyword.trim().length<=200);
  check(status==='ALL'||status==='WAITING_SELF'||(scoreVisible&&['WAITING_CLASS','CLASS_SAVED','BLOCKING'].includes(status)));
  const query='?page='+number+'&size='+size+'&status='+status+(keyword.trim()?'&keyword='+encodeURIComponent(keyword.trim()):'');
  const data=await client.get<Collection<ClassBallot>>(root+'/'+classRoundId+'/phieu'+query);
  collection(data,number);
  const seen=new Set<string>();
  const items=data.items.map(row=>{
    check(id(row?.ballotId)&&!seen.has(row.ballotId)&&row.classRoundId===classRoundId);
    seen.add(row.ballotId);
    const {ballotId,studentName,studentCode,selfConfirmed,selfConfirmedAt,effectiveSelfDeadline,extendedDeadline,
      classScored,classScoredAt,blockingReasons}=row;
    check(label(studentName)&&label(studentCode)&&typeof selfConfirmed==='boolean'&&maybeTime(selfConfirmedAt)
      &&time(effectiveSelfDeadline)&&typeof extendedDeadline==='boolean'&&Array.isArray(blockingReasons)
      &&blockingReasons.every(reason=>['SELF_DEADLINE_ACTIVE','CLASS_SCORE_MISSING','CLASS_SCORE_INVALID'].includes(reason)));
    check(scoreVisible?typeof classScored==='boolean'&&maybeTime(classScoredAt):
      classScored===null&&classScoredAt===null&&blockingReasons.length===0);
    // Keep the class view limited to progress even if future DTOs include new score fields.
    return {ballotId,classRoundId,studentName,studentCode,selfConfirmed,selfConfirmedAt,effectiveSelfDeadline,
      extendedDeadline,classScored,classScoredAt,blockingReasons};
  });
  const {totalElements,totalPages}=data.page;
  return {items,page:{number,size,totalElements,totalPages}};
}

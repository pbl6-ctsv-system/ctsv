import type { BallotDeadline, DrlFieldError, Round, Schedule } from '../../features/drl/types.ts';
import type { BallotRecord, DrlState, RoundRecord } from './State.ts';
export const SCHEDULE_FIELDS:(keyof Schedule)[]=['selfStartsAt','commonSelfDeadline','classStartsAt','classDeadline'];
export function utcTime(value:unknown):number|null {
  if(typeof value!=='string'||!/^\d{4}-\d\d-\d\dT\d\d:\d\d:\d\d(?:\.\d{1,3})?Z$/.test(value))return null;
  const n=Date.parse(value);return Number.isFinite(n)&&new Date(n).toISOString().slice(0,19)===value.slice(0,19)?n:null;
}
export const activeExtension=(ballot:BallotRecord,now:number)=>!ballot.selfConfirmed&&!ballot.classLockedAt&&ballot.extendedSelfDeadline!==null&&Date.parse(ballot.extendedSelfDeadline)>now;
export function roundDto(round:RoundRecord,state:DrlState,canManage:boolean,now:number):Round {
  const form=state.forms.find(f=>f.formVersionId===round.formVersionId)!,published=round.status==='PUBLISHED';
  const active=state.ballots.filter(b=>b.roundId===round.roundId&&activeExtension(b,now)).map(b=>b.extendedSelfDeadline!).sort();
  return {roundId:round.roundId,roundCode:round.roundCode,title:round.title,status:round.status,semesterId:round.semesterId,semesterLabel:state.semesters.find(s=>s.semesterId===round.semesterId)!.label,formVersionId:round.formVersionId,formCode:form.formCode,formVersion:form.formVersion,schedule:{...round.schedule,allowedActions:canManage&&!published?['update']:[]},editableScheduleFields:!canManage||published?[]:now>=Date.parse(round.schedule.classStartsAt)?['classDeadline']:[...SCHEDULE_FIELDS],activePersonalDeadlineCount:active.length,latestActivePersonalDeadline:active.at(-1)??null,revision:round.version,allowedActions:canManage&&!published?['update']:[]};
}
export function ballotDto(ballot:BallotRecord,round:RoundRecord,canManage:boolean,now:number):BallotDeadline {
  const {commonSelfDeadline,classDeadline}=round.schedule,eligible=canManage&&round.status!=='PUBLISHED'&&!ballot.selfConfirmed&&!ballot.classLockedAt,canSet=Math.max(now,Date.parse(commonSelfDeadline))<Date.parse(classDeadline);
  const allowedActions=eligible?ballot.extendedSelfDeadline===null?(canSet?['grantDeadline']:[]):[...(canSet?['updateDeadline']:[]),'revokeDeadline']:[];
  return {ballotId:ballot.ballotId,roundId:ballot.roundId,studentId:ballot.studentId,studentCode:ballot.studentCode,studentName:ballot.studentName,classRoundId:ballot.classRoundId,classLabel:ballot.classLabel,commonSelfDeadline,classDeadline,extendedSelfDeadline:ballot.extendedSelfDeadline,effectiveSelfDeadline:ballot.extendedSelfDeadline&&Date.parse(ballot.extendedSelfDeadline)>Date.parse(commonSelfDeadline)?ballot.extendedSelfDeadline:commonSelfDeadline,selfConfirmed:ballot.selfConfirmed,selfConfirmedAt:ballot.selfConfirmedAt,classLockedAt:ballot.classLockedAt,allowedActions};
}
export interface ScheduleFailure {status:number;code:string;detail:string;errors:DrlFieldError[]}
export function validateSchedule(value:unknown,old:RoundRecord|null,ballots:BallotRecord[],now:number):ScheduleFailure|null {
  const schedule=value as Schedule,errors:DrlFieldError[]=[];
  for(const field of SCHEDULE_FIELDS)if(utcTime(schedule?.[field])===null)errors.push({field:'schedule.'+field,message:'Nhập thời điểm UTC hợp lệ.',code:'VALIDATION_ERROR',scope:'FIELD'});
  if(errors.length)return {status:400,code:'VALIDATION_ERROR',detail:'Khung lịch có thời điểm không hợp lệ.',errors};
  const [start,selfEnd,classStart,classEnd]=SCHEDULE_FIELDS.map(f=>Date.parse(schedule[f]));
  if(!(start<selfEnd&&selfEnd<=classStart&&classStart<classEnd))return {status:400,code:'DRL_SCHEDULE_INVALID',detail:'Lịch phải thỏa Bắt đầu SV < Hết hạn SV ≤ Bắt đầu LT < Hết hạn LT.',errors:[{field:'schedule.classStartsAt',message:'Kiểm tra thứ tự bốn mốc lịch.',code:'DRL_SCHEDULE_INVALID',scope:'FIELD'}]};
  if(old){
    const conflict=(field:string,message:string):ScheduleFailure=>({status:409,code:'DRL_PERSONAL_DEADLINE_CONFLICT',detail:message,errors:[{field:'schedule.'+field,message,code:'DRL_PERSONAL_DEADLINE_CONFLICT',scope:'FIELD'}]});
    if(now>=Date.parse(old.schedule.classStartsAt))for(const field of ['selfStartsAt','commonSelfDeadline','classStartsAt'] as const)if(Date.parse(schedule[field])!==Date.parse(old.schedule[field]))return conflict(field,'Khung LT đã bắt đầu; mốc này đã khóa. Dùng hạn riêng cho phiếu chưa xác nhận.');
    const active=ballots.filter(b=>b.roundId===old.roundId&&activeExtension(b,now));
    if(active.some(b=>classEnd<Date.parse(b.extendedSelfDeadline!)))return conflict('classDeadline','Hết hạn LT không được cắt vào hạn riêng đang hiệu lực.');
    if(active.some(b=>selfEnd>=Date.parse(b.extendedSelfDeadline!)))return conflict('commonSelfDeadline','Đổi hạn chung không được làm mất hiệu lực hạn cá nhân đang được cấp.');
    if(now>=Date.parse(old.schedule.classStartsAt)&&classEnd<Date.parse(old.schedule.classDeadline))return conflict('classDeadline','Sau khi bắt đầu khung LT chỉ được gia hạn kết thúc khung LT.');
  }
  return null;
}
export const normalizeSchedule=(value:Schedule):Schedule=>Object.fromEntries(SCHEDULE_FIELDS.map(key=>[key,new Date(value[key]).toISOString()])) as unknown as Schedule;

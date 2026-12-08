import { createSource } from './FoundationSource.ts';
import type { FoundationSource, ClassScope, FacultyScope } from './FoundationSource.ts';
import reference from './rl2120-v1.json' with { type:'json' };
import { sealForm, validateForm } from './forms.ts';
import type { BallotDeadlineDetail, FormDraft, FormVersion, RoundStatus, Schedule, Semester } from '../../features/drl/types.ts';
export interface RoundRecord { roundId:string;roundCode:string;title:string;status:RoundStatus;semesterId:string;formVersionId:string;schedule:Schedule;version:number }
export interface BallotRecord { ballotId:string;roundId:string;studentId:string;studentCode:string;studentName:string;classRoundId:string;classLabel:string;extendedSelfDeadline:string|null;selfConfirmed:boolean;selfConfirmedAt:string|null;classLockedAt:string|null;version:number;deadlineHistory:BallotDeadlineDetail['deadlineHistory'] }
export interface AuditRecord { auditId:string;actorUserId:string;action:string;targetId:string;createdAt:string;reason:string;before:unknown;after:unknown }
export interface DrlState { source:FoundationSource;classes:ClassScope[];faculties:FacultyScope[];forms:FormVersion[];rounds:RoundRecord[];ballots:BallotRecord[];semesters:Semester[];audits:AuditRecord[];nextId:number }
export function createDrlState(now:number):DrlState {
  const draft=reference.form as FormDraft,errors=validateForm(draft);if(errors.length)throw new Error('Invalid RL2120 reference: '+JSON.stringify(errors));
  let nextId=10000;
  const form=sealForm(draft,null,[],()=>String(nextId++),new Date(now).toISOString(),true);
  const date=(days:number)=>new Date(Math.floor(now/60000)*60000+days*86400000).toISOString();
  const semesters:Semester[]=[{semesterId:'1930',label:'Học kỳ II · 2025–2026',allowedActions:[]},{semesterId:'1931',label:'Học kỳ I · 2026–2027',allowedActions:[]},{semesterId:'1932',label:'Học kỳ II · 2026–2027',allowedActions:[]},{semesterId:'1933',label:'Học kỳ I · 2027–2028',allowedActions:[]}];
  const rounds:RoundRecord[]=[
    {roundId:'10',roundCode:'2520RL01',title:'ĐRL học kỳ II năm học 2025–2026',status:'PUBLISHED',semesterId:'1930',formVersionId:'2',schedule:{selfStartsAt:date(-150),commonSelfDeadline:date(-145),classStartsAt:date(-144),classDeadline:date(-138)},version:1},
    {roundId:'11',roundCode:'2610RL01',title:'ĐRL học kỳ I năm học 2026–2027',status:'OPEN',semesterId:'1931',formVersionId:'2',schedule:{selfStartsAt:date(-14),commonSelfDeadline:date(-3),classStartsAt:date(-2),classDeadline:date(7)},version:1},
    {roundId:'12',roundCode:'2620RL01',title:'ĐRL học kỳ II năm học 2026–2027',status:'CREATED',semesterId:'1932',formVersionId:'2',schedule:{selfStartsAt:date(45),commonSelfDeadline:date(52),classStartsAt:date(52),classDeadline:date(59)},version:1},
  ];
  const ballots:BallotRecord[]=Array.from({length:18},(_,index)=>{const i=index+1,confirmed=[3,5].includes(i),locked=i===4;return {ballotId:String(1000+i),roundId:'11',studentId:String(3000+i),studentCode:'102260'+String(i).padStart(3,'0'),studentName:`Sinh viên mẫu ${String(i).padStart(2,'0')}`,classRoundId:locked?'202':'201',classLabel:locked?'22T2 (mẫu)':'22T1 (mẫu)',extendedSelfDeadline:[2,6].includes(i)?date(i===2?2:3):i===5?date(-1):null,selfConfirmed:confirmed,selfConfirmedAt:confirmed?date(-4):null,classLockedAt:locked?date(-1):null,version:1,deadlineHistory:[]};});
  const source=createSource();
  const faculties:FacultyScope[]=[{facultyRoundId:'301',roundId:'11',unitId:'10',representativeId:'203',version:1,signing:[{role:'REPRESENTATIVE',personId:'203',status:'SIGNED'}],history:[]},{facultyRoundId:'300',roundId:'10',unitId:'10',representativeId:'205',version:1,signing:[],history:[]}];
  const classes:ClassScope[]=[{classRoundId:'201',roundId:'11',facultyRoundId:'301',classId:'101',leaderId:'1002',advisorId:'203',version:1,signing:[{role:'LEADER',personId:'1002',status:'SIGNED'}],history:[]},{classRoundId:'202',roundId:'11',facultyRoundId:'301',classId:'102',leaderId:'3992',advisorId:'205',version:1,signing:[{role:'ADVISOR',personId:'205',status:'PENDING_SAVE'}],history:[]}];
  return {source,classes,faculties,forms:[form],rounds,ballots,semesters,audits:[],nextId};
}


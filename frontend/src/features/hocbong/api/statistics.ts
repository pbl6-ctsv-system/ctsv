import type {AuthClient} from '../../../shared/types/api';
import type {StatsCatalogue,StatsCounts,StatsFunds,StatsGroup,StatsRound,StatsSemester,StatsReport,StatsFilters,StatsRanking} from '../types/statistics';
import {id,record,integer,invalid,requestSignal} from './validation.mjs';
import {statsDecimal,statsUnits} from './statistics-math.mjs';
import type {TableOrder} from '../components/table-order.mjs';
export const STATS_MEDIA='application/vnd.ctsv.hocbong.statistics-1+json';
const BASE='/api/ctsv/hoc-bong/kkht/thong-ke',headers={Accept:STATS_MEDIA};
const XLSX_MEDIA='application/vnd.openxmlformats-officedocument.spreadsheetml.sheet';
const year=(s:unknown):s is string=>typeof s==='string'&&/^20[0-9]{2}-[0-9]{4}$/.test(s)&&Number(s.slice(5))===Number(s.slice(0,4))+1;
const text=(v:unknown)=>typeof v==='string'&&v.length<=2000;
const optional=(v:unknown)=>v===null||text(v);
const unique=(values:string[])=>new Set(values).size===values.length;
function semester(value:unknown):value is StatsSemester{const v=record(value);return !!v&&id(v.id)&&text(v.code)&&optional(v.name)&&year(v.academicYear)&&integer(v.order,1,2);}
function group(value:unknown):value is StatsGroup{
 const v=record(value);if(!v||!id(v.id)||!optional(v.name)||!id(v.cohortId)||!optional(v.cohortCode)||!(v.facultyId===null||id(v.facultyId))||!optional(v.facultyName)||!Array.isArray(v.programmes)||v.programmes.length>2000)return false;
 return v.programmes.every(p=>{const n=record(p);return !!n&&id(n.id)&&optional(n.code)&&optional(n.name);})&&unique(v.programmes.map(p=>p.id));
}
function round(value:unknown):value is StatsRound{const v=record(value);return !!v&&id(v.id)&&semester(v.semester)&&integer(v.number,1,2147483647)&&text(v.name)&&['assessed','confirmed','published'].every(k=>typeof v[k]==='boolean')&&(!v.published||!!v.confirmed)&&(!v.confirmed||!!v.assessed)&&Array.isArray(v.groups)&&v.groups.length>0&&v.groups.every(group)&&unique(v.groups.map(g=>g.id));}
const countKeys=['studentCount','assessmentCount','eligibleCount','failedCount','notAssessedCount','recipientCount','awardCount','notGrantedCount','levelA','levelB','levelC'] as const;
function counts(value:unknown):value is StatsCounts{
 const v=record(value);if(!v||!countKeys.every(k=>integer(v[k],0,Number.MAX_SAFE_INTEGER))||typeof v.finalAmount!=='string'||!/^(?:0|[1-9][0-9]{0,79})$/.test(v.finalAmount))return false;
 const n=v as unknown as StatsCounts;return n.assessmentCount===n.eligibleCount+n.failedCount+n.notAssessedCount&&n.awardCount===n.levelA+n.levelB+n.levelC&&n.eligibleCount===n.awardCount+n.notGrantedCount&&n.recipientCount<=n.awardCount&&n.recipientCount<=n.studentCount&&n.studentCount<=n.assessmentCount;
}
const fundKeys=['openingBalance','tuitionPaid','generatedFund','budget','grantedAmount','remaining'] as const;
function funds(value:unknown):value is StatsFunds{
 const v=record(value);if(!v||!fundKeys.every(k=>statsDecimal(v[k])))return false;
 return statsUnits(v.openingBalance)+statsUnits(v.generatedFund)===statsUnits(v.budget)&&statsUnits(v.budget)-statsUnits(v.grantedAmount)===statsUnits(v.remaining);
}
function query(filters:StatsFilters){
 if(!year(filters.academicYear))throw invalid();const params=new URLSearchParams({academicYear:filters.academicYear});
 for(const key of ['semesterId','roundId','cohortId','facultyId','groupId','programmeId'] as const){const v=filters[key];if(v!==null){if(!id(v))throw invalid();params.set(key,v);}}
 return params;
}
export async function downloadStatsExcel(client:AuthClient,filters:StatsFilters,order:TableOrder,signal?:AbortSignal){
 const params=query(filters);
 if(order){if(!['recipients','awards','amount','openingBalance','tuitionPaid','generatedFund','budget','grantedAmount','remaining'].includes(order.key)||!['asc','desc'].includes(order.direction))throw invalid();params.set('sort',order.key);params.set('direction',order.direction);}
 const r=await client.request(BASE+'/chi-tiet.xlsx?'+params,{headers:{Accept:XLSX_MEDIA},signal:requestSignal(signal)});
 const disposition=r.headers.get('Content-Disposition'),encoded=disposition?.match(/(?:^|;)\s*filename\*=UTF-8''([^;]+)/i)?.[1];
 if(r.status!==200||r.headers.get('Content-Type')?.split(';')[0]!==XLSX_MEDIA||!disposition?.startsWith('attachment;')||!encoded)throw invalid();
 let filename:string;try{filename=decodeURIComponent(encoded);}catch{throw invalid();}
 if(filename!==`ThongKe_KKHT_${filters.academicYear}.xlsx`)throw invalid();
 const blob=await r.blob();if(!blob.size)throw invalid();return{blob,filename};
}
export async function readStatsCatalogue(client:AuthClient,academicYear?:string,signal?:AbortSignal):Promise<StatsCatalogue>{
 if(academicYear!==undefined&&!year(academicYear))throw invalid();const q=academicYear?'?'+new URLSearchParams({academicYear}):'';
 const r=await client.request(BASE+'/danh-muc'+q,{headers,signal:requestSignal(signal)}),v=record(await r.json());
 if(!v||!Array.isArray(v.academicYears)||!v.academicYears.every(year)||!unique(v.academicYears)||!(v.academicYear===null||year(v.academicYear))||academicYear&&v.academicYear!==academicYear||!Array.isArray(v.rounds)||v.rounds.length>1000||!v.rounds.every(round)||!unique(v.rounds.map(n=>n.id))||v.rounds.some(n=>n.semester.academicYear!==v.academicYear))throw invalid();
 return v as StatsCatalogue;
}
export async function readStats(client:AuthClient,filters:StatsFilters,signal?:AbortSignal):Promise<StatsReport>{
 const params=query(filters),r=await client.request(BASE+'?'+params,{headers,signal:requestSignal(signal)}),v=record(await r.json());
 return parseReport(v,filters);
}
function parseReport(input:unknown,filters:StatsFilters):StatsReport{
 const v=record(input),echo=record(v?.filters),p=record(v?.progress);
 if(!v||!echo||Object.keys(filters).some(k=>echo[k]!==filters[k as keyof StatsFilters])||v.fundScope!=='WHOLE_GROUP'||!p||!['roundCount','assessedRoundCount','confirmedRoundCount','publishedRoundCount','groupCount','programmeCount'].every(k=>integer(p[k],0,Number.MAX_SAFE_INTEGER))||!counts(v.totals)||!(v.funds===null||funds(v.funds))||!Array.isArray(v.semesters)||!Array.isArray(v.rounds)||!Array.isArray(v.groups))throw invalid();
 if(!v.semesters.every(x=>{const n=record(x);return !!n&&semester(n.semester)&&counts(n.counts)&&funds(n.funds);})||!unique(v.semesters.map(s=>s.semester.id))
  ||!v.rounds.every(x=>{const n=record(x);return !!n&&round(n.round)&&(n.round.confirmed?counts(n.counts)&&funds(n.funds):n.counts===null&&n.funds===null);})||!unique(v.rounds.map(x=>x.round.id))
  ||!v.groups.every(x=>{const n=record(x);return !!n&&semester(n.semester)&&id(n.roundId)&&group(n.group)&&counts(n.counts)&&funds(n.funds);})||!unique(v.groups.map(x=>x.semester.id+':'+x.group.id)))throw invalid();
 const report=v as StatsReport;
 if(report.progress.roundCount!==report.rounds.length||report.progress.confirmedRoundCount!==report.rounds.filter(x=>x.round.confirmed).length||report.progress.publishedRoundCount!==report.rounds.filter(x=>x.round.published).length
  ||(report.semesters.length===1&&new Set(report.rounds.map(r=>r.round.semester.id)).size===1?report.funds===null:report.funds!==null)||report.semesters.some(s=>s.semester.academicYear!==filters.academicYear||filters.semesterId!==null&&s.semester.id!==filters.semesterId)
  ||report.rounds.some(x=>x.round.semester.academicYear!==filters.academicYear||filters.semesterId!==null&&x.round.semester.id!==filters.semesterId||filters.roundId!==null&&x.round.id!==filters.roundId)
  ||report.groups.some(g=>!report.rounds.some(r=>r.round.id===g.roundId&&r.round.confirmed&&r.round.semester.id===g.semester.id)||filters.groupId!==null&&filters.groupId!==g.group.id||filters.cohortId!==null&&filters.cohortId!==g.group.cohortId||filters.facultyId!==null&&filters.facultyId!==g.group.facultyId||filters.programmeId!==null&&!g.group.programmes.some(p=>p.id===filters.programmeId)))throw invalid();
 for(const key of ['assessmentCount','eligibleCount','failedCount','notAssessedCount','awardCount','notGrantedCount','levelA','levelB','levelC'] as const){if(report.semesters.reduce((sum,s)=>sum+s.counts[key],0)!==report.totals[key])throw invalid();}
 if(report.semesters.reduce((sum,s)=>sum+BigInt(s.counts.finalAmount),0n)!==BigInt(report.totals.finalAmount))throw invalid();
 return report;
}

export async function readStatsPage(client:AuthClient,filters:StatsFilters,page:number,order:TableOrder,previous:StatsReport|null,signal?:AbortSignal):Promise<StatsReport>{
 const params=query(filters);
 if(!integer(page,0,50000))throw invalid();
 params.set('page',String(page));
 if(order){params.set('sort',order.key);params.set('direction',order.direction);}
 if(previous?.revision)params.set('revision',previous.revision);
 const response=await client.request(BASE+'/trang?'+params,{headers,signal:requestSignal(signal)});
 const v=record(await response.json());
 if(!v||typeof v.revision!=='string'||!/^[A-Za-z0-9_-]{43}$/.test(v.revision)||v.page!==page||!integer(v.total,0,1000000)
    ||!Array.isArray(v.items)||!Array.isArray(v.ranking)||v.items.length!==Math.min(20,Math.max(0,Number(v.total)-20*page)))throw invalid();
 if(previous&&(previous.revision!==v.revision||v.report!==null||v.ranking.length!==0))throw invalid();
 const summary=previous??record(v.report);
 if(!summary)throw invalid();
 const report=parseReport({...summary,groups:v.items},filters);
 const ranking:StatsRanking[]=previous?.ranking??v.ranking;
 const labels=new Set(report.rounds.filter(r=>r.round.confirmed).flatMap(r=>r.round.groups.map(g=>r.round.id+':'+g.id)));
 if(ranking.length!==v.total||!ranking.every(x=>x&&id(x.roundId)&&id(x.groupId)&&labels.has(x.roundId+':'+x.groupId)
    &&integer(x.recipientCount,0,100000)&&typeof x.finalAmount==='string'&&/^(0|[1-9][0-9]{0,79})$/.test(x.finalAmount)))throw invalid();
 const byKey=new Map(ranking.map(x=>[x.roundId+':'+x.groupId,x]));
 if(byKey.size!==ranking.length||report.groups.some(g=>{
  const entry=byKey.get(g.roundId+':'+g.group.id);
  return !entry||entry.recipientCount!==g.counts.recipientCount||entry.finalAmount!==g.counts.finalAmount;
 }))throw invalid();
 return {...report,revision:v.revision,ranking};
}

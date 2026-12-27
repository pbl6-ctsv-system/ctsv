import {rememberedRound} from './selection.mjs';
export const UNKNOWN_YEAR='__unassigned__';
const yearOf=r=>r.academicYear?.trim()||UNKNOWN_YEAR;
export function roundOptionLabel(round){
 const year=round.academicYear?.trim()?.replace(/^(\d{4})-(\d{4})$/,'$1–$2')||'Chưa xác định năm học';
 const semester=round.semesterName?.trim()||round.semesterCode?.trim()||'Chưa xác định học kỳ';
 const name=round.name?.trim()||round.code?.trim()||'Đợt xét chưa có tên';
 return [year,semester,name].join(' — ');
}
export function selectRoundFilter(items,id){
 if(!id)return {academicYear:'',semesterId:'',roundId:''};
 const round=items.find(r=>r.id===id);
 if(!round)throw new Error('Đợt xét không còn trong danh sách được phép xem. Hãy tải lại bộ lọc.');
 return {academicYear:yearOf(round),semesterId:round.semesterId,roundId:round.id};
}
export function filterOptions(items,selected){
 const years=[...new Set(items.map(yearOf))].sort((a,b)=>a===UNKNOWN_YEAR?1:b===UNKNOWN_YEAR?-1:b.localeCompare(a,'vi',{numeric:true}));
 const byYear=items.filter(r=>!selected.academicYear||yearOf(r)===selected.academicYear);
 const semesters=[...new Map(byYear.map(r=>[r.semesterId,{id:r.semesterId,name:r.semesterName,code:r.semesterCode}])).values()];
 return {years,semesters,rounds:byYear.filter(r=>!selected.semesterId||r.semesterId===selected.semesterId)};
}
export function changeFilter(items,current,field,value){
 if(field==='academicYear')return {academicYear:value,semesterId:'',roundId:''};
 const row=items.find(r=>field==='semesterId'?r.semesterId===value:r.id===value);
 if(field==='semesterId')return {academicYear:row?yearOf(row):current.academicYear,semesterId:value,roundId:''};
 return {academicYear:row?yearOf(row):current.academicYear,semesterId:row?.semesterId??current.semesterId,roundId:value};
}
export async function loadRoundOptions(client,scope='rounds',signal){
 const all=[];for(let page=0;;page++){
  const r=await client.request('/api/ctsv/mghp/bo-loc-dot-xet?'+new URLSearchParams({scope,page:String(page),size:'100'}),{signal});const data=await r.json();
  if(signal?.aborted)return [];
  all.push(...data.items);if(!data.hasMore)return all;
  if(!data.items.length)throw new Error('Chưa tải đủ danh sách đợt xét. Vui lòng thử lại.');
 }
}
/** Only used on entry without an explicit round/semester; never reapplied after a user selection. */
export async function loadOpenRoundFilter(client,signal,scope='rounds'){
 const rounds=await loadRoundOptions(client,scope,signal);
 const remembered=rememberedRound(client,rounds);
 if(remembered!==undefined)return selectRoundFilter(rounds,remembered);
 const open=rounds.filter(round=>round.status==='open');
 return selectRoundFilter(rounds,open.length===1?open[0].id:'');
}
/** Hard-copy work continues after intake closes; only default an unambiguous round. */
export async function loadReviewRoundFilter(client,signal){
 const rounds=await loadRoundOptions(client,'rounds',signal);
 const remembered=rememberedRound(client,rounds);
 if(remembered!==undefined)return selectRoundFilter(rounds,remembered);
 const processing=rounds.filter(round=>['open','closed'].includes(round.status));
 return selectRoundFilter(rounds,processing.length===1?processing[0].id:'');
}

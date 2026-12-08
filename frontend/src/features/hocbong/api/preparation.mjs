import {groupKey} from './group-contract.mjs';
/** Exact comparison only. Equal totals do not prove identical source records or allow a run. */
function units(value){if(typeof value!=='string'||!(/^-?\d+(\.\d{1,12})?$/.test(value)))return null;const negative=value.startsWith('-'),[w,f='']=value.replace(/^-/,'').split('.');return BigInt(w+f.padEnd(12,'0'))*(negative?-1n:1n);}
/**
 * Presentation of observed server results, not a canStart/capability provider.
 * @param {import('../types/grouped-round').GroupedRound} round
 * @param {string} etag
 * @param {import('../types/preparation').Observation<import('../types/grouped-round').DataCheck>} data
 * @param {import('../types/preparation').Observation<import('../types/fund').FundList>} funds
 * @returns {{data:import('../types/preparation').DataSummary,funds:import('../types/preparation').FundSummary}}
 */
export function preparationSummary(round,etag,data,funds){
 if(data.status==='blocked'||funds.status==='blocked')return{data:{status:'blocked',studentCount:null,notAssessedCount:null,errorCount:null},funds:{status:'blocked',totalCount:round.scope.groups.length,storedCount:0,missingBalanceCount:0,unconfirmedCount:0,changedCount:0,tuitionMismatch:false}};
 const checked=data.status==='current'&&data.value?.context.round.id===round.id&&data.value.context.roundEtag===etag?data.value:null;
 const dataStatus=round.status!=='draft'||!round.semester.selectable?'readonly':data.status==='current'?(checked?(checked.canUseData&&checked.errorCount===0?'valid':'issues'):'not-read'):data.status;
 const student={status:dataStatus,studentCount:checked?.studentCount??null,notAssessedCount:checked?.notAssessedCount??null,errorCount:checked?.errorCount??null};
 const fund={status:funds.status==='current'?'not-read':funds.status,totalCount:round.scope.groups.length,storedCount:0,missingBalanceCount:0,unconfirmedCount:0,changedCount:0,tuitionMismatch:false};
 const meta=funds.status==='current'&&funds.value?.roundEtag===etag?funds.value:null;
 if(!meta)return{data:student,funds:fund};
 const keys=new Set(meta.groups.map(g=>groupKey(g.group)));
 if(meta.semesterId!==round.semester.id||keys.size!==meta.groups.length||meta.groups.length!==round.scope.groups.length||meta.groups.some(g=>!round.scope.groups.some(s=>groupKey(s)===groupKey(g.group))||g.fund.semesterId!==round.semester.id||g.fund.cohortId!==g.group.cohortId||g.fund.internalMajorId!==g.group.internalMajorId))return{data:student,funds:{...fund,status:'error'}};
 let total=0n,complete=true;
 for(const {group,fund:f} of meta.groups){
  const v=f.current;
  if(v)fund.storedCount++;
  if(f.sourceOpeningBalance===null)fund.missingBalanceCount++;
  else if(!v)fund.unconfirmedCount++;
  else if(units(f.sourceOpeningBalance)!==units(v.openingBalance)||v.basis.programmeIds.length!==group.programmes.length||v.basis.programmeIds.some(id=>!group.programmes.some(p=>p.id===id)))fund.changedCount++;
  const amount=v?units(v.totalTuition):null;if(amount===null)complete=false;else total+=amount;
 }
 const checkedTotal=checked?units(checked.tuitionTotal):null;
 fund.tuitionMismatch=complete&&checkedTotal!==null&&total!==checkedTotal;
 fund.status=fund.missingBalanceCount?'missing':fund.unconfirmedCount?'unconfirmed':fund.changedCount||fund.tuitionMismatch?'changed':'stored';
 return{data:student,funds:fund};
}

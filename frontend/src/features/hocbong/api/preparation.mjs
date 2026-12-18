import {groupKey} from './group-contract.mjs';
/** Compare opening balances exactly; a stored fund never proves source readiness. */
function units(value){if(typeof value!=='string'||!(/^-?\d+(\.\d{1,12})?$/.test(value)))return null;const negative=value.startsWith('-'),[w,f='']=value.replace(/^-/,'').split('.');return BigInt(w+f.padEnd(12,'0'))*(negative?-1n:1n);}
/**
 * Presentation of observed server results, not a canStart/capability provider.
 * @param {import('../types/grouped-round').GroupedRound} round
 * @param {string} etag
 * @param {import('../types/preparation').Observation<import('../types/fund').FundList>} funds
 * @returns {{funds:import('../types/preparation').FundSummary}}
 */
export function preparationSummary(round,etag,funds){
 const fund={status:funds.status==='current'?'not-read':funds.status,totalCount:round.scope.groups.length,storedCount:0,missingBalanceCount:0,unconfirmedCount:0,changedCount:0};
 const meta=funds.status==='current'&&funds.value?.roundEtag===etag?funds.value:null;
 if(!meta)return{funds:fund};
 const keys=new Set(meta.groups.map(g=>groupKey(g.group)));
 if(meta.semesterId!==round.semester.id||keys.size!==meta.groups.length||meta.groups.length!==round.scope.groups.length||meta.groups.some(g=>!round.scope.groups.some(s=>groupKey(s)===groupKey(g.group))||g.fund.semesterId!==round.semester.id||g.fund.cohortId!==g.group.cohortId||g.fund.groupId!==g.group.groupId))return{funds:{...fund,status:'error'}};
 for(const {group,fund:f} of meta.groups){
  const v=f.current;
  if(v)fund.storedCount++;
  if(f.sourceOpeningBalance===null)fund.missingBalanceCount++;
  else if(!v)fund.unconfirmedCount++;
  else if(f.needsConfirmation===true||v.basis.membershipRevision!==group.membershipRevision||units(f.sourceOpeningBalance)!==units(v.openingBalance)||v.basis.programmeIds.length!==group.programmes.length||v.basis.programmeIds.some(id=>!group.programmes.some(p=>p.id===id)))fund.changedCount++;
 }
 fund.status=fund.missingBalanceCount?'missing':fund.unconfirmedCount?'unconfirmed':fund.changedCount?'changed':'stored';
 return{funds:fund};
}

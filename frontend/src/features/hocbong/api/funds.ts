import {FUND_POLICY,isFundExclusions,sameFundExclusions} from './fund-exclusions.mjs';
import type {AuthClient} from '../../../shared/types/api';
import type {Group,GroupedRound} from '../types/grouped-round';
import type {Fund,FundVersion,FundPreview,FundList,FundSaved,FundHistory} from '../types/fund';
import {GROUP_MEDIA,groupKey,isGroup} from './group-contract.mjs';
import {id,integer,invalid,record,nullableText,requestSignal} from './validation.mjs';
const headers={Accept:GROUP_MEDIA},tag=(v:unknown):v is string=>typeof v==='string'&&/^"[A-Za-z0-9_-]+"$/.test(v);
const revision=(v:unknown):v is string=>typeof v==='string'&&/^[A-Za-z0-9_-]{42}[AEIMQUYcgkosw048]$/.test(v);
const nullableId=(v:unknown)=>v===null||id(v);
function money(v:unknown,whole=25,scale=12):v is string{return typeof v==='string'&&new RegExp(`^-?(0|[1-9][0-9]{0,${whole-1}})(\\.[0-9]{1,${scale}})?$`).test(v);}
function units(value:string){const negative=value.startsWith('-'),[w,f='']=value.replace(/^-/,'').split('.');return BigInt(w+f.padEnd(12,'0'))*(negative?-1n:1n);}
function amounts(r:Record<string,unknown>){return money(r.totalTuition,25,10)&&money(r.openingBalance)&&money(r.generatedFund)&&money(r.budget,26)
 &&units(r.generatedFund)===units(r.totalTuition)*8n/100n&&units(r.budget)===units(r.openingBalance)+units(r.generatedFund);}
function sameGroup(v:unknown,g:Group):v is Group{return isGroup(v)&&groupKey(v)===groupKey(g)&&v.cohortId===g.cohortId&&v.membershipRevision===g.membershipRevision&&v.currentMembershipRevision===g.currentMembershipRevision&&v.groupName===g.groupName&&v.facultyId===g.facultyId&&v.nationalMajorId===g.nationalMajorId&&v.programmes.length===g.programmes.length&&v.programmes.every(p=>g.programmes.some(x=>x.id===p.id));}
function endpoint(round:GroupedRound,g?:Group){if(!id(round.id)||!id(round.semester.id)||g&&(!id(g.cohortId)||!id(g.groupId)||!round.scope.groups.some(x=>groupKey(x)===groupKey(g))))throw invalid();return '/api/ctsv/hoc-bong/kkht/dot-xet/'+round.id+'/quy'+(g?'/'+g.cohortId+'/'+g.groupId:'');}
function version(value:unknown,r:GroupedRound,g:Group,root:string|null):value is FundVersion{
 const v=record(value),b=record(v?.basis);return !!v&&id(v.id)&&integer(v.version,1,2147483647)&&nullableId(v.previousVersionId)&&(v.version===1?v.previousVersionId===null:id(v.previousVersionId))
  &&integer(v.studentCount,0,2147483647)&&amounts(v)&&revision(v.sourceRevision)&&id(v.createdBy)&&typeof v.createdAt==='string'&&/^\d{4}-\d\d-\d\dT/.test(v.createdAt)&&Number.isFinite(Date.parse(v.createdAt))
  &&!!b&&isGroup(b.group)&&b.group.groupId===g.groupId&&b.membershipRevision===b.group.membershipRevision&&(b.formatVersion===2||b.formatVersion===1&&!String(v.totalTuition).startsWith('-'))&&b.semesterId===r.semester.id&&b.cohortId===g.cohortId&&b.groupId===g.groupId&&id(b.openingBalanceRootId)&&(root===null||b.openingBalanceRootId===root)
  &&b.openingBalance===v.openingBalance&&nullableText(b.openingBalanceBasis)&&b.rate==='0.08'&&b.rounding==='NONE'&&b.financialRevision===v.sourceRevision&&Array.isArray(b.programmeIds)
  &&b.programmeIds.length>0&&b.programmeIds.length<=2000&&new Set(b.programmeIds).size===b.programmeIds.length&&b.programmeIds.every(p=>id(p))
  &&(b.financialPolicy===undefined?b.excludedStudents===undefined:b.financialPolicy===FUND_POLICY&&b.formatVersion===2&&isFundExclusions(b.excludedStudents));
}
function fund(value:unknown,r:GroupedRound,g:Group):value is Fund{
 const v=record(value);return !!v&&(v.needsConfirmation===undefined||typeof v.needsConfirmation==='boolean')&&nullableId(v.rootId)&&v.semesterId===r.semester.id&&v.cohortId===g.cohortId&&v.groupId===g.groupId
  &&(v.sourceOpeningBalance===null||money(v.sourceOpeningBalance))&&(v.current===null||id(v.rootId)&&version(v.current,r,g,v.rootId))&&(v.rootId!==null||v.current===null&&v.sourceOpeningBalance===null);
}
export async function listFunds(client:AuthClient,r:GroupedRound,signal?:AbortSignal):Promise<FundList>{
 const res=await client.request(endpoint(r),{headers,signal:requestSignal(signal)}),b=record(await res.json());
 if(res.status!==200||!b||!tag(b.roundEtag)||b.semesterId!==r.semester.id||!Array.isArray(b.groups)||b.groups.length!==r.scope.groups.length)throw invalid();
 const seen=new Set<string>();for(const value of b.groups){const v=record(value),g=r.scope.groups.find(g=>isGroup(v?.group)&&groupKey(v.group)===groupKey(g));
  if(!v||!g||!sameGroup(v.group,g)||seen.has(groupKey(g))||!tag(v.fundEtag)||!fund(v.fund,r,g))throw invalid();seen.add(groupKey(g));}
 return b as FundList;
}
export async function previewFund(client:AuthClient,r:GroupedRound,g:Group,roundTag:string,signal?:AbortSignal):Promise<FundPreview>{
 if(!tag(roundTag))throw invalid();const res=await client.request(endpoint(r,g)+'/xem-truoc',{method:'POST',headers:{...headers,'Content-Type':'application/json'},body:JSON.stringify({roundEtag:roundTag}),signal:requestSignal(signal)}),b=record(await res.json());
 if(res.status!==200||!b||!sameGroup(b.group,g)||!tag(b.fundEtag)||b.roundEtag!==roundTag||!revision(b.previewRevision)||!integer(b.studentCount,0,2147483647)||!amounts(b)||!nullableId(b.currentVersionId)||b.excludedStudents!==undefined&&!isFundExclusions(b.excludedStudents)||b.confirmationRequired!==undefined&&typeof b.confirmationRequired!=='boolean'||b.confirmationRequired===false&&b.currentVersionId===null)throw invalid();return b as FundPreview;
}
export async function confirmFund(client:AuthClient,r:GroupedRound,g:Group,quote:FundPreview):Promise<FundSaved>{
 if(!sameGroup(quote.group,g)||!tag(quote.roundEtag)||!tag(quote.fundEtag)||!revision(quote.previewRevision)||!amounts(quote))throw invalid();
 const res=await client.request(endpoint(r,g),{method:'PUT',headers:{...headers,'Content-Type':'application/json','If-Match':quote.fundEtag},body:JSON.stringify({roundEtag:quote.roundEtag,previewRevision:quote.previewRevision}),signal:requestSignal()}),b=record(await res.json());
 if(res.status!==200||!b||typeof b.changed!=='boolean'||!tag(b.fundEtag)||res.headers.get('ETag')!==b.fundEtag||!fund(b.fund,r,g)||!b.fund.current)throw invalid();const v=b.fund.current;
 if(quote.excludedStudents!==undefined&&(v.basis.financialPolicy!==FUND_POLICY||!isFundExclusions(v.basis.excludedStudents)||!sameFundExclusions(quote.excludedStudents,v.basis.excludedStudents)))throw invalid();
 if(v.studentCount!==quote.studentCount||['totalTuition','openingBalance','generatedFund','budget'].some(k=>String(v[k as keyof FundVersion])!==String(quote[k as keyof FundPreview]))
  ||b.fund.sourceOpeningBalance!==quote.openingBalance||(b.changed?(b.fundEtag===quote.fundEtag||v.id===quote.currentVersionId||v.previousVersionId!==quote.currentVersionId):(b.fundEtag!==quote.fundEtag||v.id!==quote.currentVersionId)))throw invalid();return b as FundSaved;
}
export async function listFundVersions(client:AuthClient,r:GroupedRound,g:Group,root:string|null,page=0,signal?:AbortSignal):Promise<FundHistory>{
 if(!nullableId(root)||!integer(page,0,5000))throw invalid();const res=await client.request(endpoint(r,g)+'/phien?page='+page+'&size=20',{headers,signal:requestSignal(signal)}),b=record(await res.json());
 if(res.status!==200||!b||b.page!==page||b.size!==20||!integer(b.totalElements,0,Number.MAX_SAFE_INTEGER)||!Array.isArray(b.items)||b.items.length!==Math.min(20,Math.max(0,b.totalElements-page*20))
  ||!b.items.every(v=>version(v,r,g,root))||new Set(b.items.map(v=>v.id)).size!==b.items.length)throw invalid();
 const items=b.items as FundVersion[];if(items.some((v,i)=>i>0&&items[i-1].version<=v.version))throw invalid();return b as FundHistory;
}
export async function readFundVersion(client:AuthClient,r:GroupedRound,g:Group,root:string|null,key:string,signal?:AbortSignal):Promise<FundVersion>{
 if(!nullableId(root)||!id(key))throw invalid();const res=await client.request(endpoint(r,g)+'/phien/'+key,{headers,signal:requestSignal(signal)}),b:unknown=await res.json();
 if(res.status!==200||!tag(res.headers.get('ETag'))||!version(b,r,g,root)||b.id!==key)throw invalid();return b;
}

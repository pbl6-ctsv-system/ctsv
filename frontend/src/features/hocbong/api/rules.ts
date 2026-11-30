import type {AuthClient} from '../../../shared/types/api';
import type {RuleDetail,RulePage,RuleV2} from '../types/rule';
import {id,integer,invalid,record,requestSignal} from './validation.mjs';

const BASE='/api/ctsv/hoc-bong/kkht/phien-quy-tac';
const date=(v:unknown)=>typeof v==='string'&&/^(?!0000)[0-9]{4}-[0-9]{2}-[0-9]{2}$/.test(v)&&Number.isFinite(Date.parse(v))&&new Date(v).toISOString().slice(0,10)===v;
const instant=(v:unknown)=>v===null||typeof v==='string'&&Number.isFinite(Date.parse(v));
const decimal=(v:unknown,scale:number,max:bigint,min=0n):v is string=>typeof v==='string'&&new RegExp('^(0|[1-9][0-9]*)\\.[0-9]{'+scale+'}$').test(v)&&BigInt(v.replace('.',''))>=min&&BigInt(v.replace('.',''))<=max;
const types=['ACADEMIC_AVERAGE_MIN','CONDUCT_SCORE_MIN','COURSE_FINAL_GRADE_MIN','GRADUATION_ELIGIBLE','PROGRAM_TYPE'];
function rule(value:unknown):value is RuleDetail{
 const v=record(value),levels=record(v?.levels);
 if(!v||!id(v.id)||!integer(v.version,1,2147483647)||typeof v.legalBasis!=='string'||!v.legalBasis.trim()||!date(v.effectiveFrom)
  ||!(v.effectiveTo===null||date(v.effectiveTo)&&String(v.effectiveTo)>=String(v.effectiveFrom))||!levels
  ||!['draft','used'].includes(String(v.status))||!instant(v.usedAt)||typeof v.editable!=='boolean')return false;
 for(const name of ['A','B','C']){const l=record(levels[name]);if(!l||!decimal(l.academicAverageMin,2,1000n)||!integer(l.conductScoreMin,0,100)||!decimal(l.tuitionMultiplier,4,9999999999999999999n,1n))return false;}
 if(v.formatVersion===1)return v.decisionNumber===null&&v.parentVersionId===null&&v.editable===false&&v.lockReason==='LEGACY_FORMAT'&&record(v.conditions)!==null;
 if(v.formatVersion!==2||typeof v.decisionNumber!=='string'||!v.decisionNumber.trim()||!(v.parentVersionId===null||id(v.parentVersionId))
  ||!Array.isArray(v.conditions)||v.conditions.length>5||!(v.lockReason===null||v.lockReason==='USED'||v.lockReason==='HAS_DESCENDANTS')
  ||v.editable!==(v.lockReason===null))return false;
 const seen=new Set();
 for(const value of v.conditions){const c=record(value);if(!c||!types.includes(String(c.type))||seen.has(c.type))return false;seen.add(c.type);
  const flag=c.type==='PROGRAM_TYPE'||c.type==='GRADUATION_ELIGIBLE';
  if(Object.keys(c).some(k=>!['type',...(flag?[]:['minimum'])].includes(k)))return false;
  if(!flag&&(c.type==='CONDUCT_SCORE_MIN'?!integer(c.minimum,0,100):!decimal(c.minimum,2,1000n)))return false;
 }
 const calc=record(v.calculation),rounding=record(calc?.rounding);
 return !!calc&&calc.tuitionBasis==='ACTUAL_PAID_TUITION'&&JSON.stringify(calc.levelOrder)===JSON.stringify(['A','B','C'])
  &&JSON.stringify(calc.rankingOrder)===JSON.stringify(['ACADEMIC_AVERAGE_DESC','CONDUCT_SCORE_DESC'])&&calc.fallback==='HIGHEST_ELIGIBLE'
  &&!!rounding&&rounding.stage==='FINAL_AMOUNT'&&rounding.scale===0&&rounding.mode==='HALF_UP';
}
export async function listRules(client:AuthClient,page=0,size=100,signal?:AbortSignal):Promise<RulePage>{
 if(!integer(page,0,100000)||!integer(size,1,100)||page*size>100000)throw new Error('Trang phiên quy tắc không hợp lệ.');
 const response=await client.request(BASE+'?'+new URLSearchParams({formatVersion:'2',page:String(page),size:String(size)}),{signal:requestSignal(signal)});
 const body=record(await response.json());
 if(response.status!==200||!body||body.page!==page||body.size!==size||!integer(body.totalElements,0,2147483647)||!Array.isArray(body.items)
  ||!body.items.every(v=>rule(v)&&v.formatVersion===2)||new Set(body.items.map(v=>v.id)).size!==body.items.length
  ||body.items.length!==Math.min(size,Math.max(0,body.totalElements-page*size)))throw invalid();
 return body as RulePage;
}
export async function loadRules(client:AuthClient,signal?:AbortSignal):Promise<RuleV2[]>{
 const items:RuleV2[]=[],seen=new Set<string>();let total:number|undefined;
 for(let page=0;page*100<=100000;page++){
  const result=await listRules(client,page,100,signal);
  if(total!==undefined&&result.totalElements!==total)throw new Error('Danh mục phiên quy tắc đã thay đổi. Hãy đọc lại để đối chiếu.');
  total=result.totalElements;if(total>100100)throw new Error('Danh mục phiên quy tắc vượt giới hạn có thể tải đầy đủ.');
  for(const item of result.items){if(seen.has(item.id)||items.length&&items.at(-1)!.version<=item.version)throw invalid();seen.add(item.id);items.push(item);}
  if(items.length===total)return items;
 }
 throw invalid();
}
export async function readRule(client:AuthClient,ruleId:string,signal?:AbortSignal):Promise<RuleDetail>{
 if(!id(ruleId))throw new Error('Phiên quy tắc không hợp lệ.');
 const response=await client.request(BASE+'/'+ruleId,{signal:requestSignal(signal)});
 const body:unknown=await response.json();
 if(response.status!==200||!rule(body)||body.id!==ruleId)throw invalid();return body;
}

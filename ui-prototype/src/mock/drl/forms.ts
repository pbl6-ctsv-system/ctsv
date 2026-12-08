import type { DrlFieldError, FormDraft, FormVersion } from '../../features/drl/types.ts';
/** Integer hundredths preserve configuration precision, without floating-point rounding. */
export function decimal(value:unknown):number|null {
  if(typeof value!=='string'||!/^\d{1,3}(?:\.\d{1,2})?$/.test(value))return null;
  const [whole,fraction='']=value.split('.');return Number(whole)*100+Number(fraction.padEnd(2,'0'));
}
export const formatDecimal=(value:string)=>{const n=decimal(value)!;return `${Math.floor(n/100)}.${String(n%100).padStart(2,'0')}`;};
export function validateForm(input:unknown):DrlFieldError[] {
  const errors:DrlFieldError[]=[];
  const add=(field:string,message:string)=>errors.push({field,message,code:'DRL_FORM_TREE_INVALID',scope:'FIELD'});
  if(!input||typeof input!=='object'||Array.isArray(input))return [{field:'request',message:'Gửi trọn cây biểu mẫu.',code:'DRL_FORM_TREE_INVALID',scope:'REQUEST'}];
  const form=input as FormDraft;
  if(typeof form.formCode!=='string'||! /^[A-Z0-9][A-Z0-9_-]{0,63}$/.test(form.formCode))add('formCode','Mã mẫu gồm 1–64 ký tự A–Z, 0–9, gạch dưới hoặc gạch ngang.');
  if(typeof form.title!=='string'||!form.title.trim()||form.title.length>512)add('title','Tên biểu mẫu bắt buộc, tối đa 512 ký tự.');
  if(typeof form.instructions!=='string')add('instructions','Hướng dẫn chung phải là văn bản.');
  const max=decimal(form.maxScore);if(max===null||max<=0)add('maxScore','Trần mẫu phải dương, tối đa 999.99 và không quá 2 chữ số thập phân.');
  if(!Array.isArray(form.groups)||!form.groups.length){add('groups','Cần ít nhất một nhóm có tiêu chí chấm.');return errors;}
  if(form.groups.length>50){add('groups','Mỗi mẫu tối đa 50 nhóm.');return errors;}
  const groupOrders=new Set<number>(),rowKeys=new Set<string>();let total=0;
  form.groups.forEach((group,gi)=>{
    const path=`groups[${gi}]`;
    if(!group||typeof group!=='object'){add(path,'Nhóm không hợp lệ.');return;}
    if(typeof group.title!=='string'||!group.title.trim()||group.title.length>512)add(path+'.title','Tên nhóm bắt buộc, tối đa 512 ký tự.');
    if(!Number.isInteger(group.order)||group.order<1||groupOrders.has(group.order))add(path+'.order','Thứ tự nhóm phải là số nguyên dương và không trùng.');groupOrders.add(group.order);
    const groupMax=decimal(group.maxScore);if(groupMax===null)add(path+'.maxScore','Trần nhóm không âm, tối đa 2 chữ số thập phân.');else total+=groupMax;
    if(!Array.isArray(group.criteria)||!group.criteria.length||group.criteria.length>500){add(path+'.criteria','Nhóm cần 1–500 dòng và có tiêu chí chấm.');return;}
    if(!group.criteria.some(r=>r?.lineType==='SCORE'))add(path+'.criteria','Mỗi nhóm cần ít nhất một tiêu chí chấm.');
    const orders=new Set<number>(),codes=new Set<string>();
    group.criteria.forEach((row,ri)=>{
      const field=`${path}.criteria[${ri}]`;
      if(!row||typeof row!=='object'){add(field,'Dòng không hợp lệ.');return;}
      if(typeof row.rowKey!=='string'||!row.rowKey||rowKeys.has(row.rowKey))add(field+'.rowKey','Khóa dòng cần duy nhất trong cây.');rowKeys.add(row.rowKey);
      if(typeof row.code!=='string'||!row.code.trim()||row.code.length>64||codes.has(typeof row.code==='string'?row.code.trim():''))add(field+'.code','Mã dòng bắt buộc, tối đa 64 ký tự và không trùng trong nhóm.');if(typeof row.code==='string')codes.add(row.code.trim());
      if(typeof row.content!=='string'||!row.content.trim())add(field+'.content','Nội dung dòng bắt buộc.');
      if(!Number.isInteger(row.order)||row.order<1||orders.has(row.order))add(field+'.order','Thứ tự dòng phải là số nguyên dương và duy nhất trong nhóm.');orders.add(row.order);
      if(row.outline!==null&&(typeof row.outline!=='string'||row.outline.length>32))add(field+'.outline','Mục lục tối đa 32 ký tự hoặc null.');
      if(row.lineType==='SCORE'){
        if(row.parentRowKey!==null)add(field+'.parentRowKey','Tiêu chí chấm không có dòng cha.');
        const scoreMax=decimal(row.maxScore);if(scoreMax===null||groupMax!==null&&scoreMax>groupMax)add(field+'.maxScore','Trần tiêu chí không âm, tối đa 2 chữ số lẻ và không vượt trần nhóm.');
      }else if(row.lineType==='GUIDANCE'){
        if(row.maxScore!==null)add(field+'.maxScore','Dòng hướng dẫn không có trần điểm.');
        if(!group.criteria.some(p=>p?.rowKey===row.parentRowKey&&p?.lineType==='SCORE'))add(field+'.parentRowKey','Hướng dẫn phải thuộc một tiêu chí chấm trong cùng nhóm.');
      }else add(field+'.lineType','Chỉ nhận SCORE hoặc GUIDANCE.');
    });
  });
  if(max!==null&&total!==max)add('groups','Tổng trần các nhóm phải bằng đúng trần biểu mẫu.');
  if(!Array.isArray(form.ratings)||!form.ratings.length||form.ratings.length>100){add('ratings','Cần 1–100 ngưỡng và phải có mốc 0.');return errors;}
  const thresholds=new Set<number>();form.ratings.forEach((rating,index)=>{
    if(!rating||typeof rating!=='object'){add(`ratings[${index}]`,'Ngưỡng không hợp lệ.');return;}
    const score=decimal(rating.minimumScore);
    if(score===null||max!==null&&score>max||score!==null&&thresholds.has(score))add(`ratings[${index}].minimumScore`,'Ngưỡng không trùng, trong [0, trần mẫu], tối đa 2 chữ số lẻ.');
    if(score!==null)thresholds.add(score);
    if(typeof rating.label!=='string'||!rating.label.trim()||rating.label.length>64)add(`ratings[${index}].label`,'Tên xếp loại bắt buộc, tối đa 64 ký tự.');
  });
  if(!thresholds.has(0))add('ratings','Bắt buộc có ngưỡng 0.');return errors;
}
/** Call only after validation, on a private candidate state; original versions never change. */
export function sealForm(draft:FormDraft,source:FormVersion|null,existing:FormVersion[],allocate:()=>string,at:string,seed=false):FormVersion {
  const rowIds=new Map(draft.groups.flatMap(g=>g.criteria.map(r=>[r.rowKey,seed?r.rowKey:allocate()] as const)));
  const groups=draft.groups.map((g,index)=>({groupId:seed?String(index+1):allocate(),title:g.title.trim(),order:g.order,maxScore:formatDecimal(g.maxScore),allowedActions:[],criteria:g.criteria.map(r=>({criterionId:rowIds.get(r.rowKey)!,code:r.code.trim(),lineType:r.lineType,parentCriterionId:r.parentRowKey===null?null:rowIds.get(r.parentRowKey)!,content:r.content.trim(),order:r.order,outline:r.outline,maxScore:r.maxScore===null?null:formatDecimal(r.maxScore),allowedActions:[]})).sort((a,b)=>a.order-b.order)})).sort((a,b)=>a.order-b.order);
  return {formVersionId:seed?'2':allocate(),formCode:draft.formCode,title:draft.title.trim(),maxScore:formatDecimal(draft.maxScore),instructions:draft.instructions,formVersion:source?Math.max(...existing.filter(f=>f.formCode===source.formCode).map(f=>f.formVersion))+1:1,baseFormVersionId:source?.formVersionId??null,sealed:true,sealedAt:at,groups,ratings:draft.ratings.map((r,i)=>({ratingId:seed?String(i+1):allocate(),minimumScore:formatDecimal(r.minimumScore),label:r.label.trim(),allowedActions:[]})).sort((a,b)=>decimal(a.minimumScore)!-decimal(b.minimumScore)!),groupCount:groups.length,scoreCriterionCount:groups.flatMap(g=>g.criteria).filter(r=>r.lineType==='SCORE').length,guidanceCount:groups.flatMap(g=>g.criteria).filter(r=>r.lineType==='GUIDANCE').length,allowedActions:[]};
}



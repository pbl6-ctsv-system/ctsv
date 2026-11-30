import type {RuleCommand,RuleCondition,RuleV2} from '../types/rule';
export const conditionLabels={
 ACADEMIC_AVERAGE_MIN:'Điểm trung bình học bổng tối thiểu',CONDUCT_SCORE_MIN:'Điểm rèn luyện tối thiểu',
 COURSE_FINAL_GRADE_MIN:'Điểm tổng kết học phần tối thiểu',GRADUATION_ELIGIBLE:'Điều kiện tốt nghiệp',PROGRAM_TYPE:'Điều kiện loại CTĐT',
};
export type RuleDraft={decisionNumber:string;legalBasis:string;effectiveFrom:string;effectiveTo:string;conditions:{type:RuleCondition['type'];enabled:boolean;minimum:string}[];levels:Record<'A'|'B'|'C',{academicAverageMin:string;conductScoreMin:string;tuitionMultiplier:string}>};
export class RuleFormError extends Error{field:string;constructor(field:string,message:string){super(message);this.field=field;}}
const fail=(field:string,message:string):never=>{throw new RuleFormError(field,message);};
export function decimalInput(value:string,scale:number,max:bigint,field:string,min=0n):string{
 const raw=value.trim().replace(',','.');
 if(!/^[0-9]+(?:\.[0-9]+)?$/.test(raw))return fail(field,'Nhập số thập phân hợp lệ, dùng dấu phẩy hoặc dấu chấm.');
 const [whole,fraction='']=raw.split('.');
 if(fraction.length>scale)return fail(field,'Chỉ nhập tối đa '+scale+' chữ số sau dấu thập phân.');
 const canonical=BigInt(whole).toString()+'.'+fraction.padEnd(scale,'0'),number=BigInt(canonical.replace('.',''));
 if(number<min||number>max)return fail(field,'Giá trị nằm ngoài khoảng cho phép.');
 return canonical;
}
function intInput(value:string,field:string):number{
 if(!/^[0-9]+$/.test(value.trim())||BigInt(value.trim())>100n)return fail(field,'Điểm rèn luyện phải là số nguyên từ 0 đến 100.');
 return Number(value.trim());
}
function validDate(value:string):boolean{return /^(?!0000)[0-9]{4}-[0-9]{2}-[0-9]{2}$/.test(value)&&Number.isFinite(Date.parse(value))&&new Date(value).toISOString().slice(0,10)===value;}
export function bootstrapRule():RuleCommand{
 return{decisionNumber:'1414/QĐ-ĐHBK',legalBasis:'',effectiveFrom:'',effectiveTo:null,parentVersionId:null,
 conditions:[{type:'ACADEMIC_AVERAGE_MIN',minimum:'7.00'},{type:'CONDUCT_SCORE_MIN',minimum:65},{type:'COURSE_FINAL_GRADE_MIN',minimum:'5.00'},{type:'GRADUATION_ELIGIBLE'},{type:'PROGRAM_TYPE'}],
 levels:{A:{academicAverageMin:'9.00',conductScoreMin:90,tuitionMultiplier:'1.5000'},B:{academicAverageMin:'8.00',conductScoreMin:80,tuitionMultiplier:'1.2000'},C:{academicAverageMin:'7.00',conductScoreMin:65,tuitionMultiplier:'1.0000'}}};
}
export function draftFromRule(c:RuleCommand):RuleDraft{
 return{decisionNumber:c.decisionNumber,legalBasis:c.legalBasis,effectiveFrom:c.effectiveFrom,effectiveTo:c.effectiveTo??'',
 conditions:c.conditions.map(condition=>({type:condition.type,enabled:true,minimum:'minimum' in condition?String(condition.minimum).replace('.',','):''})),
 levels:Object.fromEntries((['A','B','C'] as const).map(name=>[name,{academicAverageMin:c.levels[name].academicAverageMin.replace('.',','),conductScoreMin:String(c.levels[name].conductScoreMin),tuitionMultiplier:c.levels[name].tuitionMultiplier.replace('.',',')}])) as RuleDraft['levels']};
}
export function commandFromDraft(d:RuleDraft,base:RuleCommand,parent:RuleV2|null,mode:'bootstrap'|'inherit'|'edit'):RuleCommand{
 const decisionNumber=(mode==='edit'?base.decisionNumber:d.decisionNumber).trim(),legalBasis=d.legalBasis;
 if(!decisionNumber||decisionNumber.length>128)fail('decisionNumber','Nhập số quyết định, tối đa 128 ký tự.');
 if(!legalBasis.trim()||legalBasis.length>4000)fail('legalBasis','Nhập căn cứ áp dụng, tối đa 4.000 ký tự.');
 if(!validDate(d.effectiveFrom))fail('effectiveFrom','Chọn ngày bắt đầu hiệu lực hợp lệ.');
 if(d.effectiveTo&&(!validDate(d.effectiveTo)||d.effectiveTo<d.effectiveFrom))fail('effectiveTo','Ngày hết hiệu lực phải từ ngày bắt đầu trở đi.');
 const allowed=new Set(base.conditions.map(c=>c.type));
 if(d.conditions.length!==allowed.size||new Set(d.conditions.map(c=>c.type)).size!==d.conditions.length||d.conditions.some(c=>!allowed.has(c.type)))fail('conditions','Chỉ sử dụng các điều kiện được kế thừa.');
 const conditions:RuleCondition[]=d.conditions.filter(c=>c.enabled).map(c=>c.type==='CONDUCT_SCORE_MIN'?{type:c.type,minimum:intInput(c.minimum,'conditions.CONDUCT_SCORE_MIN')}:
  c.type==='ACADEMIC_AVERAGE_MIN'||c.type==='COURSE_FINAL_GRADE_MIN'?{type:c.type,minimum:decimalInput(c.minimum,2,1000n,'conditions.'+c.type)}:{type:c.type});
 const levels=Object.fromEntries((['A','B','C'] as const).map(name=>[name,{
  academicAverageMin:decimalInput(d.levels[name].academicAverageMin,2,1000n,'levels.'+name+'.academicAverageMin'),
  conductScoreMin:intInput(d.levels[name].conductScoreMin,'levels.'+name+'.conductScoreMin'),
  tuitionMultiplier:decimalInput(d.levels[name].tuitionMultiplier,4,9999999999999999999n,'levels.'+name+'.tuitionMultiplier',1n),
 }])) as RuleCommand['levels'];
 const n=(s:string)=>BigInt(s.replace('.',''));
 if(n(levels.A.academicAverageMin)<=n(levels.B.academicAverageMin)||n(levels.B.academicAverageMin)<=n(levels.C.academicAverageMin)
  ||levels.A.conductScoreMin<=levels.B.conductScoreMin||levels.B.conductScoreMin<=levels.C.conductScoreMin
  ||n(levels.A.tuitionMultiplier)<n(levels.B.tuitionMultiplier)||n(levels.B.tuitionMultiplier)<n(levels.C.tuitionMultiplier))fail('levels.A.academicAverageMin','Ngưỡng điểm A > B > C; hệ số học phí A ≥ B ≥ C > 0.');
 for(const c of conditions){
  if(c.type==='ACADEMIC_AVERAGE_MIN'&&n(levels.C.academicAverageMin)<n(c.minimum))fail('levels.C.academicAverageMin','Ngưỡng mức C không được thấp hơn điều kiện điểm tương ứng.');
  if(c.type==='CONDUCT_SCORE_MIN'&&levels.C.conductScoreMin<c.minimum)fail('levels.C.conductScoreMin','Ngưỡng mức C không được thấp hơn điều kiện điểm tương ứng.');
 }
 const result={decisionNumber,legalBasis,effectiveFrom:d.effectiveFrom,effectiveTo:d.effectiveTo||null,parentVersionId:mode==='inherit'?parent!.id:base.parentVersionId,conditions,levels};
 if((mode==='bootstrap'||mode==='edit'&&base.parentVersionId===null)&&(decisionNumber!==base.decisionNumber||JSON.stringify(conditions)!==JSON.stringify(base.conditions)||JSON.stringify(levels)!==JSON.stringify(base.levels)))fail('conditions','Bộ đầu tiên phải giữ đầy đủ điều kiện và ngưỡng 1414.');
 return result;
}

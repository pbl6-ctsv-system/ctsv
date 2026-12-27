import type {Session} from '../auth/session';

type Reader=Pick<Session,'read'>;
type Form={id:string;kind:string;name:string;version:number;definitionJson:string};
type Offer={
  id:string;title:string;sponsorName:string;academicYear:string;awardAmount:string;
  opensAt:string;closesAt:string;accepting:boolean;conditions:string;content:string;
  formId:string;form:Form|null;
};
type Page={items:Offer[];totalElements:number;page:number;size:number};
const base='/api/ctsv/hoc-bong/ca-nhan/tai-tro/thong-bao';
const media='application/vnd.ctsv.hocbong.sponsored-notices-1+json';
const size=20;
const id=(v:string)=>typeof v==='string'&&/^[1-9]\d{0,18}$/.test(v)&&BigInt(v)<=9223372036854775807n;
const text=(v:string,max:number)=>typeof v==='string'&&v.length<=max&&!!v.trim();
function check(ok:unknown):asserts ok{if(!ok)throw Error('INVALID_OFFER')}

function summary(row:Offer){
  check(row&&id(row.id)&&id(row.formId)&&!('status' in row)&&!('annualThreshold' in row)
    &&text(row.title,200)&&text(row.sponsorName,200)&&text(row.academicYear,9)
    &&text(row.content,20000)&&text(row.conditions,10000)&&typeof row.accepting==='boolean'
    &&typeof row.awardAmount==='string'&&/^[1-9]\d{0,14}$/.test(row.awardAmount)
    &&typeof row.opensAt==='string'&&typeof row.closesAt==='string'&&Date.parse(row.opensAt)<Date.parse(row.closesAt));
  const {id:key,title,sponsorName,academicYear,awardAmount,opensAt,closesAt,accepting}=row;
  return {id:key,title,sponsorName,academicYear,awardAmount,opensAt,closesAt,accepting};
}

export async function offers(session:Reader,page:number){
  check(Number.isSafeInteger(page)&&page>=0&&page*size<=100000);
  const {value}=await session.read<Page>(base+'?page='+page+'&size='+size,media);
  check(value&&value.page===page&&value.size===size&&Number.isSafeInteger(value.totalElements)&&value.totalElements>=0
    &&Array.isArray(value.items)&&value.items.length===Math.min(size,Math.max(0,value.totalElements-page*size)));
  const items=value.items.map(summary);
  check(new Set(items.map(item=>item.id)).size===items.length);
  return {items,pages:Math.ceil(value.totalElements/size)};
}

export async function offerDetail(session:Reader,key:string){
  check(id(key));
  const {value}=await session.read<Offer>(base+'/'+key,media);
  const item=summary(value);
  const form=value.form;
  check(item.id===key&&form&&form.id===value.formId&&form.kind==='TAI_TRO_HO_SO'
    &&text(form.name,200)&&Number.isSafeInteger(form.version)&&form.version>0);
  let definition:{schemaVersion:number;fields:{label:string;required:boolean}[]};
  try{definition=JSON.parse(form.definitionJson)}catch{throw Error('INVALID_OFFER')}
  check(definition?.schemaVersion===1&&Array.isArray(definition.fields)
    &&definition.fields.length>0&&definition.fields.length<=50);
  const fields=definition.fields.map(field=>{
    check(field&&text(field.label,120)&&typeof field.required==='boolean');
    return {label:field.label,required:field.required};
  });
  return {...item,content:value.content,conditions:value.conditions,formName:form.name,version:form.version,fields};
}

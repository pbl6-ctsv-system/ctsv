import type {Session} from '../auth/session';
type Reader=Pick<Session,'get'>;
const base='/api/ctsv/mghp/ca-nhan/';
const labels:Record<string,string>={open:'Chờ sinh viên',responded:'Chờ xác minh',completed:'Đã xử lý',expired:'Quá hạn',cancelled:'Đã hủy'};
type State={id:string;reason:string;deadline:string;status:string};
type Row=State&{applicationId:string;applicationCode:string;semesterName:string};
type Detail=State&{application:{id:string};items:{duty:{typeName:string;reason:string|null}}[]};
function check(ok:unknown):asserts ok{if(!ok)throw Error('INVALID_EVIDENCE')}
const id=(s:string)=>typeof s==='string'&&/^[1-9]\d{0,18}$/.test(s);
const text=(s:string)=>typeof s==='string'&&s.trim().length>0;
function state(s:State){
  check(id(s.id)&&text(s.reason)&&text(s.deadline)&&Number.isFinite(Date.parse(s.deadline))&&text(s.status));
  return {reason:s.reason,deadline:s.deadline,label:Object.hasOwn(labels,s.status)?labels[s.status]:'Chưa xác định'};
}
export async function evidence(session:Reader,page:number){
  check(Number.isSafeInteger(page)&&page>=0&&page<=1000000);
  const data=await session.get<{items:Row[];page:number;size:number;totalElements:string|number}>(base+'toi/minh-chung?page='+page+'&size=20');
  const total=Number(data.totalElements);
  check(data.page===page&&data.size===20&&/^(0|[1-9]\d*)$/.test(String(data.totalElements))&&Number.isSafeInteger(total)
    &&Array.isArray(data.items)&&data.items.length===Math.min(20,Math.max(0,total-page*20))
    &&new Set(data.items.map(r=>r.id)).size===data.items.length);
  return {total,items:data.items.map(r=>{
    check(id(r.applicationId)&&text(r.applicationCode)&&text(r.semesterName));
    return {...state(r),id:r.id,applicationId:r.applicationId,code:r.applicationCode,semester:r.semesterName};
  })};
}
export async function papers(session:Reader,row:Pick<Row,'id'|'applicationId'>){
  check(id(row.id)&&id(row.applicationId));
  const data=await session.get<Detail>(base+'minh-chung/yeu-cau/'+row.id);
  check(data.id===row.id&&data.application.id===row.applicationId&&Array.isArray(data.items)&&data.items.length);
  return {...state(data),items:data.items.map(({duty})=>{
    check(text(duty.typeName)&&(duty.reason==null||typeof duty.reason==='string'));
    return {typeName:duty.typeName,reason:duty.reason};
  })};
}

import {useState} from 'react';
import {ApiError} from '../../shared/api/ApiClient.ts';
import {Banner,Button,Input,StateView,Table} from '../../shared/ui/index.tsx';
import {Link} from '../../shared/navigation/browserRoute.tsx';
import {CommandError,LoadState,Pager,useDrlResource} from './api.tsx';
import type {DrlProps} from './api.tsx';import type {Collection} from './types.ts';import type {AssignmentRole,Person} from './organizationTypes.ts';
export function SourceState({error,onRetry}:{error:Error|null;onRetry:()=>void}){
 if(error instanceof ApiError&&error.problem.status===503)return <Banner tone="warning" title={error.problem.errorCode==='SYNC_IN_PROGRESS'?'Nguồn đang đồng bộ':'Nguồn chưa đủ điều kiện đọc 15/15'} action={<Button size="sm" onClick={onRetry}>Kiểm tra lại nguồn</Button>}><p>{error.message}</p><Link className="text-link" href="/quan-tri/dong-bo">Mở Quản trị Đồng bộ</Link><p>Liên hệ quản trị viên Đồng bộ nếu bạn chưa có quyền phục hồi. Danh sách và phân công đã gắn vẫn xem được.</p></Banner>;
 return <LoadState error={error} reload={onRetry}/>;
}
export const roleLabel=(role:AssignmentRole)=>role==='LEADER'?'Lớp trưởng':role==='ADVISOR'?'GVCN':'Đại diện Khoa';
export function PersonPicker({props,roundId,role,classId,unitId,value,onChange,disabled=false}:{props:DrlProps;roundId:string;role:AssignmentRole;classId?:string;unitId:string;value:string|null;onChange:(id:string,person:Person)=>void;disabled?:boolean}){
 const [search,setSearch]=useState(''),[query,setQuery]=useState(''),[page,setPage]=useState(0),[size,setSize]=useState(10);
 const result=useDrlResource<Collection<Person>>(props,`/dot/${roundId}/phan-cong/ung-vien-phan-cong?role=${role}&unitId=${unitId}&classId=${classId??''}&search=${encodeURIComponent(query)}&page=${page}&size=${size}`);
 return <div className="dr-person-picker"><form className="dr-person-search" onSubmit={e=>{e.preventDefault();setPage(0);setQuery(search);}}><Input label={`Tìm ${roleLabel(role)}`} value={search} placeholder="Họ tên hoặc mã…" onChange={e=>setSearch(e.target.value)}/><Button type="submit" size="sm" disabled={disabled}>Tìm người</Button></form>{result.data&&result.error&&<OrganizationError error={result.error} onRetry={result.reload}/>} {!result.data?<SourceState error={result.error} onRetry={result.reload}/>:<><Table caption={`Ứng viên ${roleLabel(role)}`} rows={result.data.items} rowKey={p=>p.personId} columns={[{key:'person',label:'Người phụ trách',render:p=><div className="dr-cell"><strong>{p.name}</strong><span>{p.code} · {p.jobTitle}{p.kind==='STAFF'?p.teacher?' · Giáo viên':' · Không phải giáo viên':''}</span>{!p.eligible&&<span>{p.reason}</span>}</div>},{key:'choose',label:'Lựa chọn',render:p=><Button size="sm" aria-pressed={value===p.personId} aria-label={`Chọn ${p.personId}`} disabled={disabled||result.loading||!!result.error||!p.eligible} onClick={()=>onChange(p.personId,p)}>{value===p.personId?'Đã chọn':'Chọn'}</Button>}]}/>{!result.data.items.length&&<StateView state="empty" title="Không có người khớp tìm kiếm"/>}<Pager label={`ứng viên ${roleLabel(role)}`} page={result.data.page} onChange={(p,s)=>{setPage(p);setSize(s);}}/></>}</div>;
}

export function OrganizationError({error,onRetry}:{error:Error|null;onRetry:()=>void}){
 if(!error)return null;
 return error instanceof ApiError&&error.problem.status===503?<SourceState error={error} onRetry={onRetry}/>:<><CommandError error={error} onReload={onRetry}/></>;
}

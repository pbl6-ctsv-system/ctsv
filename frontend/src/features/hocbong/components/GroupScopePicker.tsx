import {useEffect,useRef,useState} from 'react';
import type {AuthClient} from '../../../shared/types/api';
import {ApiError} from '../../../shared/auth/auth-client.mjs';
import {errorMessage} from '../../../shared/api/error-message';
import {Alert} from '../../../shared/ui/Alert';
import {Button} from '../../../shared/ui/Button';
import {groupKey,loadGroupCatalog} from '../api/grouped-rounds';
import type {Group,GroupCatalog,GroupKey} from '../types/grouped-round';
import styles from './GroupScopePicker.module.css';
export const groupLabel=(g:Group)=>[g.cohortCode??g.admissionYear,g.facultyName??g.facultyCode,g.internalMajorName??g.internalMajorCode].filter(x=>x!==null).join(' · ');
export function groupSelectionReady(catalog:GroupCatalog|null,keys:GroupKey[]){return !!catalog&&keys.length>0&&keys.length<=2000&&keys.every(g=>catalog.items.some(c=>c.selectable&&groupKey(c.group)===groupKey(g)))&&keys.reduce((n,g)=>n+(catalog.items.find(c=>groupKey(c.group)===groupKey(g))?.group.programmes.length??0),0)<=2000;}
export function GroupSummary({groups}:{groups:Group[]}){return <ul className={styles.groups}>{groups.map(g=><li key={groupKey(g)}><strong>{groupLabel(g)}</strong><p>Toàn bộ {g.programmes.length} CTĐT của nhóm:</p><ul>{g.programmes.map(p=><li key={p.id}>{p.code??'Chưa có mã'} · {p.name??'Chưa có tên'}{p.programType?` (${p.programType})`:''}</li>)}</ul></li>)}</ul>;}
const unavailable=(reason:string|null)=>({GROUP_ALREADY_COMPLETED:'Nhóm đã được xét trong đợt khác.',AMBIGUOUS_COHORT_YEAR:'Năm tuyển sinh của Khóa bị trùng.',INVALID_COHORT_YEAR:'Thiếu hoặc sai năm tuyển sinh của Khóa.',INVALID_PROGRAMME_YEAR:'CTĐT thiếu hoặc sai năm bắt đầu.',FACULTY_MAPPING_MISSING:'Chưa có liên kết Khoa của Ngành.'}[reason??'']??'Nhóm chưa đủ thông tin hoặc không còn khả dụng. Cần kiểm tra danh mục nguồn.');
type Props={client:AuthClient;semesterId:string;roundId?:string;value:GroupKey[];onChange:(keys:GroupKey[])=>void;onCatalog:(c:GroupCatalog|null)=>void;onForbidden:()=>void;disabled?:boolean;refresh?:number};
export function GroupScopePicker({client,semesterId,roundId,value,onChange,onCatalog,onForbidden,disabled=false,refresh=0}:Props){
 const [catalog,setCatalog]=useState<GroupCatalog|null>(null),[error,setError]=useState(''),[loading,setLoading]=useState(true),[reload,setReload]=useState(0);
 const [cohort,setCohort]=useState(''),[faculty,setFaculty]=useState(''),[major,setMajor]=useState('');
 const callbacks=useRef({onCatalog,onForbidden});callbacks.current={onCatalog,onForbidden};
 useEffect(()=>{const abort=new AbortController();setLoading(true);setError('');setCatalog(null);callbacks.current.onCatalog(null);
  void loadGroupCatalog(client,semesterId,roundId,abort.signal).then(c=>{if(!abort.signal.aborted){setCatalog(c);callbacks.current.onCatalog(c);}}).catch(e=>{if(!abort.signal.aborted){if(e instanceof ApiError&&e.status===403)callbacks.current.onForbidden();setError(errorMessage(e));}}).finally(()=>{if(!abort.signal.aborted)setLoading(false);});return()=>abort.abort();
 },[client,semesterId,roundId,reload,refresh]);
 const items=catalog?.items??[],cohorts=[...new Map(items.map(c=>[c.group.cohortId,c.group])).values()];
 const cohortItems=items.filter(c=>c.group.cohortId===cohort),faculties=[...new Map(cohortItems.filter(c=>c.group.facultyId!==null).map(c=>[c.group.facultyId!,c.group])).values()];
 const majors=cohortItems.filter(c=>c.group.facultyId===faculty),selected=majors.find(c=>c.group.internalMajorId===major);
 const missing=value.filter(g=>!items.some(c=>c.selectable&&groupKey(c.group)===groupKey(g)));
 function add(){if(!selected?.selectable||value.some(g=>groupKey(g)===groupKey(selected.group)))return;onChange([...value,{cohortId:selected.group.cohortId,internalMajorId:selected.group.internalMajorId}]);setMajor('');}
 return <fieldset className={styles.picker} disabled={disabled}><legend>Phạm vi theo nhóm</legend>
  <p>Mỗi nhóm gồm một Khóa và một Ngành nội bộ. Tất cả CTĐT trong nhóm dùng chung quỹ và xếp hạng.</p>
  {loading&&<p role="status">Đang tải danh mục nhóm…</p>}{error&&<Alert>{error}</Alert>}
  <div><Button variant="secondary" disabled={disabled||loading} onClick={()=>setReload(n=>n+1)}>Đọc lại danh mục nhóm</Button></div>
  {!loading&&!error&&items.length===0&&<p>Chưa có nhóm cho học kỳ này. Cần kiểm tra danh mục Khóa, Ngành và CTĐT trước khi tạo đợt.</p>}
  <div className={styles.controls}>
   <label>Khóa<select aria-label="Khóa" value={cohort} disabled={loading||!catalog} onChange={e=>{setCohort(e.target.value);setFaculty('');setMajor('');}}><option value="">Chọn Khóa</option>{cohorts.map(g=><option key={g.cohortId} value={g.cohortId}>{g.cohortCode??'Khóa chưa có mã'}{g.admissionYear?` · ${g.admissionYear}`:''}</option>)}</select></label>
   <label>Khoa<select aria-label="Khoa" value={faculty} disabled={loading||!cohort||!catalog} onChange={e=>{setFaculty(e.target.value);setMajor('');}}><option value="">Chọn Khoa</option>{faculties.map(g=><option key={g.facultyId} value={g.facultyId!}>{g.facultyCode} · {g.facultyName??'Chưa có tên'}</option>)}</select></label>
   <label>Ngành nội bộ<select aria-label="Ngành nội bộ" value={major} disabled={loading||!faculty||!catalog} onChange={e=>setMajor(e.target.value)}><option value="">Chọn Ngành nội bộ</option>{majors.map(c=><option key={groupKey(c.group)} value={c.group.internalMajorId}>{c.group.internalMajorCode} · {c.group.internalMajorName??'Chưa có tên'}{!c.selectable?' · Không khả dụng':''}{value.some(g=>groupKey(g)===groupKey(c.group))?' · Đã thêm':''}</option>)}</select></label>
  </div>
  {cohort&&!loading&&cohortItems.some(c=>c.group.facultyId===null)&&<p>Một số Ngành chưa có liên kết Khoa nên chưa thể chọn. Cần bổ sung danh mục nguồn.</p>}
  {selected&&<><GroupSummary groups={[selected.group]}/>{!selected.selectable&&<p role="status">{unavailable(selected.unavailableReason)}</p>}</>}
  <div><Button variant="secondary" disabled={loading||!selected?.selectable||value.some(g=>selected&&groupKey(g)===groupKey(selected.group))} onClick={add}>Thêm nhóm</Button></div>
  <p role="status">Đã chọn {value.length} nhóm.</p>
  {value.length>0&&<ul className={styles.groups}>{value.map(g=>{const c=items.find(c=>groupKey(c.group)===groupKey(g));return <li key={groupKey(g)}><strong>{c?groupLabel(c.group):'Nhóm đã chọn không còn trong danh mục'}</strong>{c&&<ul>{c.group.programmes.map(p=><li key={p.id}>{p.code} · {p.name}</li>)}</ul>}<Button variant="secondary" aria-label={`Gỡ nhóm ${c?groupLabel(c.group):groupKey(g)}`} onClick={()=>onChange(value.filter(x=>groupKey(x)!==groupKey(g)))}>Gỡ nhóm</Button></li>;})}</ul>}
  {missing.length>0&&!loading&&catalog&&<p role="status">Có {missing.length} nhóm đã chọn không còn khả dụng. Hãy đối chiếu và gỡ hoặc chọn lại trước khi lưu.</p>}
  {catalog&&value.length>0&&!groupSelectionReady(catalog,value)&&missing.length===0&&<p role="status">Phạm vi vượt giới hạn 2000 nhóm hoặc 2000 CTĐT. Hãy giảm phạm vi trước khi lưu.</p>}
 </fieldset>;
}

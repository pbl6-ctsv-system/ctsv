import {useEffect,useRef,useState} from 'react';
import type {AuthClient} from '../../../shared/types/api';
import {ApiError} from '../../../shared/auth/auth-client.mjs';
import {errorMessage} from '../../../shared/api/error-message';
import {Alert} from '../../../shared/ui/Alert';
import {HocBongButton as Button} from './HocBongButton';
import {configuredSource,type GroupSource} from '../api/configured-groups';
import {groupKey,loadGroupCatalog} from '../api/grouped-rounds';
import type {Group,GroupCatalog,GroupKey} from '../types/grouped-round';
import styles from './GroupScopePicker.module.css';
export const groupLabel=(g:Group)=>[g.cohortCode??g.admissionYear,g.facultyName??g.facultyCode,g.groupName].filter(x=>x!==null).join(' · ');
export function groupSelectionReady(c:GroupCatalog|null,keys:GroupKey[]){return !!c&&keys.length>0&&keys.length<=2000&&keys.every(k=>c.items.some(i=>i.selectable&&i.group.groupId===k.groupId&&i.group.membershipRevision===k.membershipRevision))&&keys.reduce((n,k)=>n+(c.items.find(i=>i.group.groupId===k.groupId)?.group.programmes.length??0),0)<=2000;}
export function GroupSummary({groups}:{groups:Group[]}){return <ul className={styles.groups}>{groups.map(g=><li key={g.groupId}><strong>{groupLabel(g)}</strong><p>Toàn bộ {g.programmes.length} CTĐT của nhóm:</p><ul>{g.programmes.map(p=><li key={p.id}>{p.code??'Chưa có mã'} · {p.name??'Chưa có tên'}{p.programType?` (${p.programType})`:''}</li>)}</ul></li>)}</ul>;}
type Props={client:AuthClient;semesterId:string;roundId?:string;value:GroupKey[];onChange:(keys:GroupKey[])=>void;onCatalog:(c:GroupCatalog|null)=>void;onForbidden:()=>void;disabled?:boolean;refresh?:number};
export function GroupScopePicker({client,semesterId,roundId,value,onChange,onCatalog,onForbidden,disabled=false,refresh=0}:Props){
 const [metadata,setMetadata]=useState<GroupSource|null>(null);
 const [catalog,setCatalog]=useState<GroupCatalog|null>(null),[error,setError]=useState(''),[loading,setLoading]=useState(true),[reload,setReload]=useState(0);
 const [cohort,setCohort]=useState(''),[faculty,setFaculty]=useState(''),[major,setMajor]=useState(''),[selectedId,setSelectedId]=useState('');
 const callbacks=useRef({onCatalog,onForbidden});callbacks.current={onCatalog,onForbidden};
 useEffect(()=>{const a=new AbortController();setLoading(true);setError('');setCatalog(null);callbacks.current.onCatalog(null);void Promise.all([loadGroupCatalog(client,semesterId,roundId,a.signal),configuredSource(client,{},a.signal)]).then(([c,m])=>{if(!a.signal.aborted){setCatalog(c);setMetadata(m);callbacks.current.onCatalog(c);}}).catch(e=>{if(!a.signal.aborted){if(e instanceof ApiError&&e.status===403)callbacks.current.onForbidden();setError(errorMessage(e));}}).finally(()=>{if(!a.signal.aborted)setLoading(false);});return()=>a.abort();},[client,semesterId,roundId,reload,refresh]);
 const items=catalog?.items??[],cohorts=metadata?.cohorts??[];
 const faculties=metadata?.faculties??[];
 const majors=(metadata?.majors??[]).filter(m=>m.present&&m.facultyId===faculty),matches=items.filter(i=>i.group.cohortId===cohort&&i.group.facultyId===faculty&&i.group.nationalMajorId===major),selected=matches.find(i=>i.group.groupId===selectedId);
 function key(g:Group){return{groupId:g.groupId,membershipRevision:g.currentMembershipRevision};}
 return <fieldset className={styles.picker} disabled={disabled}><legend>Phạm vi theo nhóm CTĐT</legend><p>Chọn các nhóm đã cấu hình. Sinh viên trong cùng nhóm dùng chung quỹ và xếp hạng với nhau.</p>
  {loading&&<p role="status">Đang tải nhóm đã cấu hình…</p>}{error&&<Alert>{error}</Alert>}<div><Button icon="reload" variant="secondary" disabled={disabled||loading} onClick={()=>setReload(n=>n+1)}>Làm mới danh mục nhóm</Button></div>
  {!loading&&!error&&items.length===0&&<p>Chưa có nhóm phù hợp. Hãy vào <a href="/quan-ly/hoc-bong/nhom-ctdt">Cấu hình nhóm CTĐT</a> để tạo nhóm trước.</p>}
  <div className={styles.controls}>
   <label>Khóa<select aria-label="Khóa" value={cohort} disabled={loading} onChange={e=>{setCohort(e.target.value);setFaculty('');setMajor('');setSelectedId('');}}><option value="">Chọn Khóa</option>{cohorts.map(g=><option key={g.id} value={g.id}>{g.code??g.year??`Khóa #${g.id}`}</option>)}</select></label>
   <label>Khoa<select aria-label="Khoa" value={faculty} disabled={loading||!cohort} onChange={e=>{setFaculty(e.target.value);setMajor('');setSelectedId('');}}><option value="">Chọn Khoa</option>{faculties.map(g=><option key={g.id} value={g.id}>{g.name??g.code??`Khoa #${g.id}`}</option>)}</select></label>
   <label>Ngành<select aria-label="Ngành" value={major} disabled={loading||!faculty} onChange={e=>{setMajor(e.target.value);setSelectedId('');}}><option value="">Chọn Ngành</option>{majors.map(g=><option key={g.id} value={g.id}>{g.name??g.code}</option>)}</select></label>
   <label>Nhóm CTĐT<select aria-label="Nhóm CTĐT" value={selectedId} disabled={loading||!major} onChange={e=>setSelectedId(e.target.value)}><option value="">Chọn nhóm CTĐT</option>{matches.map(i=><option key={i.group.groupId} value={i.group.groupId} disabled={!i.selectable}>{i.group.groupName}{!i.selectable?' · Không khả dụng':''}</option>)}</select></label>
   <Button icon="create" variant="secondary" disabled={loading||!selected?.selectable||value.some(k=>k.groupId===selectedId)} onClick={()=>{if(selected){onChange([...value,key(selected.group)]);setSelectedId('');}}}>Thêm nhóm</Button>
  </div>
  {!loading&&!error&&faculty&&majors.length===0&&<p role="status">Chưa có Ngành liên kết với Khoa đã chọn trong dữ liệu nguồn.</p>}
  {!loading&&!error&&major&&matches.length===0&&<p role="status">Chưa có nhóm CTĐT thuộc Khóa, Khoa và Ngành đã chọn. Hãy vào <a href="/quan-ly/hoc-bong/nhom-ctdt">Cấu hình nhóm CTĐT</a> để tạo nhóm trước.</p>}
  {selected&&<GroupSummary groups={[selected.group]}/>}
  <p role="status">Đã chọn {value.length} nhóm.</p><ul className={styles.groups}>{value.map(k=>{const i=items.find(i=>i.group.groupId===k.groupId),changed=i&&i.group.membershipRevision!==k.membershipRevision;return <li key={groupKey(k)}><strong>{i?groupLabel(i.group):'Nhóm không còn khả dụng'}</strong>{i&&<ul>{i.group.programmes.map(p=><li key={p.id}>{p.code} · {p.name}</li>)}</ul>}{changed&&<><p>Nhóm đã thay đổi thành viên. Hãy đối chiếu trước khi cập nhật phạm vi.</p><Button icon="check" variant="secondary" onClick={()=>onChange(value.map(x=>x.groupId===k.groupId?key(i.group):x))}>Áp dụng thành viên hiện tại</Button></>}<Button icon="clear" variant="secondary" onClick={()=>onChange(value.filter(x=>x.groupId!==k.groupId))}>Gỡ nhóm</Button></li>;})}</ul>
  {catalog&&value.length>0&&!groupSelectionReady(catalog,value)&&<p role="status">Có nhóm cần đối chiếu hoặc phạm vi vượt giới hạn 2000 CTĐT. Hãy kiểm tra trước khi lưu.</p>}
 </fieldset>;
}

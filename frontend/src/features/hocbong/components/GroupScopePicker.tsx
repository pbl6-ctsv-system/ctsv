import {HocBongSuggestions} from './HocBongSuggestions';
import {useEffect,useId,useRef,useState} from 'react';
import type {AuthClient} from '../../../shared/types/api';
import {ApiError} from '../../../shared/auth/auth-client.mjs';
import {errorMessage} from '../../../shared/api/error-message';
import {HocBongFeedback as Alert} from './HocBongFeedback';
import {HocBongButton as Button} from './HocBongButton';
import {configuredSource,type GroupSource} from '../api/configured-groups';
import {groupKey,loadGroupCatalog} from '../api/grouped-rounds';
import type {Group,GroupCatalog,GroupKey} from '../types/grouped-round';
import styles from './GroupScopePicker.module.css';
export const groupLabel=(g:Group)=>[g.cohortCode??g.admissionYear,g.facultyName??g.facultyCode,g.groupName].filter(x=>x!==null).join(' · ');
export function groupSelectionReady(c:GroupCatalog|null,keys:GroupKey[]){
 if(!c||!keys.length||keys.length>2000)return false;
 const byId=new Map(c.items.map(i=>[i.group.groupId,i]));
 let count=0;
 for(const k of keys){
  const item=byId.get(k.groupId);
  if(!item?.selectable||item.group.membershipRevision!==k.membershipRevision)return false;
  count+=item.group.programmes.length;
 }
 return count<=2000;
}
export function GroupSummary({groups}:{groups:Group[]}){return <ul className={styles.groups}>{groups.map(g=><li key={g.groupId}><strong>{groupLabel(g)}</strong><p>Toàn bộ {g.programmes.length} CTĐT của nhóm:</p><ul>{g.programmes.map(p=><li key={p.id}>{p.code??'Chưa có mã'} · {p.name??'Chưa có tên'}{p.programType?` (${p.programType})`:''}</li>)}</ul></li>)}</ul>;}
type Props={client:AuthClient;semesterId:string;roundId?:string;value:GroupKey[];onChange:(keys:GroupKey[])=>void;onCatalog:(c:GroupCatalog|null)=>void;onForbidden:()=>void;disabled?:boolean;refresh?:number};
export function GroupScopePicker({client,semesterId,roundId,value,onChange,onCatalog,onForbidden,disabled=false,refresh=0}:Props){
 const quickId=useId();
 const [metadata,setMetadata]=useState<GroupSource|null>(null);
 const [catalog,setCatalog]=useState<GroupCatalog|null>(null),[error,setError]=useState(''),[loading,setLoading]=useState(true),[reload,setReload]=useState(0);
 const [groupPage,setGroupPage]=useState(0),[more,setMore]=useState(false);
 const [cohort,setCohort]=useState(''),[faculty,setFaculty]=useState(''),[selectedId,setSelectedId]=useState('');
 const callbacks=useRef({onCatalog,onForbidden});callbacks.current={onCatalog,onForbidden};
 const currentKeys=useRef(value);currentKeys.current=value;
 const loaded=useRef<GroupCatalog|null>(null);
 const meta=useRef<GroupSource|null>(null);
 useEffect(()=>{
  setGroupPage(0);setMore(false);loaded.current=null;meta.current=null;setMetadata(null);setCatalog(null);
 },[client,semesterId,roundId,reload,refresh]);
 useEffect(()=>{
  const a=new AbortController();
  setLoading(true);setError('');callbacks.current.onCatalog(null);
  async function load(){
   const requested=currentKeys.current.map(k=>k.groupId);
   const parts:GroupCatalog[]=[];
   if(!meta.current){
    const source=await configuredSource(client,{},a.signal);
    if(a.signal.aborted)return;
    meta.current=source;setMetadata(source);
   }
   if(loaded.current)parts.push(loaded.current);
   else for(let i=0;i<requested.length;i+=100){
    parts.push(await loadGroupCatalog(client,semesterId,roundId,a.signal,{groupIds:requested.slice(i,i+100)}));
    if(a.signal.aborted)return;
   }
   if(cohort&&faculty){
    const next=await loadGroupCatalog(client,semesterId,roundId,a.signal,{cohortId:cohort,facultyId:faculty,page:groupPage});
    if(a.signal.aborted)return;
    parts.push(next);setMore(!!next.more);
   }
   if(a.signal.aborted||!parts.length)return;
   const catalogRevision=parts[0].catalogRevision;
   if(parts.some(p=>p.catalogRevision!==catalogRevision))throw new Error('Danh mục nhóm đã thay đổi. Hãy làm mới danh mục nhóm.');
   const items=[...new Map(parts.flatMap(p=>p.items).map(i=>[i.group.groupId,i])).values()];
   const next={catalogRevision,items};
   loaded.current=next;setCatalog(next);callbacks.current.onCatalog(next);
  }
  void load().catch(e=>{
   if(a.signal.aborted)return;
   if(e instanceof ApiError&&e.status===403)callbacks.current.onForbidden();
   setError(errorMessage(e));
  }).finally(()=>{if(!a.signal.aborted)setLoading(false);});
  return()=>a.abort();
 },[client,semesterId,roundId,reload,refresh,cohort,faculty,groupPage]);
 const items=catalog?.items??[],cohorts=metadata?.cohorts??[];
 const faculties=metadata?.faculties??[];
 const matches=items.filter(i=>i.group.cohortId===cohort&&i.group.facultyId===faculty),selected=matches.find(i=>i.group.groupId===selectedId);
 function key(g:Group){return{groupId:g.groupId,membershipRevision:g.currentMembershipRevision};}
 return <fieldset className={styles.picker} disabled={disabled}><legend>Phạm vi theo nhóm CTĐT</legend><p>Chọn các nhóm đã cấu hình. Sinh viên trong cùng nhóm dùng chung quỹ và xếp hạng với nhau.</p>
  {loading&&<p role="status">Đang tải nhóm đã cấu hình…</p>}{error&&<Alert>{error}</Alert>}<div><Button icon="reload" variant="secondary" disabled={disabled||loading} onClick={()=>setReload(n=>n+1)}>Làm mới danh mục nhóm</Button></div>

  <div className={styles.controls}>
   <label>Khóa<select aria-label="Khóa" value={cohort} disabled={loading} onChange={e=>{setMore(false);setGroupPage(0);setCohort(e.target.value);setFaculty('');setSelectedId('');}}><option value="">Chọn Khóa</option>{cohorts.map(g=><option key={g.id} value={g.id}>{g.code??g.year??`Khóa #${g.id}`}</option>)}</select></label>
   <label>Khoa<select aria-label="Khoa" value={faculty} disabled={loading||!cohort} onChange={e=>{setMore(false);setGroupPage(0);setFaculty(e.target.value);setSelectedId('');}}><option value="">Chọn Khoa</option>{faculties.map(g=><option key={g.id} value={g.id}>{g.name??g.code??`Khoa #${g.id}`}</option>)}</select></label>
   <label>Nhóm CTĐT<select id={quickId} aria-label="Nhóm CTĐT" value={selectedId} disabled={loading||!faculty} onChange={e=>setSelectedId(e.target.value)}><option value="">Chọn nhóm CTĐT</option>{matches.map(i=><option key={i.group.groupId} value={i.group.groupId} disabled={!i.selectable}>{i.group.groupName}{!i.selectable?' · Không khả dụng':''}</option>)}</select></label>
   <Button icon="create" variant="secondary" disabled={loading||!selected?.selectable||value.some(k=>k.groupId===selectedId)} onClick={()=>{if(selected){onChange([...value,key(selected.group)]);setSelectedId('');}}}>Thêm nhóm</Button>
  </div>
  {cohort&&faculty&&more&&<Button variant="secondary" disabled={loading||!!error} onClick={()=>setGroupPage(p=>p+1)}>Tải thêm nhóm CTĐT</Button>}
  <HocBongSuggestions focusTargetId={quickId} label="Chọn nhanh nhóm phù hợp" disabled={disabled||loading||!!error||!!selectedId} choices={matches.filter(i=>i.selectable&&!value.some(k=>k.groupId===i.group.groupId)).map(i=>({id:i.group.groupId,label:i.group.groupName??'Nhóm CTĐT',detail:i.group.programmes.length+' CTĐT'}))} onChoose={id=>{if(!disabled&&!loading&&matches.some(i=>i.selectable&&i.group.groupId===id)&&!value.some(k=>k.groupId===id))setSelectedId(old=>old||id);}}/>
  {!loading&&!error&&cohort&&faculty&&matches.length===0&&<p role="status">Chưa có nhóm CTĐT thuộc Khóa và Khoa đã chọn. Hãy vào <a href="/quan-ly/hoc-bong/nhom-ctdt">Cấu hình nhóm CTĐT</a> để tạo nhóm trước.</p>}
  {selected&&<GroupSummary groups={[selected.group]}/>}
  <p role="status">Đã chọn {value.length} nhóm.</p><ul className={styles.groups}>{value.map(k=>{const i=items.find(i=>i.group.groupId===k.groupId),changed=i&&i.group.membershipRevision!==k.membershipRevision;return <li key={groupKey(k)}><strong>{i?groupLabel(i.group):'Nhóm không còn khả dụng'}</strong>{i&&<ul>{i.group.programmes.map(p=><li key={p.id}>{p.code} · {p.name}</li>)}</ul>}{changed&&<><p>Nhóm đã thay đổi thành viên. Hãy đối chiếu trước khi cập nhật phạm vi.</p><Button icon="check" variant="secondary" onClick={()=>onChange(value.map(x=>x.groupId===k.groupId?key(i.group):x))}>Áp dụng thành viên hiện tại</Button></>}<Button icon="clear" variant="secondary" onClick={()=>onChange(value.filter(x=>x.groupId!==k.groupId))}>Gỡ nhóm</Button></li>;})}</ul>
  {!loading&&!error&&catalog&&value.length>0&&!groupSelectionReady(catalog,value)&&<p role="status">Có nhóm cần đối chiếu hoặc phạm vi vượt giới hạn 2000 CTĐT. Hãy kiểm tra trước khi lưu.</p>}
 </fieldset>;
}

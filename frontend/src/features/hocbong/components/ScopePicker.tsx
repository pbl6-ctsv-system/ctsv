import {useEffect,useRef,useState} from 'react';
import type {AuthClient} from '../../../shared/types/api';
import {ApiError} from '../../../shared/auth/auth-client.mjs';
import {errorMessage} from '../../../shared/api/error-message';
import {HocBongFeedback as Alert} from './HocBongFeedback';
import {HocBongButton as Button} from './HocBongButton';
import {loadScopeCatalog} from '../api/rounds';
import type {ScopeCatalogSnapshot,ScopeSelection,ScopePair,Programme,ScopeVersion} from '../types/round';
import styles from './ScopePicker.module.css';
export const pairKey=(p:ScopePair)=>p.nationalMajorId+':'+p.programId;
export function scopeReady(catalog:ScopeCatalogSnapshot|null,value:ScopeSelection|null){
 if(!catalog||!value||!catalog.groups.length)return false;
 if(value.mode==='all')return catalog.groups.length<=2000;
 const keys=new Set(catalog.groups.map(pairKey));
 return value.groups.length>0&&value.groups.length<=2000&&new Set(value.groups.map(g=>g.programId)).size===value.groups.length&&value.groups.every(g=>keys.has(pairKey(g)));
}
const majorLabel=(g:Pick<Programme,'nationalMajorId'|'nationalMajorName'|'nationalMajorCode'>)=>g.nationalMajorName?.trim()||g.nationalMajorCode?.trim()||`Ngành chưa có tên · tham chiếu ${g.nationalMajorId}`;
const programmeLabel=(g:Pick<Programme,'programId'|'programName'|'programCode'>)=>g.programName?.trim()||g.programCode?.trim()||`CTĐT chưa có tên · tham chiếu ${g.programId}`;
const label=(g:Programme)=>`${programmeLabel(g)} · ${majorLabel(g)}`;
type Props={client:AuthClient;sourceId:string;value:ScopeSelection|null;onChange:(s:ScopeSelection)=>void;onCatalog:(s:ScopeCatalogSnapshot|null)=>void;onForbidden:()=>void;disabled?:boolean;refresh?:number};
export function ScopePicker({client,sourceId,value,onChange,onCatalog,onForbidden,disabled=false,refresh=0}:Props){
 const [catalog,setCatalog]=useState<ScopeCatalogSnapshot|null>(null),[error,setError]=useState(''),[loading,setLoading]=useState(true),[reload,setReload]=useState(0);
 const [q,setQ]=useState(''),[major,setMajor]=useState(''),[page,setPage]=useState(0);
 const callbacks=useRef({onCatalog,onForbidden});callbacks.current={onCatalog,onForbidden};
 useEffect(()=>{
  const abort=new AbortController();setLoading(true);setError('');setCatalog(null);callbacks.current.onCatalog(null);
  void loadScopeCatalog(client,sourceId,abort.signal).then(data=>{if(!abort.signal.aborted){setCatalog(data);callbacks.current.onCatalog(data);setPage(0);}})
   .catch(e=>{if(!abort.signal.aborted){if(e instanceof ApiError&&e.status===403)callbacks.current.onForbidden();setError(errorMessage(e));}})
   .finally(()=>{if(!abort.signal.aborted)setLoading(false);});
  return()=>abort.abort();
 },[client,sourceId,reload,refresh]);
 const groups=catalog?.groups??[],keys=new Set(value?.mode==='groups'?value.groups.map(pairKey):[]),byKey=new Map(groups.map(g=>[pairKey(g),g]));
 const missing=value?.mode==='groups'?value.groups.filter(p=>!byKey.has(pairKey(p))):[];
 const query=q.trim().toLocaleLowerCase('vi');
 const shown=major?groups.filter(g=>g.nationalMajorId===major&&(!query||[g.programCode,g.programName].some(t=>t?.toLocaleLowerCase('vi').includes(query)))):[];
 const majors=[...new Map(groups.map(g=>[g.nationalMajorId,majorLabel(g)])).entries()];
 const selectedCount=value?.mode==='all'?groups.length:keys.size;
 function choose(pairs:ScopePair[]){onChange({mode:'groups',groups:pairs});}
 function toggle(g:Programme,checked:boolean){const current=value?.mode==='groups'?value.groups:[];choose(checked?[...current,{nationalMajorId:g.nationalMajorId,programId:g.programId}]:current.filter(p=>pairKey(p)!==pairKey(g)));}
 return <fieldset className={styles.picker} disabled={disabled}>
  <legend>Phạm vi xét học bổng</legend>
  <p className={styles.hint}>Chọn Ngành rồi chọn CTĐT. Danh mục chỉ gồm CTĐT bắt đầu từ kỳ xét trở về trước; sinh viên được kiểm tra trong phạm vi đã chọn khi lưu.</p>
  {loading&&<p role="status">Đang tải danh mục CTĐT…</p>}
  {error&&<Alert>{error}</Alert>}
  <div><Button icon="reload" variant="secondary" disabled={disabled||loading} onClick={()=>setReload(v=>v+1)}>Tải lại danh mục CTĐT</Button></div>
  {!loading&&catalog&&<>
   {!groups.length?<p role="status">Chưa có CTĐT khả dụng cho học kỳ này. Hãy kiểm tra kỳ xét hoặc dữ liệu Đào tạo.</p>:<>
    <label className={styles.choice}><input type="radio" name="scope-mode" checked={value?.mode==='all'} onChange={()=>onChange({mode:'all'})}/>Toàn bộ CTĐT khả dụng trong học kỳ</label>
    <label className={styles.choice}><input type="radio" name="scope-mode" checked={value?.mode==='groups'} onChange={()=>choose(value?.mode==='groups'?value.groups:[])}/>Chọn theo Ngành và CTĐT</label>
    <p role="status">{value?`Đã chọn ${selectedCount} CTĐT`:'Hãy chọn phạm vi xét học bổng.'}</p>
    {selectedCount>2000&&<Alert>Mỗi đợt tối đa 2000 CTĐT. Hãy chọn các CTĐT cụ thể.</Alert>}
    {value?.mode==='all'?<p className={styles.hint}>Phạm vi được chụp tại lúc lưu; CTĐT mới xuất hiện sau đó không tự thêm vào đợt.</p>:value?.mode==='groups'&&<>
     <div className={styles.filters}>
      <label>Ngành<select aria-label="Ngành" value={major} onChange={e=>{setMajor(e.target.value);setPage(0);}}><option value="">Chọn Ngành</option>{majors.map(([id,name])=><option key={id} value={id}>{name}</option>)}</select></label>
      <label>Tìm CTĐT<input type="search" value={q} disabled={!major} onChange={e=>{setQ(e.target.value);setPage(0);}} maxLength={128} placeholder="Mã hoặc tên CTĐT"/></label>
     </div>
     <div className={styles.actions}>
      <Button icon="check" variant="secondary" disabled={!shown.length||new Set([...keys,...shown.map(pairKey)]).size>2000} onClick={()=>choose([...new Map([...value.groups,...shown.map(g=>({nationalMajorId:g.nationalMajorId,programId:g.programId}))].map(p=>[pairKey(p),p])).values()])}>Chọn tất cả CTĐT đang lọc</Button>
      <Button icon="clear" variant="secondary" disabled={!keys.size} onClick={()=>choose([])}>Bỏ chọn tất cả</Button>
     </div>
     {missing.length>0&&<div><p>{missing.length} CTĐT đã chọn không còn trong danh mục. Lựa chọn được giữ để bạn đối chiếu.</p><Button icon="clear" variant="secondary" onClick={()=>choose(value.groups.filter(p=>byKey.has(pairKey(p))))}>Bỏ CTĐT không còn khả dụng</Button></div>}
     {!!keys.size&&<details><summary>Xem {keys.size} CTĐT đã chọn</summary><div className={styles.savedGroups}>{value.groups.map(p=>{const g=byKey.get(pairKey(p)),name=g?label(g):'CTĐT không còn khả dụng';return <p key={pairKey(p)}>{name} <Button icon="clear" variant="secondary" aria-label={`Bỏ chọn ${name}`} onClick={()=>choose(value.groups.filter(g=>pairKey(g)!==pairKey(p)))}>Bỏ chọn</Button></p>;})}</div></details>}
     <div className={styles.rows} role="group" aria-label="Các CTĐT thuộc Ngành đã chọn">{shown.slice(page*20,(page+1)*20).map(g=><label key={pairKey(g)} className={styles.row}>
      <input type="checkbox" checked={keys.has(pairKey(g))} disabled={keys.size>=2000&&!keys.has(pairKey(g))} onChange={e=>toggle(g,e.target.checked)} aria-label={label(g)}/>
      <span><strong>{programmeLabel(g)}</strong><span className={styles.count}>{g.programCode??'Chưa có mã'} · {g.programType??'Chưa có loại'} · Bắt đầu kỳ {g.startSemesterCode}</span></span>
     </label>)}</div>
     {!shown.length&&<p>{major?'Không có CTĐT phù hợp với bộ lọc.':'Chọn Ngành để xem danh sách CTĐT.'}</p>}
     <nav aria-label="Phân trang CTĐT" className={styles.actions}>
      <Button icon="previous" variant="secondary" aria-label="Trang CTĐT trước" disabled={page===0} onClick={()=>setPage(p=>p-1)}>Trang trước</Button>
      <span>Trang CTĐT {page+1} / {Math.max(1,Math.ceil(shown.length/20))}</span>
      <Button icon="next" variant="secondary" aria-label="Trang CTĐT sau" disabled={(page+1)*20>=shown.length} onClick={()=>setPage(p=>p+1)}>Trang sau</Button>
     </nav>
    </>}
   </>}
  </>}
 </fieldset>;
}
export function ScopeSummary({scope}:{scope:ScopeVersion|null}){
 if(!scope)return <section className={styles.summary}><h3>Phạm vi đã lưu</h3><p>Đợt cũ chưa có phạm vi. Chọn lại phạm vi và cấu hình nếu đợt còn cho phép sửa.</p></section>;
 return <section className={styles.summary} aria-label="Phạm vi đã lưu"><h3>Phạm vi đã lưu</h3><p>Phiên phạm vi {scope.revision} · {scope.groups.length} nhóm · {scope.mode==='all'?'Toàn bộ nhóm tại lúc lưu':'Các nhóm đã chọn'}</p>
  {scope.formatVersion!==3&&<p>Phạm vi cũ được giữ nguyên từ lúc lưu. Không tự chuyển sang Ngành/CTĐT hiện hành; cần chọn lại trước khi áp dụng cấu hình mới.</p>}
  <div className={styles.savedGroups}>{scope.formatVersion===1?scope.groups.map(g=><p key={g.cohortId+':'+g.majorId}>{g.cohortCode??'Khóa chưa có mã'} · {g.majorName??g.majorCode??'Ngành cũ chưa có tên'} · {g.studentCount} sinh viên nguồn</p>):scope.formatVersion===2?scope.groups.map(g=><p key={g.cohortId+':'+pairKey(g)}>{g.cohortCode??'Khóa chưa có mã'} · {majorLabel(g)} · {programmeLabel(g)} · {g.studentCount} sinh viên nguồn</p>):scope.groups.map(g=><p key={pairKey(g)}>{label(g)} · {g.studentCount} sinh viên nguồn</p>)}</div>
 </section>;
}

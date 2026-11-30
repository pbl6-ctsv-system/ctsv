import {useCallback,useEffect,useMemo,useRef,useState} from 'react';
import type {AuthClient} from '../../../shared/types/api';
import {Alert} from '../../../shared/ui/Alert';
import {errorMessage} from '../../../shared/api/error-message';
import {evidenceApi} from './api.mjs';
import {errorLabels} from './model.mjs';
import {EvidenceDashboard,EvidenceCreate} from './EvidenceDashboard';
import {EvidenceContext,EvidenceDuty} from './EvidenceContext';
import {EvidenceRequest} from './EvidenceRequest';
import type {Resource,Go,Run} from './types';
import css from './Evidence.module.css';
function route(){const q=new URLSearchParams(location.search);for(const [key,kind] of [['nghia-vu','duty'],['ngu-canh','context'],['yeu-cau','request']] as const){const id=q.get(key);if(id&&/^[1-9]\d*$/.test(id))return {kind,id};}return {kind:q.get('soan')==='moi'?'create':'dashboard',id:''};}
export function EvidenceWorkspace({client,own=false}:{client:AuthClient;own?:boolean}){
 const api=useMemo(()=>evidenceApi(client),[client]);const [where,setWhere]=useState(route);
 const [resource,setResource]=useState<Resource|null>(null),[loading,setLoading]=useState(true),[busy,setBusy]=useState(false),[error,setError]=useState(''),[notice,setNotice]=useState('');
 const [authorized,setAuthorized]=useState(false),[denied,setDenied]=useState(false),[reload,setReload]=useState(0);
 const flight=useRef(false),live=useRef(true);
 const failed=useCallback((e:unknown)=>{const problem=e as {status?:number;problem?:{code?:string};code?:string};setError(errorLabels[problem.problem?.code??problem.code??'']??errorMessage(e));if([401,403].includes(problem.status??0)){setDenied(true);setResource(null);}},[]);
 const run:Run=useCallback(async(action,message)=>{if(flight.current)return false;flight.current=true;setBusy(true);setError('');setNotice('');try{await action();if(live.current&&message)setNotice(message);return true;}catch(e){if(live.current)failed(e);return false;}finally{flight.current=false;if(live.current)setBusy(false);}},[failed]);
 const go:Go=useCallback((kind,id='')=>{const key={duty:'nghia-vu',context:'ngu-canh',request:'yeu-cau',create:'soan',dashboard:''}[kind];const query=key?'?'+new URLSearchParams({[key]:kind==='create'?'moi':id}):'';history.pushState(null,'',location.pathname+query);setWhere({kind,id});setResource(null);setError('');setNotice('');},[]);
 useEffect(()=>{live.current=true;const onPop=()=>{setWhere(route());setResource(null);setError('');};window.addEventListener('popstate',onPop);return()=>{live.current=false;window.removeEventListener('popstate',onPop);};},[]);
 useEffect(()=>{const abort=new AbortController();setLoading(true);setResource(null);void(async()=>{
  const access=await api.access(abort.signal);if(abort.signal.aborted)return;
  if(own?!access.student:!access.mghpSpecialist){setDenied(true);setAuthorized(false);return;}setAuthorized(true);setDenied(false);
  let path='';if(where.kind==='request')path='/minh-chung/yeu-cau/'+where.id;if(where.kind==='context')path='/ngu-canh-minh-chung/'+where.id;if(where.kind==='duty')path='/minh-chung/nghia-vu/'+where.id;
  if(path){const result=await api.read(path,abort.signal);if(!abort.signal.aborted)setResource(result);}
 })().catch(e=>{if(!abort.signal.aborted)failed(e);}).finally(()=>{if(!abort.signal.aborted)setLoading(false);});return()=>abort.abort();},[api,where.kind,where.id,own,reload,failed]);
 const props=resource?{client,api,resource,staff:!own,busy,run,go,changed:setResource}:null;
 return <section className={css.page} aria-busy={busy||loading}>
  <div className={css.head}><div><p className={css.muted}>MIỄN GIẢM HỌC PHÍ</p><h1>{own?'Yêu cầu cập nhật minh chứng':'Quản lý minh chứng và yêu cầu bổ sung'}</h1><p className={css.muted}>{own?'Chuẩn bị giấy theo yêu cầu và theo dõi kết quả xác minh.':'Theo dõi giấy tờ trên toàn MGHP · cập nhật hồ sơ đã công bố, giữ nguyên kết quả cũ.'}</p></div>
   {where.kind!=='dashboard'&&<button onClick={()=>go('dashboard')} disabled={busy}>← Về danh sách</button>}
  </div>
  {error&&<Alert>{error} {!denied&&<button onClick={()=>{setError('');setReload(n=>n+1);}}>Đọc lại dữ liệu</button>}</Alert>}
  {notice&&<p role="status" className={css.success}>{notice}</p>}
  {denied?<div className={css.card}><h2>Bạn chưa có quyền dùng chức năng này</h2><p>Liên hệ bộ phận quản trị nếu cần được cấp quyền phù hợp.</p></div>:loading?<p role="status">Đang mở dữ liệu minh chứng…</p>:authorized&&<>
   {where.kind==='dashboard'&&<EvidenceDashboard api={api} own={own} go={go} busy={busy} run={run} failed={failed}/>}
   {where.kind==='create'&&!own&&<EvidenceCreate api={api} go={go} busy={busy} run={run}/>}
   {props&&where.kind==='context'&&<EvidenceContext {...props}/>}
   {props&&where.kind==='duty'&&<EvidenceDuty {...props}/>}
   {props&&where.kind==='request'&&<EvidenceRequest {...props}/>}
  </>}
 </section>;
}

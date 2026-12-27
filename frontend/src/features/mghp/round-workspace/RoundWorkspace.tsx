import {useCallback,useEffect,useMemo,useState} from 'react';
import type {AuthClient} from '../../../shared/types/api';
import {apiJson,downloadBlob} from '../../../shared/api/http';
import {errorMessage} from '../../../shared/api/error-message';
import {Alert} from '../../../shared/ui/Alert';
import {Button} from '../../../shared/ui/Button';
import {Icon} from '../../../shared/ui/Icon';
import {createMghpClient} from '../api/authz-client.mjs';
import {ConfigurationPage} from '../ConfigurationPage';
import {ManagementWorkspace} from '../components/ManagementWorkspace';
import {loadRoundOptions} from '../filters/model.mjs';
import {roundSelectionFor} from '../filters/selection.mjs';
import {allowedRoundTabs,ROUND_WORKSPACE,roundLocationMemory,roundWorkspaceHref,roundWorkspaceRoute,roundRelatedHref} from './model.mjs';
import {RoundWorkspaceContext} from './context.mjs';
import styles from './RoundWorkspace.module.css';

function storage(){try{return window.sessionStorage;}catch{return null;}}
type Props={client:AuthClient;permissions:readonly string[];view:string;currentUrl:string;onNavigate:(href:string,replace?:boolean)=>void};
type BoundRound={id:string;semesterId:string;name:string;code:string;status:string;semesterName:string;academicYear:string|null};

/** UI orchestration only: each tab keeps its existing use cases, permissions and API transport. */
export function RoundWorkspace({client,permissions,view:entryView,currentUrl,onNavigate}:Props){
 const route=roundWorkspaceRoute(currentUrl),canonical=new URL(currentUrl,window.location.origin).pathname===ROUND_WORKSPACE;
 const tabs=allowedRoundTabs(permissions);
 const view=canonical?(route.roundId?route.view:tabs[0]?.view??'rounds'):entryView;
 const permitted=tabs.some(tab=>tab.view===view);
 const memory=useMemo(()=>roundLocationMemory(client,storage()),[client]);
 const resume=useMemo(()=>canonical&&!new URL(currentUrl,window.location.origin).search?memory.get(permissions):null,[canonical,currentUrl,memory,permissions]);
 const transport=useMemo(()=>createMghpClient(client,{scope:'QUAN_LY',permissions,view},{apiJson,downloadBlob}) as AuthClient,[client,permissions,view]);
 const contextKey=JSON.stringify([view,route.roundId,route.semesterId,permissions]);
 const query=new URL(currentUrl,window.location.origin).searchParams;
 const pageKey=[view,route.roundId,...['ho-so','quyen-huong','phien-ban','yeu-cau','van-ban'].map(key=>query.get(key)??'')].join(':');
 const [loaded,setLoaded]=useState<{key:string;round:BoundRound|null;error:string}|null>(null),[retry,setRetry]=useState(0);
 const round=loaded?.key===contextKey?loaded.round:null,error=loaded?.key===contextKey?loaded.error:'';
 const refreshRound=useCallback(()=>setRetry(value=>value+1),[]);
 const boundRound=useMemo(()=>round?{...round,onChanged:refreshRound}:null,[round,refreshRound]);
 useEffect(()=>{
  if(resume&&canonical&&!new URL(currentUrl,window.location.origin).search)onNavigate(roundWorkspaceHref(resume.view,{id:resume.roundId,semesterId:resume.semesterId}),true);
 },[resume,currentUrl,canonical,onNavigate]);
 useEffect(()=>{
  const abort=new AbortController();
  if(!route.roundId||route.error||!permitted)return;
  const scope=view==='signing'&&!permissions.includes('mghp.round.read')?'signing':'rounds';
  void loadRoundOptions(transport,scope,abort.signal).then(rows=>{
   if(abort.signal.aborted)return;
   const found=rows.find((item:BoundRound)=>item.id===route.roundId);
   if(!found||route.semesterId&&found.semesterId!==route.semesterId)throw new Error('Không tìm thấy đợt xét trong phạm vi được phép xem. Hãy chọn lại đợt xét.');
   setLoaded({key:contextKey,round:found,error:''});roundSelectionFor(transport)?.set(found.id);
   memory.set({view,roundId:found.id,semesterId:found.semesterId});
  }).catch(e=>{if(!abort.signal.aborted){setLoaded({key:contextKey,round:null,error:errorMessage(e)});memory.clear();}});
  return()=>abort.abort();
 },[transport,route.roundId,route.semesterId,route.error,permitted,view,permissions,memory,retry,contextKey]);
 function openRound(id:string){onNavigate(ROUND_WORKSPACE+'?'+new URLSearchParams({'dot-xet':id,buoc:'thong-tin'}));}
 function changeRound(){memory.clear();roundSelectionFor(transport)?.set('');onNavigate(ROUND_WORKSPACE+'?danh-sach=1');}
 if(route.error)return <Alert>Đường dẫn đợt xét không hợp lệ. <Button onClick={changeRound}>Chọn lại đợt xét</Button></Alert>;
 if(!permitted)return <Alert>Bạn chưa có quyền mở phần này của đợt xét.</Alert>;
 if(resume&&canonical&&!new URL(currentUrl,window.location.origin).search)return <p role="status">Đang mở lại đợt đang làm…</p>;
 if(!route.roundId)return <ConfigurationPage key={view} client={transport} view={view} onOpenRound={view==='rounds'?openRound:undefined}/>;
 return <ManagementWorkspace view="round-workspace"><section className={styles.workspace} aria-label="Không gian làm việc theo đợt MGHP">
  {error?<Alert>{error} <Button onClick={()=>setRetry(n=>n+1)}>Thử lại</Button><Button onClick={changeRound}>Chọn lại đợt xét</Button></Alert>:!round?<p role="status">Đang tải đợt xét…</p>:<>
   <header className={styles.header}><div><h1>{round.name||round.code}</h1><p>{[round.academicYear,round.semesterName].filter(Boolean).join(' · ')} <span className={styles.badge}>{({draft:'Bản nháp',open:'Đã công khai',closed:'Đã đóng nhận',completed:'Hoàn tất'} as Record<string,string>)[round.status]??round.status}</span></p></div><Button variant="secondary" onClick={changeRound}><Icon name="chevron-left" size={15}/>Đổi đợt xét</Button></header>
   <div className={styles.panel}>
    <nav className={styles.tabs} aria-label="Quy trình của đợt MGHP">{tabs.map(tab=><a key={tab.key} href={roundWorkspaceHref(tab.view,round)} aria-current={view===tab.view?'page':undefined} onClick={event=>{if(event.button===0&&!event.ctrlKey&&!event.metaKey&&!event.shiftKey&&!event.altKey){event.preventDefault();if(view!==tab.view)onNavigate(roundWorkspaceHref(tab.view,round));}}}>{tab.label}</a>)}</nav>
    <RoundWorkspaceContext.Provider value={boundRound}><div className={styles.body} onClickCapture={event=>{
     if(event.button!==0||event.ctrlKey||event.metaKey||event.shiftKey||event.altKey||event.defaultPrevented)return;
     const link=(event.target as HTMLElement).closest('a');
     if(!link||link.hasAttribute('download')||link.target==='_blank')return;
     const next=roundRelatedHref(link.getAttribute('href')??'',round);
     if(next){event.preventDefault();event.stopPropagation();onNavigate(next);}
    }}><ConfigurationPage key={pageKey} client={transport} view={view} embedded roundId={view==='rounds'?round.id:undefined}/></div></RoundWorkspaceContext.Provider>
   </div>
  </>}
 </section></ManagementWorkspace>;
}

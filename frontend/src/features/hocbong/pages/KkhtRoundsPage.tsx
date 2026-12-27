import pageLayout from '../components/HocBongPageLayout.module.css';
import {HocBongStatus} from '../components/HocBongStatus';
import {useHocBongAction} from '../access/HocBongPermissions';
import {useCallback,useEffect,useLayoutEffect,useRef,useState} from 'react';
import type {FeaturePageProps} from '../../../shared/types/module';
import {ApiError} from '../../../shared/auth/auth-client.mjs';
import {errorMessage} from '../../../shared/api/error-message';
import {HocBongButton as Button} from '../components/HocBongButton';
import {HocBongFeedback as Alert} from '../components/HocBongFeedback';
import {listGroupedRounds,readGroupedRound,readSemester} from '../api/grouped-rounds';
import {groupedLocation,roundScreenSearch,roundScreens,rememberedRoundSearch,rememberRoundSearch,forgetRoundSearch} from '../api/grouped-navigation.mjs';
import type {Page,Summary,Semester,RoundView} from '../types/grouped-round';
import {semesterLabel} from '../components/semester-label.mjs';
import {SemesterPicker,sourceReason} from '../components/SemesterPicker';
import {GroupedRoundForm,newGroupFormMemory,type GroupFormMemory} from '../components/GroupedRoundForm';
import {AppliedConfiguration} from '../components/RuleConfiguration';
import {RoundPreparation,type RoundScreen} from '../components/RoundPreparation';
import styles from './KkhtRoundsPage.module.css';
import palette from '../HocBongWorkspace.module.css';
import {usePageBreadcrumbs} from '../../../shared/ui/PageBreadcrumbs';
import {newCouncilMemory,type CouncilMemory} from '../components/HoiDong';
import {RoundNavigation} from '../components/RoundNavigation';
import type {FundMemory} from '../components/GroupFunds';
type Location={semesterId:string|null;roundId:string|null;screen:RoundScreen;error:string};
function location():Location{return groupedLocation(window.location.search) as Location;}
function navigationStorage(){try{return window.sessionStorage;}catch{return null;}}
function navigate(semesterId:string|null,roundId:string|null,replace=false){const u=new URL(window.location.href);for(const k of ['hocKyNguonId','hocKyId','dotXetId',...(roundId===u.searchParams.get('dotXetId')?[]:['lanXetId','manHinh'])])u.searchParams.delete(k);if(semesterId)u.searchParams.set('hocKyId',semesterId);if(roundId)u.searchParams.set('dotXetId',roundId);window.history[replace?'replaceState':'pushState'](null,'',u.pathname+u.search+u.hash);return location();}
const ignoreBusy=()=>{};
export function KkhtRoundsPage({client}:FeaturePageProps){
 const [entrySearch]=useState(()=>rememberedRoundSearch(navigationStorage(),client.accountId(),window.location.search));
 const [loc,setLoc]=useState<Location>(()=>groupedLocation(entrySearch) as Location),[revision,setRevision]=useState(0),[sourceRevision,setSourceRevision]=useState(0),[forbidden,setForbidden]=useState(false),[notice,setNotice]=useState('');
 useLayoutEffect(()=>{if(entrySearch!==window.location.search)window.history.replaceState(null,'',window.location.pathname+entrySearch+window.location.hash);},[entrySearch]);
 const [mode,setMode]=useState<'read'|'create'|'edit'>('read'),[semester,setSemester]=useState<{key:string;data:Semester|null;error:string;loading:boolean}|null>(null);
 const [fundBusy,setFundBusy]=useState(false),[runLocked,setRunLocked]=useState(false);
 const [detail,setDetail]=useState<{key:string;data:RoundView|null;error:string;loading:boolean}|null>(null),[list,setList]=useState<{key:string;data:Page<Summary>|null;error:string;loading:boolean}|null>(null);
 const [page,setPage]=useState(0);
 const listReturn=useRef<{semesterId:string|null;page:number}|null>(null);
 const councilMemories=useRef(new Map<string,CouncilMemory>());
 const fundMemories=useRef(new Map<string,FundMemory>());
 const lastRun=useRef<{roundId:string;runId:string}|null>(null);
 const memories=useRef(new Map<string,GroupFormMemory>()),editMemory=useRef(newGroupFormMemory()),heading=useRef<HTMLHeadingElement>(null),readback=useRef<AbortController|null>(null);
 const onForbidden=useCallback(()=>{forgetRoundSearch(navigationStorage(),client.accountId());setForbidden(true);},[client]),detailKey=JSON.stringify([loc.roundId,revision]),currentDetail=detail?.key===detailKey?detail:null;
 useEffect(()=>{if(!loc.error&&loc.roundId&&new URLSearchParams(window.location.search).get('manHinh')==='du-lieu-sinh-vien')window.history.replaceState(null,'',window.location.pathname+roundScreenSearch(window.location.search,'overview'));},[loc]);
 const round=currentDetail?.data?.round,requestedSemester=loc.semesterId??(loc.roundId===null?null:round?.semester.id),semesterKey=JSON.stringify([requestedSemester,sourceRevision]),currentSemester=semester?.key===semesterKey?semester:null;
 const source=currentSemester?.data??null,listKey=JSON.stringify([loc.semesterId,page,revision]),currentList=list?.key===listKey?list:null,mismatch=!!source&&!!round&&source.id!==round.semester.id;
 useEffect(()=>{if(!forbidden&&!loc.error&&!mismatch&&(!loc.roundId||round?.id===loc.roundId))rememberRoundSearch(navigationStorage(),client.accountId(),window.location.search);},[client,loc,round?.id,forbidden,mismatch]);
 useEffect(()=>{if(!loc.error&&new URLSearchParams(window.location.search).has('hocKyNguonId'))setLoc(navigate(loc.semesterId,loc.roundId,true));},[loc]);
 useEffect(()=>{const back=()=>{readback.current?.abort();setMode('read');setNotice('');setPage(0);setLoc(location());};window.addEventListener('popstate',back);return()=>{window.removeEventListener('popstate',back);readback.current?.abort();};},[]);
 useEffect(()=>{if(!loc.roundId||forbidden||loc.error||mode!=='read')return;const abort=new AbortController();setDetail({key:detailKey,data:null,error:'',loading:true});void readGroupedRound(client,loc.roundId,abort.signal).then(data=>{if(!abort.signal.aborted)setDetail({key:detailKey,data,error:'',loading:false});}).catch(e=>{if(!abort.signal.aborted){if(e instanceof ApiError&&e.status===403)onForbidden();setDetail({key:detailKey,data:null,error:errorMessage(e),loading:false});}});return()=>abort.abort();},[client,loc.roundId,loc.error,forbidden,mode,detailKey,onForbidden]);
 useEffect(()=>{if(forbidden||requestedSemester===undefined||loc.error)return;if(requestedSemester===null){setSemester({key:semesterKey,data:null,error:'',loading:false});return;}const abort=new AbortController();setSemester({key:semesterKey,data:null,error:'',loading:true});void readSemester(client,requestedSemester,abort.signal).then(data=>{if(!abort.signal.aborted){setSemester({key:semesterKey,data,error:'',loading:false});if(data&&loc.semesterId===null){setSemester({key:JSON.stringify([data.id,sourceRevision]),data,error:'',loading:false});setLoc(navigate(data.id,loc.roundId,true));}}}).catch(e=>{if(!abort.signal.aborted){if(e instanceof ApiError&&e.status===403)onForbidden();setSemester({key:semesterKey,data:null,error:errorMessage(e),loading:false});}});return()=>abort.abort();},[client,requestedSemester,sourceRevision,semesterKey,forbidden,loc.error,loc.semesterId,loc.roundId,onForbidden]);
 useEffect(()=>{if(forbidden||loc.roundId||loc.error||mode!=='read'||loc.semesterId!==null&&(!source||currentSemester?.error))return;const abort=new AbortController();setList({key:listKey,data:null,error:'',loading:true});void listGroupedRounds(client,loc.semesterId,{page,size:10},abort.signal).then(data=>{if(!abort.signal.aborted)setList({key:listKey,data,error:'',loading:false});}).catch(e=>{if(!abort.signal.aborted){if(e instanceof ApiError&&e.status===403)onForbidden();setList({key:listKey,data:null,error:errorMessage(e),loading:false});}});return()=>abort.abort();},[client,source?.id,currentSemester?.error,page,revision,listKey,loc.semesterId,loc.roundId,loc.error,mode,forbidden,onForbidden]);
 useEffect(()=>{if(round&&mode==='read'&&!mismatch)heading.current?.focus();},[round?.id,mode,mismatch,loc.screen]);
 const choose=useCallback((s:Semester|null)=>{readback.current?.abort();listReturn.current=null;setMode('read');setNotice('');setPage(0);setSourceRevision(n=>n+1);setLoc(navigate(s?.id??null,null));},[]);
 function select(id:string|null){readback.current?.abort();if(id!==loc.roundId)lastRun.current=null;setMode('read');setNotice('');if(id!==null){listReturn.current={semesterId:loc.semesterId,page};setLoc(navigate(source?.id??loc.semesterId,id));}else{const back=listReturn.current;listReturn.current=null;setPage(back?.page??0);setLoc(navigate(back?back.semesterId:source?.id??loc.semesterId,null));}}
 async function saved(view:RoundView){readback.current?.abort();const abort=new AbortController();readback.current=abort;try{const fresh=await readGroupedRound(client,view.round.id,abort.signal);if(abort.signal.aborted)return;memories.current.delete(fresh.round.semester.id);if(mode==='create')listReturn.current=null;setMode('read');setPage(0);setRevision(n=>n+1);setLoc(navigate(fresh.round.semester.id,fresh.round.id));setNotice('Đã lưu đợt xét và tải lại phạm vi, cấu hình.');}catch(e){if(e instanceof ApiError&&e.status===403)onForbidden();throw e;}}
 function memory(){if(!source)return newGroupFormMemory();if(!memories.current.has(source.id))memories.current.set(source.id,newGroupFormMemory());return memories.current.get(source.id)!;}
 function screen(next:RoundScreen,runId:string|null=null,replace=false){
  const current=new URLSearchParams(window.location.search),currentRun=current.get('lanXetId');
  if(!loc.error&&loc.roundId&&current.get('dotXetId')===loc.roundId&&currentRun)lastRun.current={roundId:loc.roundId,runId:currentRun};
  const selected=runId??(lastRun.current?.roundId===loc.roundId?lastRun.current.runId:null);
  const search=roundScreenSearch(window.location.search,next,selected);window.history[replace?'replaceState':'pushState'](null,'',window.location.pathname+search);setMode('read');setNotice('');setLoc(location());
 }
 function councilMemory(runId:string){const key=client.accountId()+':'+round!.id+':'+runId;if(!councilMemories.current.has(key))councilMemories.current.set(key,newCouncilMemory());return councilMemories.current.get(key)!;}
 function fundMemory(id:string){if(!fundMemories.current.has(id))fundMemories.current.set(id,{unknownGroupKey:null});return fundMemories.current.get(id)!;}
 const subview=!forbidden&&!loc.error&&!mismatch&&round?.inputModel==='GROUPED'&&loc.screen!=='overview';
 usePageBreadcrumbs(subview?[{label:'Học bổng'},{label:'Đợt xét KKHT',href:window.location.pathname+roundScreenSearch(window.location.search,'overview'),onSelect:()=>screen('overview')},{label:roundScreens[loc.screen]}]:null);
 const canCreate=useHocBongAction(currentList?.data,'round.create','hocbong.kkht.round.manage'),canUpdate=useHocBongAction(round,'round.update','hocbong.kkht.round.manage');
 const data=currentList?.data,loading=!currentList||currentList.loading,sourceLoading=!loc.error&&requestedSemester!==null&&(requestedSemester===undefined||!currentSemester||currentSemester.loading);
 return <div className={`${styles.workspace} ${palette.workspace}`}>
  {notice&&<p role="status">{notice}</p>}
  {forbidden?<Alert>Bạn không có quyền truy cập các đợt xét KKHT. Vui lòng kiểm tra lại quyền hoặc đăng nhập lại.</Alert>:<>
   {mode==='read'&&loc.roundId&&!loc.error&&(sourceLoading||currentSemester?.error||source&&!source.selectable)&&<section className={styles.content} aria-label="Học kỳ đang xét">
    {sourceLoading&&<p role="status">Đang xác định học kỳ xét…</p>}{(loc.error||currentSemester?.error)&&<Alert>{loc.error||currentSemester?.error}</Alert>}
    {currentSemester&&!currentSemester.loading&&!currentSemester.error&&!source&&<p>Đang xem tất cả học kỳ. Chọn học kỳ khi cần tạo đợt xét mới.</p>}
    {source&&!source.selectable&&<Alert>{sourceReason(source)}</Alert>}
    {source&&<p>Học kỳ đang xét: {semesterLabel(source)}</p>}
   </section>}
   {mode==='create'&&source?<GroupedRoundForm canWrite={canCreate} client={client} semester={source} memory={memory()} onSaved={saved} onCancel={()=>setMode('read')} onForbidden={onForbidden}/>
    :mode==='edit'&&source&&currentDetail?.data?<GroupedRoundForm canWrite={canUpdate} client={client} semester={source} initial={currentDetail.data} memory={editMemory.current} onSaved={saved} onCancel={()=>setMode('read')} onForbidden={onForbidden}/>
    :loc.roundId&&!loc.error?<section className={styles.content} aria-label="Chi tiết đợt xét">
     <div className={styles.roundHeader} data-hb-round-header><div className={styles.roundContext}>{round&&!mismatch&&<h1 ref={heading} tabIndex={-1}>{round.name}</h1>}<div className={`${styles.toolbar} ${styles.roundActions}`}><Button icon="back" variant="secondary" disabled={fundBusy} onClick={()=>select(null)}>Quay lại danh sách</Button><Button icon="reload" variant="secondary" disabled={currentDetail?.loading||fundBusy} onClick={()=>{setRevision(n=>n+1);setSourceRevision(n=>n+1);}}>Tải lại</Button>
      {canUpdate&&(loc.screen==='pham-vi-cau-hinh'||round?.inputModel!=='GROUPED')&&round?.status==='draft'&&source?.selectable&&!mismatch&&(round.inputModel==='GROUPED'||round.upgradeable)&&<Button icon="edit" disabled={fundBusy||runLocked} onClick={()=>{editMemory.current=newGroupFormMemory();setNotice('');setMode('edit');}}>{round.inputModel==='GROUPED'?'Sửa phạm vi và cấu hình':'Chọn lại nhóm và cấu hình'}</Button>}
     </div></div>
     {round&&!mismatch&&round.inputModel==='GROUPED'&&<RoundNavigation screen={loc.screen} onNavigate={screen} selectedRunId={lastRun.current?.roundId===round.id?lastRun.current.runId:null} scopeChanged={round.status==='draft'&&round.scope.groups.some(g=>g.membershipChanged||g.deleted)}/>}
     </div>
     {(!currentDetail||currentDetail.loading)&&<p role="status">Đang tải chi tiết đợt xét…</p>}{currentDetail?.error&&<Alert>{currentDetail.error}</Alert>}
     {mismatch?<Alert>Đợt xét không thuộc học kỳ đã chọn. Hãy quay lại danh sách và chọn đúng học kỳ.</Alert>:round&&<>
      {round.inputModel==='GROUPED'?<RoundPreparation screen={loc.screen} onNavigate={screen} councilMemory={councilMemory} fundMemory={fundMemory(round.id)} key={round.id+':'+currentDetail!.data!.etag} client={client} round={round} etag={currentDetail!.data!.etag} onReload={()=>setRevision(n=>n+1)} onForbidden={onForbidden} onBusy={setFundBusy} onRunLocked={setRunLocked}/>:loc.screen!=='overview'?<><Alert>Đợt dùng phạm vi cũ; hãy quay về tổng quan để xem lịch sử đã lưu.</Alert><Button icon="home" variant="secondary" onClick={()=>screen('overview')}>Tổng quan đợt</Button></>:<><AppliedConfiguration client={client} round={{...round,inputRevision:0}} onForbidden={onForbidden}/><h3>Phạm vi đã lưu</h3><p>Đây là đợt dùng phạm vi cũ. Dữ liệu lịch sử được giữ nguyên.{round.upgradeable?' Có thể chọn lại đầy đủ nhóm để tiếp tục.':' Đợt này chỉ đọc; không tự đổi học kỳ hoặc phạm vi cũ.'}</p><ul>{round.groups.map((g,i)=><li key={i}>{g.label}</li>)}</ul></>}
     </>}
    </section>
    :<section className={styles.content} aria-label="Danh sách đợt xét">
     <header data-hb-page-header><h1>Danh sách đợt xét</h1><p>Xem các đợt mới nhất hoặc chọn học kỳ để quản lý phạm vi, quỹ và kết quả học bổng.</p></header>
     <div className={pageLayout.collection} data-hb-collection><div className={styles.listToolbar} data-hb-collection-controls data-hb-filter-panel role="group" aria-label="Học kỳ và thao tác đợt xét">
      <div className={styles.semesterControl}><SemesterPicker compact client={client} value={source} onChange={choose} disabled={false} refresh={0} onBusy={ignoreBusy} onForbidden={onForbidden}/></div>
      <div className={styles.listActions}>
      {loc.semesterId&&<Button icon="filterClear" variant="secondary" onClick={()=>choose(null)}>Tất cả học kỳ</Button>}
      <Button variant="secondary" className={styles.reloadButton} aria-label="Làm mới danh sách" hint="Tải lại đợt xét và trạng thái học kỳ từ hệ thống." disabled={sourceLoading||!!loc.error} onClick={()=>{setRevision(n=>n+1);setSourceRevision(n=>n+1);}}><svg width="20" height="20" viewBox="0 0 24 24" fill="none" stroke="currentColor" strokeWidth="1.8" strokeLinecap="round" strokeLinejoin="round" aria-hidden="true"><path d="M20 5v6h-6M20 11a8 8 0 1 0-2.3 6.7"/></svg></Button>
      {canCreate&&<Button icon="create" disabled={!source?.selectable||sourceLoading||!!loc.error} onClick={()=>{setMode('create');setNotice('');}}>Tạo đợt xét</Button>}
      </div>
     </div>
     {sourceLoading&&<p role="status">Đang xác định học kỳ xét…</p>}{(loc.error||currentSemester?.error)&&<Alert>{loc.error||currentSemester?.error}</Alert>}
     {currentSemester&&!currentSemester.loading&&!currentSemester.error&&!source&&<p>Chọn học kỳ để xem hoặc tạo đợt xét.</p>}
     {source&&!source.selectable&&<Alert>{sourceReason(source)}</Alert>}
     {loading&&!sourceLoading&&!currentSemester?.error&&<p role="status">Đang tải danh sách đợt xét…</p>}{currentList?.error&&<Alert>{currentList.error}</Alert>}
     {data&&<><p role="status">{data.totalElements} đợt xét · Mới nhất trước · Tối đa 10 đợt mỗi trang</p>{data.items.length===0?<p>Chưa có đợt xét phù hợp.</p>:<div className={styles.tableScroll} role="region" aria-label="Danh sách đợt xét KKHT" tabIndex={0}>
      <table className={styles.table}><thead><tr><th scope="col">Đợt</th><th scope="col">Tên đợt xét</th><th scope="col">Trạng thái</th><th scope="col">Phạm vi</th><th scope="col">Thao tác</th></tr></thead><tbody>{data.items.map(r=><tr key={r.id}><td>{r.number}</td><td className={styles.roundName}>{r.name}</td><td><HocBongStatus tone={r.status==='draft'?'warning':r.status==='confirmed'?'success':'info'}>{({draft:'Nháp',reviewing:'Đang kiểm tra',confirmed:'Đã xác nhận'} as Record<string,string>)[r.status]??'Chưa xác định'}</HocBongStatus></td><td>{r.inputModel==='GROUPED'?'Theo nhóm CTĐT đã cấu hình':'Phạm vi cũ'}</td><td><Button variant="secondary" aria-label={`Xem chi tiết ${r.name}`} onClick={()=>select(r.id)}>Xem chi tiết</Button></td></tr>)}</tbody></table>
     </div>}<nav className={styles.pagination} aria-label="Phân trang đợt xét"><Button icon="previous" variant="secondary" disabled={page===0||loading} onClick={()=>setPage(n=>n-1)}>Trang trước</Button><span>Trang {page+1} / {Math.max(1,Math.ceil(data.totalElements/data.size))}</span><Button icon="next" variant="secondary" disabled={loading||(page+1)*data.size>=data.totalElements||(page+1)*data.size>100000} onClick={()=>setPage(n=>n+1)}>Trang sau</Button></nav></>}</div>
    </section>}
  </>}
 </div>;
}

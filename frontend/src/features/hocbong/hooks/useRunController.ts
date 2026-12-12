import {useEffect,useRef,useState} from 'react';
import type {AuthClient} from '../../../shared/types/api';
import {ApiError} from '../../../shared/auth/auth-client.mjs';
import {readCurrentAccount} from '../../auth';
import {readRunContext,listRuns,readRun,submitRun,lookupRun,activeRun} from '../api/runs';
import {saveIntent,loadIntent,clearIntent,selectedRun,pollDelay} from '../api/run-session.mjs';
import type {Run,RunContext,RunIntent} from '../types/run';
import type {Page} from '../types/grouped-round';
export function runMessage(e:unknown){
 const codes:Record<string,string>={VERSION_CONFLICT:'Đợt đã thay đổi. Hãy tải lại ngữ cảnh chạy và đối chiếu trước khi xác nhận.',PREPARED_DATA_CHANGED:'Dữ liệu hoặc cấu hình đã thay đổi. Hãy tải lại chi tiết, đối chiếu phạm vi và quỹ trước lần xét mới.',FUND_DATA_NOT_READY:'Cần xem trước và xác nhận quỹ của các nhóm trước khi chạy.',ROUND_RUN_ACTIVE:'Đã có một lần xét đang xử lý. Hãy tải lại để theo dõi lần đó.',SCOPE_SOURCE_CHANGED:'Nhóm CTĐT đã thay đổi. Hãy kiểm tra phạm vi, cập nhật và xác nhận lại quỹ trước khi chạy.',SCOPE_GROUP_UNAVAILABLE:'Có nhóm đang được xét hoặc đã thuộc đợt khác. Hãy đối chiếu phạm vi.',PREPARED_DATA_NOT_READY:'Dữ liệu cần dùng còn thiếu hoặc chưa hợp lệ. Cần bổ sung hoặc sửa dữ liệu tại nguồn rồi thử chạy lại.',RUN_ENGINE_UNAVAILABLE:'Bộ xử lý chưa sẵn sàng. Có thể tải lại ngữ cảnh sau.',ROUND_NOT_EDITABLE:'Đợt hiện chỉ đọc. Lịch sử và kết quả đã lưu vẫn được giữ.',FORBIDDEN:'Bạn không còn quyền sử dụng chức năng Học bổng.',UNAUTHENTICATED:'Phiên đăng nhập đã kết thúc. Vui lòng đăng nhập lại.',KEY_REUSED:'Yêu cầu này đã có nội dung khác. Hãy kiểm tra lịch sử; không gửi yêu cầu mới để thay thế.'};
 return e instanceof ApiError?codes[e.code]??'Chưa đọc được trạng thái từ máy chủ. Lần xét không bị kết luận thất bại vì lỗi kết nối.':e instanceof TypeError||e instanceof DOMException?'Chưa kết nối được máy chủ. Hãy tải lại trạng thái.':e instanceof Error?e.message:'Chưa kết nối được máy chủ. Hãy tải lại trạng thái.';
}
type Props={client:AuthClient;roundId:string;etag:string;onForbidden:()=>void;onReload:()=>void;onBusy:(b:boolean)=>void;onSelect:(id:string,replace?:boolean)=>void;tracking?:boolean;screenKey?:string};
export function useRunController({client,roundId,etag,onForbidden,onReload,onBusy,onSelect,tracking=true,screenKey='chay-xet'}:Props){
 const [context,setContext]=useState<RunContext|null>(null),[history,setHistory]=useState<Page<Run>|null>(null),[historyPage,setHistoryPage]=useState(0),[contextTick,setContextTick]=useState(0),[pollTick,setPollTick]=useState(0);
 const [selected,setSelected]=useState<string|null>(null),[run,setRun]=useState<Run|null>(null),[error,setError]=useState(''),[pollError,setPollError]=useState(''),[loading,setLoading]=useState(true),[busy,setBusy]=useState(false),[intent,setIntent]=useState<RunIntent|null>(null),[retryAllowed,setRetryAllowed]=useState(false),[confirm,setConfirm]=useState(false);
 const account=useRef<string|null>(null),pending=useRef(false),alive=useRef(true),callbacks=useRef({onForbidden,onReload,onBusy,onSelect,tracking}),refreshAfter=useRef(false),syncedTerminal=useRef<string|null>(null);callbacks.current={onForbidden,onReload,onBusy,onSelect,tracking};
 function choose(key:string){if(callbacks.current.tracking)callbacks.current.onSelect(key);setSelected(key);setRun(null);setPollError('');}
 useEffect(()=>{alive.current=true;const back=()=>{try{setSelected(selectedRun(window.location.search));setRun(null);}catch(e){setError(runMessage(e));}};window.addEventListener('popstate',back);return()=>{alive.current=false;window.removeEventListener('popstate',back);callbacks.current.onBusy(false);};},[]);
 useEffect(()=>{callbacks.current.onBusy(loading||busy||intent!==null||!!run&&activeRun(run)||context?.activeRunId!==null&&context?.activeRunId!==undefined);},[loading,busy,intent,run,context]);
 useEffect(()=>{if(!tracking||!selected)return;const u=new URL(window.location.href);if(u.searchParams.get('dotXetId')===roundId&&!u.searchParams.has('lanXetId')){callbacks.current.onSelect(selected,true);}},[selected,roundId,tracking]);
 useEffect(()=>{
  const abort=new AbortController();setLoading(true);setHistory(null);setError('');setConfirm(false);
  void Promise.all([readRunContext(client,roundId,abort.signal),tracking?listRuns(client,roundId,historyPage,abort.signal):Promise.resolve(null),readCurrentAccount(client)]).then(async([ctx,rows,me])=>{
   if(abort.signal.aborted)return;if(typeof me.accountId!=='string'||!me.accountId)throw new Error('Chưa xác định được tài khoản thao tác. Vui lòng đăng nhập lại.');account.current=me.accountId;
   setContext(ctx);setHistory(rows);let saved:RunIntent|null=null;try{saved=loadIntent(sessionStorage,me.accountId,roundId);}catch(e){setError(runMessage(e));}
   setIntent(saved);setRetryAllowed(false);
   if(tracking)setSelected(current=>selectedRun(window.location.search)??current??ctx.activeRunId??ctx.latestRunId);
   if(ctx.roundEtag!==etag&&!saved)callbacks.current.onReload();
  }).catch(e=>{if(!abort.signal.aborted){if(e instanceof ApiError&&e.status===403)callbacks.current.onForbidden();setError(runMessage(e));}}).finally(()=>{if(!abort.signal.aborted)setLoading(false);});
  return()=>abort.abort();
 },[client,roundId,etag,contextTick,historyPage,tracking,screenKey]);
 useEffect(()=>{
  setRun(null);setPollError('');if(!tracking||!selected)return;let stopped=false,flight=false,failures=0,timer:ReturnType<typeof setTimeout>|undefined,abort:AbortController|null=null;
  async function tick(){
   if(stopped||flight||document.hidden||!navigator.onLine)return;clearTimeout(timer);flight=true;abort=new AbortController();let delay=2000;
   try{const next=await readRun(client,roundId,selected!,abort.signal);if(stopped||abort.signal.aborted)return;setRun(next);setPollError('');failures=0;delay=pollDelay(next);
    if(activeRun(next))refreshAfter.current=true;else stopped=true;
   }catch(e){if(stopped||abort.signal.aborted)return;setPollError(runMessage(e));failures++;delay=pollDelay({nextPollAfterSeconds:2},failures);if(e instanceof ApiError&&[401,403,404].includes(e.status)){stopped=true;if(e.status===403)callbacks.current.onForbidden();}}
   finally{flight=false;if(!stopped&&!document.hidden&&navigator.onLine)timer=setTimeout(()=>void tick(),delay);}
  }
  function wake(){clearTimeout(timer);if(document.hidden||!navigator.onLine){abort?.abort();if(!navigator.onLine)setPollError('Mất kết nối. Máy chủ vẫn tiếp tục chạy; kết nối lại để đọc trạng thái.');}else void tick();}
  document.addEventListener('visibilitychange',wake);window.addEventListener('online',wake);window.addEventListener('offline',wake);void tick();
  return()=>{stopped=true;clearTimeout(timer);abort?.abort();document.removeEventListener('visibilitychange',wake);window.removeEventListener('online',wake);window.removeEventListener('offline',wake);};
 },[client,roundId,selected,pollTick,tracking]);
 useEffect(()=>{
  if(!run||activeRun(run)||syncedTerminal.current===run.id)return;
  if(refreshAfter.current||context?.activeRunId===run.id||history?.items.some(x=>x.id===run.id&&activeRun(x))){syncedTerminal.current=run.id;refreshAfter.current=false;setContextTick(n=>n+1);callbacks.current.onReload();}
 },[run,context,history]);
 function forget(){if(account.current)clearIntent(sessionStorage,account.current,roundId);setIntent(null);setRetryAllowed(false);}
 async function send(current:RunIntent){
  if(pending.current)return;pending.current=true;setBusy(true);setError('');setConfirm(false);setRetryAllowed(false);
  try{const ack=await submitRun(client,roundId,current.command,current.tag);if(!alive.current)return;forget();refreshAfter.current=true;choose(ack.id);setContextTick(n=>n+1);}
  catch(e){if(!alive.current)return;if(e instanceof ApiError&&e.status<500&&![401,403].includes(e.status)&&e.code!=='KEY_REUSED'){forget();setContext(null);setError(runMessage(e));}else{setIntent(current);setError('Chưa xác nhận được yêu cầu đã lưu. Hãy kiểm tra yêu cầu đã gửi; hệ thống không tự gửi lại hoặc tạo lần xét khác.');if(e instanceof ApiError&&e.status===403)callbacks.current.onForbidden();}}
  finally{pending.current=false;if(alive.current)setBusy(false);}
 }
 function start(){if(!context?.canStart||!context.fundRevision||!account.current||intent||pending.current)return;
  const current:RunIntent={accountId:account.current,roundId,tag:context.roundEtag,command:{requestId:crypto.randomUUID(),contextRevision:context.contextRevision,fundRevision:context.fundRevision}};
  try{saveIntent(sessionStorage,current);setIntent(current);void send(current);}catch{setError('Không lưu được thông tin phục hồi trong phiên trình duyệt. Chưa gửi lệnh chạy; hãy cho phép bộ nhớ phiên rồi thử lại.');}
 }
 async function recover(){if(!intent||pending.current)return;pending.current=true;setBusy(true);setError('');
  try{const ack=await lookupRun(client,roundId,intent.command.requestId);if(!alive.current)return;if(ack){forget();refreshAfter.current=true;choose(ack.id);setContextTick(n=>n+1);}else{setRetryAllowed(true);setError('Chưa tìm thấy yêu cầu đã hoàn tất. Có thể máy chủ vẫn đang xử lý. Hãy kiểm tra lại hoặc chủ động gửi lại đúng yêu cầu này.');}}
  catch(e){if(alive.current){setError(runMessage(e));if(e instanceof ApiError&&e.status===403)callbacks.current.onForbidden();}}finally{pending.current=false;if(alive.current)setBusy(false);}
 }
 return{context,history,historyPage,setHistoryPage,selected,run,error,pollError,loading,busy,intent,retryAllowed,confirm,setConfirm,choose,start,recover,replay:()=>intent&&retryAllowed&&send(intent),reload:()=>setContextTick(n=>n+1),readStatus:()=>setPollTick(n=>n+1)};
}

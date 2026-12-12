import {useEffect,useRef,useState} from 'react';
import type {AuthClient} from '../../../shared/types/api';
import {ApiError} from '../../../shared/auth/auth-client.mjs';
import {readCurrentAccount} from '../../auth';
import {confirmExport,lookupExport,saveSelection,downloadExport} from '../api/ban-xuat';
import {storeExportIntent,restoreExportIntent,removeExportIntent} from '../api/export-selection.mjs';
import type {ExportIntent,ExportRecord,SelectionInput} from '../types/ban-xuat';
export function exportMessage(e:unknown){
 const messages:Record<string,string>={PREPARED_DATA_CHANGED:'Đầu vào hoặc quỹ đã thay đổi. Hãy trở về lần xét, đối chiếu và chạy lại nếu cần. Bản xuất cũ vẫn tải được trong lịch sử.',VERSION_CONFLICT:'Phiên kết quả không còn phù hợp để xác nhận mới. Hãy mở lại lần xét và đối chiếu.',ROUND_NOT_EDITABLE:'Đợt hiện chỉ đọc. Bạn vẫn có thể tải các bản xuất đã xác nhận.',ROUND_RUN_ACTIVE:'Đang có lần xét xử lý. Chờ hoàn tất và mở kết quả cần xuất.',RESULT_NOT_AVAILABLE:'Lần xét chưa có kết quả hoàn tất để xuất.',RESULT_INTEGRITY_FAILED:'Chưa xác minh được dữ liệu của phiên này. Chưa thể xuất; hãy liên hệ người quản trị.',KEY_REUSED:'Mã yêu cầu đã có nội dung khác. Hãy kiểm tra lịch sử; chưa tạo yêu cầu thay thế.',FORBIDDEN:'Bạn không còn quyền xuất danh sách Học bổng.',DEPENDENCY_UNAVAILABLE:'Máy chủ chưa xử lý được. Bạn có thể thử lại đúng yêu cầu hoặc tải lại bản đã xác nhận.'};
 return e instanceof ApiError?messages[e.code]??'Chưa hoàn tất thao tác. Hãy kiểm tra kết nối và thử lại.':e instanceof TypeError||e instanceof DOMException?'Chưa kết nối được máy chủ. Hãy kiểm tra lại yêu cầu đã gửi.':e instanceof Error?e.message:'Chưa hoàn tất thao tác.';
}
export function useExportController(client:AuthClient,roundId:string,runId:string,onForbidden:()=>void){
 const [ready,setReady]=useState(false),[readReady,setReadReady]=useState(false),[intent,setIntent]=useState<ExportIntent|null>(null),[busy,setBusy]=useState(false),[error,setError]=useState(''),[last,setLast]=useState<ExportRecord|null>(null),[notice,setNotice]=useState(''),[historyTick,setHistoryTick]=useState(0),[retryAllowed,setRetryAllowed]=useState(false);
 const alive=useRef(true),account=useRef<string|null>(null),generation=useRef<number>(0),flight=useRef(false),forbidden=useRef(onForbidden);forbidden.current=onForbidden;
 const valid=()=>alive.current&&generation.current===client.sessionGeneration()&&account.current===client.accountId();
 useEffect(()=>{alive.current=true;let stopped=false;setReady(false);
  void readCurrentAccount(client).then(me=>{if(stopped)return;if(typeof me.accountId!=='string'||!me.accountId)throw new Error('Chưa xác định được tài khoản thao tác.');account.current=me.accountId;generation.current=client.sessionGeneration();setReadReady(true);try{setIntent(restoreExportIntent(sessionStorage,me.accountId,roundId,runId) as ExportIntent|null);setReady(true);}catch{setError('Chưa đọc được thông tin phục hồi trong phiên. Chưa thể xác nhận mới; bạn vẫn tải được bản cũ từ lịch sử.');}}).catch(e=>{if(!stopped){setError(exportMessage(e));if(e instanceof ApiError&&e.status===403)forbidden.current();}});
  const end=client.onSessionEnded(()=>{setReady(false);setReadReady(false);setIntent(null);setLast(null);setNotice('');});
  return()=>{stopped=true;alive.current=false;end();};
 },[client,roundId,runId]);
 function fail(e:unknown){if(!valid())return;setError(exportMessage(e));if(e instanceof ApiError&&e.status===403)forbidden.current();}
 async function download(record:ExportRecord){if(flight.current||!readReady||!valid())return;flight.current=true;setBusy(true);setError('');setNotice('Đang tạo Excel từ bản đã xác nhận…');try{const file=await downloadExport(client,roundId,runId,record.id);if(!valid())return;const url=URL.createObjectURL(file.blob),a=document.createElement('a');a.href=url;a.download=file.filename;document.body.appendChild(a);a.click();a.remove();setTimeout(()=>URL.revokeObjectURL(url),1000);setNotice('Đã gửi tệp của bản xuất #'+record.id+' tới trình duyệt. Kiểm tra mục tải xuống để nhận file.');}catch(e){if(valid())setNotice('Bản xuất #'+record.id+' đã được lưu. Bạn có thể tải lại đúng bản này.');fail(e);}finally{flight.current=false;if(alive.current)setBusy(false);}}
 function complete(record:ExportRecord){if(!valid())return;removeExportIntent(sessionStorage,account.current!,roundId,runId);setIntent(null);setRetryAllowed(false);setLast(record);setHistoryTick(n=>n+1);setNotice('Đã xác nhận bản xuất #'+record.id+'.');}
 async function send(current:ExportIntent){if(flight.current||!valid())return;flight.current=true;setBusy(true);setError('');setRetryAllowed(false);let next=current;
  try{
   if(!next.selectionId){const saved=await saveSelection(client,roundId,runId,{...next.input,requestId:next.selectionRequestId});if(!valid())return;next={...next,selectionId:saved.id};storeExportIntent(sessionStorage,next);setIntent(next);}
   if(!valid())return;
   const record=await confirmExport(client,roundId,runId,{requestId:next.exportRequestId,selectionId:next.selectionId!},next.input.resultHash);if(!valid())return;complete(record);
   flight.current=false;await download(record);
  }catch(e){if(!valid())return;
   if(e instanceof ApiError&&e.status<500&&![401,403].includes(e.status)&&e.code!=='KEY_REUSED'){try{removeExportIntent(sessionStorage,account.current!,roundId,runId);setIntent(null);}catch{/* Keep the original command if storage is unavailable. */}fail(e);}
   else{setIntent(next);setRetryAllowed(!next.selectionId);setError('Chưa rõ yêu cầu đã lưu hay chưa. Hãy kiểm tra yêu cầu đã gửi; không xác nhận bản mới khi chưa rõ kết quả.');if(e instanceof ApiError&&e.status===403)forbidden.current();}
  }finally{flight.current=false;if(alive.current)setBusy(false);}
 }
 function start(input:SelectionInput){if(!ready||intent||flight.current||!valid())return;
  const next:ExportIntent={accountId:account.current!,roundId,runId,input:structuredClone(input),selectionRequestId:crypto.randomUUID(),exportRequestId:crypto.randomUUID(),selectionId:null};
  try{storeExportIntent(sessionStorage,next);setIntent(next);void send(next);}catch{setError('Không lưu được thông tin phục hồi trong phiên. Chưa gửi yêu cầu; hãy cho phép bộ nhớ phiên rồi thử lại.');}
 }
 async function recover(){if(!intent||flight.current||!valid())return;if(!intent.selectionId){setRetryAllowed(true);setError('Lựa chọn có thể đã lưu. Hãy gửi lại đúng yêu cầu này để nhận phiên cũ rồi tiếp tục xác nhận bản xuất.');return;}
  flight.current=true;setBusy(true);setError('');setRetryAllowed(false);try{const record=await lookupExport(client,roundId,runId,intent.exportRequestId);if(!valid())return;if(record){if(record.selectionId!==intent.selectionId)throw new Error('Bản xuất không khớp lựa chọn đã xác nhận. Hãy kiểm tra lịch sử.');complete(record);}else{setRetryAllowed(true);setError('Chưa tìm thấy bản xuất đã hoàn tất. Máy chủ có thể vẫn xử lý; kiểm tra lại hoặc gửi lại đúng yêu cầu này.');}}catch(e){fail(e);}finally{flight.current=false;if(alive.current)setBusy(false);}
 }
 return{ready,intent,busy,error,last,notice,historyTick,retryAllowed,start,recover,replay:()=>intent&&retryAllowed&&send(intent),download};
}

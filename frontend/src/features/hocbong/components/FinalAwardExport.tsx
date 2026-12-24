import {useEffect,useRef,useState} from 'react';
import type {AuthClient} from '../../../shared/types/api';
import {ApiError} from '../../../shared/auth/auth-client.mjs';
import {downloadFinalAwards,readFinalAwardsStatus} from '../api/final-award-export';
import {reviewMessage} from '../hooks/useReviewCommand';
import {HocBongButton as Button} from './HocBongButton';
import {Alert} from '../../../shared/ui/Alert';

export function FinalAwardExport({client,roundId,runId,revisionId,groupId,blocked,refresh,onForbidden}:{client:AuthClient;roundId:string;runId:string;revisionId:string;groupId:string;blocked:boolean;refresh:number;onForbidden:()=>void}){
 const [ready,setReady]=useState(false),[busy,setBusy]=useState(false),[error,setError]=useState(''),[notice,setNotice]=useState('');
 const flight=useRef(false),abort=useRef<AbortController|null>(null),generation=useRef(0);
 useEffect(()=>{
  const a=new AbortController();const current=++generation.current;setReady(false);setError('');setNotice('');setBusy(false);flight.current=false;
  void readFinalAwardsStatus(client,roundId,runId,revisionId,a.signal).then(confirmed=>{if(!a.signal.aborted&&generation.current===current)setReady(confirmed);}).catch(e=>{if(!a.signal.aborted)setError(reviewMessage(e));});
  const off=client.onSessionEnded(()=>{a.abort();abort.current?.abort();setReady(false);setNotice('');});
  return()=>{a.abort();abort.current?.abort();off();};
 },[client,roundId,runId,revisionId,refresh]);
 useEffect(()=>()=>{abort.current?.abort();},[groupId,blocked]);
 async function download(){
  if(!ready||blocked||flight.current)return;
  const a=new AbortController(),current=generation.current,account=client.accountId(),session=client.sessionGeneration();abort.current=a;flight.current=true;setBusy(true);setError('');setNotice('');
  const valid=()=>!a.signal.aborted&&current===generation.current&&account===client.accountId()&&session===client.sessionGeneration();
  try{
   const file=await downloadFinalAwards(client,roundId,runId,revisionId,groupId||undefined,a.signal);if(!valid())return;
   const url=URL.createObjectURL(file.blob);try{const link=document.createElement('a');link.href=url;link.download=file.filename;document.body.appendChild(link);link.click();link.remove();}finally{setTimeout(()=>URL.revokeObjectURL(url),1000);}
   setNotice('Đã gửi tệp '+file.filename+' tới trình duyệt.');
  }catch(e){if(valid()){setError(e instanceof ApiError&&e.code==='REVIEW_NOT_CONFIRMED'?'Phiên Hội đồng này chưa được Phó phòng xác nhận. Hãy đối chiếu trạng thái mới.':reviewMessage(e));if(e instanceof ApiError&&[401,403].includes(e.status)){setReady(false);onForbidden();}}}
  finally{if(current===generation.current){flight.current=false;setBusy(false);}}
 }
 return <div aria-label="Xuất danh sách nhận học bổng"><Button icon="download" variant="secondary" disabled={!ready||blocked||busy} onClick={()=>void download()}>{busy?'Đang tạo Excel…':'Xuất danh sách nhận HB'}</Button><p>{!ready?'Chỉ xuất được phiên đã được Phó phòng xác nhận.':'Xuất toàn bộ sinh viên được Cấp của nhóm đang chọn; không giới hạn theo tên hoặc trang đang xem.'}</p>{error&&<Alert>{error}</Alert>}{notice&&<p role="status">{notice}</p>}</div>;
}

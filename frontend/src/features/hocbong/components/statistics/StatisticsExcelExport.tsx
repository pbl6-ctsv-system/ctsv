import {useEffect,useRef,useState} from 'react';
import type {AuthClient} from '../../../../shared/types/api';
import type {StatsReport} from '../../types/statistics';
import type {TableOrder} from '../table-order.mjs';
import {downloadStatsExcel} from '../../api/statistics';
import {errorMessage} from '../../../../shared/api/error-message';
import {HocBongButton as Button} from '../HocBongButton';
import {HocBongFeedback as Alert} from '../HocBongFeedback';

export function StatisticsExcelExport({client,report,order}:{client:AuthClient;report:StatsReport;order:TableOrder}){
 const [busy,setBusy]=useState(false),[error,setError]=useState(''),[notice,setNotice]=useState('');
 const request=useRef<AbortController|null>(null),context=useRef({report,order});context.current={report,order};
 useEffect(()=>{
  request.current?.abort();request.current=null;setBusy(false);setError('');setNotice('');
  const off=client.onSessionEnded(()=>{request.current?.abort();request.current=null;setBusy(false);setError('');setNotice('');});
  return()=>{request.current?.abort();off();};
 },[client,report,order]);
 async function download(){
  if(request.current||!report.groups.length)return;
  const a=new AbortController(),account=client.accountId(),session=client.sessionGeneration();request.current=a;setBusy(true);setError('');setNotice('');
  const valid=()=>!a.signal.aborted&&request.current===a&&context.current.report===report&&context.current.order===order&&client.accountId()===account&&client.sessionGeneration()===session;
  try{
   const file=await downloadStatsExcel(client,report.filters,order,a.signal);if(!valid())return;
   const url=URL.createObjectURL(file.blob);try{const link=document.createElement('a');link.href=url;link.download=file.filename;document.body.appendChild(link);link.click();link.remove();}finally{setTimeout(()=>URL.revokeObjectURL(url),1000);}
   setNotice('Đã tải Excel chi tiết theo bộ lọc, gồm tất cả các trang.');
  }catch(e){if(valid())setError(errorMessage(e));}
  finally{if(request.current===a){request.current=null;setBusy(false);}}
 }
 return <div><Button icon="download" variant="secondary" disabled={busy||!report.groups.length} title="Xuất tất cả dòng chi tiết theo bộ lọc và thứ tự đang chọn" onClick={()=>void download()}>{busy?'Đang tạo Excel…':'Xuất Excel'}</Button>{error&&<Alert>{error}</Alert>}{notice&&<p role="status">{notice}</p>}</div>;
}

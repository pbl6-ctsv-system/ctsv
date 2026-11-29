import {useEffect,useState} from 'react';
import type {AuthClient} from '../../../shared/types/api';
import {dateTime} from '../presentation.mjs';
import {errorMessage} from '../../../shared/api/error-message';
import type {OnlineChecklistView} from './OnlineChecklist';

export function ChecklistHistoryList({records,versions}:{records:OnlineChecklistView[];versions:{id:string;revision:number}[]}){
 if(!records.length)return <p>Chưa có lịch sử kiểm điều kiện V1.</p>;
 return <>{records.map(record=><details key={record.snapshotId}><summary>{record.status==='approved'?'Duyệt điều kiện V1':'Lưu kiểm điều kiện'} · Bản nộp {versions.find(v=>v.id===record.submissionId)?.revision??'đã lưu'} · {dateTime(record.recordedAt)}</summary><p>Tài khoản CTSV #{record.actorUserId} · {record.checkedKeys.length}/{record.items.length} mục xác nhận</p><ul>{record.items.map(item=><li key={item.key}>{record.checkedKeys.includes(item.key)?'✓ Đã xác nhận: ':'Chưa xác nhận: '}{item.label}</li>)}</ul></details>)}</>;
}
export function OnlineChecklistHistory({client,applicationId}:{client:AuthClient;applicationId:string}){
 const [data,setData]=useState<{onlineChecklistHistory:OnlineChecklistView[];submittedVersions:{id:string;revision:number}[]}|null>(null),[error,setError]=useState(''),[attempt,setAttempt]=useState(0);
 useEffect(()=>{let live=true;const abort=new AbortController();setData(null);setError('');client.request('/api/ctsv/mghp/ho-so/'+applicationId+'/ngu-canh-xet-duyet',{signal:abort.signal}).then(r=>r.json()).then(v=>{if(live)setData(v);}).catch(e=>{if(live)setError(errorMessage(e));});return()=>{live=false;abort.abort();};},[client,applicationId,attempt]);
 return <section><h3>Lịch sử kiểm điều kiện V1</h3>{error?<><p role="alert">{error}</p><button type="button" onClick={()=>setAttempt(v=>v+1)}>Thử đọc lại lịch sử điều kiện</button></>:data?<ChecklistHistoryList records={data.onlineChecklistHistory} versions={data.submittedVersions}/>:<p role="status">Đang đọc lịch sử điều kiện…</p>}</section>;
}

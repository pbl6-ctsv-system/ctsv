import { useEffect, useRef, useState } from 'react';
import { ApiError, createIdempotencyKey, readHeader } from '../../shared/api/ApiClient.ts';
import type { ApiClient, ApiRequest, ApiResponse } from '../../shared/api/ApiClient.ts';
import { Badge, Banner, Button, Select, StateView } from '../../shared/ui/index.tsx';
import type { PageInfo, RoundStatus } from './types.ts';
export interface DrlProps {api:ApiClient;contextPath:'/quan-ly/drl/bieu-mau'|'/quan-ly/drl/quan-ly-dot'}
const BASE='/api/ctsv/drl/quan-ly';
export function drlRequest<T>(props:DrlProps,path:string,options:Omit<ApiRequest,'path'|'contextPath'|'method'> & {method?:ApiRequest['method']}={}) {return props.api.request<T>({...options,method:options.method??'GET',path:BASE+path,contextPath:props.contextPath});}
export const message=(error:unknown)=>error instanceof Error?error.message:'Không thể kết nối. Vui lòng thử lại.';
export function fieldError(error:Error|null,field:string) {return error instanceof ApiError?error.problem.errors?.find(e=>e.field===field)?.message:undefined;}
export function useDrlResource<T>(props:DrlProps,path:string|null,refreshKey=0) {
  const [value,setValue]=useState<{path:string;response:ApiResponse<T>;receivedAt:number}|null>(null),[error,setError]=useState<Error|null>(null),[loading,setLoading]=useState(true),[revision,setRevision]=useState(0);
  useEffect(()=>{if(!path)return;const controller=new AbortController();setLoading(true);setError(null);void drlRequest<T>(props,path,{signal:controller.signal}).then(response=>{if(!controller.signal.aborted){setValue({path,response,receivedAt:Date.now()});setLoading(false);}},failure=>{if(!controller.signal.aborted){setError(failure instanceof Error?failure:new Error(message(failure)));setLoading(false);}});return()=>controller.abort();},[props.api,props.contextPath,path,revision,refreshKey]);
  const current=value?.path===path?value:null;
  return {data:current?.response.data??null,etag:current?readHeader(current.response.headers,'etag')??'':'',serverTime:current?readHeader(current.response.headers,'x-server-time')??'':'',receivedAt:current?.receivedAt??0,error,loading,accept:(response:ApiResponse<T>)=>{if(path){setValue({path,response,receivedAt:Date.now()});setError(null);}},reload:()=>setRevision(v=>v+1)};
}
export function useDrlCommand(props:DrlProps,stableKey?:string) {
  const [busy,setBusy]=useState(false),[error,setError]=useState<Error|null>(null),locked=useRef(false),controller=useRef<AbortController|null>(null),receipt=useRef<{signature:string;key:string}|null>(null);
  useEffect(()=>()=>controller.current?.abort(),[]);
  async function run<T>(path:string,method:ApiRequest['method'],body:unknown,etag?:string):Promise<{response:ApiResponse<T>;error:null}|{response:null;error:Error}|null> {
    if(locked.current)return null;locked.current=true;setBusy(true);setError(null);
    const signature=JSON.stringify([path,method,body,etag]);if(receipt.current?.signature!==signature)receipt.current={signature,key:stableKey??createIdempotencyKey()};
    const current=new AbortController();controller.current=current;
    try{const response=await drlRequest<T>(props,path,{method,body,headers:{'Idempotency-Key':receipt.current.key,...(etag?{'If-Match':etag}:{})},signal:current.signal});if(current.signal.aborted)return null;return {response,error:null};}
    catch(failure){if(current.signal.aborted)return null;const normalized=failure instanceof Error?failure:new Error(message(failure));setError(normalized);return {response:null,error:normalized};}
    finally{locked.current=false;if(!current.signal.aborted)setBusy(false);}
  }
  return {run,busy,error,clearError:()=>setError(null)};
}
export function LoadState({error,reload}:{error:Error|null;reload:()=>void}) {return <StateView state={error instanceof ApiError&&error.problem.status===403?'forbidden':error instanceof ApiError&&error.problem.status===404?'not_found':error?'error':'loading'} detail={error?message(error):undefined} onRetry={error?reload:undefined}/>;}
export function CommandError({error,onReload}:{error:Error|null;onReload?:()=>void}) {
  if(!error)return null;
  return <Banner tone="danger" title={message(error)} action={onReload&&error instanceof ApiError&&error.problem.status===412?<Button size="sm" onClick={onReload}>Đọc lại bản mới nhất</Button>:undefined}>{error instanceof ApiError&&<><code>{error.problem.errorCode}</code>{error.problem.errors?.length?<ul className="dr-error-list">{error.problem.errors.map((item,i)=><li key={i}><code>{item.field}</code> · {item.message}</li>)}</ul>:null}</>}</Banner>;
}
export function Pager({page,onChange,label}:{page:PageInfo;onChange:(page:number,size:number)=>void;label:string}) {return <nav className="dr-pager" aria-label={`Phân trang ${label}`}><span>{page.totalElements?`${page.number*page.size+1}–${Math.min((page.number+1)*page.size,page.totalElements)}`:'0'} / {page.totalElements}</span><div><Select label={`Số dòng ${label}`} value={page.size} onChange={e=>onChange(0,Number(e.target.value))}>{[10,20,50,100].map(n=><option key={n} value={n}>{n} / trang</option>)}</Select><span>Trang {page.number+1}/{Math.max(1,page.totalPages)}</span><Button size="sm" disabled={page.number===0} aria-label={`Trang trước ${label}`} onClick={()=>onChange(page.number-1,page.size)}>Trước</Button><Button size="sm" disabled={page.number+1>=page.totalPages} aria-label={`Trang sau ${label}`} onClick={()=>onChange(page.number+1,page.size)}>Sau</Button></div></nav>;}
export function RoundBadge({status}:{status:RoundStatus}) {return <Badge tone={status==='OPEN'?'success':status==='PUBLISHED'?'history':'neutral'}>{status==='OPEN'?'Đang mở':status==='PUBLISHED'?'Đã công bố':'Đã lập'}</Badge>;}
export function vnTime(value:string|null) {return value?new Intl.DateTimeFormat('vi-VN',{day:'2-digit',month:'2-digit',year:'numeric',hour:'2-digit',minute:'2-digit',hour12:false,timeZone:'Asia/Ho_Chi_Minh'}).format(new Date(value)):'—';}
export function toLocalTime(value:string) {return value?new Date(Date.parse(value)+7*3600000).toISOString().slice(0,16):'';}
export function fromLocalTime(value:string) {const date=new Date(value+':00+07:00');return value&&Number.isFinite(date.getTime())?date.toISOString():'';}
export const points=(value:string)=>value.replace(/\.00$/,'').replace('.',',');
export function useServerNow(serverTime:string,receivedAt:number) {const [tick,setTick]=useState(Date.now());useEffect(()=>{const timer=setInterval(()=>setTick(Date.now()),1000);return()=>clearInterval(timer);},[]);return serverTime?Date.parse(serverTime)+Math.max(0,tick-receivedAt):tick;}

export function ReadError({error,onRetry,committed=false}:{error:Error|null;onRetry:()=>void;committed?:boolean}) {
  if(!error)return null;
  return <Banner tone="danger" title={committed?'Thao tác đã được ghi; chưa đọc lại được dữ liệu.':'Không đọc lại được dữ liệu.'} action={<Button size="sm" onClick={onRetry}>Thử đọc lại</Button>}>{message(error)} Không gửi lại lệnh ghi khi thử đọc lại.</Banner>;
}


import { useCallback, useEffect, useState } from 'react';
import { ApiError } from '../../shared/api/ApiClient.ts';
import type { ApiClient, ApiRequest } from '../../shared/api/ApiClient.ts';
import { Badge } from '../../shared/ui/index.tsx';
import type { SyncOverview } from './types.ts';
export interface SyncAdminProps { api: ApiClient; contextPath: '/quan-tri/dong-bo' }
const BASE='/api/ctsv/nen-tang/quan-tri/dong-bo';
export function syncRequest<T>(props: SyncAdminProps,path: string,options: Omit<ApiRequest,'path'|'contextPath'|'method'> & {method?:ApiRequest['method']}={}) { return props.api.request<T>({...options,method:options.method??'GET',path:BASE+path,contextPath:props.contextPath}); }
export function message(error: unknown) { return error instanceof ApiError?`${error.problem.errorCode} · ${error.problem.detail}`:error instanceof Error?error.message:'Không thể kết nối. Vui lòng thử lại.'; }
export function time(value: string|null) { return value?new Intl.DateTimeFormat('vi-VN',{day:'2-digit',month:'2-digit',hour:'2-digit',minute:'2-digit',second:'2-digit',hour12:false,timeZone:'Asia/Ho_Chi_Minh'}).format(new Date(value)):'Chưa có'; }
const labels:Record<string,string>={READY:'Sẵn sàng',NOT_INITIALIZED:'Chưa khởi tạo',TEMPORARY_ERROR:'Lỗi tạm thời',ACTION_REQUIRED:'Cần xử lý',RUNNING:'Đang chạy',SUCCESS:'Thành công',FAILED:'Thất bại',INTERRUPTED:'Gián đoạn',SKIPPED:'Bỏ qua',WAITING:'Đang chờ',NOT_RUN:'Chưa chạy',PARTIAL:'Chưa hoàn tất'};
export function Status({value}:{value:string}) { return <Badge tone={['SUCCESS','READY'].includes(value)?'success':['FAILED','INTERRUPTED','ACTION_REQUIRED'].includes(value)?'danger':['PARTIAL','SKIPPED','TEMPORARY_ERROR'].includes(value)?'warning':'neutral'} icon={value==='RUNNING'?'loader-circle':undefined}>{labels[value]??value}</Badge>; }
export function useOverview(props:SyncAdminProps,followRunId?:string) {
  const [data,setData]=useState<SyncOverview|null>(null),[error,setError]=useState(''),[revision,setRevision]=useState(0);
  const reload=useCallback(()=>setRevision(v=>v+1),[]);
  useEffect(()=>{
    const controller=new AbortController();let timer:ReturnType<typeof setTimeout>;
    async function read(){
      try { const result=await syncRequest<SyncOverview>(props,'/trang-thai',{signal:controller.signal});if(controller.signal.aborted)return;setData(result.data);setError('');const awaitingRun=!!followRunId&&!result.data.groups.some(g=>g.groupId===followRunId&&g.status!=='RUNNING');timer=setTimeout(()=>void read(),awaitingRun||result.data.groups.some(g=>g.status==='RUNNING')?750:5000); }
      catch(failure){if(!controller.signal.aborted)setError(message(failure));}
    }
    void read();return()=>{controller.abort();clearTimeout(timer);};
  },[props.api,props.contextPath,revision,followRunId]);
  return {data,error,reload};
}


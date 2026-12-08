import { useCallback, useEffect, useRef, useState } from 'react';
import { ApiError } from '../../shared/api/ApiClient.ts';
import type { ApiClient, ApiRequest, ApiResponse } from '../../shared/api/ApiClient.ts';
export const AUTHZ_BASE = '/api/ctsv/nen-tang/quan-tri/phan-quyen';
export interface AdminProps { api: ApiClient; contextPath: '/quan-tri/phan-quyen' }
export function useResource<T>({ api, contextPath }: AdminProps, path: string) {
  const [sequence,setSequence]=useState(0);
  const [state,setState]=useState<{data:T|null;headers:Record<string,string>;error:Error|null;loading:boolean}>({data:null,headers:{},error:null,loading:true});
  useEffect(()=>{
    const controller=new AbortController();
    setState({data:null,headers:{},error:null,loading:true});
    void api.request<T>({method:'GET',path:AUTHZ_BASE+path,contextPath,signal:controller.signal}).then(response=>{
      if(!controller.signal.aborted)setState({data:response.data,headers:response.headers,error:null,loading:false});
    },error=>{
      if(!controller.signal.aborted)setState({data:null,headers:{},error:error instanceof Error?error:new Error('Không thể tải dữ liệu.'),loading:false});
    });
    return ()=>controller.abort();
  },[api,contextPath,path,sequence]);
  return {...state,reload:useCallback(()=>setSequence(value=>value+1),[])};
}
export function useCommand({ api,contextPath }:AdminProps) {
  const [busy,setBusy]=useState(false),[error,setError]=useState<Error|null>(null);
  const flight=useRef(false),mounted=useRef(true);
  useEffect(()=>{mounted.current=true;return()=>{mounted.current=false;};},[]);
  const run=async<T,>(request:Omit<ApiRequest,'contextPath'>):Promise<ApiResponse<T>|undefined>=>{
    if(flight.current)return;
    flight.current=true;setBusy(true);setError(null);
    try{return await api.request<T>({...request,path:AUTHZ_BASE+request.path,contextPath});}
    catch(failure){if(mounted.current)setError(failure instanceof Error?failure:new Error('Không thể lưu thay đổi.'));return undefined;}
    finally{flight.current=false;if(mounted.current)setBusy(false);}
  };
  const fieldError=(field:string)=>error instanceof ApiError?error.problem.errors?.find(e=>e.field===field)?.message:undefined;
  return {busy,error,fieldError,run,clearError:()=>setError(null)};
}
export function query(values:Record<string,string|number|undefined>) {
  return new URLSearchParams(Object.entries(values).filter(([,v])=>v!==undefined && v!=='').map(([k,v])=>[k,String(v)])).toString();
}
export function localDate(value:string) { const date=new Date(value);return new Date(date.getTime()-date.getTimezoneOffset()*60000).toISOString().slice(0,16); }
export function utcDate(value:string) { return new Date(value).toISOString(); }
export function dateWindowError(from:string,to:string,unlimited:boolean) {
  if(!from || !Number.isFinite(Date.parse(from)))return 'Vui lòng chọn ngày bắt đầu hợp lệ.';
  if(!unlimited && (!to || !Number.isFinite(Date.parse(to)) || Date.parse(to)<=Date.parse(from) || Date.parse(to)<=Date.now()))return 'Ngày kết thúc phải sau ngày bắt đầu và sau thời điểm hiện tại.';
  return '';
}

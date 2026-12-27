import {pageParams} from '../api/validation.mjs';
import type {AuthClient} from '../../../shared/types/api';
import {FORM_MEDIA,formId,parseDetail,parsePage,parseValidation} from './form-model.mjs';
import type {FormDetail,FormKind,FormPage,FormPending,FormFieldInput,FormValidation} from './types';
const BASE='/api/ctsv/hoc-bong/quan-ly/bieu-mau';
const headers={Accept:FORM_MEDIA};
export async function listForms(client:AuthClient,kind:FormKind,page:number,signal?:AbortSignal):Promise<FormPage>{
 const r=await client.request(`${BASE}?kind=${kind}&${pageParams(page,20,50)}`,{headers,signal});
 return parsePage(await r.json(),kind,page);
}
export async function readForm(client:AuthClient,id:string,signal?:AbortSignal):Promise<FormDetail>{
 if(!formId(id))throw new Error('Mã phiên biểu mẫu không hợp lệ.');
 const r=await client.request(`${BASE}/${id}`,{headers,signal});
 return parseDetail(await r.json(),id,r.headers.get('ETag'));
}
export async function writeForm(client:AuthClient,pending:FormPending):Promise<FormDetail>{
 const suffix=pending.operation==='create'?'':`/${pending.targetId}${pending.operation==='release'?'/phat-hanh':pending.operation==='inherit'?'/ke-thua':''}`;
 const deleting=pending.operation==='delete';
 const r=await client.request(BASE+suffix,{method:deleting?'DELETE':pending.operation==='update'?'PUT':'POST',headers:{...headers,...(deleting?{}:{'Content-Type':'application/json'}),'Idempotency-Key':pending.key,...(pending.etag?{'If-Match':pending.etag}:{})},...(deleting?{}:{body:JSON.stringify(pending.body)})});
 const detail=parseDetail(await r.json(),undefined,r.headers.get('ETag'));
 if(detail.kind!==pending.kind)throw new Error('Phiên biểu mẫu phản hồi không đúng loại.');
 return detail;
}
export async function lookupForm(client:AuthClient,pending:FormPending):Promise<FormDetail>{
 const r=await client.request(`${BASE}/lenh/${pending.key}?kind=${pending.kind}`,{headers});
 const value=await r.json();
 if(!value||value.operation!==pending.operation||value.targetId!==pending.targetId)throw new Error('Kết quả phục hồi không khớp thao tác.');
 const detail=parseDetail(value.detail);
 if(detail.kind!==pending.kind)throw new Error('Kết quả phục hồi không đúng loại biểu mẫu.');return detail;
}
export async function previewForm(client:AuthClient,kind:FormKind,fields:FormFieldInput[],answers:Record<string,unknown>,signal?:AbortSignal):Promise<FormValidation>{
 const r=await client.request(BASE+'/xem-truoc',{method:'POST',headers:{...headers,'Content-Type':'application/json'},body:JSON.stringify({kind,fields,answers}),signal});
 return parseValidation(await r.json());
}

import {pageParams} from '../api/validation.mjs';
import type {AuthClient} from '../../../shared/types/api';
import {NOTICE_MEDIA,parseSponsor,parseNotice,parseNoticePage,parseReceipt} from './notice-model.mjs';
import type {Resource,NoticePending,Receipt} from './types';
const BASE='/api/ctsv/hoc-bong/quan-ly/tai-tro';const headers={Accept:NOTICE_MEDIA};
const path=(r:Resource)=>r==='sponsor'?'/nha-tai-tro':'/thong-bao';
export async function listNotices(client:AuthClient,resource:Resource,page:number,status:string,q:string,signal?:AbortSignal){
 const params=pageParams(page,20,50);if(resource==='notice'){if(status)params.set('status',status);if(q.trim())params.set('q',q.trim());}
 const r=await client.request(BASE+path(resource)+'?'+params,{headers,signal});return parseNoticePage(await r.json(),resource,page);
}
export async function readNotice(client:AuthClient,resource:Resource,id:string,signal?:AbortSignal){const r=await client.request(BASE+path(resource)+'/'+id,{headers,signal});return resource==='sponsor'?parseSponsor(await r.json(),r.headers.get('ETag')):parseNotice(await r.json(),r.headers.get('ETag'));}
export async function writeNotice(client:AuthClient,p:NoticePending):Promise<Receipt>{
 const suffix=p.operation==='create'?'':`/${p.targetId}${p.operation==='publish'?'/dang':p.operation==='hide'?'/an':''}`;
 const r=await client.request(BASE+path(p.resource)+suffix,{method:p.operation==='update'?'PUT':'POST',headers:{...headers,'Content-Type':'application/json','Idempotency-Key':p.key,...p.etag?{'If-Match':p.etag}:{}},body:JSON.stringify(p.body)});
 return parseReceipt(await r.json(),p,r.headers.get('ETag'));
}
export async function lookupNotice(client:AuthClient,p:NoticePending):Promise<Receipt>{const r=await client.request(BASE+'/lenh/'+p.key,{headers});return parseReceipt(await r.json(),p);}

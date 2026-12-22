import {mghpAccess} from '../api/authz-client.mjs';
const BASE='/api/ctsv/mghp';
export function evidenceApi(client){
 async function call(path,options){const r=await client.request(BASE+path,options);return {data:await r.json(),tag:r.headers.get('ETag')??''};}
 return {
  read:(path,signal)=>call(path,{signal}),
  write:(path,body,tag,method='POST')=>call(path,{method,headers:{'Content-Type':'application/json',...(tag?{'If-Match':tag}:{})},body:JSON.stringify(body)}),
  async upload(file){if(!file.name.toLowerCase().endsWith('.pdf')||file.size>10_000_000)throw new Error('Chọn PDF không quá 10 MB.');const body=new FormData();body.append('file',file);const r=await client.request('/api/ctsv/tep/minh-chung',{method:'POST',body});return r.json();},
  async access(signal){void signal;return mghpAccess(client);},
 };
}

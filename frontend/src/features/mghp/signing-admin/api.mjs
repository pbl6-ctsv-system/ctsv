import {mghpAccess} from '../api/authz-client.mjs';
const BASE='/api/ctsv/mghp/quan-tri-ky';
export function createSigningAdminApi(client){
 async function read(path,signal){const r=await client.request(BASE+path,{signal});return {data:await r.json(),tag:r.headers.get('ETag')??''};}
 async function write(path,body={},tag){const r=await client.request(BASE+path,{method:'POST',headers:{'Content-Type':'application/json',...(tag?{'If-Match':tag}:{})},body:JSON.stringify(body)});return {data:await r.json(),tag:r.headers.get('ETag')??''};}
 return {
  async access(signal){void signal;return mghpAccess(client);},
  incidents:(status='waiting',q='',page=0,signal)=>read('/su-co?'+new URLSearchParams({status,q,page:String(page),size:'20'}),signal),
  incident:(id,signal)=>read('/su-co/'+id,signal),
  change:(id,action,tag)=>write('/su-co/'+id+'/'+(action==='start'?'bat-dau':'ket-thuc'),{},tag),
  note:(kind,id,text,reference,tag)=>{
   if(kind!=='incident')throw new Error('Loại ghi chú không được hỗ trợ.');
   return write('/su-co/'+id+'/ghi-chu',{text,...(reference?{reference}:{})},tag);
  },
  files:(filter='all',signal)=>read('/tep-luu-cho?filter='+filter,signal),
  deleteFile:id=>write('/tep-luu-cho/'+id+'/xoa',{confirm:true}),
 };
}

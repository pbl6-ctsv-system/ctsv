import {mghpAccess} from '../api/authz-client.mjs';
const BASE='/api/ctsv/mghp/truy-linh';
export function backpayApi(client){
 async function read(path,signal){const r=await client.request(BASE+path,{signal});return {data:await r.json(),tag:r.headers.get('ETag')??''};}
 async function write(path,body,method,tag){const r=await client.request(BASE+path,{method,headers:{'Content-Type':'application/json',...(tag?{'If-Match':tag}:{})},body:JSON.stringify(body)});return {data:await r.json(),tag:r.headers.get('ETag')??''};}
 return {
  async access(signal){void signal;return mghpAccess(client);},
  async rounds(signal){const items=[];for(let page=0;;page++){const r=await read('/dot-xet?'+new URLSearchParams({page:String(page),size:'100'}),signal);items.push(...r.data.items);if(!r.data.hasNext)return items;if(!r.data.items.length)throw new Error('Chưa tải đủ danh sách đợt. Vui lòng thử lại.');}},
  suggestions:(round,q,page,signal)=>read('/dot-xet/'+round+'/de-xuat?'+new URLSearchParams({q,page:String(page),size:'20'}),signal),
  detail:(round,student,signal)=>read('/dot-xet/'+round+'/sinh-vien/'+student,signal),
  confirm:(round,student,body,tag)=>write('/dot-xet/'+round+'/sinh-vien/'+student+'/xac-nhan',body,'PUT',tag),
  confirmations:(round,q,page,signal)=>read('/dot-xet/'+round+'/xac-nhan?'+new URLSearchParams({q,page:String(page),size:'20'}),signal),
  exports:(round,page,signal)=>read('/dot-xet/'+round+'/lan-xuat?'+new URLSearchParams({page:String(page),size:'20'}),signal),
  createExport:(round,body)=>write('/dot-xet/'+round+'/lan-xuat',body,'POST'),
  async download(item){const response=await client.request(BASE+'/lan-xuat/'+item.id+'/tep');const blob=await response.blob();const url=URL.createObjectURL(blob);const a=document.createElement('a');a.href=url;a.download=item.code+'.xlsx';document.body.append(a);a.click();a.remove();setTimeout(()=>URL.revokeObjectURL(url),1000);},
 };
}

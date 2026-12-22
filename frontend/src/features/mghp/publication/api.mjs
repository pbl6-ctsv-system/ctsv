import {mghpAccess} from '../api/authz-client.mjs';
export function createPublicationApi(client){
 async function read(path,signal){const r=await client.request(path,{signal});return {data:await r.json(),tag:r.headers.get('ETag')??''};}
 const base='/api/ctsv/mghp';
 return {
  access:async(signal)=>{void signal;return {data:mghpAccess(client),tag:''};},
  semesters:async signal=>{const result=[];for(let page=0;;page++){const r=await read('/api/ctsv/nen-tang/danh-muc?kind=semesters&page='+page+'&size=100',signal);result.push(...r.data.items);if(!r.data.hasMore)return result;}},
  rounds:async(semester,signal)=>{const result=[];for(let page=0;;page++){const r=await read(base+'/dot-xet?semesterId='+encodeURIComponent(semester)+'&page='+page+'&size=100',signal);result.push(...r.data.items);if(!r.data.hasMore)return result;}},
  list:(semester,round,status,page=0,signal)=>read(base+'/cong-bo/quyet-dinh?'+new URLSearchParams({semesterId:semester,...(round?{roundId:round}:{}),status,page:String(page),size:'20'}),signal),
  context:(id,signal)=>read(base+'/phien-ban-quyet-dinh/'+encodeURIComponent(id)+'/cong-bo',signal),
  lines:(id,page=0,signal)=>read(base+'/phien-ban-quyet-dinh/'+id+'/dong?page='+page+'&size=20',signal),
  history:(id,page=0,signal)=>read(base+'/quyet-dinh/'+id+'/lich-su?page='+page+'&size=10',signal),
  results:(semester,round,page=0,signal)=>read(base+'/ket-qua-cong-bo?'+new URLSearchParams({semesterId:semester,...(round?{roundId:round}:{}),page:String(page),size:'20'}),signal),
  publish:async(id,body,tag)=>{const r=await client.request(base+'/phien-ban-quyet-dinh/'+id+'/cong-bo',{method:'POST',headers:{'Content-Type':'application/json','If-Match':tag},body:JSON.stringify(body)});return {data:await r.json(),created:r.status===201};},
  profile:signal=>read('/api/cong-sinh-vien/toi/thong-tin',signal),
  ownResults:signal=>read('/api/cong-sinh-vien/toi/ket-qua-mghp',signal),
 };
}

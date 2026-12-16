import type {AuthClient} from '../../../shared/types/api';
import type {PublishCheck,PublishResult,NotificationProgress} from '../types/round-publish';
export function roundPublishApi(client:AuthClient){
 const base=(id:string)=>`/api/shcn/dot-sinh-hoat/${encodeURIComponent(id)}`;
 async function get<T>(path:string,signal?:AbortSignal):Promise<T>{const timeout=AbortSignal.timeout(20000);const response=await client.request(path,{signal:signal?AbortSignal.any([signal,timeout]):timeout});return response.json();}
 return {
  // The publish contract has no capability flag. Use the active IAM function returned by Auth;
  // readiness and object/global scope are checked again by the SHCN endpoints.
  canPublish:async(signal?:AbortSignal)=>{const self=await get<{functions:{code:string;active:boolean}[]}>('/api/xac-thuc/toi',signal);return self.functions.some(f=>f.active===true&&f.code==='shcn.dot.publish');},
  check:(id:string,signal?:AbortSignal)=>get<PublishCheck>(base(id)+'/kiem-tra-phat-hanh',signal),
  publish:async(id:string,expectedVersion:string):Promise<PublishResult>=>{const r=await client.request(base(id)+'/phat-hanh',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({expectedVersion})});return r.json();},
  progress:(id:string,signal?:AbortSignal)=>get<NotificationProgress>(base(id)+'/tien-do-thong-bao',signal),
 };
}
export type RoundPublishApi=ReturnType<typeof roundPublishApi>;

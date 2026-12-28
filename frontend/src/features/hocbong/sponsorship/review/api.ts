import type {AuthClient} from '../../../../shared/types/api';
import type {Intent,Review,ReviewPage,StudentReview,AnnualLedger,LedgerBookPage} from './types';
import {listFilterParams} from '../../api/list-filters.mjs';
import {id as validId,pageParams} from '../../api/validation.mjs';
import {STAGES,REVIEW_MEDIA,parseLedgerBook,parseAnnualLedger,parseReview,parseReviewPage,parseStudentReview,validateWritten} from './review-model.mjs';
const base='/api/ctsv/hoc-bong/quan-ly/tai-tro/so-duyet';
export async function reviewList(client:AuthClient,q:string,page:number,signal?:AbortSignal,noticeId='',stage='',sort:{key:'average'|'conduct';direction:'asc'|'desc'}|null=null):Promise<ReviewPage>{
 const params=listFilterParams({q});
 for(const [key,value] of pageParams(page,20,50))params.set(key,value);
 if(noticeId){
  if(!validId(noticeId))throw Error('Học bổng không hợp lệ.');
  params.set('noticeId',noticeId);
 }
 if(stage){
  if(!Object.hasOwn(STAGES,stage))throw Error('Tiến độ hồ sơ không hợp lệ.');
  params.set('stage',stage);
 }
 if(sort){
  if(!['average','conduct'].includes(sort.key)||!['asc','desc'].includes(sort.direction))throw Error('Sắp xếp điểm không hợp lệ.');
  params.set('sortBy',sort.key);
  params.set('sortDirection',sort.direction);
 }
 const r=await client.request(base+'?'+params,{headers:{Accept:REVIEW_MEDIA},signal});
 return parseReviewPage(await r.json(),page);
}
export async function getReview(client:AuthClient,id:string,signal?:AbortSignal):Promise<Review>{const r=await client.request(base+'/'+id,{headers:{Accept:REVIEW_MEDIA},signal});return parseReview(await r.json(),id,r.headers.get('ETag'));}
export async function getStudentReview(client:AuthClient,id:string,signal?:AbortSignal):Promise<StudentReview>{const r=await client.request('/api/ctsv/hoc-bong/ca-nhan/tai-tro/so-duyet/'+id,{headers:{Accept:REVIEW_MEDIA},signal});return parseStudentReview(await r.json(),id);}
export async function writeReview(client:AuthClient,p:Intent):Promise<Review>{const suffix={complete:'du-ho-so',schedule:'hen-doi-chieu',compare:'doi-chieu/'+p.appointmentId,propose:'ket-qua-du-kien'}[p.operation];const r=await client.request(`${base}/${p.targetId}/${suffix}`,{method:'POST',headers:{Accept:REVIEW_MEDIA,'Content-Type':'application/json','If-Match':p.etag,'Idempotency-Key':p.key},body:JSON.stringify(p.body)});return validateWritten(await r.json(),p,r.headers.get('ETag'));}
export async function lookupReview(client:AuthClient,p:Intent):Promise<Review>{const r=await client.request(base+'/lenh/'+p.key,{headers:{Accept:REVIEW_MEDIA}}),v=await r.json();if(v.operation!==p.operation||v.targetId!==p.targetId)throw new Error('Biên nhận không khớp thao tác sơ duyệt.');return validateWritten(v.view,p);}

export async function getAnnualLedger(client:AuthClient,id:string,signal?:AbortSignal):Promise<AnnualLedger>{const r=await client.request(base+'/'+id+'/tong-nam',{headers:{Accept:REVIEW_MEDIA},signal});return parseAnnualLedger(await r.json(),id,r.headers.get('ETag'));}

export async function getLedgerBook(client:AuthClient,q:string,year:string,page:number,signal?:AbortSignal,entryType=''):Promise<LedgerBookPage>{const parameters=listFilterParams({q,academicYear:year,entryType});for(const [key,value] of pageParams(page,20,50))parameters.set(key,value);const r=await client.request(base+'/so-da-nhan?'+parameters,{headers:{Accept:REVIEW_MEDIA},signal});return parseLedgerBook(await r.json(),page);}

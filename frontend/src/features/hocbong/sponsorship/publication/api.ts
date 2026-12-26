import type {AuthClient} from '../../../../shared/types/api';
import {id,invalid} from '../../api/validation.mjs';
import {listFilterParams} from '../../api/list-filters.mjs';
import {publication,publicationStatus,publicationReport,ownResults,publicationIntent} from './publication-model.mjs';
export const PUBLICATION_MEDIA='application/vnd.ctsv.hocbong.sponsored-publication-1+json';
export const PUBLICATION_BASE='/api/ctsv/hoc-bong/quan-ly/tai-tro/cong-bo',SELF_RESULTS='/api/ctsv/hoc-bong/ca-nhan/tai-tro/ket-qua';
export type Publication={id:string;noticeId:string;revisionId:string;title:string;academicYear:string;publishedAt:string;recipients:number;totalAmount:string;file:{id:string;fileName:string;sha256:string}};
export type PublicationStatus={noticeId:string;revisionId:string|null;title:string;academicYear:string;minutesCompleted:boolean;awardsCompleted:boolean;canPublish:boolean;publication:Publication|null;etag:string};
export type PublicationIntent={noticeId:string;key:string;etag:string};
export type Report={items:Publication[];page:number;size:number;totalElements:number;summary:{publications:number;recipients:number;totalAmount:string}};
export type OwnResults={items:{applicationId:string;decision:'CAP'|'KHONG_CAP';amount:string;annualTotal:string;publication:Publication}[];page:number;size:number;totalElements:number};
const headers={Accept:PUBLICATION_MEDIA};
function target(notice:string){if(!id(notice))throw invalid();return PUBLICATION_BASE+'/'+notice;}
export async function readPublicationStatus(client:AuthClient,notice:string,signal?:AbortSignal):Promise<PublicationStatus>{const r=await client.request(target(notice),{headers,signal});return publicationStatus(await r.json(),notice,r.headers.get('ETag')) as PublicationStatus;}
export async function publish(client:AuthClient,value:PublicationIntent):Promise<Publication>{const p=publicationIntent(value) as PublicationIntent,r=await client.request(target(p.noticeId),{method:'POST',headers:{...headers,'Content-Type':'application/json','If-Match':p.etag,'Idempotency-Key':p.key},body:'{}'}),result=publication(await r.json()) as Publication;if(result.noticeId!==p.noticeId)throw invalid();return result;}
export async function lookupPublication(client:AuthClient,value:PublicationIntent):Promise<Publication>{const p=publicationIntent(value),r=await client.request(PUBLICATION_BASE+'/lenh/'+p.key,{headers}),result=publication(await r.json()) as Publication;if(result.noticeId!==p.noticeId)throw invalid();return result;}
export async function readReport(client:AuthClient,year:string,notice:string,page:number,signal?:AbortSignal,search=''):Promise<Report>{const q=new URLSearchParams({page:String(page),size:'20'});for(const [key,value] of listFilterParams({academicYear:year,q:search}))q.set(key,value);if(notice){if(!id(notice))throw invalid();q.set('noticeId',notice);}return publicationReport(await(await client.request(PUBLICATION_BASE+'/bao-cao?'+q,{headers,signal})).json(),page) as Report;}
export async function readOwnResults(client:AuthClient,page:number,signal?:AbortSignal):Promise<OwnResults>{return ownResults(await(await client.request(SELF_RESULTS+'?page='+page+'&size=20',{headers,signal})).json(),page) as OwnResults;}

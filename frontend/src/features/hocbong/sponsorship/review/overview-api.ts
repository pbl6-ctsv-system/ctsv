import type {AuthClient} from '../../../../shared/types/api';
import type {Stage} from './types';
import {STAGES,REVIEW_MEDIA} from './review-model.mjs';
import {id,record,integer,invalid} from '../../api/validation.mjs';
import {listFilterParams} from '../../api/list-filters.mjs';
export type StageCounts=Record<'ALL'|Stage,number>;
export type Overview={noticeId:string|null;academicYear:string|null;stageCounts:StageCounts;scholarships:{noticeId:string;title?:string;academicYear?:string;stageCounts:StageCounts}[]};
const stages=Object.keys(STAGES) as Stage[];
function counts(value:unknown):value is StageCounts{const v=record(value);return !!v&&Object.keys(v).length===stages.length+1&&['ALL',...stages].every(k=>integer(v[k],0,Number.MAX_SAFE_INTEGER))&&stages.reduce((n,k)=>n+Number(v[k]),0)===v.ALL;}
export async function readOverview(client:AuthClient,noticeId:string,academicYear:string,signal?:AbortSignal):Promise<Overview>{
 const q=listFilterParams({academicYear});if(noticeId){if(!id(noticeId))throw invalid();q.set('noticeId',noticeId);}
 const r=await client.request('/api/ctsv/hoc-bong/quan-ly/tai-tro/so-duyet/tong-quan'+(q.size?'?'+q:''),{headers:{Accept:REVIEW_MEDIA},signal});
 const v=record(await r.json());
 if(!v||v.noticeId!==(noticeId||null)||v.academicYear!==(academicYear||null)||!counts(v.stageCounts)||!Array.isArray(v.scholarships))throw invalid();
 const rows=v.scholarships.map(record);if(rows.some(n=>!n||n.title!==undefined&&typeof n.title!=='string'||n.academicYear!==undefined&&typeof n.academicYear!=='string'||!id(n.noticeId)||noticeId&&n.noticeId!==noticeId||!counts(n.stageCounts))||new Set(rows.map(n=>n!.noticeId)).size!==rows.length)throw invalid();
 for(const stage of ['ALL',...stages])if(rows.reduce((n,r)=>n+(r!.stageCounts as StageCounts)[stage as keyof StageCounts],0)!==v.stageCounts[stage as keyof StageCounts])throw invalid();
 return v as Overview;
}

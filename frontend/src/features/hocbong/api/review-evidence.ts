import type {AuthClient} from '../../../shared/types/api';
import {resultDetail} from './runs';
import {REVIEW_MEDIA} from './review';
import {id,invalid,requestSignal} from './validation.mjs';
export async function readReviewEvidence(client:AuthClient,reviewId:string,resultId:string,hash:string,signal?:AbortSignal){if(!id(reviewId)||!id(resultId))throw invalid();const r=await client.request(`/api/ctsv/hoc-bong/kkht/kiem-tra/${reviewId}/ket-qua/${resultId}/can-cu`,{headers:{Accept:REVIEW_MEDIA},signal:requestSignal(signal)});return resultDetail(await r.json(),resultId,hash);}

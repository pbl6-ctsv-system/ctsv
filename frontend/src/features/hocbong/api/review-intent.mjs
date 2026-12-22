import {record,id,invalid} from './validation.mjs';
import {uuid} from './council-draft.mjs';
const exact=(v,keys)=>record(v)&&Object.keys(v).length===keys.length&&keys.every(k=>Object.hasOwn(v,k));
// Auth account IDs are UUIDs; Foundation/HocBong entity IDs remain bigint strings.
const account=value=>typeof value==='string'&&/^[0-9a-f]{8}-(?:[0-9a-f]{4}-){3}[0-9a-f]{12}$/i.test(value);
// KiemTraService emits SHA-256 as unpadded Base64URL, distinct from PDF hex hashes.
export const isReviewContextTag=value=>typeof value==='string'&&/^"hb-review-context-[A-Za-z0-9_-]{43}"$/.test(value);
export function reviewIntent(v){
 const submit=v?.kind==='submit';
 if(!exact(v,submit?['accountId','kind','roundId','runId','key','etag','input']:['accountId','kind','reviewId','key','etag','input'])||!account(v.accountId)||!uuid(v.key)||typeof v.etag!=='string')throw invalid();
 if(submit){const i=v.input;if(!id(v.roundId)||!id(v.runId)||!isReviewContextTag(v.etag)||!exact(i,['revisionId','documentId','documentVersionId','documentSha256','documentEtag'])||!['revisionId','documentId','documentVersionId'].every(k=>id(i[k]))||!/^[a-f0-9]{64}$/.test(i.documentSha256)||!/^"hb-document-[^"\s]+"$/.test(i.documentEtag))throw invalid();}
 else {if(!['confirm','return'].includes(v.kind)||!id(v.reviewId)||!new RegExp('^"hb-review-'+v.reviewId+'-[A-Za-z0-9_-]{11}"$').test(v.etag))throw invalid();if(v.kind==='confirm'?!exact(v.input,[]):!exact(v.input,['reason'])||typeof v.input.reason!=='string'||!v.input.reason.trim()||v.input.reason.length>2000||/[\u0000-\u0008\u000b\u000c\u000e-\u001f\u007f-\u009f]/.test(v.input.reason))throw invalid();}
 return structuredClone(v);
}
const storageKey=account=>'hocbong:review:1:'+account;
export function storeReviewIntent(storage,v){const i=reviewIntent(v);storage.setItem(storageKey(i.accountId),JSON.stringify(i));}
export function restoreReviewIntent(storage,account){const raw=storage.getItem(storageKey(account));if(!raw)return null;const v=reviewIntent(JSON.parse(raw));if(v.accountId!==account)throw invalid();return v;}
export function removeReviewIntent(storage,account){storage.removeItem(storageKey(account));}

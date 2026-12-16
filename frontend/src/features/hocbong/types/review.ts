import type {CouncilRevision} from './council';
import type {HbPdfVersion} from '../api/council-documents';
export type ReviewState='submitted'|'changes_requested'|'confirmed';
export type Review={id:string;roundId:string;runId:string;revisionId:string;documentId:string;documentVersionId:string;state:ReviewState;submittedBy:string;submittedAt:string;reviewedBy:string|null;reviewedAt:string|null;reason:string|null;display?:{roundName:string;roundNumber:number;runNumber:number}|null};
export type ReviewDetail={allowedActions?:readonly string[];review:Review;council:CouncilRevision;documentVersion:HbPdfVersion;effectivity:{rowCount:number;grantedCount:number;totalAmount:string}};
export type ReviewView={body:ReviewDetail;etag:string};
export type ReviewContext={allowedActions?:readonly string[];roundId:string;runId:string;revisionId:string|null;current:Review|null;workflowEtag:string;canSubmit:boolean;blockingReasons:string[]};
export type ReviewIntent={accountId:string;kind:'submit';roundId:string;runId:string;key:string;etag:string;input:{revisionId:string;documentId:string;documentVersionId:string;documentSha256:string;documentEtag:string}}|{accountId:string;kind:'return'|'confirm';reviewId:string;key:string;etag:string;input:{reason?:string}};

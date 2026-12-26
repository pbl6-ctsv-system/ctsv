import type {ApplicationDetail,ApplicationItem,Link,Evidence} from '../student/types';
export type RequestView={id:string;baseSubmissionId:string;content:string;deadline:string;requestedAt:string;status:'CHO_BO_SUNG'|'DA_BO_SUNG'|'HET_HAN';respondedAt:string|null;canRespond:boolean};
export type SubmissionView={id:string;number:number;requestId:string|null;submittedAt:string};
export type Workspace={application:ApplicationDetail;requests:RequestView[];submissions:SubmissionView[];canRequest:boolean};
export type Snapshot=SubmissionView&Pick<ApplicationDetail,'form'|'answers'|'profile'|'basis'|'files'>;
export type ManagedPage={items:{application:ApplicationItem;profile:ApplicationDetail['profile']}[];page:number;size:number;totalElements:number};
export type SupplementDraft={values:Record<string,unknown>;uploaded:Link[]};
export type Pending={owner:string;targetId:string;key:string;operation:'request'|'supplement'|'upload';requestId?:string;etag:string;body:Record<string,unknown>;draft?:SupplementDraft;fieldCode?:string;fileMeta?:{name:string;size:number;sha256:string}};
export type {Evidence};

export type ScholarshipOption={id:string;title:string;academicYear:string};
export type ScholarshipPage={items:ScholarshipOption[];page:number;size:number;totalElements:number};

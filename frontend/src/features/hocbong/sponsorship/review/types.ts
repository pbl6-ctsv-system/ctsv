import type {Academic} from '../components/application-context.mjs';
import type {ManagedPage} from '../supplements/types';
export type Stage='DA_RUT'|'CAN_BO_SUNG'|'CHUA_SO_DUYET'|'CAN_SO_DUYET_LAI'|'DU_HO_SO'|'DA_HEN'|'DA_DOI_CHIEU'|'CO_KET_QUA_DU_KIEN';
export type Outcome='TRUNG_TUYEN'|'KHONG_TRUNG_TUYEN'|'CHO_HOI_DONG';
export type Appointment={id:string;submissionNumber:number;scheduledAt:string;location:string;createdAt:string;createdBy:string;result:'KHOP'|'KHONG_KHOP'|null;note:string|null;confirmedBy:string|null;confirmedAt:string|null};
export type LedgerEntry={id:string;noticeId:string|null;title:string;amount:string;receivedOn:string;source:string;sourceKey:string;recordedAt:string;confirmedAt:string;confirmedBy:string;adjustmentForId:string|null;adjustmentReason:string|null;fileId:string|null};
export type LedgerBasis={status:'ASSESSED';schemaVersion:1;studentCode:string;academicYear:string;asOf:string;total:string;entries:LedgerEntry[]};
export type AnnualLedger={applicationId:string;etag:string;submissionNumber:number;studentCode:string;academicYear:string;asOf:string;total:string;threshold:string;reachesThreshold:boolean;entries:LedgerEntry[]};
export type Candidate={id:string;version:number;comparisonId:string;outcome:Outcome;amount:string;receivedYearTotal:string|null;threshold:string;waitingCouncil:boolean;ledgerStatus:string;note:string|null;createdBy:string;createdAt:string;ledgerScope?:Record<string,unknown>|null;ledgerBasis?:LedgerBasis|{status:'NOT_ASSESSED';reason?:string}|null;basis:{submissionNumber:number;submissionId:string;formId:string;comparisonId:string}};
export type Review={applicationId:string;etag:string;submissionNumber:number;stage:Stage;precheck:{submissionNumber:number;note:string|null;actorId:string;reviewedAt:string}|null;appointments:Appointment[];candidates:Candidate[];candidateCurrent:boolean;capabilities:{canComplete:boolean;canSchedule:boolean;canCompare:boolean;canPropose:boolean};duplicateCheckAvailable:boolean};
export type StudentReview={applicationId:string;submissionNumber:number;stage:Stage;appointments:{id:string;submissionNumber:number;scheduledAt:string;location:string;completed:boolean}[]};
export type ReviewPage=Omit<ManagedPage,'items'>&{stageCounts:Record<'ALL'|Stage,number>;items:(ManagedPage['items'][number]&{academic?:Academic;review:{applicationId:string;submissionNumber:number;stage:Stage}})[]};
export type Operation='complete'|'schedule'|'compare'|'propose';
export type Intent={owner:string;targetId:string;key:string;etag:string;operation:Operation;appointmentId?:string;body:Record<string,unknown>};

export type LedgerBookPage={items:{studentCode:string;academicYear:string;entry:LedgerEntry}[];page:number;size:number;totalElements:number;asOf:string};

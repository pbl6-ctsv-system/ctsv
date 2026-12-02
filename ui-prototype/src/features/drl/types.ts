export interface Actions { allowedActions:string[] }
export interface PageInfo { number:number;size:number;totalElements:number;totalPages:number }
export interface Collection<T> extends Actions { items:T[];page:PageInfo;meta:{moduleCode:'DRL';scope:'QUAN_LY';serverTime:string} }
export interface CriterionDraft { rowKey:string;code:string;lineType:'SCORE'|'GUIDANCE';parentRowKey:string|null;content:string;order:number;outline:string|null;maxScore:string|null }
export interface GroupDraft { title:string;order:number;maxScore:string;criteria:CriterionDraft[] }
export interface RatingDraft { minimumScore:string;label:string }
export interface FormDraft { formCode:string;title:string;maxScore:string;instructions:string;groups:GroupDraft[];ratings:RatingDraft[];baseFormVersionId?:string }
export interface Criterion extends Actions { criterionId:string;code:string;lineType:'SCORE'|'GUIDANCE';parentCriterionId:string|null;content:string;order:number;outline:string|null;maxScore:string|null }
export interface FormGroup extends Actions { groupId:string;title:string;order:number;maxScore:string;criteria:Criterion[] }
export interface Rating extends Actions { ratingId:string;minimumScore:string;label:string }
export interface FormSummary extends Actions { formVersionId:string;formCode:string;formVersion:number;baseFormVersionId:string|null;title:string;maxScore:string;sealed:true;sealedAt:string;groupCount:number;scoreCriterionCount:number;guidanceCount:number }
export interface FormVersion extends FormSummary { instructions:string;groups:FormGroup[];ratings:Rating[] }
export type RoundStatus='CREATED'|'OPEN'|'PUBLISHED';
export interface Semester extends Actions { semesterId:string;label:string }
export interface Schedule { selfStartsAt:string;commonSelfDeadline:string;classStartsAt:string;classDeadline:string }
export interface Round extends Actions { roundId:string;roundCode:string;title:string;status:RoundStatus;semesterId:string;semesterLabel:string;formVersionId:string;formCode:string;formVersion:number;schedule:Schedule & Actions;editableScheduleFields:(keyof Schedule)[];activePersonalDeadlineCount:number;latestActivePersonalDeadline:string|null;revision:number }
export interface DeadlineAudit extends Actions { auditId:string;action:'CAP_HAN_SV'|'SUA_HAN_SV'|'HUY_HAN_SV';before:string|null;after:string|null;reason:string;actorUserId:string;createdAt:string }
export interface BallotDeadline extends Actions { ballotId:string;roundId:string;studentId:string;studentCode:string;studentName:string;classRoundId:string;classLabel:string;commonSelfDeadline:string;classDeadline:string;extendedSelfDeadline:string|null;effectiveSelfDeadline:string;selfConfirmed:boolean;selfConfirmedAt:string|null;classLockedAt:string|null }
export interface BallotDeadlineDetail extends BallotDeadline { deadlineHistory:DeadlineAudit[] }
export type DeadlineAction='grantDeadline'|'updateDeadline'|'revokeDeadline';
export interface DrlFieldError { field:string;message:string;code:string;scope:'REQUEST'|'FIELD'|'CELL'|'GROUP'|'BALLOT';groupId?:string;criterionId?:string;ballotId?:string;column?:'SELF'|'CLASS' }


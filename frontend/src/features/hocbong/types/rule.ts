export type RuleCondition={type:'ACADEMIC_AVERAGE_MIN'|'COURSE_FINAL_GRADE_MIN';minimum:string}
 |{type:'CONDUCT_SCORE_MIN';minimum:number}|{type:'GRADUATION_ELIGIBLE'|'PROGRAM_TYPE'};
export type RuleLevel={academicAverageMin:string;conductScoreMin:number;tuitionMultiplier:string};
export type RuleLevels={A:RuleLevel;B:RuleLevel;C:RuleLevel};
type RuleMetadata={allowedActions?:readonly string[];id:string;version:number;legalBasis:string;effectiveFrom:string;effectiveTo:string|null;levels:RuleLevels;status:'draft'|'used';usedAt:string|null;editable:boolean;lockReason:'USED'|'HAS_DESCENDANTS'|'LEGACY_FORMAT'|null};
export type RuleV2=RuleMetadata&{formatVersion:2;decisionNumber:string;parentVersionId:string|null;conditions:RuleCondition[];calculation:{tuitionBasis:'ACTUAL_PAID_TUITION'|'TUITION_DUE';levelOrder:string[];rankingOrder:string[];fallback:'HIGHEST_ELIGIBLE';rounding:{stage:'FINAL_AMOUNT';scale:0;mode:'HALF_UP'}}};
export type LegacyRule=RuleMetadata&{formatVersion:1;decisionNumber:null;parentVersionId:null;conditions:Record<string,unknown>};
export type RuleDetail=RuleV2|LegacyRule;
export type RulePage={items:RuleV2[];page:number;size:number;totalElements:number};
export type RuleCommand=Pick<RuleV2,'decisionNumber'|'legalBasis'|'effectiveFrom'|'effectiveTo'|'parentVersionId'|'conditions'|'levels'>;
export type RuleView={rule:RuleDetail;etag:string};
export type RuleVersionPage={allowedActions?:readonly string[];items:RuleDetail[];page:number;size:number;totalElements:number};

export type ScholarshipGroups={student:boolean;specialist:boolean};
export type RoundSummary={
 id:string;sourceSemesterId:string;semesterId:string;academicYear:string;
 semesterOrder:number;number:number;name:string;status:string;
};
export type ScholarshipSemester={
 id:string;academicYear:string;semesterOrder:number;startDate:string;endDate:string|null;status:string;
};
export type RoundDetail={
 id:string;sourceSemesterId:string;number:number;name:string;status:string;createdBy:string;
 semester:ScholarshipSemester;opensAt:string|null;closedAt:string|null;
 tuitionSnapshotAt:string|null;ruleVersionId:string|null;
 applyGraduationEligibility:boolean|null;programTypeFilter:ProgramTypeFilter|null;inputRevision:number;
};
export type RoundPage={items:RoundSummary[];page:number;size:number;totalElements:number};
export type RoundFilters={page?:number;size?:number;semesterId?:string;sourceSemesterId?:string};
export type RoundView={round:RoundDetail;etag:string|null};
export type ProgramTypeFilter='CN'|'KS'|'KHONG_LOC';
export type ScopePair={nationalMajorId:string;programId:string};
export type ScopeSelection={mode:'all'}|{mode:'groups';groups:ScopePair[]};
export type Programme=ScopePair&{
 nationalMajorCode:string|null;nationalMajorName:string|null;programCode:string|null;programName:string|null;
 programType:'CN'|'KS'|null;startSemesterId:string;startSemesterCode:string;
};
export type ScopeGroup=Programme&{studentCount:number};
type ScopeMetadata={
 id:string;revision:number;mode:'all'|'groups';catalogRevision:string;
 createdAt:string;createdBy:string;
};
export type LegacyScopeGroup={cohortId:string;cohortCode:string|null;majorId:string;majorCode:string|null;majorName:string|null;studentCount:number};
export type ScopeGroupV2=Omit<Programme,'startSemesterId'|'startSemesterCode'>&{cohortId:string;cohortCode:string|null;studentCount:number};
export type ScopeVersion=(ScopeMetadata&{formatVersion:1;groups:LegacyScopeGroup[]})
 |(ScopeMetadata&{formatVersion:2;groups:ScopeGroupV2[]})
 |(ScopeMetadata&{formatVersion:3;membershipRevision:string;groups:ScopeGroup[]});
export type ScopeView={roundId:string;roundEtag:string;scope:ScopeVersion|null};
export type ScopeCatalogPage={formatVersion:3;catalogRevision:string;items:Programme[];page:number;size:number;totalElements:number};
export type ScopeCatalogFilters={sourceSemesterId:string;nationalMajorId?:string;programId?:string;q?:string;page?:number;size?:number};
export type ScopeCatalogSnapshot={catalogRevision:string;groups:Programme[]};
export type RoundContext=RoundView&{scope:ScopeVersion|null};
export type CreationLookup={requestId:string;roundId:string};
export type CreatedRound=RoundView&{replayed:boolean};
export type SourceSemester={
 sourceSemesterId:string;code:string;name:string|null;academicYear:string|null;semesterOrder:number|null;
 startDate:string|null;endDate:string|null;scholarshipSemesterId:string|null;
 selectable:boolean;unavailableReason:string|null;
};
export type SourceSemesterPage={items:SourceSemester[];page:number;size:number;totalElements:number};
export type DefaultSemester={semester:SourceSemester|null;reason:'NO_ELIGIBLE_SEMESTER'|'MANUAL_SELECTION_REQUIRED'|null};
export type SourceSemesterFilters={q?:string;page?:number;size?:number};
export type RoundConfiguration={ruleVersionId:string;applyGraduationEligibility:boolean;programTypeFilter:ProgramTypeFilter};
export type ConfigurationSelection={ruleVersionId:string|null;applyGraduationEligibility:boolean|null;programTypeFilter:ProgramTypeFilter|null};
export type CreateRoundCommand=UpdateRoundCommand&{sourceSemesterId:string};
export type UpdateRoundCommand=RoundConfiguration&{catalogRevision:string;scope:ScopeSelection};

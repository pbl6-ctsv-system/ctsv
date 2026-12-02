import type {Actions,Collection} from './types.ts';
export type AssignmentRole='LEADER'|'ADVISOR'|'REPRESENTATIVE';
export interface Person extends Actions {personId:string;code:string;name:string;kind:'STUDENT'|'STAFF';eligible:boolean;reason:string;jobTitle:string;teacher:boolean}
export interface Candidate extends Actions {studentId:string;studentCode:string;studentName:string;classId:string;classLabel:string;unitId:string;unitLabel:string;mergedClassId:string|null;cohortId:string|null;cohortLabel:string|null;trainingSystem:'CN'|'KS'|null;registeredCourses:number|null;eligibility:'ELIGIBLE'|'INELIGIBLE'|'INSUFFICIENT';reason:string;alreadyInRound:boolean}
export interface RosterFilters {search:string;unitId:string;classId:string;mergedClassId:string;cohortId:string;trainingSystem:string}
export const emptyRosterFilters:RosterFilters={search:'',unitId:'',classId:'',mergedClassId:'',cohortId:'',trainingSystem:''};
export interface FilterOption {id:string;label:string;unitId?:string;count?:number}
export interface CandidateCollection extends Collection<Candidate> {meta:Collection<Candidate>['meta']&{filters:{units:FilterOption[];classes:FilterOption[];mergedClasses:FilterOption[];cohorts:FilterOption[]};summary:{eligible:number;ineligible:number;insufficient:number}}}
export interface RosterSelection {mode:'ALL'|'CLASSES'|'STUDENTS';filters:RosterFilters;classIds:string[];studentIds:string[]}
export interface NewClassScope {classId:string;classLabel:string;unitId:string;leaderId:string|null;advisorId:string|null;leader:Person|null;advisor:Person|null;allowedActions:string[]}
export interface NewFacultyScope {unitId:string;unitLabel:string;representativeId:string|null;representative:Person|null;allowedActions:string[]}
export interface RosterPlan extends Actions {roundId:string;selection:RosterSelection;sourceToken:string;selectedCount:number;eligibleCount:number;ineligibleCount:number;insufficientCount:number;duplicateCount:number;toAddCount:number;newClasses:NewClassScope[];newFaculties:NewFacultyScope[];existingClasses:ClassAssignment[];existingFaculties:FacultyAssignment[];requiresAssignments:boolean}
export interface RosterReceipt extends Actions {roundId:string;addedCount:number;duplicateCount:number;ineligibleCount:number;insufficientCount:number;createdClassCount:number;createdFacultyCount:number;receiptId:string}
export interface RosterRow extends Actions {ballotId:string;studentId:string;studentCode:string;studentName:string;classRoundId:string;classId:string;classLabel:string;facultyRoundId:string;unitId:string;unitLabel:string;selfConfirmed:boolean;classLockedAt:string|null}
export interface AssignmentSlot extends Actions {role:AssignmentRole;person:Person|null;blockedReason:string|null}
export interface AssignmentHistory extends Actions {id:string;role:AssignmentRole;oldPerson:Person|null;newPerson:Person;reason:string;actorUserId:string;createdAt:string}
export interface ClassAssignment extends Actions {classRoundId:string;roundId:string;classId:string;classLabel:string;unitId:string;facultyRoundId:string;studentCount:number;leader:AssignmentSlot;advisor:AssignmentSlot;history:AssignmentHistory[]}
export interface FacultyAssignment extends Actions {facultyRoundId:string;roundId:string;unitId:string;unitLabel:string;representative:AssignmentSlot;classes:ClassAssignment[];history:AssignmentHistory[]}
export interface AssignmentCollection extends Collection<FacultyAssignment> {meta:Collection<FacultyAssignment>['meta']&{studentCount:number;missingCount:number;sourceReady:boolean;sourceReason:string;canOpen:boolean}}

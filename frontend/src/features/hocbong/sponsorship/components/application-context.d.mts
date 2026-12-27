export type Academic={referenceDate:string;semesterId:string|null;semesterName:string|null;academicYear:string|null;average:string|null;conduct:string|null;status:'AVAILABLE'|'SEMESTER_UNAVAILABLE'|'SEMESTER_AMBIGUOUS'|'ACADEMIC_UNAVAILABLE'|'ACADEMIC_AMBIGUOUS'|'SCORES_INCOMPLETE'};
export type ApplicationContext={applicationId:string;academic:Academic;notice:{content:string;conditions:string}};
export function parseAcademic(v:unknown):Academic;
export function parseApplicationContext(v:unknown,applicationId:string):ApplicationContext;
export function academicIssue(status:Academic['status']):string;
export function formatAcademicScore(value:string|null|undefined):string;

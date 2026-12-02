import type {ApiRequest,ApiResponse} from '../../shared/api/ApiClient.ts';
import {validateReason} from '../../shared/api/ApiClient.ts';
import type {Actions,DrlFieldError,Collection} from '../../features/drl/types.ts';
import type {AssignmentRole,AssignmentSlot,ClassAssignment,FacultyAssignment,RosterFilters,RosterPlan,RosterSelection} from '../../features/drl/organizationTypes.ts';
import {emptyRosterFilters} from '../../features/drl/organizationTypes.ts';
import {DrlAssignmentValidator} from './DrlAssignmentValidator.ts';
import {evaluationClass} from './FoundationSource.ts';
import type {ClassScope,FacultyScope} from './FoundationSource.ts';
import type {DrlState,RoundRecord} from './State.ts';
export interface OrganizationContext {state:DrlState;actor:string;request:ApiRequest;url:URL;path:string;now:number;sourceReady:boolean;sourceReason:string;fail:(status:number,code:string,message:string,errors?:DrlFieldError[])=>never;response:(data:unknown,kind?:string,id?:string,version?:number,status?:number)=>Promise<ApiResponse<unknown>>;collection:<T extends Actions>(items:T[],url:URL,actions?:string[])=>Collection<T>;match:(current:ApiResponse<unknown>)=>Promise<void>;hash:(value:string)=>Promise<string>}
export const isOrganizationPath=(path:string)=>/^\/dot\/\d+\/(danh-sach|ung-vien|phan-cong|goi-y|mo-dot)/.test(path);
export function organizationMethod(path:string):string|undefined {
 if(/^\/dot\/\d+\/(ung-vien|danh-sach|phan-cong|phan-cong\/ung-vien-phan-cong)$/.test(path))return 'GET';
 if(/^\/dot\/\d+\/(danh-sach\/(xem-truoc|bo-sung)|goi-y|mo-dot|phan-cong\/(lop|khoa)\/\d+\/thay-nguoi)$/.test(path))return 'POST';
 if(/^\/dot\/\d+\/phan-cong\/(lop|khoa)\/\d+$/.test(path))return 'GET,PUT';
 return undefined;
}
export const needsSource=(method:string,path:string)=>isOrganizationPath(path)&&(method!=='GET'||path.endsWith('/ung-vien')||path.endsWith('/ung-vien-phan-cong'));
export const canAddRoster=(round:RoundRecord,now:number)=>round.status==='CREATED'||round.status==='OPEN'&&now<Date.parse(round.schedule.commonSelfDeadline);
const normalize=(s:string)=>s.toLocaleLowerCase('vi').normalize('NFD').replace(/\p{Diacritic}/gu,'').replaceAll('đ','d');
function roleGuard(scope:ClassScope|FacultyScope,role:AssignmentRole,id:string|null):string|null {const block=scope.signing.find(s=>s.personId===id&&s.role===role);return block?block.status==='SIGNED'?'Người cũ đã ký trong vai trò/phạm vi này.':`Lượt ký ${block.status} của người cũ chưa được đối soát.`:null;}
export function slot(state:DrlState,round:RoundRecord,scope:ClassScope|FacultyScope,role:AssignmentRole,id:string|null,classId:string|null,unitId:string):AssignmentSlot {
 const blockedReason=roleGuard(scope,role,id),validator=new DrlAssignmentValidator(state.source);
 return {role,person:validator.person(role,id,classId,unitId,round.semesterId),blockedReason,allowedActions:round.status==='CREATED'?['update']:round.status==='OPEN'&&!blockedReason?['reassign']:[]};
}
export function classDto(state:DrlState,round:RoundRecord,scope:ClassScope):ClassAssignment {
 const cl=state.source.classes.find(c=>c.id===scope.classId)!,unitId=state.faculties.find(f=>f.facultyRoundId===scope.facultyRoundId)!.unitId,v=new DrlAssignmentValidator(state.source);
 return {classRoundId:scope.classRoundId,roundId:round.roundId,classId:scope.classId,classLabel:cl.label,unitId,facultyRoundId:scope.facultyRoundId,studentCount:state.ballots.filter(b=>b.classRoundId===scope.classRoundId).length,leader:slot(state,round,scope,'LEADER',scope.leaderId,scope.classId,unitId),advisor:slot(state,round,scope,'ADVISOR',scope.advisorId,scope.classId,unitId),history:scope.history.map(h=>({...h,oldPerson:v.person(h.role,h.oldPersonId,scope.classId,unitId,round.semesterId),newPerson:v.person(h.role,h.newPersonId,scope.classId,unitId,round.semesterId)!,allowedActions:[]})),allowedActions:round.status==='CREATED'?['update']:[]};
}
export function facultyDto(state:DrlState,round:RoundRecord,scope:FacultyScope):FacultyAssignment {
 const v=new DrlAssignmentValidator(state.source);return {facultyRoundId:scope.facultyRoundId,roundId:round.roundId,unitId:scope.unitId,unitLabel:state.source.units.find(u=>u.id===scope.unitId)!.label,representative:slot(state,round,scope,'REPRESENTATIVE',scope.representativeId,null,scope.unitId),classes:state.classes.filter(c=>c.facultyRoundId===scope.facultyRoundId).map(c=>classDto(state,round,c)),history:scope.history.map(h=>({...h,oldPerson:v.person(h.role,h.oldPersonId,null,scope.unitId,round.semesterId),newPerson:v.person(h.role,h.newPersonId,null,scope.unitId,round.semesterId)!,allowedActions:[]})),allowedActions:round.status==='CREATED'?['update']:[]};
}
export function assignmentErrors(state:DrlState,round:RoundRecord):DrlFieldError[] {
 const errors:DrlFieldError[]=[],v=new DrlAssignmentValidator(state.source);
 for(const f of state.faculties.filter(f=>f.roundId===round.roundId)){const reason=v.check('REPRESENTATIVE',f.representativeId,null,f.unitId,round.semesterId);if(reason)errors.push({field:`faculties.${f.unitId}.representativeId`,message:reason,code:'DRL_ASSIGNMENT_INVALID',scope:'FIELD'});}
 for(const c of state.classes.filter(c=>c.roundId===round.roundId)){const f=state.faculties.find(f=>f.facultyRoundId===c.facultyRoundId)!;for(const [role,id,field] of [['LEADER',c.leaderId,'leaderId'],['ADVISOR',c.advisorId,'advisorId']] as const){const reason=v.check(role,id,c.classId,f.unitId,round.semesterId);if(reason)errors.push({field:`classes.${c.classId}.${field}`,message:reason,code:'DRL_ASSIGNMENT_INVALID',scope:'FIELD'});}}
 return errors;
}
export function readCandidates(state:DrlState,round:RoundRecord,filters:RosterFilters){
 return state.source.students.filter(s=>s.present).map(s=>{
  const cl=state.source.classes.find(c=>c.id===evaluationClass(s,round.semesterId)&&c.present),unit=state.source.units.find(u=>u.id===cl?.unitId),academics=state.source.academics.filter(a=>a.studentId===s.id&&a.semesterId===round.semesterId),academic=academics[0],alreadyInRound=state.ballots.some(b=>b.roundId===round.roundId&&b.studentId===s.id);
  let eligibility:'ELIGIBLE'|'INELIGIBLE'|'INSUFFICIENT'='ELIGIBLE',reason='Có đăng ký học phần, chưa có kết quả chính thức học kỳ.';
  if(!cl||!unit){eligibility='INSUFFICIENT';reason='Thiếu lớp đánh giá hoặc Khoa quản lý lớp.';}
  else if(!academics.length||academic.registeredCourses===null){eligibility='INSUFFICIENT';reason='Chưa đủ dữ liệu học vụ: thiếu bản ghi hoặc HP đăng ký NULL.';}
  else if(academics.length!==1||academic.registeredCourses!<0){eligibility='INSUFFICIENT';reason='Dữ liệu học vụ bất thường (trùng hoặc số học phần âm); cần xác minh nguồn.';}
  else if(academic.registeredCourses===0){eligibility='INELIGIBLE';reason='Không có học phần đăng ký trong học kỳ (0).';}
  else if(state.source.officialResults.some(r=>r.studentId===s.id&&r.semesterId===round.semesterId)){eligibility='INELIGIBLE';reason='Đã có kết quả ĐRL chính thức cùng học kỳ.';}
  else if(!alreadyInRound&&state.ballots.some(b=>b.studentId===s.id&&state.rounds.some(r=>r.roundId===b.roundId&&r.semesterId===round.semesterId))){eligibility='INELIGIBLE';reason='Đã có phiếu ở đợt khác cùng học kỳ.';}
  return {studentId:s.id,studentCode:s.code,studentName:s.name,classId:cl?.id??'',classLabel:cl?.label??'Thiếu lớp',unitId:unit?.id??'',unitLabel:unit?.label??'Thiếu Khoa',mergedClassId:s.merged[round.semesterId]??(cl?.merged?cl.id:null),cohortId:s.cohortId,cohortLabel:s.cohortId?'Khóa 20'+s.cohortId:null,trainingSystem:s.trainingSystem,registeredCourses:academic?.registeredCourses??null,eligibility,reason,alreadyInRound,allowedActions:eligibility==='ELIGIBLE'||alreadyInRound?['create']:[]};
 }).filter(c=>(!filters.unitId||c.unitId===filters.unitId)&&(!filters.classId||c.classId===filters.classId)&&(!filters.mergedClassId||c.mergedClassId===filters.mergedClassId)&&(!filters.cohortId||c.cohortId===filters.cohortId)&&(!filters.trainingSystem||c.trainingSystem===filters.trainingSystem)&&(!filters.search||normalize(c.studentCode+' '+c.studentName+' '+c.classLabel).includes(normalize(filters.search))));
}
function selectionOf(input:unknown,ctx:OrganizationContext):RosterSelection {
 const body=input as RosterSelection;if(!body||!['ALL','CLASSES','STUDENTS'].includes(body.mode)||!body.filters||typeof body.filters!=='object'||Array.isArray(body.filters)||!Array.isArray(body.classIds)||!Array.isArray(body.studentIds)||body.classIds.some(x=>typeof x!=='string')||body.studentIds.some(x=>typeof x!=='string'))ctx.fail(400,'VALIDATION_ERROR','Phạm vi chọn sinh viên không hợp lệ.');
 const filters={...emptyRosterFilters,...body.filters};if(Object.values(filters).some(v=>typeof v!=='string')||filters.trainingSystem&&!['CN','KS'].includes(filters.trainingSystem))ctx.fail(400,'VALIDATION_ERROR','Bộ lọc C4 không hợp lệ.');
 return {mode:body.mode,filters,classIds:[...new Set(body.classIds)],studentIds:[...new Set(body.studentIds)]};
}
async function planRoster(ctx:OrganizationContext,round:RoundRecord,input:unknown):Promise<{plan:RosterPlan;rows:ReturnType<typeof readCandidates>}> {
 if(!canAddRoster(round,ctx.now))ctx.fail(409,'DRL_ROSTER_WINDOW_CLOSED','Chỉ bổ sung khi Đã lập hoặc Đang mở và chưa hết hạn SV chung.');
 const selection=selectionOf(input,ctx),filtered=readCandidates(ctx.state,round,selection.filters),rows=filtered.filter(c=>selection.mode==='ALL'||selection.mode==='CLASSES'&&selection.classIds.includes(c.classId)||selection.mode==='STUDENTS'&&selection.studentIds.includes(c.studentId));
 if(!rows.length)ctx.fail(400,'VALIDATION_ERROR','Chưa có sinh viên trong phạm vi đã chọn.');
 const own=rows.filter(c=>c.alreadyInRound),add=rows.filter(c=>!c.alreadyInRound&&c.eligibility==='ELIGIBLE'),newClasses:RosterPlan['newClasses']=[],newFaculties:RosterPlan['newFaculties']=[],v=new DrlAssignmentValidator(ctx.state.source);
 for(const row of add){
  if(!ctx.state.classes.some(c=>c.roundId===round.roundId&&c.classId===row.classId)&&!newClasses.some(c=>c.classId===row.classId)){
   const leaderId=v.suggest('LEADER',row.classId,row.unitId,round.semesterId),advisorId=v.suggest('ADVISOR',row.classId,row.unitId,round.semesterId);
   newClasses.push({classId:row.classId,classLabel:row.classLabel,unitId:row.unitId,leaderId,advisorId,leader:v.person('LEADER',leaderId,row.classId,row.unitId,round.semesterId),advisor:v.person('ADVISOR',advisorId,row.classId,row.unitId,round.semesterId),allowedActions:['update']});
  }
  if(!ctx.state.faculties.some(f=>f.roundId===round.roundId&&f.unitId===row.unitId)&&!newFaculties.some(f=>f.unitId===row.unitId)){
   const representativeId=v.suggest('REPRESENTATIVE',null,row.unitId,round.semesterId);
   newFaculties.push({unitId:row.unitId,unitLabel:row.unitLabel,representativeId,representative:v.person('REPRESENTATIVE',representativeId,null,row.unitId,round.semesterId),allowedActions:['update']});
  }
 }
 const sourceToken=await ctx.hash(JSON.stringify({roundId:round.roundId,version:round.version,selection,rows,source:ctx.state.source,newClasses,newFaculties}));
 return {rows,plan:{roundId:round.roundId,selection,sourceToken,selectedCount:rows.length,eligibleCount:rows.filter(c=>c.eligibility==='ELIGIBLE').length,ineligibleCount:rows.filter(c=>!c.alreadyInRound&&c.eligibility==='INELIGIBLE').length,insufficientCount:rows.filter(c=>!c.alreadyInRound&&c.eligibility==='INSUFFICIENT').length,duplicateCount:own.length,toAddCount:add.length,newClasses,newFaculties,existingClasses:ctx.state.classes.filter(c=>c.roundId===round.roundId).map(c=>classDto(ctx.state,round,c)),existingFaculties:ctx.state.faculties.filter(f=>f.roundId===round.roundId).map(f=>facultyDto(ctx.state,round,f)),requiresAssignments:round.status==='OPEN',allowedActions:['create']}};
}
export async function readOrganization(ctx:OrganizationContext):Promise<ApiResponse<unknown>|undefined> {
 const match=/^\/dot\/(\d+)\/(.*)$/.exec(ctx.path);if(!match)return;
 const round=ctx.state.rounds.find(r=>r.roundId===match[1]);if(!round)ctx.fail(404,'RESOURCE_NOT_FOUND','Không tìm thấy đợt.');const path=match[2],{state}=ctx;
 if(path==='ung-vien'){
  const filters={...emptyRosterFilters,...Object.fromEntries([...ctx.url.searchParams].filter(([key])=>key in emptyRosterFilters))};const rows=readCandidates(state,round!,filters),data=ctx.collection(rows,ctx.url,canAddRoster(round!,ctx.now)?['create']:[]);
  const classes=state.source.classes.filter(c=>c.present&&c.unitId),units=state.source.units.filter(u=>classes.some(c=>c.unitId===u.id));
  return ctx.response({...data,meta:{...data.meta,filters:{units:units.map(u=>({id:u.id,label:u.label})),classes:classes.map(c=>({id:c.id,label:c.label,unitId:c.unitId,count:rows.filter(r=>r.classId===c.id).length})),mergedClasses:classes.filter(c=>c.merged).map(c=>({id:c.id,label:c.label})),cohorts:[...new Set(state.source.students.map(s=>s.cohortId).filter((x):x is string=>!!x))].map(id=>({id,label:'Khóa 20'+id}))},summary:{eligible:rows.filter(r=>r.eligibility==='ELIGIBLE').length,ineligible:rows.filter(r=>r.eligibility==='INELIGIBLE').length,insufficient:rows.filter(r=>r.eligibility==='INSUFFICIENT').length}}});
 }
 if(path==='danh-sach'){
  const rows=state.ballots.filter(b=>b.roundId===round!.roundId).map(b=>{const student=state.source.students.find(s=>s.id===b.studentId),c=state.classes.find(c=>c.classRoundId===b.classRoundId)!,f=state.faculties.find(f=>f.facultyRoundId===c.facultyRoundId)!;return {ballotId:b.ballotId,studentId:b.studentId,studentCode:student?.code??b.studentCode,studentName:student?.name??b.studentName,classRoundId:b.classRoundId,classId:c.classId,classLabel:state.source.classes.find(x=>x.id===c.classId)?.label??b.classLabel,facultyRoundId:f.facultyRoundId,unitId:f.unitId,unitLabel:state.source.units.find(u=>u.id===f.unitId)!.label,selfConfirmed:b.selfConfirmed,classLockedAt:b.classLockedAt,allowedActions:[]};}).filter(r=>(!ctx.url.searchParams.get('unitId')||r.unitId===ctx.url.searchParams.get('unitId'))&&(!ctx.url.searchParams.get('classId')||r.classId===ctx.url.searchParams.get('classId'))&&normalize(r.studentCode+' '+r.studentName+' '+r.classLabel).includes(normalize(ctx.url.searchParams.get('search')??'')));
  const result=ctx.collection(rows,ctx.url,canAddRoster(round!,ctx.now)?['create']:[]);return ctx.response({...result,meta:{...result.meta,units:state.faculties.filter(f=>f.roundId===round!.roundId).map(f=>({id:f.unitId,label:state.source.units.find(u=>u.id===f.unitId)!.label,count:state.ballots.filter(b=>b.roundId===round!.roundId&&state.classes.some(c=>c.classRoundId===b.classRoundId&&c.facultyRoundId===f.facultyRoundId)).length})),classes:state.classes.filter(c=>c.roundId===round!.roundId).map(c=>({id:c.classId,label:state.source.classes.find(x=>x.id===c.classId)!.label,unitId:state.faculties.find(f=>f.facultyRoundId===c.facultyRoundId)!.unitId}))}});
 }
 if(path==='phan-cong'){
  const rows=state.faculties.filter(f=>f.roundId===round!.roundId).map(f=>facultyDto(state,round!,f)),result=ctx.collection(rows,ctx.url,round!.status==='CREATED'?['update']:[]);return ctx.response({...result,meta:{...result.meta,studentCount:state.ballots.filter(b=>b.roundId===round!.roundId).length,missingCount:assignmentErrors(state,round!).length,sourceReady:ctx.sourceReady,sourceReason:ctx.sourceReason,canOpen:ctx.sourceReady&&round!.status==='CREATED'&&state.ballots.some(b=>b.roundId===round!.roundId)&&assignmentErrors(state,round!).length===0}});
 }
 const detail=/^phan-cong\/(lop|khoa)\/(\d+)$/.exec(path);
 if(detail){if(detail[1]==='lop'){const c=state.classes.find(c=>c.classRoundId===detail[2]&&c.roundId===round!.roundId);if(!c)ctx.fail(404,'RESOURCE_NOT_FOUND','Không tìm thấy lớp–đợt.');return ctx.response(classDto(state,round!,c!),'class-assignment',c!.classRoundId,c!.version);}const f=state.faculties.find(f=>f.facultyRoundId===detail[2]&&f.roundId===round!.roundId);if(!f)ctx.fail(404,'RESOURCE_NOT_FOUND','Không tìm thấy Khoa–đợt.');return ctx.response(facultyDto(state,round!,f!),'faculty-assignment',f!.facultyRoundId,f!.version);}
 if(path==='phan-cong/ung-vien-phan-cong'){
  const role=ctx.url.searchParams.get('role') as AssignmentRole,unitId=ctx.url.searchParams.get('unitId')??'',classId=ctx.url.searchParams.get('classId'),q=normalize(ctx.url.searchParams.get('search')??'');if(!['LEADER','ADVISOR','REPRESENTATIVE'].includes(role))ctx.fail(400,'VALIDATION_ERROR','Vai trò phân công không hợp lệ.');
  const validator=new DrlAssignmentValidator(state.source),ids=role==='LEADER'?state.source.students.filter(s=>s.present&&evaluationClass(s,round!.semesterId)===classId).map(s=>s.id):state.source.staff.filter(s=>s.present&&s.unitId===unitId).map(s=>s.id),rows=ids.map(id=>validator.person(role,id,classId,unitId,round!.semesterId)!).filter(p=>normalize(p.code+' '+p.name).includes(q));return ctx.response(ctx.collection(rows,ctx.url));
 }
 return;
}
export async function previewRoster(ctx:OrganizationContext):Promise<ApiResponse<unknown>> {const round=ctx.state.rounds.find(r=>r.roundId===ctx.path.split('/')[2]);if(!round)ctx.fail(404,'RESOURCE_NOT_FOUND','Không tìm thấy đợt.');const {plan}=await planRoster(ctx,round!,ctx.request.body);return ctx.response(plan);}
export async function writeOrganization(ctx:OrganizationContext):Promise<ApiResponse<unknown>|undefined> {
 const match=/^\/dot\/(\d+)\/(.*)$/.exec(ctx.path);if(!match)return;const round=ctx.state.rounds.find(r=>r.roundId===match[1]);if(!round)ctx.fail(404,'RESOURCE_NOT_FOUND','Không tìm thấy đợt.');const path=match[2],{state}=ctx,body=ctx.request.body as Record<string,unknown>,v=new DrlAssignmentValidator(state.source);
 if(!body||typeof body!=='object'||Array.isArray(body))ctx.fail(400,'VALIDATION_ERROR','Dữ liệu yêu cầu phải là đối tượng.');
 const bad=(field:string,message:string):never=>ctx.fail(400,'DRL_ASSIGNMENT_INVALID',message,[{field,message,code:'DRL_ASSIGNMENT_INVALID',scope:'FIELD'}]);
 const audit=(action:string,id:string,before:unknown,after:unknown,reason:string)=>state.audits.push({auditId:String(state.nextId++),actorUserId:ctx.actor,action,targetId:id,createdAt:new Date(ctx.now).toISOString(),reason,before,after});
 if(path==='danh-sach/bo-sung'){
  const {plan,rows}=await planRoster(ctx,round!,body.selection);if(body.sourceToken!==plan.sourceToken)ctx.fail(409,'DRL_ROSTER_PREVIEW_STALE','Nguồn hoặc phạm vi đã đổi. Đọc lại phạm vi, giữ nội dung phân công và khóa yêu cầu.');
  const supplied=body.assignments as {classes?:{classId:string;leaderId:string|null;advisorId:string|null}[];faculties?:{unitId:string;representativeId:string|null}[]}|undefined;
  if(supplied!==undefined&&(!supplied||typeof supplied!=='object'||Array.isArray(supplied)))bad('assignments','Phân công cần đối tượng lớp và Khoa.');
  for(const [kind,idField,personFields,scopeIds] of [['classes','classId',['leaderId','advisorId'],plan.newClasses.map(c=>c.classId)],['faculties','unitId',['representativeId'],plan.newFaculties.map(f=>f.unitId)]] as const){
    const entries=supplied?.[kind];if(entries===undefined)continue;
    if(!Array.isArray(entries))bad(`assignments.${kind}`,'Phân công cần danh sách.');
    const seen=new Set<string>();
    for(const [i,entry] of entries.entries()){
      const item=entry as unknown as Record<string,unknown>,field=`assignments.${kind}[${i}]`;
      if(!item||typeof item!=='object'||Array.isArray(item))bad(field,'Mỗi phân công cần một đối tượng.');
      const id=item[idField];if(typeof id!=='string'||!scopeIds.includes(id)||seen.has(id))bad(`${field}.${idField}`,'Phạm vi phải mới, thuộc preview và xuất hiện đúng một lần.');
      seen.add(id as string);
      for(const name of personFields)if(item[name]!==null&&typeof item[name]!=='string')bad(`${field}.${name}`,'Chọn ID người hoặc null.');
    }
  }
  const newFaculties=plan.newFaculties.map(f=>({...f,representativeId:supplied?.faculties?.find(s=>s.unitId===f.unitId)?.representativeId??null})),newClasses=plan.newClasses.map(c=>({...c,leaderId:supplied?.classes?.find(s=>s.classId===c.classId)?.leaderId??null,advisorId:supplied?.classes?.find(s=>s.classId===c.classId)?.advisorId??null}));
  if(plan.requiresAssignments){const errors:DrlFieldError[]=[];for(const f of newFaculties){const reason=v.check('REPRESENTATIVE',f.representativeId,null,f.unitId,round!.semesterId);if(reason)errors.push({field:`assignments.faculties.${f.unitId}.representativeId`,message:reason,code:'DRL_ASSIGNMENT_INVALID',scope:'FIELD'});}for(const c of newClasses)for(const [role,id,field]of [['LEADER',c.leaderId,'leaderId'],['ADVISOR',c.advisorId,'advisorId']] as const){const reason=v.check(role,id,c.classId,c.unitId,round!.semesterId);if(reason)errors.push({field:`assignments.classes.${c.classId}.${field}`,message:reason,code:'DRL_ASSIGNMENT_INVALID',scope:'FIELD'});}if(errors.length)ctx.fail(400,'DRL_ASSIGNMENT_INVALID','Đợt đang mở: cần đủ phân công hợp lệ cho từng phạm vi mới. Chưa thêm sinh viên nào.',errors);}
  else {for(const f of newFaculties)if(f.representativeId){const error=v.check('REPRESENTATIVE',f.representativeId,null,f.unitId,round!.semesterId);if(error)bad('assignments.faculties.'+f.unitId+'.representativeId',error);}for(const c of newClasses)for(const [role,id,field]of [['LEADER',c.leaderId,'leaderId'],['ADVISOR',c.advisorId,'advisorId']] as const)if(id){const error=v.check(role,id,c.classId,c.unitId,round!.semesterId);if(error)bad(`assignments.classes.${c.classId}.${field}`,error);}}
  for(const f of newFaculties)state.faculties.push({facultyRoundId:String(state.nextId++),roundId:round!.roundId,unitId:f.unitId,representativeId:f.representativeId,version:1,signing:[],history:[]});
  for(const c of newClasses)state.classes.push({classRoundId:String(state.nextId++),roundId:round!.roundId,facultyRoundId:state.faculties.find(f=>f.roundId===round!.roundId&&f.unitId===c.unitId)!.facultyRoundId,classId:c.classId,leaderId:c.leaderId,advisorId:c.advisorId,version:1,signing:[],history:[]});
  const adding=rows.filter(c=>c.eligibility==='ELIGIBLE'&&!c.alreadyInRound);for(const row of adding){const c=state.classes.find(c=>c.roundId===round!.roundId&&c.classId===row.classId)!;state.ballots.push({ballotId:String(state.nextId++),roundId:round!.roundId,studentId:row.studentId,studentCode:row.studentCode,studentName:row.studentName,classRoundId:c.classRoundId,classLabel:row.classLabel,extendedSelfDeadline:null,selfConfirmed:false,selfConfirmedAt:null,classLockedAt:null,version:1,deadlineHistory:[]});c.version++;state.faculties.find(f=>f.facultyRoundId===c.facultyRoundId)!.version++;}
  round!.version++;const receipt={roundId:round!.roundId,receiptId:String(state.nextId++),addedCount:adding.length,duplicateCount:plan.duplicateCount,ineligibleCount:plan.ineligibleCount,insufficientCount:plan.insufficientCount,createdClassCount:newClasses.length,createdFacultyCount:newFaculties.length,allowedActions:[]};audit('DRL_ROSTER_ADD',round!.roundId,null,receipt,'Bổ sung theo phạm vi đã kiểm C3/C4.');return ctx.response(receipt,undefined,undefined,undefined,201);
 }
 if(path==='goi-y'){
  if(round!.status!=='CREATED')ctx.fail(409,'DRL_ROUND_CHANGE_FORBIDDEN','Gợi ý theo lô chỉ áp dụng khi đợt Đã lập.');
  for(const f of state.faculties.filter(f=>f.roundId===round!.roundId)){if(!f.representativeId){f.representativeId=v.suggest('REPRESENTATIVE',null,f.unitId,round!.semesterId);f.version++;}}
  for(const c of state.classes.filter(c=>c.roundId===round!.roundId)){const f=state.faculties.find(f=>f.facultyRoundId===c.facultyRoundId)!;if(!c.leaderId)c.leaderId=v.suggest('LEADER',c.classId,f.unitId,round!.semesterId);if(!c.advisorId)c.advisorId=v.suggest('ADVISOR',c.classId,f.unitId,round!.semesterId);c.version++;}
  round!.version++;audit('DRL_ASSIGNMENT_SUGGEST',round!.roundId,null,null,'Chỉ điền vị trí còn trống; không ghi đè người đã lưu.');return ctx.response({roundId:round!.roundId,allowedActions:[]});
 }
 if(path==='mo-dot'){
  if(round!.status!=='CREATED')ctx.fail(409,'DRL_ROUND_CHANGE_FORBIDDEN','Chỉ mở đợt đang Đã lập.');
  const errors=assignmentErrors(state,round!);if(!state.ballots.some(b=>b.roundId===round!.roundId))ctx.fail(409,'DRL_ROUND_NOT_READY','Cần ít nhất một sinh viên trước khi mở đợt.');if(errors.length)ctx.fail(409,'DRL_ASSIGNMENT_INVALID','Còn phạm vi thiếu hoặc sai phân công.',errors);
  round!.status='OPEN';round!.version++;audit('DRL_ROUND_OPEN',round!.roundId,'CREATED','OPEN','Mở đợt sau khi kiểm đủ sinh viên và phân công.');return ctx.response({roundId:round!.roundId,status:'OPEN',allowedActions:[]});
 }
 const scopePath=/^phan-cong\/(lop|khoa)\/(\d+)(\/thay-nguoi)?$/.exec(path);
 if(scopePath){
  const isClass=scopePath[1]==='lop',scope=isClass?state.classes.find(c=>c.roundId===round!.roundId&&c.classRoundId===scopePath[2]):state.faculties.find(f=>f.roundId===round!.roundId&&f.facultyRoundId===scopePath[2]);if(!scope)ctx.fail(404,'RESOURCE_NOT_FOUND','Không tìm thấy phạm vi.');
  const cl=isClass?scope as ClassScope:null,f=isClass?state.faculties.find(f=>f.facultyRoundId===cl!.facultyRoundId)!:scope as FacultyScope;
  await ctx.match(await ctx.response(isClass?classDto(state,round!,cl!):facultyDto(state,round!,f),isClass?'class-assignment':'faculty-assignment',scopePath[2],scope!.version));
  if(scopePath[3]){
    if(round!.status!=='OPEN')ctx.fail(409,'DRL_ROUND_CHANGE_FORBIDDEN','Thay người áp dụng ở đợt đang mở.');const role=body.role as AssignmentRole;if(!((isClass&&['LEADER','ADVISOR'].includes(role))||(!isClass&&role==='REPRESENTATIVE')))bad('role','Vai trò không thuộc phạm vi.');
    const oldId=role==='LEADER'?cl!.leaderId:role==='ADVISOR'?cl!.advisorId:f.representativeId,block=roleGuard(scope!,role,oldId);if(block)ctx.fail(409,'DRL_REASSIGNMENT_BLOCKED',block);
    if(typeof body.reason!=='string'||validateReason(body.reason))bad('reason','Lý do cần từ 5–500 ký tự sau trim.');if(typeof body.personId!=='string'||body.personId===oldId)bad('personId','Chọn người mới khác người đang phụ trách.');const invalid=v.check(role,body.personId as string,cl?.classId??null,f.unitId,round!.semesterId);if(invalid)bad('personId',invalid);
    if(role==='LEADER')cl!.leaderId=body.personId as string;else if(role==='ADVISOR')cl!.advisorId=body.personId as string;else f.representativeId=body.personId as string;
    scope!.history.push({id:String(state.nextId++),role,oldPersonId:oldId,newPersonId:body.personId as string,reason:(body.reason as string).trim(),actorUserId:ctx.actor,createdAt:new Date(ctx.now).toISOString()});audit('DRL_REASSIGN',scopePath[2],oldId,body.personId,(body.reason as string).trim());
  }else{
    if(round!.status!=='CREATED')ctx.fail(409,'DRL_ROUND_CHANGE_FORBIDDEN','Sau mở đợt phải dùng thay người có lý do.');
    const fields=isClass?[['LEADER','leaderId'],['ADVISOR','advisorId']] as const:[['REPRESENTATIVE','representativeId']] as const;
    for(const [role,field]of fields){const id=body[field];if(id!==null&&typeof id!=='string')bad(field,'Chọn người hoặc để trống.');if(id){const invalid=v.check(role,id as string,cl?.classId??null,f.unitId,round!.semesterId);if(invalid)bad(field,invalid);}if(field==='leaderId')cl!.leaderId=id as string|null;else if(field==='advisorId')cl!.advisorId=id as string|null;else f.representativeId=id as string|null;}
    audit('DRL_ASSIGNMENT_SAVE',scopePath[2],null,body,'Hoàn thiện phân công trước khi mở đợt.');
  }
  scope!.version++;round!.version++;return ctx.response(isClass?classDto(state,round!,cl!):facultyDto(state,round!,f),isClass?'class-assignment':'faculty-assignment',scopePath[2],scope!.version);
 }
 return;
}



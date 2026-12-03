import type {AssignmentRole,Person} from '../../features/drl/organizationTypes.ts';
import {evaluationClass} from './FoundationSource.ts';
import type {FoundationSource} from './FoundationSource.ts';
export class DrlAssignmentValidator {
 private source:FoundationSource;
 constructor(source:FoundationSource){this.source=source;}
 check(role:AssignmentRole,personId:string|null,classId:string|null,unitId:string,semesterId:string):string|null {
  if(!personId)return 'Chưa phân công người phụ trách.';
  if(role==='LEADER'){const p=this.source.students.find(p=>p.id===personId);return p?.present&&evaluationClass(p,semesterId)===classId?null:'LT phải là SV hiện diện thuộc lớp đánh giá, kể cả ngoài danh sách xét.';}
  const p=this.source.staff.find(p=>p.id===personId);
  if(!p?.present||!p.active||p.unitId!==unitId)return 'Cán bộ phải đang công tác tại Khoa quản lý lớp.';
  if(role==='ADVISOR'&&!p.teacher)return 'GVCN phải là giáo viên thuộc Khoa quản lý lớp.';
  if(role==='REPRESENTATIVE'&&!['HEAD','DEPUTY'].includes(p.position??''))return 'Đại diện Khoa phải là Trưởng hoặc Phó trưởng khoa đang công tác.';
  return null;
 }
 person(role:AssignmentRole,id:string|null,classId:string|null,unitId:string,semesterId:string):Person|null {
  if(!id)return null;const p=role==='LEADER'?this.source.students.find(p=>p.id===id):this.source.staff.find(p=>p.id===id);if(!p)return null;
  const staff='teacher' in p?p:null,reason=this.check(role,id,classId,unitId,semesterId);
  return {personId:id,code:p.code,name:p.name,kind:role==='LEADER'?'STUDENT':'STAFF',eligible:!reason,reason:reason??'Đủ điều kiện',jobTitle:staff?.position==='HEAD'?'Trưởng khoa':staff?.position==='DEPUTY'?'Phó trưởng khoa':staff?.position==='SECRETARY'?'Thư ký khoa':staff?'Chưa có chức vụ':'Sinh viên',teacher:staff?.teacher??false,allowedActions:[]};
 }
 suggest(role:AssignmentRole,classId:string|null,unitId:string,semesterId:string):string|null {
  const candidates=role==='LEADER'?this.source.students.filter(p=>p.position==='LT').map(p=>p.id):role==='ADVISOR'?this.source.advisors.filter(a=>a.classId===classId&&a.semesterId===semesterId).map(a=>a.personId):this.source.staff.filter(p=>p.position==='HEAD').map(p=>p.id);
  const valid=[...new Set(candidates)].filter(id=>!this.check(role,id,classId,unitId,semesterId));return valid.length===1?valid[0]:null;
 }
}

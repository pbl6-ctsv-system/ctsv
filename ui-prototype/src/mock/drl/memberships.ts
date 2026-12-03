import type {AreaAccess,DynamicScope} from '../../shared/authz/types.ts';
import {MockAuthzBackend} from '../authz/MockAuthzBackend.ts';
import type {DrlState} from './State.ts';
function memberships(state:DrlState,user:{studentId:string|null;staffId:string|null},scope:DynamicScope){
 const rows:{id:string;roleCode:'sinh_vien'|'lop_truong'|'gvcn'|'khoa';mode:'ACTIVE'|'HISTORY_ONLY'}[]=[];
 for(const round of state.rounds.filter(r=>r.status!=='CREATED')){const mode=round.status==='OPEN'?'ACTIVE' as const:'HISTORY_ONLY' as const;
  if(scope==='CA_NHAN'&&user.studentId)for(const b of state.ballots.filter(b=>b.roundId===round.roundId&&b.studentId===user.studentId))rows.push({id:b.ballotId,roleCode:'sinh_vien',mode});
  if(scope==='LOP')for(const c of state.classes.filter(c=>c.roundId===round.roundId)){if(user.studentId&&c.leaderId===user.studentId)rows.push({id:c.classRoundId,roleCode:'lop_truong',mode});if(user.staffId&&c.advisorId===user.staffId)rows.push({id:c.classRoundId,roleCode:'gvcn',mode});}
  if(scope==='DON_VI'&&user.staffId)for(const f of state.faculties.filter(f=>f.roundId===round.roundId&&f.representativeId===user.staffId))rows.push({id:f.facultyRoundId,roleCode:'khoa',mode});
 }
 return rows;
}
/** Update only areas whose actual assignments changed; preserve unrelated Task1 fixture roles/scopes. */
export function publishMembershipChanges(auth:MockAuthzBackend,before:DrlState,after:DrlState,actor:string){
 const touched=new Set<string>();
 for(const user of auth.state.users)for(const scope of ['CA_NHAN','LOP','DON_VI'] as const){const old=memberships(before,user,scope),next=memberships(after,user,scope);if(JSON.stringify(old)===JSON.stringify(next))continue;
  const roleCodes=[...new Set(next.map(r=>r.roleCode))],roleAccess=roleCodes.map(roleCode=>({roleCode,mode:next.some(r=>r.roleCode===roleCode&&r.mode==='ACTIVE')?'ACTIVE' as const:'HISTORY_ONLY' as const}));
  const area:AreaAccess|null=roleAccess.length?{mode:roleAccess.some(r=>r.mode==='ACTIVE')?'ACTIVE':'HISTORY_ONLY',roleAccess,navPermissions:[]}:null;
  const overrides=auth.state.drlContextOverrides.get(user.userId)??{};overrides[scope]=area;auth.state.drlContextOverrides.set(user.userId,overrides);touched.add(user.userId);
 }
 touched.add(actor);for(const userId of touched)auth.state.userVersions.set(userId,(auth.state.userVersions.get(userId)??0)+1);
}

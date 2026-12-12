import {id,integer,nullableText,record} from './validation.mjs';
export const GROUP_MEDIA='application/vnd.ctsv.hocbong.configured-groups-1+json';
/** @param {{groupId:string}} group */
export const groupKey=group=>group.groupId;
/** @param {unknown} value @returns {value is import('../types/grouped-round').Group} */
export function isGroup(value){
 const r=record(value),nullableId=v=>v===null||id(v);
 if(!r||'internalMajorId' in r||!id(r.cohortId)||!id(r.groupId)||typeof r.groupName!=='string'||!nullableId(r.facultyId)||!nullableId(r.nationalMajorId)
  ||!(r.admissionYear===null||integer(r.admissionYear,1,9999))||!['cohortCode','facultyCode','facultyName','nationalMajorCode','nationalMajorName'].every(k=>nullableText(r[k]))||!Array.isArray(r.programmes)
  ||!integer(r.membershipRevision,1,2147483647)||!integer(r.currentMembershipRevision,1,2147483647)||typeof r.deleted!=='boolean'||r.membershipChanged!==(r.deleted||r.membershipRevision!==r.currentMembershipRevision))return false;
 return r.programmes.every(v=>{const p=record(v);return p&&id(p.id)&&nullableText(p.code)&&nullableText(p.name)&&(p.programType===null||p.programType==='CN'||p.programType==='KS')&&nullableId(p.startSemesterId)&&nullableText(p.startSemesterCode);})&&new Set(r.programmes.map(p=>String(record(p)?.id))).size===r.programmes.length;
}

/** @param {{cohortId:string,groupId:string}} g */
export const resultGroupKey=g=>g.cohortId+':'+g.groupId;

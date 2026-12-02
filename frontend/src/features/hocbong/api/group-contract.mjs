import {id,integer,nullableText,record} from './validation.mjs';
export const GROUP_MEDIA='application/vnd.ctsv.hocbong.groups-1+json';
/** @param {{cohortId:string,internalMajorId:string}} group */
export const groupKey=group=>group.cohortId+':'+group.internalMajorId;
/** @param {unknown} value @returns {value is import('../types/grouped-round').Group} */
export function isGroup(value){
 const r=record(value),nullableId=v=>v===null||id(v);
 if(!r||!id(r.cohortId)||!id(r.internalMajorId)||!nullableId(r.facultyId)||!nullableId(r.nationalMajorId)
  ||!(r.admissionYear===null||integer(r.admissionYear,1,9999))||!['cohortCode','facultyCode','facultyName','nationalMajorCode','nationalMajorName','internalMajorCode','internalMajorName'].every(k=>nullableText(r[k]))||!Array.isArray(r.programmes))return false;
 return r.programmes.every(v=>{const p=record(v);return p&&id(p.id)&&nullableText(p.code)&&nullableText(p.name)&&(p.programType===null||p.programType==='CN'||p.programType==='KS')&&nullableId(p.startSemesterId)&&nullableText(p.startSemesterCode);})&&new Set(r.programmes.map(p=>String(record(p)?.id))).size===r.programmes.length;
}

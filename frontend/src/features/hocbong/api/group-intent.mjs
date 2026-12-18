import {id} from './validation.mjs';
const account=v=>typeof v==='string'&&v.length>0&&v.length<=256&&!/[\u0000-\u001f\u007f]/.test(v);
const storageKey=(owner,version)=>'hocbong:group-create:'+version+':'+owner;
const bad=()=>Error('Thông tin phục hồi yêu cầu nhóm không hợp lệ.');
export function groupIntent(v,owner){
 const c=v?.command,legacy=!!c&&Object.hasOwn(c,'nationalMajorId');
 if(!account(owner)||v?.accountId!==owner||typeof v.key!=='string'||!/^[0-9a-f]{8}-[0-9a-f]{4}-4[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/.test(v.key)
  ||!c||typeof c.name!=='string'||!c.name.trim()||c.name.length>256||!['cohortId','facultyId','semesterId'].every(k=>id(c[k]))
  ||legacy&&(!id(c.nationalMajorId)||v.contractVersion!==undefined&&v.contractVersion!==1)
  ||!legacy&&v.contractVersion!==2||!Array.isArray(c.programmeIds)||!c.programmeIds.length||c.programmeIds.length>2000||!c.programmeIds.every(id)
  ||new Set(c.programmeIds).size!==c.programmeIds.length||typeof c.openingBalance!=='string'||c.openingBalance.length>39||!/^-?(0|[1-9][0-9]*)(\.[0-9]{1,12})?$/.test(c.openingBalance)
  ||c.openingBalance.replace(/^-/,'').split('.')[0].length>25||typeof c.catalogRevision!=='string'||!/^[A-Za-z0-9_-]{43}$/.test(c.catalogRevision))throw bad();
 return{...legacy?{}:{contractVersion:/** @type {const} */(2)},accountId:owner,key:v.key,command:{name:c.name,cohortId:c.cohortId,facultyId:c.facultyId,...legacy?{nationalMajorId:c.nationalMajorId}:{},programmeIds:[...c.programmeIds],semesterId:c.semesterId,openingBalance:c.openingBalance,catalogRevision:c.catalogRevision}};
}
export function loadGroupIntent(storage,owner){
 if(!account(owner))throw Error('Chưa xác định được tài khoản thao tác.');
 for(const version of [2,1]){const text=storage.getItem(storageKey(owner,version));if(text===null)continue;if(text.length>160000)throw bad();const safe=groupIntent(JSON.parse(text),owner);if((safe.contractVersion??1)!==version)throw bad();return safe;}return null;
}
export function saveGroupIntent(storage,v){const safe=groupIntent(v,v.accountId);storage.setItem(storageKey(safe.accountId,safe.contractVersion??1),JSON.stringify(safe));}
export function clearGroupIntent(storage,owner){if(account(owner)){storage.removeItem(storageKey(owner,2));storage.removeItem(storageKey(owner,1));}}
/** Explicit user action after a legacy receipt lookup returned404. Preserve the exact old command for reconciliation. */
export function retireLegacyGroupIntent(storage,owner,key){
 const text=storage.getItem(storageKey(owner,1));if(text===null)throw bad();const safe=groupIntent(JSON.parse(text),owner);
 if(safe.contractVersion===2||safe.key!==key)throw bad();
 storage.setItem('hocbong:group-create:legacy:'+owner+':'+key,JSON.stringify(safe));storage.removeItem(storageKey(owner,1));
}

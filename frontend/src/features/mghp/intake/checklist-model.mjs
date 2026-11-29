export function checklistSourceKey(view){return view&&['applicationId','submissionId','policyVersionId','definitionVersion'].every(k=>typeof view[k]==='string'&&view[k])?[view.applicationId,view.submissionId,view.policyVersionId,view.definitionVersion].join(':'):'';}
export function pendingChecklistKeys(view){const checked=new Set(view?.checkedKeys??[]);return (view?.items??[]).filter(i=>!checked.has(i.key)).map(i=>i.key);}
export function checklistReady(view){if(!checklistSourceKey(view)||!view.items?.length||!Array.isArray(view.checkedKeys))return false;return new Set(view.checkedKeys).size===view.checkedKeys.length&&view.checkedKeys.length===view.items.length&&pendingChecklistKeys(view).length===0;}
export function checklistRequest(view,checked){
 if(!checklistSourceKey(view)||!Array.isArray(checked))throw new Error('Chưa có đúng nguồn điều kiện để lưu.');
 const keys=view.items.map(i=>i.key),unique=new Set(checked);if(unique.size!==checked.length||checked.some(k=>!keys.includes(k)))throw new Error('Điều kiện không thuộc hồ sơ đang xem.');
 return {submissionId:view.submissionId,policyVersionId:view.policyVersionId,definitionVersion:view.definitionVersion,checkedKeys:keys.filter(k=>unique.has(k))};
}

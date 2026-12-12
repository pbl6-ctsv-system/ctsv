import assert from 'node:assert/strict';

const same=(a,b)=>JSON.stringify([...a].sort())===JSON.stringify([...b].sort());

/** Local IDs can be reused after reset. Require the immutable server creation audit as well. */
export function verifiedSyntheticGrant(receipt,userId,grantId,actorUserId,entries){
 if(receipt?.Marker!=='SYN-HBAZ-20261212'||receipt.Database!=='ctsv_dev'||receipt.UserId!==userId||receipt.GrantId!==grantId||!/^[-0-9a-f]{36}$/i.test(receipt.RequestId??''))return false;
 const matches=entries.filter(entry=>entry.targetType==='GRANT'&&entry.targetId===grantId&&entry.actorUserId===actorUserId&&entry.action==='GRANT_CREATE'&&typeof entry.correlationId==='string'&&entry.correlationId.toLowerCase()===receipt.RequestId.toLowerCase()&&entry.reason==='SYN-HBAZ-20261212 DEV canonical specialist rollout');
 if(matches.length!==1)return false;
 try{const after=JSON.parse(matches[0].afterSnapshot);return after.grantId===grantId&&after.userId===userId&&after.roleCode==='cv_ctsv'&&after.moduleCode==='HOC_BONG';}catch{return false;}
}

/** Test-harness cleanup only. Never retry an ambiguous PUT or overwrite a concurrent DENY edit. */
export async function withTemporaryDeny({before,blocked,read,write,work}){
 const original=before.body.effectiveBreakdown.deniedPermissions;
 try {
  // An attempted request may have committed even when no response reaches this process.
  await write(blocked,before.headers.etag,'temporary');
  return await work();
 } finally {
  const current=await read(),denied=current.body.effectiveBreakdown.deniedPermissions;
  if(!same(denied,original)){
   assert(same(denied,blocked),'Concurrent DENY edit; preserve it and inspect the public grant history');
   try {await write(original,current.headers.etag,'restore');}
   catch(error){
    // Restore may also have committed with a lost acknowledgement. Read, never resend blindly.
    const after=await read();if(!same(after.body.effectiveBreakdown.deniedPermissions,original))throw error;
   }
  }
 }
}

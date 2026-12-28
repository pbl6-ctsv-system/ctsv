// Synthetic Integration only. Dispatch a single named flow, never grant permanent access.
import {randomUUID} from 'node:crypto'
import assert from 'node:assert/strict'
import {send,session as login,json,check,csrf,permissions,logoutAll} from './demo-https.mjs'

const flow=process.argv[2]
const modules={files:'MGHP',mghp:'MGHP',hocbong:'HOC_BONG',shcn:'SHCN',drl:'DRL',
  consolidate:'SHCN',policy:'MGHP',scholarship:'HOC_BONG'}
assert(Object.hasOwn(modules,flow))
const users=new Map()
async function session(code){
  assert([undefined,'D4CB01','D4CB02','D4CB03','D4SV01'].includes(code))
  if(!users.has(code)) users.set(code,await login(code))
  return users.get(code)
}

const grants='/api/ctsv/nen-tang/quan-tri/phan-quyen/cap-quyen'
let created
async function grant(moduleCode){
  assert(moduleCode===modules[flow] && flow!=='drl')
  const specialist=await session('D4CB03')
  if(created) return specialist
  const actor=json(await send(permissions,'GET',specialist))
  const userId=String(actor.identity.userId)
  assert(/^[1-9]\d*$/.test(userId) && actor.managementPermissions.DRL?.length)
  const manager=await session()
  const query=grants+'?userId='+userId+'&roleCode=cv_ctsv&moduleCode='+moduleCode+'&status=ACTIVE'
  assert.equal(json(await send(query,'GET',manager)).items.length,0)
  const now=Date.now(), effectiveTo=new Date(now+599000).toISOString()
  const response=check(await send(grants,'POST',{...manager,...csrf,'content-type':'application/json','idempotency-key':randomUUID()},
    JSON.stringify({userId,roleCode:'cv_ctsv',moduleCode,effectiveFrom:new Date(now-1000).toISOString(),
      effectiveTo,reason:'D6 synthetic '+moduleCode+' verification'})),201)
  const detail=JSON.parse(response.body)
  assert(String(detail.userId)===userId && detail.moduleCode===moduleCode && /^\d+$/.test(detail.grantId))
  created={path:grants+'/'+detail.grantId,manager,query,etag:response.headers.etag??detail.etag}
  assert(json(await send(permissions,'GET',specialist)).managementPermissions[moduleCode]?.length)
  console.log('Temporary grant',moduleCode,'expires',effectiveTo)
  return specialist
}
async function revoke(){
  if(!created)return
  const {manager,path,query,etag}=created
  const current=check(await send(path,'GET',manager),200)
  assert(etag && (current.headers.etag??json(current).etag)===etag)
  check(await send(path+'/thu-hoi','POST',{...manager,...csrf,'if-match':etag,'content-type':'application/json'},
    JSON.stringify({reason:'D6 synthetic verification complete'})),200)
  assert.equal(json(await send(query,'GET',manager)).items.length,0)
  console.log('Revocation confirmed',modules[flow])
}
try{
  const overview=json(await send('/api/ctsv/nen-tang/quan-tri/dong-bo/tong-quan','GET',await session()))
  assert(!overview.source.configured && overview.source.sourceCode==='SIMULATED')
  const version=process.argv[3]==='v5'?5:6
  assert(overview.resources.length===27 && overview.resources.every(r=>r.readEligible && r.checkpoint.ctVersion===version))
  const run=(await import('./d6-'+flow+'.mjs'))[flow]
  await run({send,session,json,check,csrf,grant})
}finally{
  try{await revoke()}finally{await logoutAll()}
}

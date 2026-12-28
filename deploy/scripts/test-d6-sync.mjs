import assert from 'node:assert/strict'
import {randomUUID} from 'node:crypto'
import {setTimeout as wait} from 'node:timers/promises'
import {session,send,csrf,json,check,logoutAll} from './demo-https.mjs'

const mode=process.argv[2]
assert(['delta','verify','disabled','programme','verify-programme','steady','verify-steady'].includes(mode))
const steady=mode.endsWith('steady')
if(steady)assert(['integration','d7pair'].includes(process.env.D7_TARGET),'Explicit D7 sync target required')
else assert(!process.env.D7_TARGET || process.env.D7_TARGET==='integration')
const programme=mode.endsWith('programme') || steady
const verify=mode.startsWith('verify')
const version=programme?6:5
const sync='/api/ctsv/nen-tang/quan-tri/dong-bo/'
try{
  const admin=await session()
  const get=async path=>json(await send(sync+path,'GET',admin))
  const before=await get('tong-quan')
  assert(before.source.sourceCode==='SIMULATED' && before.source.configured===(mode!=='disabled'))
  assert(before.readiness.readyCount===27 && !before.activeGroups.length)
  const changed=steady?[]:programme?['programs']:['classes','staff','academic-results']
  if(!verify && mode!=='disabled')assert(before.resources.every(row=>row.checkpoint.ctVersion===(steady?version:version-1)),'Unexpected baseline')
  const response=verify?null:await send(sync+'goi','POST',{...admin,...csrf,'content-type':'application/json','idempotency-key':randomUUID()},
    JSON.stringify({scope:'ALL',reason:steady?'D7 synthetic continuity':'D6 synthetic source verification'}))
  if(mode==='disabled'){
    assert.equal(JSON.parse(check(response,409).body).errorCode,'SYNC_SOURCE_NOT_OPEN')
    assert.equal((await get('tong-quan')).latestGroup.groupId,before.latestGroup.groupId)
    const history=await get('luot?page=0&size=20')
    assert(history.items.length>0)
    const student=await session('D4SV01')
    check(await send(sync+'tong-quan','GET',student),403)
    console.log('Disabled 409, history accessible, student rejected 403')
  }else{
    const {groupId}=verify?before.latestGroup:JSON.parse(check(response,202).body)
    let group
    for(let attempt=0;attempt<120;attempt++){
      group=await get('goi/'+groupId)
      if(!['PENDING','RUNNING'].includes(group.status))break
      await wait(1000)
    }
    assert.equal(group.status,'SUCCESS')
    assert.equal(group.items.length,27)
    const after=await get('tong-quan')
    const tuition=['tuition-paid-lines','tuition-due-lines']
    assert(after.resources.every(row=>row.readEligible && row.lastMode===(tuition.includes(row.resource)?'full':'incremental') && row.checkpoint.ctVersion===version))
    for(const item of group.items)assert.equal(item.processedRows,[...changed,...tuition].includes(item.resource)?1:0,item.resource)
    console.log('25 incremental and 2 full tuition resources, changed rows',changed.length,'CT',version,groupId)
  }
}finally{await logoutAll()}

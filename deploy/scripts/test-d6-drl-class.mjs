// D2 Integration, after d6-drl.mjs. The approved D6 fixture has one confirmed ballot.
import assert from 'node:assert/strict'
import {setTimeout as wait} from 'node:timers/promises'
import {check,csrf,digest,json,logoutAll,send,session} from './demo-https.mjs'

const base='/api/ctsv/drl/'
const rounds=base+'quan-ly/dot'
const get=async(path,actor)=>json(await send(path,'GET',actor))
async function write(path,actor,method,body,status,extra={}){
  const response=await send(path,method,{...actor,...csrf,...extra,'content-type':'application/json'},JSON.stringify(body))
  console.log(method,path.split('/').at(-1),response.status)
  return check(response,status)
}

async function openClassWindow(path,round,manager,leader){
  const start=Date.parse(round.schedule.classStartAt)
  assert(start<Date.parse(round.schedule.classDeadline))
  if(start<=Date.now())return
  const now=Date.now()
  assert(now>Date.parse(round.schedule.selfStartAt))
  assert(round.scheduleTag && round.allowedActions.includes('update'))
  const boundary=new Date(now+5000).toISOString()
  const payload={schedule:{...round.schedule,commonSelfDeadline:boundary,classStartAt:boundary},
    reason:'D6 synthetic class. The only student has already confirmed.'}
  const tag={'if-match':round.scheduleTag}
  check(await send(path+'/lich','PATCH',{...leader,...csrf,...tag,'content-type':'application/json'},
    JSON.stringify(payload)),403)
  await write(path+'/lich',manager,'PATCH',payload,200,tag)
  const changed=await get(path,manager)
  assert(changed.scheduleTag!==round.scheduleTag)
  assert.equal(Date.parse(changed.schedule.classStartAt),Date.parse(boundary))
  await wait(Math.max(0,Date.parse(boundary)+1000-Date.now()))
}

async function review(){
  const manager=await session('D4CB03')
  const [source]=(await get('/api/ctsv/nen-tang/toi/quyen-han',manager)).managementPermissions.DRL
  assert(source)
  const summary=(await get(rounds+'?semesterId=1',manager)).items.find(r=>r.roundCode==='D6-DRL-2610')
  assert(summary && summary.semesterCode==='2610')
  const path=rounds+'/'+summary.roundId
  const round=await get(path,manager)
  assert(round.status==='OPEN' && round.formCode==='D6DRL' && round.roundCode===summary.roundCode)
  const assignments=await get(path+'/phan-cong',manager)
  assert(assignments.ballotCount===1 && assignments.classScopes.length===1)
  const leader=await session('D4SV01')
  const advisor=await session('D4CB01')
  const group=base+'lop/lop-dot/'+assignments.classScopes[0].classRoundId
  const before=await get(group,leader)
  assert(before.roundId===round.roundId && before.studentCount===1 && before.selfConfirmedCount===1)
  await openClassWindow(path,round,manager,leader)
  const list=await get(group+'/phieu',leader)
  assert.equal(list.items.length,1)
  const [student]=list.items
  assert(student.studentCode==='D4SV01' && student.selfConfirmed && Number(student.selfTotal)===80)
  const ballot=group+'/phieu/'+student.ballotId
  const detail=await get(ballot,leader)
  assert.equal(detail.scores.length,1)
  const body={scores:[{criterionId:detail.scores[0].criterionId,classScore:'80'}]}
  if(!before.classLockedAt){
    const denied=await send(ballot+'/diem','PUT',{...advisor,...csrf,'content-type':'application/json'},JSON.stringify(body))
    assert([403,404].includes(denied.status),'Advisor must not grade')
    if(!student.classScored)await write(ballot+'/diem',leader,'PUT',body,204)
    assert.equal(Number((await get(ballot,leader)).classTotal),80)
    await write(group+'/chot-diem',leader,'POST',{},204)
  }
  const locked=await get(ballot,leader)
  assert(locked.classContext.classLockedAt && Number(locked.lockedClassTotal)===80)
  console.log('D6 class grade locked at 80')
  const meeting=await get(group+'/hop',leader)
  if(!meeting.dossierCreatedAt){
    if(!meeting.meeting?.content){
      const now=Date.now()
      await write(group+'/hop',leader,'PATCH',{startedAt:new Date(now-60000).toISOString(),endedAt:new Date(now).toISOString(),
        location:'D6 Integration',content:'Cuộc họp mô phỏng D6. Lớp thống nhất 80 điểm.',recommendations:'Không có.'},204)
    }
    if(meeting.attendanceSummary.unmarkedCount===1)
      await write(group+'/diem-danh',leader,'PATCH',{items:[{ballotId:student.ballotId,attendanceStatus:'PRESENT'}]},204)
    const ready=await get(group+'/ho-so',leader)
    assert.equal(ready.readiness.blockingReasons.length,0)
    await write(group+'/ho-so',leader,'POST',{},201)
  }
  const dossier=await get(group+'/ho-so',advisor)
  assert(dossier.dossierCreatedAt && dossier.documents.length===2)
  assert.deepEqual(dossier.documents.map(d=>d.documentType).sort(),['BANG_TONG_HOP','BIEN_BAN'])
  const outsider=await session('D4CB02')
  for(const doc of dossier.documents){
    const url='/api/ctsv/tep/'+doc.file.fileId+'/noi-dung'
    const binary=check(await send(url,'GET',{...advisor,accept:'application/pdf'}),200)
    assert(binary.body.subarray(0,5).toString()==='%PDF-' && digest(binary.body)===doc.file.sha256)
    const denied=await send(url,'GET',{...outsider,accept:'application/pdf'})
    assert([403,404].includes(denied.status) && !denied.body.includes('%PDF-'))
    console.log(doc.documentType,'SHA-256 matched, outside scope',denied.status,'slots',doc.signingSlots.length)
  }
}

try {await review()} finally {await logoutAll()}

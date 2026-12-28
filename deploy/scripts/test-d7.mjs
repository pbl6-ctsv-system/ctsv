import assert from 'node:assert/strict'
import {randomUUID} from 'node:crypto'
import {session,send,check,json,logoutAll,permissions,csrf,digest} from './demo-https.mjs'

const mode=process.argv[2]
assert(['integration','d7pair','d7solo'].includes(process.env.D7_TARGET),'Explicit D7_TARGET required')
if(mode==='offline')assert.equal(process.env.D7_TARGET,'d7solo')
assert(['load','read','offline'].includes(mode))
const root='/api/ctsv/nen-tang/quan-tri/dong-bo/'
const get=async(path,actor)=>json(await send(path,'GET',actor))
try{
  const manager=await session('D4CB03')
  const student=await session('D4SV01')
  if(mode==='load'){
    const times=[]
    async function measure(actor){
      await get(permissions,actor)
      for(let i=0;i<50;i++){
        const start=performance.now()
        await get(permissions,actor)
        times.push(performance.now()-start)
      }
    }
    const results=await Promise.allSettled([measure(manager),measure(student)])
    assert(results.every(r=>r.status==='fulfilled') && times.length===100)
    times.sort((a,b)=>a-b)
    console.log('HTTPS permissions n=100 errors=0 p50 p95 max ms',times[49],times[94],times[99])
    assert(times[94]<1000)
  }else{
    const admin=await session()
    const before=await get(root+'tong-quan',admin)
    assert(before.source.sourceCode==='SIMULATED' && !before.activeGroups.length)
    assert(before.resources.length===27 && before.resources.every(r=>r.readEligible && r.checkpoint.ctVersion===6))
    assert((await get(root+'luot?page=0&size=20',admin)).items.length)
    check(await send(root+'tong-quan','GET',student),403)
    if(mode==='offline'){
      assert.equal(before.source.configured,false)
      for(const [path,payload] of [['goi',{scope:'ALL'}],['goi/'+before.latestGroup.groupId+'/chay-lai',{}]]){
        const response=await send(root+path,'POST',{...admin,...csrf,'content-type':'application/json',
          'idempotency-key':randomUUID()},JSON.stringify({...payload,reason:'D7 isolated D2 check'}))
        assert.equal(JSON.parse(check(response,409).body).errorCode,'SYNC_SOURCE_NOT_OPEN')
      }
      assert.equal((await get(root+'tong-quan',admin)).latestGroup.groupId,before.latestGroup.groupId)
      console.log('SYNC create/retry 409, unchanged history')
      const detail='/api/ctsv/mghp/ca-nhan/ho-so/1/phien-ban/1'
      check(await send(detail,'GET',student),200)
      const hb='/api/ctsv/hoc-bong/ca-nhan/tai-tro/ho-so'
      const accept='application/vnd.ctsv.hocbong.sponsored-applications-1+json'
      check(await send(hb,'GET',{...student,accept}),200)
      check(await send(hb,'GET',{...manager,accept}),403)
      console.log('MGHP version and scholarship student access, staff denied OK')
    }
    const base='/api/ctsv/drl/'
    const rounds=base+'quan-ly/dot'
    const summary=(await get(rounds+'?semesterId=1',manager)).items.find(r=>r.roundCode==='D6-DRL-2610')
    const assignment=await get(rounds+'/'+summary.roundId+'/phan-cong',manager)
    assert.equal(assignment.ballotCount,1)
    const group=base+'lop/lop-dot/'+assignment.classScopes[0].classRoundId
    const dossier=await get(group+'/ho-so',student)
    const advisor=await session('D4CB01'),outside=await session('D4CB02')
    assert.equal(dossier.documents.length,2)
    for(const doc of dossier.documents){
      const url='/api/ctsv/tep/'+doc.file.fileId+'/noi-dung'
      const pdf=check(await send(url,'GET',{...advisor,accept:'application/pdf'}),200).body
      assert(pdf.subarray(0,5).toString()==='%PDF-' && digest(pdf)===doc.file.sha256)
      const denied=await send(url,'GET',{...outside,accept:'application/pdf'})
      assert([403,404].includes(denied.status) && !denied.body.includes('%PDF-'))
    }
    console.log('CT6, history, student 403, class dossier, 2 PDFs and cross-scope denial OK')
  }
}finally{await logoutAll()}

import assert from 'node:assert/strict'
import {randomUUID} from 'node:crypto'
import {setTimeout as wait} from 'node:timers/promises'

// D2 Integration, CT v5. Keep the same synthetic form and semester across reruns.
export async function drl({send,session,json,check,csrf}){
  const manager=await session('D4CB03'),student=await session('D4SV01')
  const base='/api/ctsv/drl/', rounds=base+'quan-ly/dot',forms=base+'quan-ly/bieu-mau'
  const personal=base+'ca-nhan/phieu'
  const get=async (path,who=manager)=>json(await send(path,'GET',who))
  const write=async(path,data,status,key=randomUUID())=>{
    const res=check(await send(path,'POST',{...manager,...csrf,'content-type':'application/json',
      'idempotency-key':key},JSON.stringify(data)),status)
    return JSON.parse(res.body)
  }
  check(await send(rounds,'GET',student),403)
  const semester=(await get(rounds+'/hoc-ky')).items.find(x=>x.semesterCode==='2610')
  assert(semester,'D4 semester missing')
  const formCode='D6DRL', roundCode='D6-DRL-2610'
  const existing=(await get(forms+'?formCode='+formCode)).items
  assert(existing.length<=1)
  const form=existing[0]??await write(forms,{
    formCode,title:'D6 synthetic conduct form',maxScore:'100',
    groups:[{displayOrder:1,name:'D6',maxScore:'100',criteria:[
      {criterionCode:'A',kind:'SCORING',displayOrder:1,content:'D6 synthetic criterion',maxScore:'100'}
    ]}],ratingThresholds:[{minScore:'0',label:'D6 A'},{minScore:'50',label:'D6 B'}]
  },201,'e3059192-56c1-4327-9a0d-8a4ef33ec985')
  assert(form.formVersionId)
  const list=(await get(rounds+'?semesterId='+semester.semesterId)).items
  assert(list.every(x=>x.roundCode===roundCode && x.formVersionId===form.formVersionId))
  const now=Date.now(),iso=ms=>new Date(now+ms).toISOString()
  const {roundId}=list[0]??await write(rounds,{roundCode,title:'D6 synthetic conduct round',
    semesterId:semester.semesterId,formVersionId:form.formVersionId,
    schedule:{selfStartAt:iso(30000),commonSelfDeadline:iso(86400000),
      classStartAt:iso(86400000),classDeadline:iso(172800000)}},201)
  const path=rounds+'/'+roundId,roster=path+'/danh-sach-xet'
  let detail=await get(path)
  console.log('D6 DRL',detail.status)
  if(detail.status==='DRAFT'){
    if(!(detail.scope?.studentCount || detail.totals?.studentCount)){
      const selection={mode:'ALL_FILTERED',filter:{}}
      const preview=await write(roster+'/kiem-tra',{selection},200)
      console.log('DRL eligible',preview.eligibleCount,'skips',preview.skippedByReason)
      assert.equal(preview.eligibleCount,1)
      // DRAFT resolves source assignments at commit. Only OPEN previews suggestions.
      await write(roster,{selection},200,'aeca2314-a321-4c3f-b209-71c473b62ff8')
    }
    const assignments=path+'/phan-cong'
    const overview=await get(assignments)
    assert.equal(overview.ballotCount,1)
    const [c]=overview.classScopes,[f]=overview.facultyScopes
    async function choose(role,scope,code){
      const options=await get(assignments+'/lua-chon?role='+role+'&'+scope)
      const match=options.items.find(x=>x.code===code)
      assert(match,'No eligible '+role+' among '+options.items.length+' options')
      return match.id
    }
    async function assign(url,body){
      const tag=check(await send(url,'GET',manager),200).headers.etag
      assert(tag)
      check(await send(url,'PUT',{...manager,...csrf,'content-type':'application/json','if-match':tag},
        JSON.stringify({...body,reason:'D6 synthetic assignment'})),200)
    }
    console.log('DRL assignment issues',c.leader.issue,c.advisor.issue,f.representative.issue)
    if(!c.leader.assigned || !c.advisor.assigned){
      const scope='classRoundId='+c.classRoundId
      await assign(assignments+'/lop/'+c.classRoundId,{
        leaderStudentId:c.leader.assigned?.id??await choose('LEADER',scope,'D4SV01'),
        advisorStaffId:c.advisor.assigned?.id??await choose('ADVISOR',scope,'D4CB01')
      })
    }
    if(!f.representative.assigned){
      await assign(assignments+'/khoa/'+f.facultyRoundId,{
        representativeStaffId:await choose('REPRESENTATIVE','facultyRoundId='+f.facultyRoundId,'D4CB01')
      })
    }
    const tag=check(await send(assignments,'GET',manager),200).headers.etag
    assert(tag)
    check(await send(path+'/mo','POST',{...manager,...csrf,'if-match':tag}),200)
    detail=await get(path)
  }
  assert.equal(detail.status,'OPEN')
  const start=Date.parse(detail.schedule.selfStartAt)
  assert(start-Date.now()<35000)
  if(start>=Date.now())await wait(start-Date.now()+1000)
  const item=(await get(personal,student)).items.find(x=>x.roundId===roundId)
  assert(item,'No D6 ballot')
  const ballot=personal+'/'+item.ballotId
  const read=()=>get(ballot,student)
  const current=await read()
  if(!current.selfConfirmed){
    assert.equal(current.scores.length,1)
    const payload=JSON.stringify({scores:[{criterionId:current.scores[0].criterionId,selfScore:'80'}]})
    const headers={...student,...csrf,'content-type':'application/json'}
    check(await send(ballot+'/nhap','PUT',headers,payload),204)
    assert.equal(Number((await read()).draftTotal),80)
    check(await send(ballot+'/xac-nhan','POST',headers,payload),204)
  }
  const confirmed=await read()
  assert(confirmed.selfConfirmed && Number(confirmed.selfTotal)===80)
  console.log('DRL OPEN student draft and confirmation verified')
}

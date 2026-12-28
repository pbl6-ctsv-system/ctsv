import assert from 'node:assert/strict'

// D6 synthetic records only. QuyTacValidator.bootstrap fixes the first V2 rule.
const level=(academicAverageMin,conductScoreMin,tuitionMultiplier)=>({academicAverageMin,conductScoreMin,tuitionMultiplier})
const rule={
  decisionNumber:'1414/QĐ-ĐHBK',legalBasis:'D6 synthetic fixture only',effectiveFrom:'2026-09-01',
  effectiveTo:null,parentVersionId:null,
  conditions:[
    {type:'ACADEMIC_AVERAGE_MIN',minimum:'7.00'},
    {type:'CONDUCT_SCORE_MIN',minimum:65},
    {type:'COURSE_FINAL_GRADE_MIN',minimum:'5.00'},
    {type:'GRADUATION_ELIGIBLE'},{type:'PROGRAM_TYPE'}
  ],
  levels:{A:level('9.00',90,'1.5000'),B:level('8.00',80,'1.2000'),C:level('7.00',65,'1.0000')}
}
const media='application/vnd.ctsv.hocbong.configured-groups-2+json'

export async function scholarship({send,session,check,csrf,grant}){
  const base='/api/ctsv/hoc-bong/quan-ly/'
  const rules='kkht/phien-quy-tac',groups='kkht/nhom-ctdt',rounds='kkht/dot-xet'
  const student=await session('D4SV01')
  check(await send(base+groups,'GET',student),403)
  const staff=await grant('HOC_BONG')
  async function api(path,body,accept='application/json',key){
    const headers={...staff,accept}
    if(body)Object.assign(headers,csrf,{'content-type':'application/json'})
    if(key)headers['idempotency-key']=key
    const response=await send(base+path,body?'POST':'GET',headers,body?JSON.stringify(body):undefined)
    console.log(path.split('?')[0],response.status)
    check(response,body?201:200)
    return JSON.parse(response.body)
  }
  const semester=(await api('hoc-ky')).items.find(s=>s.code==='2610')
  assert(semester && semester.id==='1' && semester.academicYear==='2026-2027')
  const source=await api(groups+'/nguon')
  const faculty=source.faculties.find(f=>f.code==='D4DV01')
  const cohort=source.cohorts.find(c=>c.code==='D4K26')
  assert(cohort && faculty,'D4 cohort and faculty required')
  const choices=await api(groups+'/nguon?cohortId='+cohort.id+'&facultyId='+faculty.id)
  const option=choices.programmes.find(c=>c.programme.code==='D4N01')
  const versions=await api(rules+'?formatVersion=2')
  assert(versions.totalElements<=1)
  const version=versions.items[0]??await api(rules,rule)
  assert(version.decisionNumber===rule.decisionNumber && version.legalBasis===rule.legalBasis)
  if(!semester.selectable)throw Error('D6 semester blocked '+semester.unavailableReason)
  assert(option,'D4 programme missing')
  const name='D6 synthetic D4N01'
  const existing=await api(groups)
  assert(existing.totalElements<=1)
  if(!existing.items.length)assert(option.selectable,option.unavailableReason)
  const group=existing.items[0]??await api(groups,{
    name,cohortId:cohort.id,facultyId:faculty.id,programmeIds:[option.programme.id],
    semesterId:semester.id,openingBalance:'1000000',catalogRevision:choices.catalogRevision
  },undefined,'90782428-755c-4c65-8229-68509e586111')
  assert(group.name===name && group.programmes.length===1 && group.programmes[0].code==='D4N01')
  const catalog=await api('kkht/pham-vi-nguon?semesterId='+semester.id,null,media)
  const item=catalog.items.find(i=>i.group.groupId===group.id)
  const list=await api(rounds+'?semesterId='+semester.id,null,media)
  assert(list.totalElements<=1)
  if(!list.items.length)assert(item?.selectable,item?.unavailableReason)
  const round=list.items[0]??await api(rounds,{
    semesterId:semester.id,catalogRevision:catalog.catalogRevision,
    scope:{mode:'groups',groups:[{groupId:group.id,membershipRevision:group.membershipRevision}]},
    ruleVersionId:version.id,applyGraduationEligibility:false,programTypeFilter:'KHONG_LOC'
  },media,'dd4cdce3-1f3b-4570-9a7b-d56310fe6111')
  const path=rounds+'/'+round.id
  const detail=await api(path,null,media)
  assert(detail.ruleVersionId===version.id && detail.scope.groups[0].groupId===group.id)
  check(await send(base+path,'GET',{...student,accept:media}),403)
  console.log('D6 KKHT rule, group and round verified',detail.status)
  const ready=await api(path+'/ngu-canh-chuan-bi',null,media)
  assert(ready.roundEtag)
  const facts=await send(base+path+'/kiem-tra-du-lieu','GET',{...staff,accept:media,'if-match':ready.roundEtag})
  console.log('KKHT preflight',facts.status,ready.allowedActions)
  const snapshot=JSON.parse(check(facts,200).body)
  console.log('KKHT source',snapshot.canUseData,snapshot.studentCount,snapshot.courseCount,
    snapshot.errorCount,snapshot.errors.map(e=>e.code))
  assert(Array.isArray(snapshot.students) && typeof snapshot.canUseData==='boolean')
}

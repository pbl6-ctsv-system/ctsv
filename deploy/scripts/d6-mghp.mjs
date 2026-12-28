import assert from 'node:assert/strict'

// RoundFormRulesTest allows an empty draft. Never supply fictitious policy verification.
export async function mghp({send,session,json,check,csrf,grant}) {
  const manager = await grant('MGHP')
  const student = await session('D4SV01')
  const root = '/api/ctsv/mghp/quan-ly/dot-xet'
  const draft = {
    code:'D6-MGHP', semesterId:'1', name:'Đợt thử nghiệm D6', description:null,
    opensAt:null, submissionDeadline:null, reviewDeadline:null,
    allowRetroactive:true, retroactiveMode:'theo_phap_luat',
    midSemesterMode:'khoang_ngay_chuyen_vien_xac_nhan', policyVersions:[]
  }
  const list = json(await send(root+'?semesterId=1','GET',manager))
  assert.equal(list.hasMore,false)
  const existing = list.items.find(item=>item.code===draft.code)
  const row = existing ?? JSON.parse(check(await send(root,'POST',
    {...manager,...csrf,'content-type':'application/json'},JSON.stringify(draft)),201).body)
  assert(/^\d+$/.test(row.id))
  const path = root+'/'+row.id
  const detail = await send(path,'GET',manager)
  const body = json(detail)
  assert(body.code===draft.code && body.status==='draft' && String(body.semesterId)==='1')
  assert(body.opensAt===null && body.policyVersions.length===0 && detail.headers.etag)
  check(await send(path,'GET',student),403)
  const personal = await send('/api/ctsv/mghp/ca-nhan/dot-xet/'+row.id,'GET',student)
  assert([403,404].includes(personal.status) && !personal.body.includes(draft.code))
  const rejected = check(await send(path+'/mo','POST',
    {...manager,...csrf,'if-match':detail.headers.etag}),409)
  assert(rejected.body.includes('ROUND_NOT_READY'))
  const after = await send(path,'GET',manager)
  assert(json(after).status==='draft' && after.headers.etag===detail.headers.etag)
  console.log('MGHP draft',existing?'reused':'created 201','detail 200, student 403 /',personal.status,
    'opening 409 ROUND_NOT_READY, draft and ETag unchanged')
}

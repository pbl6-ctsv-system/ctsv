import assert from 'node:assert/strict'
import {digest} from './demo-https.mjs'

// M2 from QualityPolicyFixture, isolated synthetic Integration only.
function syntheticPolicy(){
  const group=(code,name,type,order,certified)=>({
    code,name,order,minimumRequired:1,documents:[{
      code,name,type,hardCopyRequired:true,maxAgeDays:null,order:1,certifiedCopyRequired:certified,
      stampRequired:certified,confirmationContent:null,confirmingAuthority:null,reviewGuidance:null,
      evidenceSubject:'sinh_vien'
    }]
  })
  return {
    name:'D6 synthetic M2',rate:'1',scopeCode:'hoc_phi_chuong_trinh_chinh',effectiveFrom:'2026-01-01',
    effectiveUntil:null,legalBasis:'D6 synthetic verification only',ruleVersion:'D6-1',
    benefitDuration:null,tiePriority:null,documentNumber:null,article:null,sourceUrl:null,
    evidenceUpdateMode:'mot_lan_cap_nhat_khi_thay_doi',evidenceUpdateGuidance:'D6 synthetic M2',
    minimumAge:null,maximumAge:null,ageReferenceRule:null,firstDegreeRequired:null,
    criteria:['Xác nhận hợp lệ cho sinh viên giả','Còn phù hợp ở thời điểm xét'].map((name,i)=>({
      code:'M2.'+(i+1),name,assessmentGuidance:null,required:true,conditional:false,applicabilityGuidance:null,order:i+1
    })),
    documentGroups:[group('DON','Đơn đề nghị','don_de_nghi',1,false),
      group('KT','Xác nhận giả lập','xac_nhan_khuyet_tat',2,true)]
  }
}

export async function policy({send,session,json,check,csrf,grant}){
  const staff=await grant('MGHP')
  const student=await session('D4SV01')
  const root='/api/ctsv/mghp/quan-ly/'
  const self='/api/ctsv/mghp/ca-nhan/'
  const read=async(path,account=staff)=>check(await send(path,'GET',account),200)
  async function change(path,method,resource,body,status=200){
    const tag=resource.headers.etag
    assert(tag)
    const headers={...staff,...csrf,'if-match':tag}
    if(body)headers['content-type']='application/json'
    const response=await send(path,method,headers,JSON.stringify(body))
    console.log('MGHP',method,path,response.status)
    return JSON.parse(check(response,status).body)
  }

  const termPath='/api/ctsv/nen-tang/hoc-ky/1'
  const semester=await read(termPath)
  const term=json(semester)
  assert(term.code==='2610')
  if(term.verificationStatus!=='verified'){
    assert(!term.startDate && !term.endDate)
    await change(termPath+'/xac-minh','PUT',semester,{order:term.order??1,startDate:'2026-09-01',
      endDate:'2027-01-31',evidence:'D6 synthetic calendar for semester 2610'})
  }
  assert.equal(json(await read(termPath)).verificationStatus,'verified')
  const catalog=root+'chinh-sach'
  const policy=json(await read(catalog)).find(p=>p.code==='M2' && p.active)
  assert(policy)
  const selected=catalog+'/'+policy.id
  const versions=selected+'/phien-ban'
  const list=json(await read(versions))
  assert(list.length<=1 && list.every(v=>v.name==='D6 synthetic M2'))
  if(!list.length)await change(versions,'POST',await read(selected),syntheticPolicy(),201)
  const [v]=json(await read(versions))
  assert(v.name==='D6 synthetic M2' && v.selectable && v.status==='locked')
  const rounds=root+'dot-xet'
  const found=json(await read(rounds+'?semesterId=1')).items.find(row=>row.code==='D6-MGHP')
  assert(found)
  const path=rounds+'/'+found.id
  const before=await read(path)
  const draft=json(before)
  if(draft.status==='draft'){
    if(!draft.policyVersions.length){
      const now=Date.now(), date=days=>new Date(now+days*86400000).toISOString()
      await change(path,'PUT',before,{
        code:draft.code,name:draft.name,semesterId:'1',description:null,
        opensAt:date(-1),submissionDeadline:date(3),reviewDeadline:date(5),
        allowRetroactive:true,retroactiveMode:'theo_phap_luat',midSemesterMode:'khoang_ngay_chuyen_vien_xac_nhan',
        policyVersions:[{policyVersionId:v.id,applicationTemplateFileId:null,order:1}]
      })
    }
    const configured=await read(path)
    assert.equal(json(configured).policyVersions[0].policyVersionId,v.id)
    await change(path+'/mo','POST',configured)
  }
  assert.equal(json(await read(path)).status,'open')
  check(await send(path,'GET',student),403)
  console.log('MGHP M2 locked, round OPEN, management 403 to student')
  const form=json(await read(self+'toi/ngu-canh-ke-khai?dot_xet_id='+found.id,student))
  assert(form.student.studentCode==='D4SV01' && form.sourceMode==='sis' && form.sourceReference)
  assert(form.trainingSource?.program?.id,'SIS_SOURCE_INCOMPLETE: programId')
  for(const field of ['ethnicityId','classId','cohortId','managementUnitId'])
    assert(form.suggestedClaims[field],'Missing D4 demo claim '+field)
  const selectedPolicy=form.policyVersions.find(item=>item.id===v.id)
  const required=selectedPolicy.documentGroups.flatMap(group=>group.documents)
  assert.deepEqual(required.map(item=>item.code),['DON','KT'])
  const pdf=(await read(root+'tep/1/noi-dung')).body
  assert.equal(digest(pdf),'338fb25bdc9b491737175b9592603b0f697bf2af73ad4eb6978be021352b3588')
  const documents=[]
  for(const [index,item] of required.entries()){
    const headers={...student,...csrf,'content-type':'multipart/form-data; boundary=D6M2',
      'idempotency-key':'aa3a79cf-cafe-413f-a0a0-c67d299776a'+index}
    const upload=await send(self+'tep/minh-chung','POST',headers,Buffer.concat([
      Buffer.from('--D6M2\r\nContent-Disposition: form-data; name="file"; filename="'+item.code+'.pdf"\r\nContent-Type: application/pdf\r\n\r\n'),
      pdf,Buffer.from('\n'.repeat(index+1)+'\r\n--D6M2--\r\n')]))
    const file=JSON.parse(check(upload,upload.status===200?200:201).body)
    assert(file.id)
    documents.push({requirementId:item.id,fileId:file.id,documentNumber:null,issuer:null,
      issuedOn:null,expiresOn:null,relatedPersonIndex:null})
  }
  const claims={...form.suggestedClaims,citizenId:'000000000001',birthDate:'2006-01-01',
    birthPlace:'D6 demo',gender:'Nam',permanentAddress:'D6 demo',phoneNumber:'0000000000'}
  const body=JSON.stringify({operationId:'9407e8eb-77ed-4ea0-ae11-22df098aebdb',roundId:found.id,
    sourceReference:form.sourceReference,policyVersionId:v.id,claims,requestedSemesterIds:[form.round.semesterId],
    statements:{firstDegree:true,alreadyBenefitedAtSameLevel:false,salariedWhileStudying:false,
      declarationConfirmed:true},relatedPeople:[],documents})
  const submit=()=>send(self+'ho-so','POST',{...student,...csrf,'content-type':'application/json'},body)
  const initial=await submit()
  const receipt=JSON.parse(check(initial,initial.status===200?200:201).body)
  const replay=json(await submit())
  assert.equal(replay.applicationId,receipt.applicationId)
  assert.equal(replay.versionId,receipt.versionId)
  const detail=self+'ho-so/'+receipt.applicationId+'/phien-ban/'+receipt.versionId
  await read(detail,student)
  console.log('MGHP student submission',initial.status,'replay 200, version GET 200')
}

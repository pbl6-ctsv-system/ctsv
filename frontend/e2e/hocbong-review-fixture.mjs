import assert from 'node:assert/strict';
const M='/api/ctsv/hoc-bong/quan-ly/tai-tro/so-duyet',P='/api/ctsv/hoc-bong/ca-nhan/tai-tro/so-duyet',MEDIA='application/vnd.ctsv.hocbong.sponsored-review-1+json';
export function reviewFixture(server,mode,tag){
 let releaseInitialRead;const initialReadStarted=new Promise(resolve=>{releaseInitialRead=resolve;});
 const state={precheck:null,appointments:[],candidates:[],receipts:new Map(),lost:false,readback:false,ledgerEntries:[],ledgerFailed:false};
 function newSubmission(){server.application.etag=tag(++server.revision);server.application.answers={...server.application.answers,name:'Nguyễn A phiên 2'};server.snapshots.unshift({...structuredClone(server.snapshots[0]),id:'89',number:2,requestId:'100',answers:structuredClone(server.application.answers)});server.requests=[{id:'100',baseSubmissionId:'88',content:'Bổ sung phiên 2',deadline:'2099-12-30T00:00:00Z',requestedAt:'2026-12-25T00:00:00Z',status:'DA_BO_SUNG',respondedAt:'2026-12-26T00:00:00Z'}];}
 const latest=()=>server.snapshots[0]?.number??1;
 const pending=()=>server.requests.some(r=>r.status==='CHO_BO_SUNG');
 const complete=()=>state.precheck?.submissionNumber===latest()&&!pending();
 const current=()=>!!state.candidates.length&&state.candidates[0].comparisonId===state.appointments[0]?.id&&state.candidates[0].basis.submissionNumber===latest()&&complete();
 function progress(id='77'){return {applicationId:id,submissionNumber:latest(),stage:server.application.status==='DA_RUT'?'DA_RUT':pending()?'CAN_BO_SUNG':latest()>1&&!complete()?'CAN_SO_DUYET_LAI':!state.precheck?'CHUA_SO_DUYET':!complete()?'CAN_SO_DUYET_LAI':current()?'CO_KET_QUA_DU_KIEN':state.appointments[0]?.submissionNumber!==latest()?'DU_HO_SO':state.appointments[0]?.result?'DA_DOI_CHIEU':'DA_HEN'};}
 function view(){const a=state.appointments[0],active=server.application.status==='DA_NOP';return {...progress(),etag:server.application.etag,precheck:state.precheck,appointments:state.appointments,candidates:state.candidates,candidateCurrent:current(),duplicateCheckAvailable:true,capabilities:{canComplete:active&&!pending()&&!complete(),canSchedule:active&&complete(),canCompare:active&&complete()&&a?.submissionNumber===latest()&&a.result===null,canPropose:active&&complete()&&a?.submissionNumber===latest()&&a.result!==null}};}
 function ledgerSnapshot(asOf=new Date().toISOString()){return {studentCode:server.application.profile.mssv,academicYear:'2026-2027',asOf,total:state.ledgerEntries.reduce((n,e)=>n+BigInt(e.amount),0n).toString(),entries:structuredClone(state.ledgerEntries)};}
 function grant(amount,id='3000',parent=null){return {id,noticeId:'2',title:'HB Đã nhận',amount,receivedOn:'2026-12-25',source:'TEST',sourceKey:id,recordedAt:'2026-12-25T00:00:00Z',confirmedAt:'2026-12-25T00:00:00Z',confirmedBy:'301',adjustmentForId:parent,adjustmentReason:parent?'Điều chỉnh hợp lệ':null,fileId:null};}
 if(mode==='ledger-threshold')state.ledgerEntries=[grant('5000000')];
 if(mode==='ledger-large')state.ledgerEntries=[grant('9007199254740993')];
 if(mode==='ledger-adjusted')state.ledgerEntries=[grant('6000000'),grant('-2000000','3001','3000')];
 async function handle(route){const r=route.request(),u=new URL(r.url()),path=u.pathname,h=r.headers();if(!path.startsWith(M+'/')&&!path.startsWith(P+'/'))return false;
  const reply=(v,status=200)=>route.fulfill({status,contentType:MEDIA,headers:{'Cache-Control':'no-store',...v?.etag?{ETag:v.etag}:{}},body:JSON.stringify(v)}),fail=(status,code)=>reply({code,errorCode:code},status);
  assert.equal(h.accept,MEDIA);
  if(r.method()==='GET'){
   if(path===M+'/so-da-nhan'){
    if(mode==='book-denied'){await fail(403,'PERMISSION_DENIED');return true;}
    if(mode==='book-error'&&!state.ledgerFailed){state.ledgerFailed=true;await fail(503,'DEPENDENCY_UNAVAILABLE');return true;}
    const q=(u.searchParams.get('q')??'').toLowerCase(),year=u.searchParams.get('academicYear'),page=Number(u.searchParams.get('page')??0),size=Number(u.searchParams.get('size')??20);
    let rows=mode==='book-empty'?[]:[...Array.from({length:21},(_,i)=>({studentCode:'10223001',academicYear:'2026-2027',entry:grant(String(1000+i),String(3000+i))})),{studentCode:'10224001',academicYear:'2025-2026',entry:grant('2000','4000')}];
    rows=rows.filter(v=>(!year||v.academicYear===year)&&(!q||v.studentCode.toLowerCase().includes(q)||v.entry.title.toLowerCase().includes(q)));
    await reply({items:rows.slice(page*size,page*size+size),page,size,totalElements:rows.length,asOf:new Date().toISOString()});return true;
   }
   if(path===M+'/77/tong-nam'){
    if(mode==='ledger-denied'){await fail(403,'PERMISSION_DENIED');return true;}
    if(mode==='ledger-error'&&!state.ledgerFailed){state.ledgerFailed=true;await fail(503,'DEPENDENCY_UNAVAILABLE');return true;}
    if(mode==='ledger-late'){await new Promise(resolve=>setTimeout(resolve,600));server.slowLedgerReturned=true;}
    if(mode==='ledger-summary-mismatch'&&!state.ledgerFailed){state.ledgerFailed=true;server.application.etag=tag(++server.revision);}
    const captured=ledgerSnapshot();await reply({...captured,applicationId:'77',etag:mode==='ledger-mismatch'?tag(server.revision+1):server.application.etag,submissionNumber:latest(),threshold:'5000000',reachesThreshold:BigInt(captured.total)>=5000000n}).catch(()=>{});return true;
   }
   if(mode==='review-get-fail'&&path===M+'/77'){await fail(503,'DEPENDENCY_UNAVAILABLE');return true;}
   if(mode==='review-student-denied'&&path===P+'/77'){await fail(403,'PERMISSION_DENIED');return true;}
   if(mode==='review-initial-race'&&path===M+'/77'&&!state.lost){const old=structuredClone(view());state.lost=true;newSubmission();releaseInitialRead();await new Promise(r=>setTimeout(r,500));await reply(old);return true;}
   if(mode==='review-denied'&&path===M+'/77'){await fail(403,'PERMISSION_DENIED');return true;}
   if(path.startsWith(M+'/lenh/')){const receipt=state.receipts.get(path.split('/').at(-1));await (receipt?reply(receipt):fail(404,'NOT_FOUND'));return true;}
   if(path===P+'/77'){await reply({...progress(),appointments:state.appointments.map(({id,submissionNumber,scheduledAt,location,result})=>({id,submissionNumber,scheduledAt,location,completed:result!==null}))});return true;}
   if(mode==='review-readback'&&state.readback){state.readback=false;await fail(503,'DEPENDENCY_UNAVAILABLE');return true;}
   if(path===M+'/77'){await reply(view());return true;}await fail(404,'NOT_FOUND');return true;
  }
  assert.equal(r.method(),'POST');const b=r.postDataJSON(),key=h['idempotency-key'];assert.match(key,/^[a-f0-9-]{36}$/);
  const old=state.receipts.get(key);if(old){await reply(old.view);return true;}
  if(mode==='review-new-submission'&&!state.lost){state.lost=true;newSubmission();await fail(412,'VERSION_CONFLICT');return true;}
  if(mode==='review-stale'&&!state.lost){state.lost=true;server.application.etag=tag(++server.revision);await fail(412,'VERSION_CONFLICT');return true;}
  if(h['if-match']!==server.application.etag){await fail(412,'VERSION_CONFLICT');return true;}
  assert.equal(b.submissionNumber,latest());const now=new Date().toISOString();let operation;
  if(path===M+'/77/du-ho-so'){operation='complete';state.precheck={submissionNumber:latest(),note:b.note,actorId:'301',reviewedAt:now};}
  else if(path===M+'/77/hen-doi-chieu'){operation='schedule';assert.ok(complete());state.appointments.unshift({id:String(1000+state.appointments.length),submissionNumber:latest(),scheduledAt:b.scheduledAt,location:b.location,createdAt:now,createdBy:'301',result:null,note:null,confirmedBy:null,confirmedAt:null});}
  else if(path===M+'/77/doi-chieu/'+state.appointments[0]?.id){operation='compare';Object.assign(state.appointments[0],{result:b.matchesOriginal?'KHOP':'KHONG_KHOP',note:b.note,confirmedBy:'301',confirmedAt:now});}
  else if(path===M+'/77/ket-qua-du-kien'){operation='propose';assert.ok(state.appointments[0]?.confirmedAt);state.candidates.unshift({id:String(2000+state.candidates.length),version:state.candidates.length+1,comparisonId:b.comparisonId,outcome:b.outcome,amount:'7000000',receivedYearTotal:ledgerSnapshot(now).total,threshold:'5000000',waitingCouncil:b.outcome==='CHO_HOI_DONG'||b.outcome==='TRUNG_TUYEN'&&BigInt(ledgerSnapshot(now).total)>=5000000n,ledgerStatus:'ASSESSED',ledgerScope:{studentCode:server.application.profile.mssv,academicYear:'2026-2027',capturedAt:now,status:'ASSESSED',source:'hbtt_hoc_bong_da_nhan',operatingHistory:'STARTED_EMPTY',excludedApplicationId:'77'},ledgerBasis:{...ledgerSnapshot(now),status:'ASSESSED',schemaVersion:1},note:b.note,createdBy:'301',createdAt:now,basis:{submissionNumber:latest(),submissionId:server.snapshots[0].id,formId:'2',comparisonId:b.comparisonId}});}
  else {await fail(404,'NOT_FOUND');return true;}
  server.application.etag=tag(++server.revision);state.receipts.set(key,{operation,targetId:'77',view:structuredClone(view())});state.readback=mode==='review-readback';
  if(mode==='review-unknown'&&!state.lost){state.lost=true;await route.abort('failed');return true;}await reply(view(),201);return true;
 }
 return {handle,view,progress,state,initialReadStarted,grant};
}

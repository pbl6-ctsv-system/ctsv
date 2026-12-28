// Run from the local CTSV working tree, never as a production migration.
// No SQL connection. The operator reviews and executes the generated batch in SSMS.
import {randomBytes,argon2Sync,randomUUID} from 'node:crypto';
import {readFileSync,writeFileSync,mkdirSync,existsSync,readdirSync,statSync,renameSync} from 'node:fs';
import {join,resolve,dirname} from 'node:path';
import {createRequire} from 'node:module';
import {fileURLToPath} from 'node:url';
import {execFileSync} from 'node:child_process';
import {createInterface} from 'node:readline/promises';
import assert from 'node:assert/strict';

const here=dirname(fileURLToPath(import.meta.url)), repo=resolve(here,'../../../..');
const origin='https://127.0.0.1:5173';
const home=join(process.env.LOCALAPPDATA,'CTSV','hb-demo-v1');
const vault=join(home,'students.dpapi'), receipt=join(home,'progress.json');
const mode=process.argv[2];
function dpapi(data,encode){
 const op=encode?'Protect':'Unprotect';
 const ps='Add-Type -AssemblyName System.Security; $inputBytes=[Convert]::FromBase64String([Console]::In.ReadToEnd()); [Console]::Write([Convert]::ToBase64String([Security.Cryptography.ProtectedData]::'+op+'($inputBytes,$null,"CurrentUser")))';
 return Buffer.from(execFileSync('powershell.exe',['-NoProfile','-NonInteractive','-Command',ps],
  {input:Buffer.from(data).toString('base64'),encoding:'utf8',windowsHide:true}),'base64');
}
function credentials(){return JSON.parse(dpapi(readFileSync(vault),false).toString())}
function encode(password){
 const nonce=randomBytes(16);
 const hash=argon2Sync('argon2id',{message:Buffer.from(password),nonce,parallelism:1,tagLength:32,memory:19456,passes:2});
 const b64=b=>b.toString('base64').replace(/=+$/,'');
 return '$argon2id$v=19$m=19456,t=2,p=1$'+b64(nonce)+'$'+b64(hash);
}
function batch(fingerprint,users){
 const rows=users.map(({password},i)=>"("+(i+1)+",'"+encode(password)+"')").join(',\n');
 const sql=readFileSync(join(here,'seed-hoc-bong.sql'),'utf8');
 return sql.replace('@apply bit=0','@apply bit=1').replace("@approved varchar(64)=''","@approved varchar(64)='"+fingerprint+"'")
 .replace('-- ARGON2_ROWS',()=> 'INSERT @passwords VALUES\n'+rows+';');
}
function prepare(){
 const fingerprint=String(process.argv[3]||'').toUpperCase();
 assert.match(fingerprint,/^[A-F0-9]{64}$/,'Nhập mã approved nhận từ SELECT xem trước.');
 mkdirSync(home,{recursive:true});
 if(!existsSync(vault)){
  const users=Array.from({length:15},(_,i)=>({login:'demo.hb.'+String(i+1).padStart(2,'0'),password:randomBytes(24).toString('base64url')}));
  writeFileSync(vault,dpapi(JSON.stringify({fingerprint,users}),true),{flag:'wx'});
 }
 const data=credentials();
 assert.equal(data.fingerprint,fingerprint,'Danh sách khác với lần chuẩn bị trước. Kiểm tra lại trước khi thay đổi.');
 const out=join(home,'apply-'+randomUUID()+'.sql');
 writeFileSync(out,'\uFEFF'+batch(fingerprint,data.users),{flag:'wx'});
 console.log('Mở trong SSMS, kiểm tra rồi chạy trên DEV2022 / ctsv_dev:',out);
}
const titles=['Tiếp sức đến trường','Kỹ sư tương lai','Nghiên cứu sinh viên','Đồng hành vì cộng đồng'];
const plan=[
 ['2510','K23',['KTMT','H2'],'run'],['2510','K24',['C1'],'fund'],['2510','K23',['CDT'],'scope'],
 ['2520','K24',['KTMT','QLCN'],'run'],['2520','K23',['C1'],'run'],['2520','K24',['D'],'fund'],['2520','K24',['H2'],'scope']
];
const states=['new','pending','updated','complete','schedule','compare','propose','withdraw'];
function assignments(i){
 return titles.map((title,j)=>({title,j,goal:j===2?'propose':states[(i+3*j)%8]}))
  .filter(({j})=>j===0 || (j===1&&i<10) || (j===2&&i>=5) || (j===3&&i%2===0));
}
async function check(){
 const sql=batch('F'.repeat(64),Array.from({length:15},()=>({password:randomBytes(24).toString('hex')})));
 assert.equal((sql.match(/\$argon2id\$v=19\$m=19456,t=2,p=1\$[\w+/]{22}\$[\w+/]{43}/g)||[]).length,15);
 const rows=[...sql.matchAll(/\((202[0-6]),(\d+),N'([^']+)',N'([^']+)'\)/g)];
 assert.equal(rows.length,572);assert.equal(new Set(rows.map(r=>r[4])).size,572);
 assert.equal(new Set(rows.map(r=>r.slice(1,4).join('/'))).size,301);
 const reserved=new Set();
 for(const [term,k,groups] of plan)for(const g of groups){
  assert(rows.some(r=>r[1]==='20'+k.slice(1)&&r[3]===g));
  const key=[term,k,g].join('/');assert(!reserved.has(key));reserved.add(key);
 }
 const cases=Array.from({length:15},(_,i)=>assignments(i)).flat();
 assert.equal(cases.length,43);assert.equal(new Set(cases.map(r=>r.goal)).size,8);
 const {noticeFields}=await import('../../../../frontend/src/features/hocbong/sponsorship/notice-model.mjs');
 const [definitionJson,rulesJson]=Array.from(sql.matchAll(/N'(\{"schemaVersion":1,"fields":.*?\})'/g),m=>m[1]);
 const fields=noticeFields({id:'1',kind:'TAI_TRO_HO_SO',name:'DEMO',version:1,definitionJson,rulesJson});
 assert.deepEqual(fields.map(x=>x.code),['ly_do','minh_chung']);
 for(const title of titles)assert(sql.includes(title));
 const title=titles[0];
 const form={id:'1',kind:'TAI_TRO_HO_SO',name:'Đơn đăng ký học bổng và minh chứng',version:1,definitionJson};
 const row={id:'2',formId:form.id,title,accepting:true,form};
 const lookup=(...rows)=>resolveNotice({title,api:{
  studentList:async(_,section,page)=>({items:rows.slice(page,page+1),size:1,totalElements:rows.length}),
  studentNotice:async(_,id)=>rows.find(r=>r.id===id)
 }});
 const tagged={...row,id:'3',title:'[DEMO] '+title,form:{...form,name:'[DEMO] '+form.name}};
 assert.equal((await lookup({...row,title:'Khác'},tagged)).title,tagged.title);
 assert.equal((await lookup(row)).title,title);
 assert.equal((await lookup({...row,form:tagged.form})).title,title);
 await assert.rejects(lookup(row,tagged),/trùng tên/);
 await assert.rejects(lookup(),/Không tìm thấy/);
 await assert.rejects(lookup({...row,form:{...form,name:'Khác'}}),/Sai biểu mẫu/);
 await assert.rejects(lookup({...row,accepting:false}),/không nhận hồ sơ/);
 assert.equal(dpapi(dpapi('test',true),false).toString(),'test');
 createRequire(join(repo,'frontend','package.json')).resolve('playwright-core');
 console.log('Offline OK: 572 CTĐT, 301 nhóm, 7 đợt, 15 tài khoản, 43 hồ sơ, 8 trạng thái.');
}

async function openPage(browser,staff=false){
 const context=await browser.newContext({ignoreHTTPSErrors:true,serviceWorkers:'block'});
 const page=await context.newPage();
 await context.route('**/*',route=>new URL(route.request().url()).origin===origin?route.continue():route.abort());
 await page.route(origin+'/__hb_demo',r=>r.fulfill({contentType:'text/html',body:'<meta charset="utf-8"><p>CTSV DEV · Học bổng</p>'}));
 if(staff){
  await page.goto(origin);
  const input=createInterface({input:process.stdin,output:process.stdout});
  try{await input.question('Đăng nhập Chuyên viên trên cửa sổ Chrome vừa mở, rồi nhấn Enter tại đây. ')}finally{input.close()}
 }
 await page.goto(origin+'/__hb_demo');
 await page.evaluate(async staff=>{
  const {createAuthClient}=await import('/src/shared/auth/auth-client.mjs');
  window.client=createAuthClient();
  if(staff)await window.client.refresh();
 },staff);
 return page;
}
async function rounds(page){
 for(const [semester,cohort,names,level] of plan){
  const label=[semester,cohort,...names].join('/');
  const info=await page.evaluate(async({semester,cohort,names,previous,key})=>{
   const a=await import('/src/features/hocbong/api/grouped-rounds.ts');
   const c=window.client;
   const terms=(await a.listSemesters(c,{size:100})).items.filter(x=>x.code===semester&&x.selectable);
   if(terms.length!==1)throw Error('Kỳ không khả dụng: '+semester);
   const semesterId=terms[0].id;
   let view;
   if(previous)view=await a.readGroupedRound(c,previous);
   else {
    const catalog=await a.loadGroupCatalog(c,semesterId);
    const groups=names.map(name=>{
     const choices=catalog.items.filter(x=>x.group.cohortCode===cohort&&x.group.groupName===name);
     if(choices.length!==1||!choices[0].selectable)throw Error('Không thể chọn '+cohort+' '+name+' '+choices[0]?.unavailableReason);
     const {groupId,membershipRevision}=choices[0].group;return {groupId,membershipRevision};
    });
    view=await a.createGroupedRound(c,{semesterId,catalogRevision:catalog.catalogRevision,scope:{mode:'groups',groups},
     ruleVersionId:'1',applyGraduationEligibility:false,programTypeFilter:'KHONG_LOC'},key);
   }
   const r=view.round;
   if(r.semester.id!==semesterId||r.ruleVersionId!=='1'||r.scope.groups.length!==names.length||
    !names.every(n=>r.scope.groups.some(g=>g.cohortCode===cohort&&g.groupName===n)))throw Error('Phạm vi đã thay đổi');
   return r.id;
  },{semester,cohort,names,previous:progress[label]?.id,key:keyFor(label)});
  progress[label].id=info;save();
  console.log(label,'đợt ID',info,level);
  if(level==='scope'||progress[label].done)continue;
  const outcome=await page.evaluate(async({id,level,requestId})=>{
   const a=await import('/src/features/hocbong/api/grouped-rounds.ts');
   const f=await import('/src/features/hocbong/api/funds.ts');
   const r=await import('/src/features/hocbong/api/runs.ts');
   const c=window.client;
   const view=await a.readGroupedRound(c,id);
   if(view.round.status!=='draft')throw Error('Đợt đã chuyển trạng thái');
   let run=await r.lookupRun(c,id,requestId);
   if(!run){
    if((await r.listRuns(c,id)).totalElements)throw Error('Đợt đã có lần chạy khác');
    for(const group of view.round.scope.groups){
     const {round,etag}=await a.readGroupedRound(c,id);
     const quote=await f.previewFund(c,round,group,etag);
     if(quote.currentVersionId&&!quote.confirmationRequired)continue;
     if(quote.currentVersionId)throw Error('Quỹ đã thay đổi, hãy kiểm tra thủ công');
     await f.confirmFund(c,round,group,quote);
    }
    if(level==='fund')return 'fund';
    const ctx=await r.readRunContext(c,id);
    if(!ctx.canStart)throw Error(ctx.blockingReasons.join(', '));
    run=await r.submitRun(c,id,{requestId,contextRevision:ctx.contextRevision,fundRevision:ctx.fundRevision},ctx.roundEtag);
   }
   for(let i=0;i<120;i++){
    const v=await r.readRun(c,id,run.id);
    if(!r.activeRun(v)){if(v.status!=='succeeded')throw Error('Lần xét '+v.id+': '+v.status);return v.status}
    await new Promise(resolve=>setTimeout(resolve,2000));
   }
   throw Error('Hết thời gian theo dõi. Chạy lại để đọc đúng lần xét.');
  },{id:info,level,requestId:keyFor('run/'+label)});
  progress[label].done=true;save();console.log(outcome);
 }
}

// Playwright serializes this function. Keep its dependencies in the browser.
async function resolveNotice({title,api}){
 const a=api??await import('/src/features/hocbong/sponsorship/student/api.ts');
 const c=api?null:window.client;
 const matches=(value,base)=>value===base||value==='[DEMO] '+base;
 let hit;
 for(let page=0;;page++){
  const result=await a.studentList(c,'notices',page);
  for(const row of result.items){
   if(!matches(row.title,title))continue;
   if(hit)throw Error('Có nhiều thông báo trùng tên: '+title+'. Dừng để tránh nộp nhầm.');
   hit=row;
  }
  if((page+1)*result.size>=result.totalElements)break;
 }
 if(!hit)throw Error('Không tìm thấy thông báo đang hiển thị cho sinh viên: '+title);
 const n=await a.studentNotice(c,hit.id);
 if(n.id!==hit.id||n.title!==hit.title||n.formId!==hit.formId)throw Error('Thông báo đã thay đổi: '+title);
 if(!n.accepting)throw Error(n.title+' hiện không nhận hồ sơ. Kiểm tra thời gian mở và hạn nộp.');
 const f=n.form;
 const fields=JSON.parse(f.definitionJson).fields;
 if(f.id!==n.formId||!matches(f.name,'Đơn đăng ký học bổng và minh chứng')||
    f.kind!=='TAI_TRO_HO_SO'||f.version!==1||fields.length!==2||
    !fields.some(x=>x.code==='ly_do'&&x.type==='TEXTAREA'&&x.required)||
    !fields.some(x=>x.code==='minh_chung'&&x.type==='FILE'&&x.required))
  throw Error('Sai biểu mẫu DEMO của '+n.title+': '+f.name);
 return {id:n.id,formId:n.formId,title:n.title};
}

// Only applications in this batch, never arbitrary existing applications.
async function applications(browser,staff){
 const dir=join(repo,'my_db','pdf','minh_chung');
 const files=readdirSync(dir,{withFileTypes:true}).filter(f=>f.isFile()&&/\.pdf$/i.test(f.name)).map(f=>join(dir,f.name)).sort();
 assert(files.length,'Cần ít nhất một PDF minh chứng mẫu');
 for(const f of files)assert(statSync(f).size<=10000000&&readFileSync(f).subarray(0,5).toString()==='%PDF-','Kiểm tra PDF dưới 10 MB');
 const {users}=credentials();
 for(const [i,user] of users.entries()){
  const cases=assignments(i).filter(x=>!progress[user.login+'/'+x.j]?.done);
  if(!cases.length)continue;
  const p=await openPage(browser);
  try{
   await p.evaluate(async({login,password})=>{await window.client.login(login,password)},user);
   for(const {title:baseTitle,j,goal} of cases){
    const selected=await p.evaluate(resolveNotice,{title:baseTitle});
    const title=selected.title;
    const ref=user.login+'/'+j;
    const key=keyFor(ref);
    const path=files[(i+j)%files.length];
    const pdf=readFileSync(path).toString('base64');
    console.log(user.login,title,goal);
    const app=await p.evaluate(async({n,key,uploadKey,pdf,withdrawKey,goal,previous})=>{
     const title=n.title;
     const a=await import('/src/features/hocbong/sponsorship/student/api.ts');
     const c=window.client;
     let item=await a.applicationByNotice(c,n.id);
     if(item&&item.id!==previous){
      const {APPLICATION_MEDIA}=await import('/src/features/hocbong/sponsorship/student/student-model.mjs');
      const receipt=await (await c.request(a.STUDENT_BASE+'/ho-so/lenh/'+key,{headers:{Accept:APPLICATION_MEDIA}})).json();
      if(receipt.operation!=='submit'||receipt.targetId!==n.id||receipt.detail?.id!==item.id)throw Error('Hồ sơ không thuộc seed');
     }
     if(!item){
      const file=new File([Uint8Array.from(atob(pdf),x=>x.charCodeAt(0))],'minh-chung-demo.pdf',{type:'application/pdf'});
      const e=await a.evidenceUpload(c,{key:uploadKey},file);
      item=await a.studentWrite(c,{key,targetId:n.id,operation:'submit',body:{formId:n.formId,
       answers:{ly_do:'[DEMO] Đăng ký '+title+' để hỗ trợ chi phí học tập.',minh_chung:[e.id]},
       files:[{fieldCode:'minh_chung',fileId:e.id,sha256:e.sha256}]}});
     }
     if(!item.files.length||item.title!==title)throw Error('Thiếu tệp hoặc sai học bổng');
     if(goal==='withdraw'&&item.status==='DA_NOP')item=await a.studentWrite(c,{operation:'withdraw',key:withdrawKey,targetId:item.id,etag:item.etag,body:{reason:'[DEMO] Thay đổi kế hoạch học tập.'}});
     return {id:item.id,notice:item.noticeId};
    },{n:selected,key,uploadKey:keyFor(ref+'/file'),withdrawKey:keyFor(ref+'/withdraw'),pdf,goal,previous:progress[ref].id});
    progress[ref].id=app.id;save();
    if(!['new','withdraw'].includes(goal)){
     const keys=Object.fromEntries(['request','complete','schedule','compare','propose'].map(x=>[x,keyFor(ref+'/'+x)]));
     const {id,notice}=app;
     const pending=await staff.evaluate(async({id,notice,goal,keys,i,title})=>{
      const a=await import('/src/features/hocbong/sponsorship/review/api.ts');
      const s=await import('/src/features/hocbong/sponsorship/supplements/api.ts');
      const c=window.client;
      let w=await s.getWorkspace(c,id,true);
      if(w.application.noticeId!==notice||w.application.title!==title||!w.application.answers.ly_do?.startsWith('[DEMO]'))throw Error('Sai hồ sơ');
      if(['pending','updated'].includes(goal)){
       if(!w.requests.length)w=await s.writeSupplement(c,{operation:'request',targetId:id,key:keys.request,etag:w.application.etag,
         body:{content:'[DEMO] Bổ sung bản minh chứng rõ hơn.',deadline:new Date(Date.now()+7*86400000).toISOString()}});
       return goal==='updated'&&w.requests[0]?.status==='CHO_BO_SUNG'?w.requests[0].id:null;
      }
      let v=await a.getReview(c,id);
      const write=async(operation,fields)=>a.writeReview(c,{operation,targetId:id,key:keys[operation],etag:v.etag,
       appointmentId:v.appointments[0]?.id,body:{submissionNumber:v.submissionNumber,...fields}});
      if(v.stage==='CHUA_SO_DUYET')v=await write('complete',{note:'[DEMO] Đủ hồ sơ'});
      if(goal!=='complete'&&v.stage==='DU_HO_SO')v=await write('schedule',{scheduledAt:new Date(Date.now()+86400000).toISOString(),location:'[DEMO] Phòng CTSV'});
      if(['compare','propose'].includes(goal)&&v.stage==='DA_HEN')v=await write('compare',{matchesOriginal:true,note:'[DEMO] Kiểm thử đối chiếu'});
      if(goal==='propose'&&v.stage==='DA_DOI_CHIEU')v=await write('propose',{comparisonId:v.appointments[0].id,
       outcome:i%4===0?'KHONG_TRUNG_TUYEN':i%5===0?'CHO_HOI_DONG':'TRUNG_TUYEN',note:'[DEMO] Kết quả dự kiến để thử họp Hội đồng'});
      if(v.stage!==({complete:'DU_HO_SO',schedule:'DA_HEN',compare:'DA_DOI_CHIEU',propose:'CO_KET_QUA_DU_KIEN'})[goal])throw Error('Trạng thái đã thay đổi: '+v.stage);
      return null;
     },{id,notice,goal,keys,i,title});
     if(pending)await p.evaluate(async({id,pending,pdf,key,uploadKey})=>{
      const s=await import('/src/features/hocbong/sponsorship/supplements/api.ts');
      const a=await import('/src/features/hocbong/sponsorship/student/api.ts');
      const c=window.client,w=await s.getWorkspace(c,id,false);
      if(!w.requests.some(x=>x.id===pending&&x.canRespond))throw Error('Không thể bổ sung');
      const file=new File([Uint8Array.from(atob(pdf),x=>x.charCodeAt(0))],'bo-sung-demo.pdf',{type:'application/pdf'});
      const e=await a.evidenceUpload(c,{key:uploadKey},file);
      await s.writeSupplement(c,{operation:'supplement',targetId:id,requestId:pending,etag:w.application.etag,key,
       body:{formId:w.application.formId,answers:{ly_do:'[DEMO] Bổ sung minh chứng theo yêu cầu.',minh_chung:[e.id]},
        files:[{fieldCode:'minh_chung',fileId:e.id,sha256:e.sha256}]}});
     },{id,pending,pdf:readFileSync(files[(i+j+1)%files.length]).toString('base64'),key:keyFor(ref+'/supplement'),uploadKey:keyFor(ref+'/extra')});
    }
    progress[ref].done=true;save();
   }
  }finally{
   await p.evaluate(async()=>{if(window.client.accountId())await window.client.logout()}).catch(()=>{});
   await p.context().close();
  }
 }
}

let progress={};
function save(){
 const temp=receipt+'.'+randomUUID();
 writeFileSync(temp,JSON.stringify(progress,null,2),{flag:'wx'});
 renameSync(temp,receipt);
}
function keyFor(ref){
 if(!progress[ref]){progress[ref]={key:randomUUID()};save()}
 return progress[ref].key;
}
async function run(){
 assert(existsSync(vault),'Chạy prepare trước');
 if(existsSync(receipt))progress=JSON.parse(readFileSync(receipt,'utf8'));
 const {chromium}=createRequire(join(repo,'frontend','package.json'))('playwright-core');
 const browser=await chromium.launch({channel:'chrome',headless:false});
 try{
  const staff=await openPage(browser,true);
  if(mode==='kkht')await rounds(staff);
  if(mode==='hbtt')await applications(browser,staff);
  console.log('Đã hoàn tất',mode);
 }finally{await browser.close()}
}
if(mode==='check')await check();
else if(mode==='prepare')prepare();
else if(mode==='password'){
 const n=Number(process.argv[3]);
 assert(Number.isInteger(n)&&n>=1&&n<=15);
 const user=credentials().users[n-1];
 console.log(user.login,user.password);
}
else if(mode==='kkht'||mode==='hbtt')await run();
else throw Error('Chọn check, prepare <approved>, kkht, hbtt hoặc password <1..15>');


// Focused read-only browser regression. REAL DEV; credentials and sessions stay in RAM.
const fs=require('node:fs'),path=require('node:path'),assert=require('node:assert/strict');
const {execFileSync}=require('node:child_process'),{chromium}=require(process.env.CTSV_PLAYWRIGHT_MODULE);
const intakeOnly=process.argv.includes('--intake-only');
const root=path.resolve(__dirname,'../..'),out=path.join(root,'target/year-filter-dev',intakeOnly?'browser-intake':'browser');fs.mkdirSync(out,{recursive:true});
const origin='https://127.0.0.1:5173';const report={database:'ctsv_dev',frontend:origin,backend:'https://127.0.0.1:8443',services:'React/Spring Boot/SQL REAL; no API mocks; no CA signing or PDF upload',cases:[],requests:[],pageErrors:[],failures:[]};
let browser,accounts;const sessions=new Map();let page,context;
const save=()=>fs.writeFileSync(path.join(out,'evidence.json'),JSON.stringify(report,null,2));
const pass=id=>{report.cases.push({id,result:'PASS'});save();console.log('PASS '+id);};
const command=String.raw`
$ErrorActionPreference='Stop'
. ./tools/dev/Dev.Common.ps1
$taskHome=Get-DevHome (Get-Location).Path;$cfg=Read-DevConfig $taskHome
$accounts=@{};foreach($role in @('specialist','student','admin')){$accounts[$role]=@{username=$cfg.Accounts.$role.Username;password=(Open-DevSecret $cfg.Accounts.$role.Password)}}
$extra=Get-Content -LiteralPath (Join-Path $taskHome 'p11-accounts.dpapi.json') -Raw|ConvertFrom-Json -AsHashtable
foreach($role in @('PP','PHT')){$accounts[$role.ToLowerInvariant()]=@{username=$extra[$role].Username;password=(Open-DevSecret $extra[$role].Password)}}
$accounts.portal=@{username='p12.portal.synthetic.20261126';password=(Open-DevSecret $cfg.Accounts.student.Password)}
$conn=[Data.SqlClient.SqlConnection]::new('Data Source=localhost\DEV2022;Initial Catalog=ctsv_dev;Integrated Security=True;Encrypt=True;TrustServerCertificate=True');$conn.Open();$cmd=$conn.CreateCommand();$cmd.CommandText="SELECT CONVERT(nvarchar(200),value) FROM sys.extended_properties WHERE class=0 AND name='ctsv_dev_owner'";if($cmd.ExecuteScalar() -ne 'ctsv-local-dev-v1'){throw 'DEV marker mismatch'};$cmd.CommandText='SELECT @@SERVERNAME';$server=$cmd.ExecuteScalar();$cmd.CommandText='SELECT COUNT(*) FROM dbo.hoc_ky WHERE id IN(1,2,3,4,5) AND nam_hoc_nguon=N''2026-2027''';if($cmd.ExecuteScalar() -ne 5){throw 'Backfill mismatch'};$conn.Dispose()
@{accounts=$accounts;server=$server}|ConvertTo-Json -Compress
`;
async function login(role){
 if(sessions.has(role)){({page,context}=sessions.get(role));return;}
 context=await browser.newContext({ignoreHTTPSErrors:true,locale:'vi-VN',timezoneId:'Asia/Ho_Chi_Minh',viewport:{width:1440,height:1000}});page=await context.newPage();
 page.on('pageerror',e=>{report.pageErrors.push(e.message);save();});
 page.on('response',r=>{const u=new URL(r.url());if((u.pathname.startsWith('/api/ctsv/mghp/')||u.pathname==='/api/ctsv/tai-lieu-ky')&&r.request().method()==='GET'){report.requests.push({role,path:u.pathname+u.search,status:r.status()});save();}});
 await page.goto(origin);await page.getByLabel('Tên đăng nhập',{exact:true}).fill(accounts[role].username);await page.getByLabel('Mật khẩu',{exact:true}).fill(accounts[role].password);await page.getByRole('button',{name:'Đăng nhập',exact:true}).click();await page.getByRole('button',{name:'Đăng xuất',exact:true}).waitFor();sessions.set(role,{page,context});
}
const bar=()=>page.getByRole('group',{name:'Tìm đợt xét theo năm học, học kỳ và đợt xét',exact:true});
async function ready(){await bar().waitFor();await page.waitForFunction(()=>[...document.querySelectorAll('[aria-label="Tìm đợt xét theo năm học, học kỳ và đợt xét"]')].some(n=>n.getAttribute('aria-busy')==='false'));await page.getByRole('combobox',{name:'Năm học',exact:true}).waitFor();await page.waitForFunction(()=>!document.querySelector('select[aria-label="Năm học"]')?.disabled);}
async function menu(label){await page.getByRole('button',{name:'Miễn giảm học phí',exact:true}).click();await page.getByRole('link',{name:label,exact:true}).click();await ready();}
async function select(name,value,endpoint,expected={}){
 await ready();const dropdown=page.getByRole('combobox',{name,exact:true});await dropdown.waitFor();await page.waitForFunction(n=>!document.querySelector(`select[aria-label="${n}"]`)?.disabled,name);
 let pending;if(endpoint)pending=page.waitForResponse(r=>{const u=new URL(r.url());return u.pathname===endpoint&&r.request().method()==='GET'&&Object.entries(expected).every(([k,v])=>u.searchParams.get(k)===v);});
 await dropdown.selectOption(value);let body;if(pending){const response=await pending;assert.equal(response.status(),200);body=await response.json();}
 await ready();await page.waitForFunction(()=>![...document.querySelectorAll('[aria-busy="true"]')].some(n=>n.getAttribute('role')==='region'));
 return body;
}
async function scopedList(endpoint){
 await select('Năm học','2026-2027',endpoint,{academicYear:'2026-2027',semesterId:null,roundId:null});
 assert.equal(await page.getByRole('combobox',{name:'Học kỳ',exact:true}).inputValue(),'');assert.equal(await page.getByRole('combobox',{name:'Đợt xét',exact:true}).inputValue(),'');
 await select('Học kỳ','1',endpoint,{academicYear:'2026-2027',semesterId:'1',roundId:null});
 return select('Đợt xét','20040',endpoint,{academicYear:'2026-2027',semesterId:'1',roundId:'20040'});
}
async function intake(){
 await login('specialist');await menu('Tiếp nhận & bổ sung hồ sơ');const body=await scopedList('/api/ctsv/mghp/ho-so');
 const ids=await page.locator('table[aria-label="Danh sách tiếp nhận hồ sơ"] button[data-application-id]').evaluateAll(ns=>ns.map(n=>n.dataset.applicationId));assert.deepEqual(ids,body.items.map(r=>r.id));assert.ok(body.items.length>0,'Use real non-empty DEV dossiers');
 const status=page.getByRole('button',{name:'Đã duyệt',exact:true});await status.waitFor();const pending=page.waitForResponse(r=>{const u=new URL(r.url());return u.pathname==='/api/ctsv/mghp/ho-so'&&u.searchParams.get('status')==='approved'&&u.searchParams.get('academicYear')==='2026-2027'&&u.searchParams.get('roundId')==='20040';});await status.click();const response=await pending;assert.equal(response.status(),200);const approved=await response.json();await ready();for(const item of approved.items)assert.equal(item.onlineStatus,'approved');
 assert.deepEqual(await page.locator('table[aria-label="Danh sách tiếp nhận hồ sơ"] button[data-application-id]').evaluateAll(ns=>ns.map(n=>n.dataset.applicationId)),approved.items.map(r=>r.id));
 await page.screenshot({path:path.join(out,'01-cv-intake.png'),fullPage:true});
 await select('Năm học','', '/api/ctsv/mghp/ho-so',{academicYear:null,semesterId:null,roundId:null});assert.equal(await page.getByRole('combobox',{name:'Học kỳ',exact:true}).inputValue(),'');assert.equal(await page.getByRole('combobox',{name:'Đợt xét',exact:true}).inputValue(),'');pass('YEAR-B01-CV-intake-nonempty-cascade-status-persisted-response');
}
async function roundsAndReview(){
 await login('specialist');await menu('Đợt xét MGHP');const r=await scopedList('/api/ctsv/mghp/dot-xet');assert.equal(r.totalElements,1);assert.equal(r.items[0].id,'20040');await page.screenshot({path:path.join(out,'02-cv-rounds.png'),fullPage:true});pass('YEAR-B02-round-search-one-context');
 await menu('Đối chiếu bản cứng');const dossiers=await scopedList('/api/ctsv/mghp/ho-so');assert.ok(dossiers.items.length>0);await page.screenshot({path:path.join(out,'03-cv-hardcopy.png'),fullPage:true});pass('YEAR-B03-hardcopy-year-term-round-real-dossiers');
}
async function councilAndPublication(){
 await login('specialist');await menu('Hội đồng & quyết định');await select('Năm học','2026-2027');assert.equal(await page.getByRole('combobox',{name:'Đợt xét',exact:true}).isDisabled(),true);await select('Học kỳ','1');await select('Đợt xét','20051','/api/ctsv/mghp/quyet-dinh',{roundId:'20051'});await page.screenshot({path:path.join(out,'04-cv-council.png'),fullPage:true});await page.reload();await ready();assert.equal(await page.getByRole('combobox',{name:'Năm học',exact:true}).inputValue(),'2026-2027');assert.equal(await page.getByRole('combobox',{name:'Đợt xét',exact:true}).inputValue(),'20051');pass('YEAR-B04-council-required-term-and-deep-link-refresh');
 await menu('Công bố quyết định');await select('Năm học','2026-2027');await select('Học kỳ','1');await select('Đợt xét','20051','/api/ctsv/mghp/cong-bo/quyet-dinh',{semesterId:'1',roundId:'20051'});await page.screenshot({path:path.join(out,'05-cv-publication.png'),fullPage:true});pass('YEAR-B05-publication-preserves-selected-scope');
}
async function signing(){
 for(const role of ['specialist','pp','pht']){
  await login(role);await menu('Tài liệu ký số MGHP');await select('Năm học','2026-2027','/api/ctsv/tai-lieu-ky',{academicYear:'2026-2027'});const semesters=await page.getByRole('combobox',{name:'Học kỳ',exact:true}).locator('option').evaluateAll(ns=>ns.map(n=>n.value).filter(Boolean));assert.ok(semesters.length>0);
  await select('Học kỳ',semesters[0],'/api/ctsv/tai-lieu-ky',{semesterId:semesters[0]});const rounds=await page.getByRole('combobox',{name:'Đợt xét',exact:true}).locator('option').evaluateAll(ns=>ns.map(n=>n.value).filter(Boolean));assert.ok(rounds.length>0);const r=await select('Đợt xét',rounds[0],'/api/ctsv/tai-lieu-ky',{semesterId:semesters[0],roundId:rounds[0]});assert.ok(r.items.length>0);for(const item of r.items)assert.equal(item.roundId,rounds[0]);await page.screenshot({path:path.join(out,'06-signing-'+role+'.png'),fullPage:true});pass('YEAR-B06-signing-'+role+'-assignment-scoped');
 }
 await login('specialist');await menu('Tài liệu ký số MGHP');await page.getByRole('button',{name:'Chuẩn bị bộ văn bản',exact:true}).click();await ready();await select('Năm học','2026-2027');await select('Học kỳ','1');await select('Đợt xét','20051','/api/ctsv/mghp/quyet-dinh',{roundId:'20051'});await page.getByRole('heading',{name:'Biên bản xét MGHP',exact:true}).waitFor();await page.screenshot({path:path.join(out,'07-signing-bundle.png'),fullPage:true});pass('YEAR-B07-prepare-bundle-shared-search');
}
async function students(){
 await login('student');await menu('Hồ sơ của tôi');await scopedList('/api/ctsv/mghp/ho-so');await page.screenshot({path:path.join(out,'08-student-dossiers.png'),fullPage:true});pass('YEAR-B08-student-own-dossiers-filter');
 await menu('Đợt xét MGHP');await scopedList('/api/ctsv/mghp/dot-xet');pass('YEAR-B09-student-public-rounds-filter');
 await login('portal');await menu('Kết quả MGHP của tôi');await select('Năm học','2026-2027');await select('Học kỳ','1');await select('Đợt xét','20051');await page.getByRole('button',{name:'Chi tiết & lịch sử',exact:true}).first().waitFor();await page.screenshot({path:path.join(out,'09-student-published-results.png'),fullPage:true});pass('YEAR-B10-own-published-result-snapshot-year-fallback');
}
async function mobileAndSecurity(){
 await login('specialist');await page.goto(origin+'/mghp/tiep-nhan-ho-so');await ready();await page.setViewportSize({width:390,height:844});await select('Năm học','2026-2027','/api/ctsv/mghp/ho-so',{academicYear:'2026-2027'});const boxes=await bar().locator('select').evaluateAll(ns=>ns.map(n=>{const b=n.getBoundingClientRect();return {x:b.x,y:b.y,width:b.width};}));assert.equal(boxes.length,3);assert.ok(boxes[0].y<boxes[1].y&&boxes[1].y<boxes[2].y);for(const box of boxes)assert.ok(box.x>=0&&box.x+box.width<=391);await page.screenshot({path:path.join(out,'10-mobile.png'),fullPage:true});await page.setViewportSize({width:1440,height:1000});pass('YEAR-B11-mobile-single-bar-no-overflow');
 for(const role of ['student','admin']){await login(role);await page.goto(origin+'/mghp/hoi-dong-quyet-dinh');await page.getByText(/không có quyền/i).first().waitFor();assert.equal(await bar().count(),0);pass('YEAR-B12-direct-url-denied-'+role);}
 assert.deepEqual(report.pageErrors,[]);
}
const actions={intake,roundsAndReview,councilAndPublication,signing,students,mobileAndSecurity};
async function run(name){try{assert.ok(actions[name]);await actions[name]();}catch(error){let text=String(error.stack);for(const a of Object.values(accounts))if(a.password)text=text.replaceAll(a.password,'[REDACTED]');report.failures.push({action:name,error:text});save();await page?.screenshot({path:path.join(out,'failure-'+name+'.png'),fullPage:true}).catch(()=>{});console.log('FAIL '+text.split('\n').slice(0,8).join('\n'));console.log('Context retained; rerun the failed action after investigation.');}}
(async()=>{const setup=JSON.parse(execFileSync('pwsh',['-NoProfile','-Command',command],{cwd:root,encoding:'utf8',windowsHide:true}));accounts=setup.accounts;report.server=setup.server;browser=await chromium.launch({channel:'chrome',headless:true});await run('intake');if(intakeOnly&&!report.failures.length){await browser.close();process.exit(0);}const lines=require('node:readline').createInterface({input:process.stdin});for await(const line of lines){const action=line.trim();if(action==='finish'){save();await browser.close();process.exit(0);}else if(action)await run(action);}})().catch(e=>{console.log('SETUP BLOCKED '+e.name);process.exitCode=1;});

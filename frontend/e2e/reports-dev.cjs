// REAL read-only DEV browser verification. Passwords/JWT remain in memory; no business API mocks.
const fs=require('node:fs'),path=require('node:path'),assert=require('node:assert/strict');
const {execFileSync}=require('node:child_process');
const {chromium}=require(process.env.CTSV_PLAYWRIGHT_MODULE);
const finalSource=process.argv.includes('--final-source');
const root=path.resolve(__dirname,'../..'),out=path.join(root,'target/reports-dev',finalSource?'browser-final':'browser');fs.mkdirSync(out,{recursive:true});
const origin='https://127.0.0.1:5173',summaryPath='/api/ctsv/mghp/bao-cao/tong-quan',detailPath='/api/ctsv/mghp/bao-cao/ho-so';
const evidence={database:'ctsv_dev',frontend:origin,backend:'https://127.0.0.1:8443',mode:'React/Spring/SQL REAL; read-only existing fixtures; no CA/storage calls; controlled offline case explicitly identified',cases:[],requests:[],pageErrors:[],failures:[]};
let accounts,browser,page,context;const sessions=new Map();
const save=()=>fs.writeFileSync(path.join(out,'evidence.json'),JSON.stringify(evidence,null,2));
const pass=id=>{evidence.cases.push({id,result:'PASS'});save();console.log('PASS '+id);};
const setup=String.raw`
$ErrorActionPreference='Stop'
. ./tools/dev/Dev.Common.ps1
$taskHome=Get-DevHome (Get-Location).Path;$cfg=Read-DevConfig $taskHome
$accounts=@{};foreach($role in @('specialist','student','admin')){$accounts[$role]=@{username=$cfg.Accounts.$role.Username;password=(Open-DevSecret $cfg.Accounts.$role.Password)}}
$extra=Get-Content -LiteralPath (Join-Path $taskHome 'p11-accounts.dpapi.json') -Raw|ConvertFrom-Json -AsHashtable
foreach($role in @('PP','PHT')){$accounts[$role.ToLowerInvariant()]=@{username=$extra[$role].Username;password=(Open-DevSecret $extra[$role].Password)}}
$conn=[Data.SqlClient.SqlConnection]::new('Data Source=localhost\DEV2022;Initial Catalog=ctsv_dev;Integrated Security=True;Encrypt=True;TrustServerCertificate=True');$conn.Open();$cmd=$conn.CreateCommand();$cmd.CommandText="SELECT CONVERT(nvarchar(200),value) FROM sys.extended_properties WHERE class=0 AND name='ctsv_dev_owner'";if($cmd.ExecuteScalar() -ne 'ctsv-local-dev-v1'){throw 'DEV marker mismatch'}
$cmd.CommandText="SELECT CONCAT(DB_NAME(),N'|',CONVERT(nvarchar(128),SERVERPROPERTY('InstanceName')),N'|',CONVERT(nvarchar(128),SERVERPROPERTY('ServerName')))";$target=$cmd.ExecuteScalar();if(-not $target.StartsWith('ctsv_dev|DEV2022|')){throw 'Wrong DB/instance'};$cmd.CommandText='SELECT MAX(TRY_CONVERT(int,version)) FROM dbo.flyway_schema_history WHERE success=1';$version=$cmd.ExecuteScalar();$conn.Dispose()
@{accounts=$accounts;target=$target;version=$version}|ConvertTo-Json -Compress
`;
async function login(role){
 if(sessions.has(role)){({page,context}=sessions.get(role));return;}
 context=await browser.newContext({ignoreHTTPSErrors:true,viewport:{width:1440,height:1000}});page=await context.newPage();page.setDefaultTimeout(15000);
 page.on('pageerror',e=>{evidence.pageErrors.push({role,error:e.message});save();});
 page.on('response',r=>{const u=new URL(r.url());if(u.pathname.startsWith('/api/ctsv/mghp/')&&r.request().method()==='GET'){evidence.requests.push({role,path:u.pathname+u.search,status:r.status()});save();}});
 await page.goto(origin);await page.getByLabel('Tên đăng nhập',{exact:true}).fill(accounts[role].username);await page.getByLabel('Mật khẩu',{exact:true}).fill(accounts[role].password);await page.getByRole('button',{name:'Đăng nhập',exact:true}).click();await page.getByRole('button',{name:'Đăng xuất',exact:true}).waitFor();sessions.set(role,{page,context});
}
const response=(endpoint,predicate=()=>true)=>page.waitForResponse(r=>{const u=new URL(r.url());return u.pathname===endpoint&&r.request().method()==='GET'&&predicate(u);});
async function body(promise){const r=await promise;assert.equal(r.status(),200);return r.json();}
async function ready(){await page.getByRole('group',{name:'Tìm đợt xét theo năm học, học kỳ và đợt xét',exact:true}).waitFor();await page.waitForFunction(()=>document.querySelector('select[aria-label="Năm học"]')?.disabled===false);}
async function menu(name){await page.getByRole('button',{name:'Miễn giảm học phí',exact:true}).click();await page.getByRole('link',{name,exact:true}).click();await ready();}
async function select(name,value){await page.getByRole('combobox',{name,exact:true}).selectOption(value);}
async function screenshot(name){await page.screenshot({path:path.join(out,name+'.png'),fullPage:true});}
async function overview(){
 await login('specialist');await page.getByRole('link',{name:'Trang chủ',exact:true}).click();await menu('Thống kê & theo dõi');await page.getByRole('heading',{name:'Chọn đợt xét để theo dõi',exact:true}).waitFor();
 assert.equal(await page.getByRole('combobox').count(),3);await select('Năm học','2026-2027');await select('Học kỳ','1');const pending=response(summaryPath,u=>u.searchParams.get('roundId')==='20051');await select('Đợt xét','20051');const data=await body(pending);await page.getByRole('heading',{name:'Tiến độ hồ sơ',exact:true}).waitFor();
 assert.equal(await page.getByRole('button',{name:/^Hồ sơ đã nhận/}).locator('strong').innerText(),String(data.totals.applicationCount));
 assert.equal(data.stages.reduce((n,s)=>n+s.applicationCount,0),data.totals.applicationCount);assert.equal(data.outcomes.reduce((n,s)=>n+s.studentCount,0),data.totals.studentCount);
 evidence.sample={roundId:'20051',totals:data.totals,stages:data.stages};save();
 if(finalSource){assert.equal(data.totals.pendingApplicationCount,0);assert.equal(data.stages.find(s=>s.key==='rejected').applicationCount,1);assert.equal(data.totals.notGrantedStudentCount,1);}
 assert.equal(await page.getByText('Gợi ý điểm cần phân tích',{exact:true}).count(),0);await screenshot('01-cv-overview');pass('RPT-B01-real-menu-three-filters-counts-timeline');
 if(finalSource){const svg=page.getByRole('img',{name:/^Kết quả theo sinh viên:/});const box=await svg.boundingBox();const ratio=data.totals.grantedStudentCount/data.totals.studentCount;const angle=ratio*Math.PI-Math.PI/2;const slice=response(detailPath,u=>u.searchParams.get('outcome')==='granted');await svg.click({position:{x:box.width/2+Math.cos(angle)*58/160*box.width,y:box.height/2+Math.sin(angle)*58/160*box.height}});const selected=await body(slice);assert.equal(new Set(selected.items.map(i=>i.studentId)).size,data.totals.grantedStudentCount);pass('RPT-B02a-direct-donut-slice-opens-matching-detail');}
 const drill=response(detailPath,u=>u.searchParams.get('outcome')==='granted');await page.getByRole('button',{name:/^Sinh viên được hưởng/}).click();const d=await body(drill);await page.getByRole('button',{name:'Đóng danh sách',exact:true}).waitFor();assert.equal(new Set(d.items.map(i=>i.studentId)).size,data.totals.grantedStudentCount);await screenshot('02-cv-granted-drill');pass('RPT-B02-donut-card-drill-matches-unique-students');
 const noMatch=response(detailPath,u=>u.searchParams.get('q')==='RPT-NO-SUCH-STUDENT');await page.getByRole('textbox',{name:'Tìm sinh viên hoặc hồ sơ',exact:true}).fill('RPT-NO-SUCH-STUDENT');await page.getByRole('button',{name:'Tìm kiếm',exact:true}).click();assert.equal((await body(noMatch)).totalElements,0);await page.getByText('Không có hồ sơ phù hợp với điều kiện đang chọn.',{exact:true}).waitFor();
 const again=response(detailPath,u=>!u.searchParams.has('q'));await page.getByRole('textbox',{name:'Tìm sinh viên hoặc hồ sơ',exact:true}).fill('');await page.getByRole('button',{name:'Tìm kiếm',exact:true}).click();assert.ok((await body(again)).totalElements>0);pass('RPT-B03-search-empty-and-recover-without-reload');
 const refreshed=response(summaryPath,u=>u.searchParams.get('roundId')==='20051');await page.reload();await body(refreshed);await ready();assert.equal(await page.getByRole('combobox',{name:'Đợt xét',exact:true}).inputValue(),'20051');await page.getByRole('heading',{name:'Lịch trình đợt xét',exact:true}).waitFor();pass('RPT-B04-refresh-preserves-year-term-round');
}
async function compare(){
 await login('specialist');await page.getByRole('tab',{name:'So sánh các đợt',exact:true}).click();const choices=page.getByRole('checkbox');assert.ok(await choices.count()>=2);await choices.nth(0).check();const p=response(summaryPath,u=>u.searchParams.has('compareRoundIds'));await choices.nth(1).check();const d=await body(p);assert.equal(d.rounds.length,2);await page.getByRole('heading',{name:'So sánh kết quả các đợt',exact:true}).waitFor();await page.getByRole('heading',{name:'Tỷ lệ hồ sơ từng yêu cầu bổ sung',exact:true}).waitFor();await screenshot('03-cv-comparison');pass('RPT-B05-compare-two-rounds-counts-rates-and-actual-times');
 await page.getByRole('combobox',{name:'Năm học',exact:true}).selectOption('');assert.equal(await page.getByRole('combobox',{name:'Học kỳ',exact:true}).inputValue(),'');assert.equal(await page.getByRole('combobox',{name:'Đợt xét',exact:true}).inputValue(),'');assert.equal(await page.getByRole('checkbox',{checked:true}).count(),0);pass('RPT-B06-parent-filter-clears-children-and-comparison');
}
async function leaders(){
 for(const role of ['pp','pht']){
  await login(role);await page.getByRole('link',{name:'Trang chủ',exact:true}).click();const p=response(summaryPath);await menu('Báo cáo kết quả MGHP');const d=await body(p);assert.ok(d.rounds.length>0);assert.ok(d.rounds.every(r=>r.status==='completed'&&r.publishedAt));assert.ok(d.rounds.every(r=>!('timeline' in r)));assert.equal(d.stages.length,0);if(finalSource){assert.equal(d.totals.pendingStudentCount,0);assert.equal(d.totals.notGrantedStudentCount,1);}
  assert.equal(await page.getByRole('heading',{name:'Tiến độ hồ sơ',exact:true}).count(),0);assert.equal(await page.getByText('Gợi ý điểm cần phân tích',{exact:true}).count(),0);const ids=await page.getByRole('combobox',{name:'Đợt xét',exact:true}).locator('option').evaluateAll(ns=>ns.map(n=>n.value).filter(Boolean));assert.ok(ids.includes('20051'));assert.ok(!ids.includes('20040')&&!ids.includes('20052'));await page.getByRole('heading',{name:'Kết quả theo sinh viên',exact:true}).waitFor();await screenshot('04-'+role+'-results');pass('RPT-B07-'+role+'-published-completed-only');
  await page.getByRole('tab',{name:'Xu hướng theo học kỳ',exact:true}).click();await page.getByRole('heading',{name:'Diện hưởng qua các học kỳ',exact:true}).waitFor();await screenshot('05-'+role+'-trends');pass('RPT-B08-'+role+'-term-trends-policy-breakdown');
  await select('Năm học','2026-2027');await select('Học kỳ','1');const selected=response(summaryPath,u=>u.searchParams.get('roundId')==='20051');await select('Đợt xét','20051');assert.equal((await body(selected)).rounds.length,1);pass('RPT-B09-'+role+'-three-linked-filters');
 }
}
async function security(){
 for(const role of ['student','admin']){await login(role);for(const route of ['/mghp/thong-ke','/mghp/bao-cao-ket-qua']){await page.goto(origin+route);await page.getByText(/không có quyền/i).first().waitFor();assert.equal(await page.getByRole('heading',{name:'Kết quả theo sinh viên',exact:true}).count(),0);}pass('RPT-B10-'+role+'-direct-urls-denied');}
}
async function resilience(){
 await login('specialist');await page.goto(origin+'/mghp/thong-ke?academicYear=2026-2027&semesterId=1&roundId=20040');await ready();await page.getByRole('heading',{name:'Tiến độ hồ sơ',exact:true}).waitFor();await context.setOffline(true);await page.getByRole('button',{name:'Đọc lại báo cáo',exact:true}).click();await page.getByRole('alert').filter({hasText:'Chưa tải được số liệu'}).waitFor();assert.equal(await page.getByRole('heading',{name:'Tiến độ hồ sơ',exact:true}).count(),0);await screenshot('06-offline-visible-error');await context.setOffline(false);
 const p=response(summaryPath);await page.getByRole('button',{name:'Thử lại',exact:true}).click();await body(p);await page.getByRole('heading',{name:'Tiến độ hồ sơ',exact:true}).waitFor();pass('RPT-B11-controlled-network-offline-and-visible-recovery');
 await page.setViewportSize({width:390,height:844});await page.getByRole('button',{name:/^Hồ sơ đã nhận/}).waitFor();const b=await page.locator('[class*="workspace"]').last().boundingBox();assert.ok(b&&b.x>=0&&b.x+b.width<=391);await screenshot('07-cv-mobile');assert.equal(await page.evaluate(()=>document.documentElement.scrollWidth>innerWidth+1),false);await page.setViewportSize({width:1440,height:1000});pass('RPT-B12-mobile-filters-charts-no-horizontal-page-overflow');
 assert.deepEqual(evidence.pageErrors,[]);pass('RPT-B13-no-browser-runtime-errors');
}
const actions={overview,compare,leaders,security,resilience};
async function run(name){try{assert.ok(actions[name]);await actions[name]();}catch(e){let message=String(e.stack);for(const a of Object.values(accounts??{}))message=message.replaceAll(a.password,'[REDACTED]');evidence.failures.push({action:name,error:message});save();await page?.screenshot({path:path.join(out,'failure-'+name+'.png'),fullPage:true}).catch(()=>{});console.log('FAIL '+message.split('\n').slice(0,9).join('\n'));console.log('Context retained. Investigate and rerun this action.');}}
(async()=>{const state=JSON.parse(execFileSync('pwsh',['-NoProfile','-Command',setup],{cwd:root,encoding:'utf8',windowsHide:true}));accounts=state.accounts;evidence.target=state.target;evidence.flywayVersion=state.version;save();browser=await chromium.launch({channel:'chrome',headless:true});await run('overview');for await(const line of require('node:readline').createInterface({input:process.stdin})){const name=line.trim();if(name==='finish'){save();await browser.close();process.exit(0);}if(name)await run(name);}})().catch(e=>{console.log('SETUP BLOCKED '+e.name);process.exitCode=1;});

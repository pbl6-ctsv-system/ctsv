// Real desktop DEV journey. Secrets and sessions remain in memory only.
const fs=require('node:fs'),path=require('node:path'),assert=require('node:assert/strict'),{execFileSync}=require('node:child_process');
const {chromium,expect}=require('./node_modules/@playwright/test');
const root=path.resolve(__dirname,'../..'),out=path.join(root,'docs/mghp/all-pages-copy-20261202');
const origin='https://127.0.0.1:5173',backend='https://127.0.0.1:8443';
const setup=String.raw`
$ErrorActionPreference='Stop'
. ./tools/dev/Dev.Common.ps1
$h=Get-DevHome (Get-Location).Path;$cfg=Read-DevConfig $h
$accounts=@{};foreach($role in @('specialist','student','admin')){$accounts[$role]=@{username=$cfg.Accounts.$role.Username;password=(Open-DevSecret $cfg.Accounts.$role.Password)}}
$p=Get-Content -LiteralPath (Join-Path $h 'p11-accounts.dpapi.json') -Raw|ConvertFrom-Json
foreach($role in @('PP','PHT')){$accounts[$role]=@{username=$p.$role.Username;password=(Open-DevSecret $p.$role.Password)}}
@{accounts=$accounts}|ConvertTo-Json -Depth 5 -Compress
`;
const report={database:'ctsv_dev',frontend:origin,backend,viewport:'1440x1000 desktop',services:'REAL React/Spring/SQL; existing DEV MGHP dataset; no mock services.',cases:[],failures:[],pageErrors:[],writes:[]};
let g;const save=()=>fs.writeFileSync(path.join(out,'browser-evidence.json'),JSON.stringify(report,null,2));
const pass=(id,details)=>{report.cases=report.cases.filter(c=>c.id!==id);report.cases.push({id,result:'PASS',details,at:new Date().toISOString()});save();console.log('PASS '+id);};
async function login(role){if(g.sessions[role])return g.sessions[role];const a=g.accounts[role];assert(a,'Unknown role');const context=await g.browser.newContext({ignoreHTTPSErrors:true,viewport:{width:1440,height:1000},locale:'vi-VN',timezoneId:'Asia/Ho_Chi_Minh'}),page=await context.newPage(),s={context,page,token:null};g.sessions[role]=s;page.setDefaultTimeout(12000);
 page.on('pageerror',e=>{report.pageErrors.push({role,message:e.message});save();});page.on('response',async r=>{const u=new URL(r.url());if(['/api/xac-thuc/dang-nhap','/api/xac-thuc/lam-moi-token'].includes(u.pathname)&&r.status()===200){const v=await r.json().catch(()=>null);if(v?.accessToken)s.token=v.accessToken;}if(u.pathname.startsWith('/api/ctsv/mghp')&&r.request().method()!=='GET'){report.writes.push({role,method:r.request().method(),path:u.pathname,status:r.status(),at:new Date().toISOString()});save();}});
 await page.goto(origin);await page.getByLabel('Tên đăng nhập',{exact:true}).fill(a.username);await page.getByLabel('Mật khẩu',{exact:true}).fill(a.password);await page.getByRole('button',{name:'Đăng nhập',exact:true}).click();await page.getByRole('button',{name:'Đăng xuất',exact:true}).waitFor();return s;
}
async function api(role,method,url,body,tag,expected=200){const s=await login(role);const r=await s.context.request.fetch(backend+'/api/ctsv/mghp'+url,{method,headers:{Authorization:'Bearer '+s.token,...(tag?{'If-Match':tag}:{})},...(body?{data:body}:{}),maxRetries:0});const data=await r.json();assert.equal(r.status(),expected,method+' '+url+' '+JSON.stringify(data).slice(0,500));return {data,tag:r.headers().etag,status:r.status()};}
async function shot(page,name){await page.screenshot({path:path.join(out,name+'.png'),fullPage:true});}
async function run(command){const [name,...args]=command.split(' ');try{const file=path.join(__dirname,'mghp-all-pages-copy-dev-actions.cjs');delete require.cache[require.resolve(file)];assert(require(file)[name],'Unknown action '+name);await require(file)[name](g,...args);}catch(error){let message=String(error.stack);for(const a of Object.values(g.accounts))message=message.replaceAll(a.password,'[REDACTED]');report.failures.push({action:command,error:message,resolved:false});save();await g.sessions.specialist?.page.screenshot({path:path.join(out,'failure-'+name+'.png'),fullPage:true}).catch(()=>{});console.log('FAIL '+message.split('\n').slice(0,10).join('\n'));console.log('Contexts retained; inspect persisted state before retrying writes.');}}
(async()=>{if(fs.existsSync(path.join(out,'browser-evidence.json')))throw Error('Existing journey evidence: do not overwrite or replay writes.');const config=JSON.parse(execFileSync('pwsh',['-NoProfile','-Command',setup],{cwd:root,encoding:'utf8',windowsHide:true}));const fixture=JSON.parse(fs.readFileSync(path.join(root,'docs/mghp/full-round-20261202/students.json'),'utf8').replace(/^\uFEFF/,''));config.accounts.sampleStudent={username:fixture.students[0].username,password:config.accounts.student.password};g={root,out,origin,backend,report,save,pass,login,api,shot,assert,expect,fs,fixture,accounts:config.accounts,sessions:{},state:{},browser:await chromium.launch({executablePath:'C:/Users/USER/AppData/Local/ms-playwright/chromium_headless_shell-1243/chrome-headless-shell-win64/chrome-headless-shell.exe',headless:true})};console.log('READY full MGHP copy / REAL ctsv_dev / desktop');for await(const line of require('node:readline').createInterface({input:process.stdin})){if(line.trim()==='finish'){save();await g.browser.close();process.exit(report.completed&&report.failures.every(f=>f.resolved)&&!report.pageErrors.length?0:1);}if(line.trim())await run(line.trim());}})().catch(e=>{console.error('SETUP BLOCKED '+e.message);process.exitCode=1;});






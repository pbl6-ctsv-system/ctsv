// Desktop-only real DEV proof. Sessions/credentials stay in memory; no browser storage-state files.
const fs=require('node:fs'),path=require('node:path'),assert=require('node:assert/strict'),{execFileSync}=require('node:child_process');
const {chromium,expect}=require('./node_modules/@playwright/test');
const root=path.resolve(__dirname,'../..'),out=path.join(root,'docs/mghp/main-authz-sync-20261214/browser');fs.mkdirSync(out,{recursive:true});
const origin='https://127.0.0.1:5173',backend='https://127.0.0.1:8443';
const setup=String.raw`
$ErrorActionPreference='Stop'
. ./tools/dev/Dev.Common.ps1
$taskDevHome=Get-DevHome (Get-Location).Path;$cfg=Read-DevConfig $taskDevHome
$accounts=@{};foreach($role in @('specialist','student','admin')){$accounts[$role]=@{username=$cfg.Accounts.$role.Username;password=(Open-DevSecret $cfg.Accounts.$role.Password)}}
$p=Get-Content -LiteralPath (Join-Path $taskDevHome 'p11-accounts.dpapi.json') -Raw|ConvertFrom-Json
foreach($role in @('PP','PHT')){$accounts[$role]=@{username=$p.$role.Username;password=(Open-DevSecret $p.$role.Password)}}
$students=(Get-Content 'docs/mghp/full-round-20261202/students.json' -Raw|ConvertFrom-Json).students
foreach($n in @(1,2)){$s=$students|Where-Object n -EQ $n;$accounts["sv$n"]=@{username=$s.username;password=(Open-DevSecret $cfg.Accounts.student.Password)}}
@{accounts=$accounts}|ConvertTo-Json -Depth 5 -Compress
`;
const report={database:'ctsv_dev',frontend:origin,backend,viewport:'1440x1000 desktop',services:'REAL React/Spring/SQL/Cloudinary; no new CA signing',cases:[],failures:[],pageErrors:[],requests:[]};
let g;const save=()=>fs.writeFileSync(path.join(out,'evidence.json'),JSON.stringify(report,null,2));
const pass=(id,details)=>{report.cases=report.cases.filter(c=>c.id!==id);report.cases.push({id,result:'PASS',details,at:new Date().toISOString()});save();console.log('PASS '+id);};
async function login(role){if(g.sessions[role])return g.sessions[role];const a=g.accounts[role];assert(a,'Unknown role');const context=await g.browser.newContext({ignoreHTTPSErrors:false,viewport:{width:1440,height:1000},locale:'vi-VN',timezoneId:'Asia/Ho_Chi_Minh'}),page=await context.newPage(),s={context,page,token:null};g.sessions[role]=s;page.setDefaultTimeout(15000);
 page.on('pageerror',e=>{report.pageErrors.push({role,message:e.message});save();});page.on('response',async r=>{const u=new URL(r.url());if(['/api/xac-thuc/dang-nhap','/api/xac-thuc/lam-moi-token'].includes(u.pathname)&&r.status()===200){const v=await r.json().catch(()=>null);if(v?.accessToken)s.token=v.accessToken;}if(u.pathname.startsWith('/api/')){report.requests.push({role,method:r.request().method(),path:u.pathname,status:r.status()});save();}});
 await page.goto(origin);await page.getByLabel('Tên đăng nhập',{exact:true}).fill(a.username);await page.getByLabel('Mật khẩu',{exact:true}).fill(a.password);await page.getByRole('button',{name:'Đăng nhập',exact:true}).click();await page.getByRole('button',{name:'Đăng xuất',exact:true}).waitFor();return s;
}
async function api(role,method,url,body,tag,expected=200){const s=await login(role);const r=await s.context.request.fetch(backend+url,{method,ignoreHTTPSErrors:true,headers:{Authorization:'Bearer '+s.token,...(tag?{'If-Match':tag}:{})},...(body?{data:body}:{}),maxRetries:0});const data=r.headers()['content-type']?.includes('json')?await r.json():null;assert.equal(r.status(),expected,method+' '+url+' '+JSON.stringify(data).slice(0,400));return {data,tag:r.headers().etag,response:r};}
async function shot(page,name){await page.screenshot({path:path.join(out,name+'.png'),fullPage:true});}
async function run(command){const [name,...args]=command.split(' ');try{const file=path.join(__dirname,'mghp-authz-dev-actions.cjs');delete require.cache[require.resolve(file)];assert(require(file)[name],'Unknown action '+name);await require(file)[name](g,...args);}catch(error){let message=String(error.stack).replace(/Bearer\s+[A-Za-z0-9._-]+/g,'Bearer [REDACTED]').replace(/eyJ[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+\.[A-Za-z0-9_-]+/g,'[REDACTED_JWT]');for(const a of Object.values(g.accounts))message=message.replaceAll(a.password,'[REDACTED]');report.failures.push({action:command,error:message,resolved:false});save();await g.sessions.specialist?.page.screenshot({path:path.join(out,'failure-'+name+'.png'),fullPage:true}).catch(()=>{});console.log('FAIL '+message.split('\n').slice(0,10).join('\n'));console.log('Contexts retained; inspect actual state before retrying commands.');}}
(async()=>{if(fs.existsSync(path.join(out,'evidence.json')))throw Error('Evidence exists; do not overwrite or replay writes.');const config=JSON.parse(execFileSync('pwsh',['-NoProfile','-Command',setup],{cwd:root,encoding:'utf8',windowsHide:true}));g={root,out,origin,backend,report,save,pass,login,api,shot,assert,expect,fs,accounts:config.accounts,sessions:{},state:{},browser:await chromium.launch({channel:'chrome',headless:true})};console.log('READY MGHP AUTHZ / real ctsv_dev / desktop');for await(const line of require('node:readline').createInterface({input:process.stdin})){if(line.trim()==='finish'){save();await g.browser.close();process.exit(report.completed&&report.failures.every(f=>f.resolved)&&!report.pageErrors.length?0:1);}if(line.trim())await run(line.trim());}})().catch(e=>{console.error('SETUP BLOCKED '+e.message);process.exitCode=1;});

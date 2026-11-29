// Focused REAL DEV acceptance. Credentials/JWT/browser storage remain in memory.
const fs=require('node:fs'),path=require('node:path'),assert=require('node:assert/strict');
const {execFileSync}=require('node:child_process');
const {chromium}=require(process.env.CTSV_PLAYWRIGHT_MODULE||'C:/Users/USER/AppData/Local/npm-cache/_npx/9833c18b2d85bc59/node_modules/playwright');
const root=path.resolve(__dirname,'../..'),out=path.join(root,'target/v1-checklist-implementation/browser');fs.mkdirSync(out,{recursive:true});
const origin='https://127.0.0.1:5173',backend='https://127.0.0.1:8443';
const command=String.raw`
$ErrorActionPreference='Stop'
. ./tools/dev/Dev.Common.ps1
$cfg=Read-DevConfig (Get-DevHome (Get-Location).Path)
$accounts=@{};foreach($role in @('specialist','student','admin')){$accounts[$role]=@{username=$cfg.Accounts.$role.Username;password=(Open-DevSecret $cfg.Accounts.$role.Password)}}
$conn=[Data.SqlClient.SqlConnection]::new('Data Source=localhost\DEV2022;Initial Catalog=ctsv_dev;Integrated Security=True;Encrypt=True;TrustServerCertificate=True');try{$conn.Open();$q=$conn.CreateCommand();$q.CommandText="SELECT CONVERT(nvarchar(200),value) FROM sys.extended_properties WHERE class=0 AND name='ctsv_dev_owner'";if($q.ExecuteScalar() -ne 'ctsv-local-dev-v1'){throw 'DEV marker mismatch'};$q.CommandText='SELECT @@SERVERNAME';$server=$q.ExecuteScalar();$q.CommandText="SELECT COUNT(*) FROM flyway_schema_history WHERE version='37' AND script=N'V37__mghp_online_checklist.sql' AND success=1";if($q.ExecuteScalar() -ne 1){throw 'Expected checklist V37'};@{accounts=$accounts;server=$server}|ConvertTo-Json -Compress}finally{$conn.Dispose()}
`;
const report={database:'ctsv_dev',frontend:origin,backend,services:'React/Spring/SQL/Cloudinary download REAL; no mocked business API, no CA calls',cases:[],failures:[],pageErrors:[],files:[]};
if(fs.existsSync(path.join(out,'evidence.json')))Object.assign(report,JSON.parse(fs.readFileSync(path.join(out,'evidence.json'),'utf8')));
let g;
const save=()=>fs.writeFileSync(path.join(out,'evidence.json'),JSON.stringify(report,null,2));
async function login(role){
 if(g.sessions[role])return g.sessions[role];
 const context=await g.browser.newContext({ignoreHTTPSErrors:true,locale:'vi-VN',timezoneId:'Asia/Ho_Chi_Minh',viewport:{width:1440,height:1000}}),page=await context.newPage(),s={context,page,token:null};g.sessions[role]=s;
 page.on('pageerror',e=>{report.pageErrors.push(e.message);save();});
 page.on('response',async r=>{try{if(['/api/xac-thuc/dang-nhap','/api/xac-thuc/lam-moi-token'].includes(new URL(r.url()).pathname)&&r.status()===200)s.token=(await r.json()).accessToken;}catch{}});
 await page.goto(origin);await page.getByLabel('Tên đăng nhập',{exact:true}).fill(g.accounts[role].username);await page.getByLabel('Mật khẩu',{exact:true}).fill(g.accounts[role].password);
 const logged=page.waitForResponse(r=>new URL(r.url()).pathname==='/api/xac-thuc/dang-nhap'&&r.status()===200);await page.getByRole('button',{name:'Đăng nhập',exact:true}).click();s.token=(await (await logged).json()).accessToken;await page.getByRole('button',{name:'Đăng xuất',exact:true}).waitFor();return s;
}
async function api(role,url,method='GET',body,tag,expected=200){const s=await login(role);const headers={Authorization:'Bearer '+s.token};if(tag)headers['If-Match']=tag;const response=await s.context.request.fetch(backend+url,{method,headers,...(body!==undefined?{data:body}:{})});const status=response.status();if(status!==expected)throw new Error(method+' '+url+' expected '+expected+' got '+status+' '+(await response.text()).slice(0,1800));return {data:status===204?null:await response.json(),tag:response.headers().etag,status};}
const pass=(id,details)=>{report.cases=report.cases.filter(c=>c.id!==id);report.cases.push({id,result:'PASS',details});save();console.log('PASS '+id);};
async function run(name){try{const file=path.join(__dirname,'v1-checklist-dev-actions.cjs');delete require.cache[require.resolve(file)];const actions=require(file);assert.ok(actions[name],'Unknown action '+name);await actions[name](g);}catch(error){let message=String(error.stack);for(const a of Object.values(g.accounts))message=message.replaceAll(a.password,'[REDACTED]');report.failures.push({action:name,message,resolved:false});save();await g.sessions.specialist?.page.screenshot({path:path.join(out,'failure-'+name+'.png'),fullPage:true}).catch(()=>{});console.log('FAIL '+message.split('\n').slice(0,8).join('\n'));console.log('Context retained. Fix and rerun this action.');}}
(async()=>{const setup=JSON.parse(execFileSync('pwsh',['-NoProfile','-Command',command],{cwd:root,encoding:'utf8',windowsHide:true}));report.server=setup.server;g={root,out,origin,backend,report,save,pass,api,login,assert,fs,sessions:{},accounts:setup.accounts,browser:await chromium.launch({channel:'chrome',headless:true})};const file=path.join(out,'fixture.json');if(fs.existsSync(file))g.fixture=JSON.parse(fs.readFileSync(file,'utf8'));console.log('READY ctsv_dev checklist V37 '+setup.server);const lines=require('node:readline').createInterface({input:process.stdin});for await(const line of lines){const name=line.trim();if(name==='finish'){save();await g.browser.close();break;}else if(name)await run(name);}})().catch(e=>{console.error('SETUP BLOCKED '+e.message);process.exitCode=1;});

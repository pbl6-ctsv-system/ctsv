import {readFileSync,readdirSync} from 'node:fs'
import {randomUUID} from 'node:crypto'
import {createRequire} from 'node:module'
import assert from 'node:assert/strict'
import {admin,auth,login,origin,csrf,permissions,digest,session,send,check,json,logoutAll} from './demo-https.mjs'
const mode=process.argv[2]

async function basics(){
  const page=check(await send('/quan-tri/dong-bo'),200)
  const asset=page.body.toString().match(/src="(\/assets\/[^"]+\.js)"/)[1]
  const etag=check(await send(asset),200).headers.etag
  assert(etag)
  check(await send(asset,'GET',{'if-none-match':etag}),304)
  const bad=await send('/api/ctsv/d5-absent')
  assert([401,403,404].includes(bad.status) && !bad.body.includes('<!doctype'))
  check(await send(login,'POST',{origin,'content-type':'application/json'},'{}'),403)
  check(await send(login,'POST',{...csrf,origin:'https://other.invalid','content-type':'application/json'},'{}'),403)
  const actor=json(await send(permissions,'GET',await session()))
  assert(JSON.stringify(actor).includes('ctsv.sync.manage'))
  console.log('SPA, ETag 304, API error',bad.status,'CSRF, Origin, JWT, binding, cookie, admin OK')
}

async function browserTest(run){
  const require=createRequire(new URL('../../frontend/package.json',import.meta.url))
  const {chromium}=require('playwright-core')
  const browser=await chromium.launch({executablePath:process.env.D5_CHROMIUM || require('node:path').join(process.env.LOCALAPPDATA,'ms-playwright/chromium_headless_shell-1248/chrome-headless-shell-win64/chrome-headless-shell.exe')})
  try {
    const page=await browser.newPage({viewport:{width:1920,height:1080}})
    page.setDefaultTimeout(12000)
    // Node validates Caddy using the local CA. Do not install it or disable certificate checks.
    await page.route('**/*',async route=>{
      const req=route.request(), url=new URL(req.url())
      if(url.origin!==origin) return route.abort()
      const r=await send(url.pathname+url.search,req.method(),await req.allHeaders(),req.postDataBuffer())
      const headers={...r.headers}
      for(const k of ['connection','transfer-encoding','content-length']) delete headers[k]
      if(headers['set-cookie']) headers['set-cookie']=headers['set-cookie'][0]
      await route.fulfill({status:r.status,headers,body:r.body})
    })
    await run(page)
  } finally {await browser.close()}
}

async function syncPage(page){
  const enabled=mode==='on'
  const url=origin+'/quan-tri/dong-bo'
  await page.goto(url)
  await page.fill('[name=username]',admin.CTSV_AUTH_BOOTSTRAP_USERNAME)
  await page.fill('[name=password]',admin.CTSV_AUTH_BOOTSTRAP_PASSWORD)
  await Promise.all([page.waitForResponse(r=>r.url()===origin+login && r.status()===200),page.locator('button[type=submit]').click()])
  try {
    await page.waitForLoadState('networkidle')
    await page.goto(url,{waitUntil:'networkidle'})
    const label=page.getByText(enabled?'Đang kết nối':'Chưa mở',{exact:true})
    await label.waitFor()
    await page.reload({waitUntil:'networkidle'})
    for(const [width,height] of [[1920,1080],[960,540],[390,844]]){
      await page.setViewportSize({width,height})
      await label.waitFor()
      const button=page.getByRole('button',{name:'Xem lại và chạy'})
      await button.waitFor()
      assert(await button.isEnabled()===enabled)
      console.log('SYNC',mode,width,height,'overflow',await page.evaluate(()=>document.documentElement.scrollWidth-innerWidth))
    }
  } finally {
    const status=await page.evaluate(async path=>(await fetch(path,{method:'POST',headers:{'X-CSRF-Protection':'1'}})).status,auth+'dang-xuat')
    assert.equal(status,204)
  }
}

// Mount the shipped viewer in place of the app root for a synthetic, unbound PDF.
// Only the test browser receives the instrumented entry point.
async function viewer(page,who,location,expectedSha256){
  const files=readdirSync(new URL('../../frontend/dist/assets/',import.meta.url))
  const asset=pattern=>'/assets/'+files.find(f=>pattern.test(f))
  const entry=asset(/^index-.*\.js$/)
  const component=asset(/^PdfDocumentView-.*\.js$/)
  const worker=asset(/^pdf\.worker\.min-.*\.mjs$/)
  const source=check(await send(entry),200).body.toString()
  const mount=/([\w$]+)\.createRoot\(document\.getElementById\("root"\)\)\.render\(([\w$]+)\.jsx\(.+?;export\{/
  assert(mount.test(source))
  const harness=source.replace(mount,
    'window.mountD5=(View,props)=>$1.createRoot(document.getElementById("root")).render($2.jsx(View,props));export{')
  await page.route(origin+entry,route=>route.fulfill({contentType:'text/javascript',body:harness}))
  await page.route(origin+location,async route=>{
    const r=check(await send(location,'GET',who),200)
    await route.fulfill({contentType:'application/pdf',body:r.body})
  })
  await page.goto(origin+'/')
  await page.addStyleTag({url:asset(/^PdfDocumentView-.*\.css$/)})
  const started=page.waitForEvent('worker',{predicate:w=>w.url()===origin+worker})
  await page.evaluate(async ({component,location,expectedSha256})=>{
    const {default:View}=await import(component)
    const client={request:(path,options)=>{
      const scoped=path.replace('/api/ctsv/tep/','/api/ctsv/mghp/quan-ly/tep/')
      if(scoped!==location) throw Error('unexpected PDF request')
      return fetch(scoped,options)
    }}
    window.mountD5(View,{client,fileId:location.split('/').at(-2),title:'D5',expectedSha256})
  },{component,location,expectedSha256})
  await started
  const ink=await page.locator('canvas[data-rendered-page="1"]').evaluate(canvas=>
    canvas.getContext('2d').getImageData(0,0,canvas.width,canvas.height).data.filter((v,i)=>i%4===0 && v<100).length)
  assert(ink>100)
  console.log('Deployed PdfDocumentView, worker and canvas OK',ink)
}

async function pdfTest(page){
  const specialist=await session('D4CB03')
  const actor=json(await send(permissions,'GET',specialist))
  const userId=String(actor.identity.userId)
  assert(/^[1-9]\d*$/.test(userId) && actor.managementPermissions.DRL?.length)
  if(!actor.managementPermissions.MGHP?.length){
    assert(mode==='grant-and-pdf','Temporary MGHP grant required')
    const grants='/api/ctsv/nen-tang/quan-tri/phan-quyen/cap-quyen'
    const manager=await session()
    const params='?userId='+userId+'&roleCode=cv_ctsv&moduleCode=MGHP&status=ACTIVE'
    assert.equal(json(await send(grants+params,'GET',manager)).items.length,0)
    const now=Date.now(), effectiveTo=new Date(now+599000).toISOString()
    check(await send(grants,'POST',{...manager,...csrf,'content-type':'application/json','idempotency-key':randomUUID()},
      JSON.stringify({userId,roleCode:'cv_ctsv',moduleCode:'MGHP',effectiveFrom:new Date(now-1000).toISOString(),
        effectiveTo,reason:'D5 synthetic PDF verification'})),201)
    console.log('MGHP temporary grant expires',effectiveTo)
  }
  await page.goto(origin+'/')
  await page.setContent('<h1>D5 Integration PDF</h1>')
  const pdf=await page.pdf()
  const boundary='D5'+randomUUID()
  const multipart=Buffer.concat([Buffer.from('--'+boundary+'\r\nContent-Disposition: form-data; name="file"; filename="D5.pdf"\r\nContent-Type: application/pdf\r\n\r\n'),pdf,Buffer.from('\r\n--'+boundary+'--\r\n')])
  const headers={...specialist,...csrf,'content-type':'multipart/form-data; boundary='+boundary,'idempotency-key':randomUUID()}
  const path='/api/ctsv/mghp/quan-ly/tep/van-ban'
  const upload=check(await send(path,'POST',headers,multipart),201)
  const location=upload.headers.location
  assert(/^\/api\/ctsv\/mghp\/quan-ly\/tep\/\d+\/noi-dung$/.test(location))
  const repeat=check(await send(path,'POST',headers,multipart),200)
  assert(repeat.headers['idempotency-replayed']==='true' && repeat.headers.location===location)
  const ok=check(await send(location,'GET',specialist),200)
  assert(ok.headers['content-type']==='application/pdf' && digest(ok.body)===digest(pdf))
  const denied=await send(location,'GET',await session('D4SV01'))
  assert([403,404].includes(denied.status) && !denied.body.includes('%PDF'))
  console.log('PDF 201, replay 200, SHA256 matched, student denied',denied.status)
  await viewer(page,specialist,location,digest(ok.body))
}

try {
  if(mode==='expired'){
    const who=await session('D4CB03')
    const actor=json(await send(permissions,'GET',who))
    assert(!actor.managementPermissions.MGHP?.length && actor.managementPermissions.DRL?.length)
    const denied=await send('/api/ctsv/mghp/quan-ly/tep/1/noi-dung','GET',who)
    assert([403,404].includes(denied.status) && !denied.body.includes('%PDF'))
    console.log('MGHP expired, DRL unchanged, PDF denied',denied.status)
  }
  else if(mode==='read-back'){
    const who=await session('D4CB03')
    const semester=check(await send('/api/ctsv/nen-tang/hoc-ky/1','GET',who),200)
    assert(semester.headers.etag)
    const file=check(await send('/api/ctsv/mghp/quan-ly/tep/1/noi-dung','GET',who),200)
    assert(digest(file.body)==='338fb25bdc9b491737175b9592603b0f697bf2af73ad4eb6978be021352b3588')
    console.log('D5 fixture persisted, API ETag OK')
    await browserTest(page=>viewer(page,who,'/api/ctsv/mghp/quan-ly/tep/1/noi-dung',digest(file.body)))
  }
  else if(mode==='basic') await basics()
  else if(['on','off'].includes(mode)) await browserTest(syncPage)
  else if(['grant-and-pdf','pdf'].includes(mode)) await browserTest(pdfTest)
  else throw Error('mode')
} finally {
  await logoutAll()
}

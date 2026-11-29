const fs=require('node:fs'),path=require('node:path'),assert=require('node:assert/strict');
async function start({outDirectory='target/p12-dev/browser'}={}){
 const {chromium}=require(process.env.PLAYWRIGHT_MODULE||'playwright'),out=path.resolve(outDirectory);fs.mkdirSync(out,{recursive:true});
 const browser=await chromium.launch({channel:'chrome',headless:true});const pages={},contexts={};
 const report={url:'https://127.0.0.1:5173',backend:'https://127.0.0.1:8443',database:'ctsv_dev',real:['React','Spring Boot','SQL Server','Cloudinary/P11 stored PDFs'],stub:[],checks:[],screenshots:[],failures:[],network:[],errors:[]};
 const save=()=>fs.writeFileSync(path.join(out,'manifest.json'),JSON.stringify(report,null,2));
 async function account(kind){
  if(pages[kind])return pages[kind];const context=await browser.newContext({ignoreHTTPSErrors:true,viewport:{width:1440,height:1000},acceptDownloads:true});contexts[kind]=context;
  const page=await context.newPage();pages[kind]=page;page.on('pageerror',e=>{report.errors.push({kind,message:e.message});save();});page.on('response',r=>{const url=new URL(r.url());if(url.pathname.startsWith('/api/')){report.network.push({kind,method:r.request().method(),path:url.pathname,status:r.status()});save();}});
  const key=kind.toUpperCase(),username=process.env['P12_'+key+'_USER'],password=process.env['P12_'+key+'_PASSWORD'];if(!username||!password)throw Error('Missing RAM credentials for '+kind);
  await page.goto(report.url);await page.getByLabel('Tên đăng nhập',{exact:true}).fill(username);await page.getByLabel('Mật khẩu',{exact:true}).fill(password);await page.getByRole('button',{name:'Đăng nhập',exact:true}).click();await page.getByRole('button',{name:'Đăng xuất',exact:true}).waitFor({state:'visible',timeout:20000});return page;
 }
 async function check(name,fn){try{await fn();report.checks.push({name,status:'PASS'});save();console.log('PASS '+name);}catch(e){report.failures.push({name,message:e.message});save();console.log('FAIL '+name+': '+e.message);throw e;}}
 async function shot(kind,name){const page=pages[kind],file=name+'.png';await page.screenshot({path:path.join(out,file),fullPage:!(await page.getByRole('dialog').count())});report.screenshots.push({kind,name,file});save();return path.join(out,file);}
 async function canvasHasContent(kind){const page=pages[kind];await page.locator('canvas').first().waitFor({state:'visible',timeout:20000});await page.waitForFunction(()=>{const c=document.querySelector('canvas');return c&&c.width>0&&c.height>0;});const colored=await page.locator('canvas').first().evaluate(c=>{const d=c.getContext('2d').getImageData(0,0,c.width,c.height).data;let n=0;for(let i=0;i<d.length;i+=4)if(d[i+3]&&Math.min(d[i],d[i+1],d[i+2])<230)n++;return n;});assert(colored>100,'PDF content, not just a canvas element');}
 return {browser,pages,contexts,report,save,account,check,shot,canvasHasContent,assert,finish:async()=>{save();await browser.close();console.log(JSON.stringify({checks:report.checks.length,failures:report.failures.length,errors:report.errors.length,manifest:path.join(out,'manifest.json')}));}};
}
async function readSmoke(session){
 const base=session.report.url,cv=await session.account('cv'),sv=await session.account('sv'),other=await session.account('other'),admin=await session.account('admin');
 await cv.goto(base+'/mghp/cong-bo?hoc-ky=1&dot-xet=20051&phien-ban=9');await cv.getByText('Đã công bố 1 nhóm hưởng',{exact:true}).waitFor({timeout:15000});await cv.getByText('Kết quả đã sẵn sàng trên Portal',{exact:true}).waitFor({timeout:15000});session.assert.equal(await cv.getByRole('button',{name:'Công bố quyết định',exact:true}).count(),0);
 await sv.goto(base+'/mghp/ket-qua-cua-toi');await sv.getByRole('button',{name:'Chi tiết & lịch sử',exact:true}).waitFor({timeout:15000});session.assert((await sv.locator('main').innerText()).includes('31/10/2026'));
 await other.goto(base+'/mghp/ket-qua-cua-toi');await other.getByRole('heading',{name:'Chưa có kết quả đã công bố',exact:true}).waitFor({timeout:15000});
 await admin.goto(base+'/mghp/cong-bo');await admin.getByRole('alert').filter({hasText:'Bạn không có quyền truy cập trang này.'}).waitFor({timeout:15000});
}
module.exports={start,readSmoke};

// Prototype-only browser verification. Failure retains the context for focused investigation.
const fs=require('node:fs'),path=require('node:path'),assert=require('node:assert/strict'),{pathToFileURL}=require('node:url');
exports.start=async()=>{
 const {chromium}=require(process.env.PLAYWRIGHT_MODULE||'playwright'),dir=__dirname,out=path.join(dir,'screenshots');fs.mkdirSync(out,{recursive:true});
 const browser=await chromium.launch({channel:'chrome',headless:true}),context=await browser.newContext({locale:'vi-VN',timezoneId:'Asia/Ho_Chi_Minh',viewport:{width:1440,height:1050}}),page=await context.newPage();page.setDefaultTimeout(12000);
 const report={mode:'PROTOTYPE_SIMULATION_ONLY',origin:'http://127.0.0.1:5184',browser:await browser.version(),backend:'NOT IMPLEMENTED / NOT TESTED — awaiting prototype approval',sql:'NOT USED',ca:'NOT CALLED',cloud:'NOT CALLED',steps:[],cases:[],pageErrors:[],externalRequests:[],failures:[]};let run=0;
 const save=()=>fs.writeFileSync(path.join(dir,'verification.json'),JSON.stringify(report,null,2));
 page.on('pageerror',error=>{report.pageErrors.push(error.message);save();});page.on('request',r=>{if(!r.url().startsWith(report.origin)&&!r.url().startsWith('blob:')&&!r.url().startsWith('data:')){report.externalRequests.push(r.url().split('?')[0]);save();}});
 const helpers={assert,report,save,
  async shot(id,title,action){const file=id+'.png';await page.screenshot({path:path.join(out,file),fullPage:!(await page.getByRole('dialog').count())});report.steps=report.steps.filter(x=>x.id!==id);report.steps.push({id,title,action,file:'screenshots/'+file});save();console.log('IMAGE '+id);},
  pass(id){report.cases=report.cases.filter(x=>x.id!==id);report.cases.push({id,status:'PASS'});save();},
  state:()=>page.evaluate(()=>window.__p12Prototype.getState()),
  role:async value=>{await page.getByRole('combobox',{name:'Góc nhìn demo',exact:true}).selectOption(value);},
  scenario:async value=>{await page.getByRole('combobox',{name:'Tình huống demo',exact:true}).selectOption(value);},
  async close(){await page.getByRole('button',{name:'Đóng hộp thoại',exact:true}).click();},
  async reset(){await page.getByRole('button',{name:'Đặt lại demo',exact:true}).click();},
  async open(){await page.getByRole('button',{name:'Xem chi tiết DEMO-126/QĐ-CTSV',exact:true}).click();},
  async overflow(){assert.equal(await page.evaluate(()=>document.documentElement.scrollWidth>innerWidth),false);}
 };
 await page.goto(report.origin);await page.getByRole('heading',{name:'Công bố & kết quả MGHP',exact:true}).waitFor();
 return {page,context,browser,report,helpers,
  async run(name){try{const m=await import(pathToFileURL(path.join(dir,'walkthrough-steps.mjs')).href+'?revision='+(++run));assert.equal(typeof m[name],'function');await m[name](page,helpers);save();console.log('PHASE PASS '+name);}catch(error){report.failures.push({phase:name,error:error.message});await page.screenshot({path:path.join(out,'failure-'+name+'-'+run+'.png'),fullPage:true});save();console.log('PHASE FAILED '+name+': '+error.message);}},
  async close(){save();await context.close();await browser.close();}
 };
};

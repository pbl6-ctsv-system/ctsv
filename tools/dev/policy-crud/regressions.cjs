const assert=require('node:assert/strict');
/** Run against the marked fixture created by browser.cjs. Does not seed/delete unrelated data. */
async function archiveAndConsumers(h){
 await h.check('PC14_ARCHIVE_SNAPSHOT_REGRESSION',async()=>{
  const a=await h.api('GET','/api/ctsv/mghp/dot-xet/'+h.report.fixture.round.id+'/luu-tru');assert.equal(a.status,200);
  assert.equal(a.body.policyVersions[0].policyCode,h.report.fixture.prefix);assert.equal(Number(a.body.policyVersions[0].rate),0.6);
  h.report.archiveReadback={status:a.status,policyCode:a.body.policyVersions[0].policyCode,version:a.body.policyVersions[0].version,rate:a.body.policyVersions[0].rate};
 });
 await h.check('PC15_RELATED_READ_PROJECTIONS',async()=>{
  const scope='semesterId='+h.report.fixture.round.semesterId+'&roundId='+h.report.fixture.round.id,code=encodeURIComponent(h.report.fixture.prefix+'-EDITED');
  for(const url of ['/api/ctsv/mghp/ket-qua-cong-bo?'+scope+'&policyCode='+code,'/api/ctsv/mghp/bao-cao/tong-quan?view=operations&'+scope,'/api/ctsv/mghp/bao-cao/ho-so?view=operations&'+scope+'&policyCode='+code,'/api/ctsv/mghp/quyen-huong/can-ra-soat?semesterId='+h.report.fixture.round.semesterId+'&policyCode='+code]){
   const r=await h.api('GET',url);assert.equal(r.status,200,url);
  }
 });
}
async function roundSelection(h){
 await h.check('PC17_ACTIVE_SELECTION_WATERMARK',async()=>{
  await h.rootView();await h.page.getByRole('button',{name:'Thêm phiên bản',exact:true}).click();
  await h.page.getByRole('combobox',{name:'Nội dung ban đầu',exact:true}).selectOption('1');
  await h.page.waitForFunction(()=>document.querySelector('input[type=number]')?.value==='55');
  await h.page.getByRole('textbox',{name:'Tên/nội dung phiên bản',exact:true}).fill('SYNTHETIC · Phiên bản để thực hành');
  h.report.fixture.v3=await h.capture('POST','/phien-ban',201,()=>h.page.getByRole('button',{name:'Lưu phiên bản',exact:true}).click());
  assert.equal(h.report.fixture.v3.version,3);assert.equal(h.report.fixture.v3.selectable,true);
  await h.page.goto(h.report.origin+'/mghp/dot-xet');await h.page.getByRole('button',{name:'Tạo đợt xét',exact:true}).click();
  await h.page.getByText('Đang tải phiên bản chính sách…',{exact:true}).waitFor({state:'hidden'});
  const table=h.page.getByRole('table',{name:'Chính sách áp dụng trong đợt',exact:true}),code=h.report.fixture.prefix+'-EDITED';
  assert.equal(await table.getByRole('checkbox',{name:'Áp dụng M2',exact:true}).isEnabled(),true);
  await table.getByRole('checkbox',{name:'Áp dụng '+code,exact:true}).check();
  const versions=table.getByRole('combobox',{name:'Phiên bản '+code,exact:true});assert.equal(await versions.inputValue(),h.report.fixture.v3.policyVersionId);
  const options=await versions.locator('option').evaluateAll(all=>all.filter(o=>o.value).map(o=>o.value));assert.deepEqual(options,[h.report.fixture.v3.policyVersionId]);
  // No save: the selection test must not create an unfinished receiving round.
 });
}
module.exports={archiveAndConsumers,roundSelection};

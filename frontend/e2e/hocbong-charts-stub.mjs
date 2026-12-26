import {chromium,expect} from '@playwright/test';
import AxeBuilder from '@axe-core/playwright';
import assert from 'node:assert/strict';
const origin=process.env.CTSV_FRONTEND_ORIGIN??'http://127.0.0.1:5277';
assert(['localhost','127.0.0.1'].includes(new URL(origin).hostname));
const html='<!doctype html><html lang="vi"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>SYN Kiểm biểu đồ KKHT</title><body data-content-skin="editorial" style="margin:0"><main id="ctsv-main"><div id="root"></div></main><script type="module" src="/e2e/hocbong-charts-harness.tsx"></script></body></html>';
const browser=await chromium.launch({channel:'chrome',headless:true});let count=0;
async function run(name,fn,options={}){
 const context=await browser.newContext({viewport:{width:1280,height:900},...options}),p=await context.newPage(),errors=[];
 p.on('pageerror',e=>errors.push(e.message));p.setDefaultTimeout(10000);
 await p.route(u=>u.pathname.startsWith('/api/'),r=>{errors.push('Unexpected API call');return r.abort();});
 await p.route('**/e2e/hb-charts-fixture',r=>r.fulfill({contentType:'text/html',body:html}));
 try{await p.goto(origin+'/e2e/hb-charts-fixture');await expect(p.getByRole('figure')).toHaveCount(2);await fn(p);assert.deepEqual(errors,[]);count++;console.log('PASS '+name);}finally{await context.close();}
}
try{
 await run('legend toggles each series independently; tooltip includes both exact values',async p=>{
  const chart=p.getByRole('figure',{name:'Quỹ và tiền cấp',exact:true});await chart.locator('rect').first().focus();
  await expect(chart.getByRole('tooltip')).toContainText('100 VND');await expect(chart.getByRole('tooltip')).toContainText('80 VND');
  const legend=chart.getByRole('button',{name:'Quỹ phát sinh',exact:true});await legend.click();await expect(legend).toHaveAttribute('aria-pressed','false');await expect(chart.locator('rect')).toHaveCount(2);
  await chart.locator('rect').first().focus();await expect(chart.getByRole('tooltip')).toContainText('100 VND');await expect(chart.getByRole('tooltip')).toContainText('(ẩn)');
  await legend.click();await expect(chart.locator('rect')).toHaveCount(4);assert(await chart.locator('svg line').count()>=4);
  await expect(chart.getByRole('table')).toContainText('140');assert.equal(await chart.getByRole('table').evaluate(e=>getComputedStyle(e.parentElement).clipPath),'inset(50%)');
 });
 await run('static ranking has no playback controls and shows exact source values',async p=>{
  const chart=p.getByRole('figure',{name:'So sánh các nhóm CTĐT',exact:true});assert.equal(await chart.getByRole('slider').count(),0);assert.equal(await chart.getByRole('button',{name:/Phát|Tạm dừng|Tốc độ/}).count(),0);await expect(chart.locator('[data-hb-ranking-list]')).not.toContainText('≈');await expect(chart.locator('[data-hb-ranking-id="1"]')).toContainText('120');await expect(chart.getByRole('table').locator('tbody tr')).toHaveCount(12);
 });
 await run('ranking pagination keeps all groups available without interpolation',async p=>{
  const chart=p.getByRole('figure',{name:'So sánh các nhóm CTĐT',exact:true});await expect(chart.locator('[data-hb-ranking-id]')).toHaveCount(8);await chart.getByRole('button',{name:'Sau',exact:true}).click();await expect(chart.locator('[data-hb-ranking-id]')).toHaveCount(4);await expect(chart.locator('[data-hb-ranking-id="9"]')).toContainText('80');await chart.getByRole('button',{name:'Trước',exact:true}).click();await expect(chart.locator('[data-hb-ranking-id="1"]')).toContainText('120');
 });
 await run('reduced motion keeps the same static ranking and exact values',async p=>{const chart=p.getByRole('figure',{name:'So sánh các nhóm CTĐT',exact:true});await expect(chart.locator('[data-hb-ranking-id="1"]')).toContainText('120');await expect(chart.getByRole('table').locator('tbody tr').first()).toContainText('Nhóm CTĐT 1');},{reducedMotion:'reduce'});
 for(const width of [390,768,1440])await run('responsive SVG and static ranking remain contained at '+width,async p=>{
  assert(await p.evaluate(()=>document.documentElement.scrollWidth<=innerWidth+1));
  for(const figure of await p.getByRole('figure').all()){const b=await figure.boundingBox();assert(b.x>=0&&b.x+b.width<=width+1);}
  assert(await p.getByRole('figure').first().locator('svg[viewBox]').count()>0);
 },{viewport:{width,height:900}});
 await run('chart controls and tables pass WCAG AA checks',async p=>{
  const result=await new AxeBuilder({page:p}).withTags(['wcag2a','wcag2aa','wcag21aa']).analyze();assert.deepEqual(result.violations.map(v=>({id:v.id,targets:v.nodes.map(n=>n.target)})),[]);
 });
 console.log(count+' chart interactions PASS; synthetic data, no DB/provider/screenshots.');
}finally{await browser.close();}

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
 await p.route(u=>u.pathname==='/e2e/hb-charts-fixture',r=>r.fulfill({contentType:'text/html',body:html}));
 try{await p.goto(origin+'/e2e/hb-charts-fixture');await expect(p.getByRole('figure')).toHaveCount(2);await fn(p);assert.deepEqual(errors,[]);count++;console.log('PASS '+name);}finally{await context.close();}
}
try{
 await run('legend toggles each series independently; tooltip includes both exact values',async p=>{
  const chart=p.getByRole('figure',{name:'Quỹ và tiền cấp',exact:true});await chart.locator('rect').first().focus();
  await expect(p.getByRole('tooltip')).toContainText('100 VND');await expect(p.getByRole('tooltip')).toContainText('80 VND');
  const legend=chart.getByRole('button',{name:'Quỹ phát sinh',exact:true});await legend.click();await expect(legend).toHaveAttribute('aria-pressed','false');await expect(chart.locator('rect')).toHaveCount(2);
  await chart.locator('rect').first().focus();await expect(p.getByRole('tooltip')).toContainText('100 VND');await expect(p.getByRole('tooltip')).toContainText('(ẩn)');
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

 await run('short ranking labels stay clipped inside bars and year stays small below rows',async p=>{
  await p.goto(origin+'/e2e/hb-charts-fixture?narrow=1');const chart=p.getByRole('figure',{name:'So sánh các nhóm CTĐT',exact:true});await expect(chart.locator('[data-hb-ranking-id]')).toHaveCount(5);
  const last=chart.locator('[data-hb-ranking-id]').last();const label=last.locator('span[title]').first();const bounds=await label.evaluate(e=>{const b=e.parentElement.getBoundingClientRect(),l=e.getBoundingClientRect(),s=getComputedStyle(e);return{bar:b.toJSON(),label:l.toJSON(),overflow:s.overflow,textOverflow:s.textOverflow};});assert(bounds.label.x>=bounds.bar.x-.1&&bounds.label.right<=bounds.bar.right+.1);assert.equal(bounds.overflow,'hidden');assert.equal(bounds.textOverflow,'ellipsis');
  const year=chart.getByText('2025–2026',{exact:true});assert(await year.evaluate(e=>parseFloat(getComputedStyle(e).fontSize)<=13));assert((await year.boundingBox()).y>=(await last.boundingBox()).y+(await last.boundingBox()).height);
 },{viewport:{width:540,height:900}});
 for(const atBottom of [false,true])await run('tooltip sits outside all bars and fits viewport '+atBottom,async p=>{
  const chart=p.getByRole('figure',{name:'Quỹ và tiền cấp',exact:true});if(atBottom){await p.evaluate(()=>{const spacer=document.createElement('div');spacer.style.height='600px';document.querySelector('figure').before(spacer);});await chart.scrollIntoViewIfNeeded();}
  await chart.locator('rect').first().focus();const tip=p.getByRole('tooltip');await expect(tip).toBeVisible();const t=await tip.boundingBox(),plot=await chart.locator('svg[role=group]').boundingBox();assert(t.y+t.height<=plot.y-5||t.y>=plot.y+plot.height+5);assert(t.x>=0&&t.x+t.width<=1281&&t.y>=0&&t.y+t.height<=901);
  await chart.locator('rect').first().evaluate(e=>e.blur());await chart.locator('rect').first().hover();await tip.hover();await p.waitForTimeout(200);await expect(tip).toBeVisible();
  await p.keyboard.press('Escape');await expect(tip).toHaveCount(0);
 });
 console.log(count+' chart interactions PASS; synthetic data, no DB/provider/screenshots.');
}finally{await browser.close();}

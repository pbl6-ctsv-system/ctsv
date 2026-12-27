import {chromium,expect} from '@playwright/test';
import AxeBuilder from '@axe-core/playwright';
import assert from 'node:assert/strict';
import {chooseAcademicYear} from './hocbong-filter-actions.mjs';
const origin=process.env.CTSV_FRONTEND_ORIGIN??'http://127.0.0.1:5277';
assert(['localhost','127.0.0.1'].includes(new URL(origin).hostname));
const html='<!doctype html><html lang="vi"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1"><title>SYN Bộ lọc Học bổng</title><body style="margin:0"><div id="root"></div><script type="module" src="/e2e/hocbong-list-filters-harness.tsx"></script></body></html>';
const browser=await chromium.launch({channel:'chrome',headless:true});let count=0;
async function run(name,view,fn,width=1440){
 const context=await browser.newContext({viewport:{width,height:900}}),p=await context.newPage(),errors=[];
 p.on('pageerror',e=>errors.push(e.message));p.setDefaultTimeout(10000);
 await p.route('**/e2e/list-filters-fixture**',r=>r.fulfill({contentType:'text/html',body:html}));
 try{await p.goto(origin+'/e2e/list-filters-fixture?view='+view);if(view!=='nav')await expect(p.getByRole('table')).toBeVisible();await fn(p);assert.deepEqual(errors,[]);count++;console.log('PASS '+name);}finally{await context.close();}
}
const lastQuery=p=>p.evaluate(()=>new URL(window.__hbListFilters.calls.at(-1),location.origin).search);
try{
 await run('nested KKHT and sponsored menus have vertical guides and still collapse','nav',async p=>{
  for(const id of ['kkht','taitro']){
   const section=p.locator('[data-navigation-section="'+id+'"]'),trigger=section.getByRole('button'),links=section.locator('[id^="nav-section-"]');
   await expect(links).toBeVisible();assert.equal(await links.evaluate(e=>getComputedStyle(e).borderLeftStyle),'solid');assert(await links.evaluate(e=>parseFloat(getComputedStyle(e).borderLeftWidth))>=1);
   await trigger.click();await expect(links).toBeHidden();await trigger.click();await expect(links).toBeVisible();
  }
 });
 for(const view of ['minutes','awards','tt-minutes','tt-awards'])await run(view+' year and real signing state reach API; clear returns all rows',view,async p=>{
  if(view.startsWith('tt-'))assert.deepEqual(await p.getByLabel('Trạng thái ký',{exact:true}).locator('option').evaluateAll(es=>es.map(e=>e.value)),['','unprepared','waiting','completed','unknown','stopped']);
  const heights=await p.locator('[data-hb-filter-toolbar]').first().locator('select, input:not([type=checkbox]), button[data-hb-button], button[aria-haspopup]').evaluateAll(es=>es.filter(e=>e.getClientRects().length).map(e=>e.getBoundingClientRect().height));assert(Math.max(...heights)-Math.min(...heights)<=1.5,'filter control heights match');
  await chooseAcademicYear(p,'2026-2027');await p.getByLabel('Trạng thái ký',{exact:true}).selectOption('completed');
  await expect(p.getByRole('table').locator('tbody tr')).toHaveCount(1);
  const params=new URLSearchParams(await lastQuery(p));assert.equal(params.get('academicYear'),'2026-2027');assert.equal(params.get('state'),'completed');assert.equal(params.get('page'),'0');
  await p.getByRole('button',{name:'Xóa bộ lọc',exact:true}).click();await expect(p.getByRole('table').locator('tbody tr')).toHaveCount(2);await expect(p.getByRole('button',{name:'Xóa bộ lọc',exact:true})).toBeDisabled();
 });
 for(const view of ['published','report'])await run(view+' uses year and plain debounced search without autocomplete or fake status',view,async p=>{
  assert.equal(await p.getByRole('combobox').count(),0);await chooseAcademicYear(p,'2026-2027');
  const input=p.getByRole('searchbox');await input.fill('NITORI');await expect(p.getByRole('table').locator('tbody tr')).toHaveCount(1);
  await expect.poll(async()=>new URLSearchParams(await lastQuery(p)).get('q')).toBe('NITORI');
  assert.equal(new URLSearchParams(await lastQuery(p)).get('academicYear'),'2026-2027');assert.equal(await p.getByRole('listbox').count(),0);
  if(view==='report')await expect(p.getByLabel('Tổng hợp theo bộ lọc')).toContainText('1.000.000');
  await p.getByRole('button',{name:'Xóa bộ lọc',exact:true}).click();await expect(input).toHaveValue('');await expect(p.getByRole('table').locator('tbody tr')).toHaveCount(2);
 });
 await run('ledger filters real grant/adjustment types, includes count and clears every predicate','ledger',async p=>{
  await p.getByLabel('Loại ghi sổ',{exact:true}).selectOption('adjustment');await expect(p.getByRole('table').locator('tbody tr')).toHaveCount(1);
  await expect(p.getByRole('table')).toContainText('Điều chỉnh');assert.equal(new URLSearchParams(await lastQuery(p)).get('entryType'),'adjustment');
  await chooseAcademicYear(p,'2025-2026');await p.getByRole('searchbox').fill('Vượt khó');
  await expect.poll(async()=>new URLSearchParams(await lastQuery(p)).get('q')).toBe('Vượt khó');
  await expect(p.getByRole('status').filter({hasText:'1 khoản ghi sổ'})).toBeVisible();
  assert.equal(await p.getByRole('listbox').count(),0);await p.getByRole('button',{name:'Xóa bộ lọc',exact:true}).click();await expect(p.getByRole('table').locator('tbody tr')).toHaveCount(2);
 });
 for(const view of ['published','report'])await run(view+' late response cannot restore cleared results; session end removes data',view,async p=>{
  await p.getByRole('searchbox').fill('LATE');await expect.poll(()=>p.evaluate(()=>!!window.__hbListFilters.release)).toBe(true);
  await p.getByRole('button',{name:'Xóa bộ lọc',exact:true}).click();await expect(p.getByRole('table').locator('tbody tr')).toHaveCount(2);
  await p.evaluate(()=>window.__hbListFilters.release());await expect(p.getByRole('table').locator('tbody tr')).toHaveCount(2);
  await p.evaluate(()=>window.__hbListFilters.end());await expect(p.getByRole('table')).toHaveCount(0);
 });
 for(const view of ['minutes','report','ledger'])await run(view+' filters fit narrow screens and have accessible controls',view,async p=>{
  assert(await p.evaluate(()=>document.documentElement.scrollWidth<=innerWidth));
  const reset=p.getByRole('button',{name:'Xóa bộ lọc',exact:true}),box=await reset.boundingBox();assert(box.height>=43);
  const results=await new AxeBuilder({page:p}).withTags(['wcag2a','wcag2aa']).analyze();assert.deepEqual(results.violations,[]);
 },390);
 console.log(count+' list filter scenarios PASS; synthetic API only.');
}finally{await browser.close();}

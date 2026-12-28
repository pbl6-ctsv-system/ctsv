import test from 'node:test';
import assert from 'node:assert/strict';
import fs from 'node:fs';
import path from 'node:path';
import {fileURLToPath} from 'node:url';
import {createRequire} from 'node:module';
import ts from 'typescript';
import React from 'react';
import {renderToStaticMarkup} from 'react-dom/server';
const require=createRequire(import.meta.url),feature=path.resolve(path.dirname(fileURLToPath(import.meta.url)),'../src/features/shcn');
// Compile the actual feature modules in memory. CSS is irrelevant for SSR; behavior still uses the real components/API adapter.
const cache=new Map();
function load(relative){
 const filename=path.resolve(feature,relative);if(cache.has(filename))return cache.get(filename).exports;
 const module={exports:{}};cache.set(filename,module);
 const source=fs.readFileSync(filename,'utf8');
 const compiled=ts.transpileModule(source,{fileName:filename.replace(/\.mjs$/,'.ts'),compilerOptions:{target:ts.ScriptTarget.ES2022,module:ts.ModuleKind.CommonJS,jsx:ts.JsxEmit.ReactJSX}}).outputText;
 const localRequire=specifier=>{
  if(specifier.endsWith('.css'))return {default:{}};
  if(specifier.endsWith('.png'))return {default:'/dut-logo.png'};
  if(!specifier.startsWith('.'))return require(specifier);
  const base=path.resolve(path.dirname(filename),specifier);const resolved=[base,base+'.tsx',base+'.ts',base+'.mjs',path.join(base,'index.ts')].find(f=>fs.existsSync(f)&&fs.statSync(f).isFile());
  assert(resolved,`unresolved ${specifier}`);return load(path.relative(feature,resolved));
 };
 new Function('require','module','exports',compiled)(localRequire,module,module.exports);return module.exports;
}
const render=(component,props)=>renderToStaticMarkup(React.createElement(component,props));

test('faculty editor renders 25 local classes without programme labels or preloading lecturer candidates',()=>{
 const {IndustryAssignments}=load('components/assignments/IndustryAssignments.tsx');let requests=0;
 const activeClasses=Array.from({length:65},(_,i)=>({id:String(i+1),maLop:`L${String(i+1).padStart(3,'0')}`,tenLop:`Lớp ${i+1}`,coTheChon:true}));
 const html=render(IndustryAssignments,{api:{lecturers:async()=>{requests++;throw new Error('must be lazy');}},faculty:'A',rows:[],activeClasses,writable:true,disabled:false,onChange:()=>{},onFailure:()=>{}});
 const body=html.match(/<tbody>([\s\S]*?)<\/tbody>/)[1];
 assert.equal((body.match(/<tr\b/g)||[]).length,25);assert.match(html,/Trang 1 \/ 3/);assert.match(html,/L001/);assert.doesNotMatch(body,/L026/);
 assert.doesNotMatch(html,/Ngành|ngành|CTĐT|chương trình/);assert.equal(requests,0);
 const rows=activeClasses.map(c=>({maLop:c.maLop,maGiaoVien:'GV1',lopHienTai:c,giangVienHienTai:{hoTen:'Giảng viên',maGiaoVien:'GV1',coTheChon:true}}));
 const locked=render(IndustryAssignments,{api:{},faculty:'A',rows,activeClasses,writable:false,disabled:false,onChange:()=>{},onFailure:()=>{}});
 assert.equal((locked.match(/<tbody>([\s\S]*?)<\/tbody>/)[1].match(/<tr\b/g)||[]).length,25);assert.match(locked,/Trang 1 \/ 3/);
});

test('shared AppShell account dock displays only the full name including its tooltip',()=>{
 const {AppShell}=load('../../app/layouts/AppShell.tsx');
 const html=render(AppShell,{username:'11333',displayName:'Phạm Công Thắng',busy:false,onLogout:async()=>{},onChangePassword:()=>{},groups:[],currentPath:'/',onNavigate:()=>{},children:'Nội dung'});
 assert.match(html,/title="Phạm Công Thắng"/);assert.match(html,/Phạm Công Thắng/);assert.doesNotMatch(html,/11333/);
});
test('DUT button loading blocks repeated actions and exposes busy state',()=>{
 const {Button}=load('ui/Button.tsx');const html=render(Button,{variant:'primary',loading:true,children:'Lưu nháp'});
 assert.match(html,/disabled/);assert.match(html,/aria-busy="true"/);assert.match(html,/ds-button--primary/);assert.match(html,/aria-hidden="true"/);assert.match(html,/Lưu nháp/);
});
test('DUT input connects its label, validation error and hint',()=>{
 const {Input}=load('ui/Forms.tsx');const html=render(Input,{id:'year',label:'Năm học',hint:'Chọn từ hệ thống',error:'Bắt buộc chọn'});
 assert.match(html,/for="year"/);assert.match(html,/aria-invalid="true"/);assert.match(html,/aria-describedby="year-hint year-error"/);assert.match(html,/role="alert"/);
});
test('DUT tabs and table preserve accessible relationships and numeric alignment',()=>{
 const {Tabs}=load('ui/Tabs.tsx'),{Table}=load('ui/Table.tsx');
 const tabs=render(Tabs,{label:'Quy trình',value:'b',items:[{id:'a',label:'Một',content:'Nội dung một'},{id:'b',label:'Hai',content:'Nội dung hai'}]});
 assert.match(tabs,/role="tablist"/);assert.match(tabs,/aria-selected="true"/);assert.match(tabs,/role="tabpanel"/);assert.match(tabs,/hidden/);
 const table=render(Table,{caption:'Danh sách phân công',rows:[{id:'1',n:3}],rowKey:r=>r.id,columns:[{key:'n',label:'Số lớp',numeric:true,render:r=>r.n}]});
 assert.match(table,/<caption/);assert.match(table,/Danh sách phân công/);assert.match(table,/scope="col"/);assert.match(table,/ds-numeric/);
});
test('year control offers only configured years and never a free-text input',()=>{
 const {YearCombobox}=load('components/assignments/YearCombobox.tsx');const html=render(YearCombobox,{label:'Năm học',value:'',known:['2026-2027'],onChange:()=>{}});
 assert.match(html,/<select/);assert.doesNotMatch(html,/<input/);assert.match(html,/2026-2027/);assert.doesNotMatch(html,/2027-2028/);
});
test('API adapter uses year lookup, optional cross-year history and token-only submit; no signing API exists',async()=>{
 const calls=[];const {assignmentsApi}=load('api/assignments.ts');const api=assignmentsApi({request:async(url,options={})=>{calls.push({url,options});return {json:async()=>({items:[]})};}});
 await api.years();await api.versions('K A',undefined);await api.classes('K A','',0);await api.submitSpecialist('9','AAAAAAAAAAA=');await api.remove('9','AAAAAAAAAAA=');
 assert.equal(calls[0].url,'/api/shcn/khoa/nam-hoc');assert.match(calls[1].url,/maKhoa=K\+A/);assert.doesNotMatch(calls[1].url,/namHoc=/);
 assert.match(calls[2].url,/\/lop\?/);assert.doesNotMatch(calls[2].url,/chuongTrinhId=/);
 assert.deepEqual(JSON.parse(calls[3].options.body),{expectedVersion:'AAAAAAAAAAA='});assert.deepEqual(JSON.parse(calls[4].options.body),{expectedVersion:'AAAAAAAAAAA='});
 for(const retired of ['exportPdf','signingDossier','updatePdfContent','signPdf','reconcileSigning','reopenDraft'])assert.equal(api[retired],undefined);
});
test('API body limit rejects oversized UTF-8 content before contacting transport',async()=>{
 let calls=0;const {assignmentsApi}=load('api/assignments.ts');const api=assignmentsApi({request:async()=>{calls++;assert.fail('transport should not be called');}});
 await assert.rejects(()=>api.create({maKhoa:'K',namHoc:'Y',maDanhSachTruoc:null,lyDoDieuChinh:'ệ'.repeat(400000)}),/1 MiB/);assert.equal(calls,0);
});
test('every DUT CSS selector is scoped; keyframe identifier does not collide with the prototype',()=>{
 const css=fs.readFileSync(path.join(feature,'ui/shcn-dut.css'),'utf8').replace(/\/\*[\s\S]*?\*\//g,'');
 function check(text){let position=0;while(position<text.length){const open=text.indexOf('{',position);if(open<0)break;const head=text.slice(position,open).trim();let depth=1,end=open+1;while(depth){if(text[end]==='{')depth++;if(text[end]==='}')depth--;end++;}const body=text.slice(open+1,end-1);
  if(head.startsWith('@keyframes'))assert.match(head,/@keyframes shcn-dut-spin$/);else if(head.startsWith('@'))check(body);else for(const selector of head.split(/,(?![^()]*\))/))assert.match(selector.trim(),/^\.shcn-dut(?:[\s.:#[]|$)/,head);
  position=end;
 }}check(css);assert.doesNotMatch(css,/:root\s*\{/);
});

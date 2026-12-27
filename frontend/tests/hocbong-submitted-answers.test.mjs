import test from 'node:test';
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import {createRequire} from 'node:module';
import vm from 'node:vm';
import React from 'react';
import {renderToStaticMarkup} from 'react-dom/server';
import ts from 'typescript';

const file=new URL('../src/features/hocbong/sponsorship/components/SubmittedAnswers.tsx',import.meta.url),load=createRequire(file),module={exports:{}};
const code=ts.transpileModule(readFileSync(file,'utf8'),{compilerOptions:{module:ts.ModuleKind.CommonJS,jsx:ts.JsxEmit.ReactJSX}}).outputText;
vm.runInNewContext(code,{module,exports:module.exports,require:id=>id==='./EvidencePdfPreview'?{EvidencePdfPreview:()=>{throw Error('Unexpected open preview')}}:id.endsWith('.css')?{default:{}}:id.endsWith('/HocBongButton')?{HocBongButton:({children,icon,variant,iconOnly,hint,...props})=>React.createElement('button',props,children)}:id.endsWith('/Icon')?{Icon:()=>React.createElement('svg',{'aria-hidden':true})}:load(id)});
const field=(code,type,label=code,options=[])=>({code,type,label,options,required:false,help:'',rules:{}});
const render=props=>renderToStaticMarkup(React.createElement(module.exports.SubmittedAnswers,{fields:[],values:{},files:[],onDownload(){},...props}));

test('submitted values read as a document with choice labels, zero, false and date preserved',()=>{
 const html=render({fields:[field('a','SELECT','Ngành',[{value:'it',label:'Công nghệ thông tin'}]),field('b','MULTISELECT','Thành tích',[{value:'p',label:'Giải thưởng'},{value:'s',label:'Phục vụ cộng đồng'}]),field('c','NUMBER'),field('d','CHECKBOX'),field('e','DATE')],values:{a:'it',b:['p','s'],c:'0',d:false,e:'2026-12-26'}});
 for(const value of ['Công nghệ thông tin','Giải thưởng, Phục vụ cộng đồng','>0<','>Không<','26/12/2026'])assert.ok(html.includes(value));
 assert.doesNotMatch(html,/<(?:input|textarea|select)\b/);
});
test('evidence is grouped under its submitted field with filenames and accessible download actions',()=>{
 const proof=id=>({id,fileName:id+'.pdf',size:'1024',contentType:'application/pdf',sha256:'a'.repeat(64),state:'available'});
 const html=render({fields:[field('proof','FILE','Minh chứng hoàn cảnh')],files:[{fieldCode:'proof',file:proof('one')},{fieldCode:'retained-old-field',file:proof('old')}],downloadLabel:'Tải PDF đã nộp',disabled:true});
 assert.ok(html.indexOf('Minh chứng hoàn cảnh')<html.indexOf('one.pdf'));assert.match(html,/Minh chứng đính kèm khác/);assert.match(html,/old.pdf/);assert.equal((html.match(/aria-label="Tải PDF đã nộp"/g)??[]).length,2);assert.equal((html.match(/aria-label="Xem PDF /g)??[]).length,2);assert.equal((html.match(/disabled=""/g)??[]).length,4);assert.doesNotMatch(html,/type="file"/);
});
test('matches files in one pass, retaining the order of fields, files and unmatched evidence',()=>{
 let reads=0;
 const files=['b','a','orphan','b','older'].map((code,i)=>({get fieldCode(){reads++;return code;},file:{id:String(i),fileName:i+'.pdf',size:'1024'}}));
 const html=render({fields:[field('a','FILE'),field('b','FILE')],files});
 assert.deepEqual([...html.matchAll(/<strong>([0-9]+)\.pdf<\/strong>/g)].map(m=>m[1]),['1','0','3','2','4']);
 assert.equal(reads,files.length);
});
test('empty submitted values are explicit and untrusted content stays escaped text',()=>{
 const html=render({fields:[field('missing','TEXT'),field('name','TEXT')],values:{name:'<img src=x onerror=alert(1)>'}});
 assert.match(html,/Chưa cung cấp/);assert.match(html,/&lt;img/);assert.doesNotMatch(html,/<img/);
});

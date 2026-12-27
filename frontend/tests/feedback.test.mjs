import test from 'node:test';
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import {createRequire} from 'node:module';
import vm from 'node:vm';
import React from 'react';
import {renderToStaticMarkup} from 'react-dom/server';
import ts from 'typescript';

function harness(initial=[]){
 const file=new URL('../src/shared/ui/Feedback.tsx',import.meta.url);
 const code=ts.transpileModule(readFileSync(file,'utf8'),{compilerOptions:{module:ts.ModuleKind.CommonJS,jsx:ts.JsxEmit.ReactJSX}}).outputText;
 const module={exports:{}},load=createRequire(file),effects=[],timers=[],cleared=[];
 let notices=initial;
 const react={...React,useState:()=>[notices,next=>{notices=typeof next==='function'?next(notices):next;}],useEffect:fn=>effects.push(fn),useCallback:fn=>fn,useMemo:fn=>fn()};
 vm.runInNewContext(code,{module,exports:module.exports,document:{body:{}},setTimeout:(fn,delay)=>{timers.push({fn,delay});return timers.length;},clearTimeout:id=>cleared.push(id),require:id=>id==='react'?react:id==='react-dom'?{createPortal:child=>child}:id.endsWith('.css')?{default:new Proxy({},{get:(_,key)=>key})}:load(id)});
 const tree=module.exports.FeedbackProvider({children:null});
 return {exports:module.exports,actions:tree.props.value,html:()=>renderToStaticMarkup(tree),effects,timers,cleared,get notices(){return notices;}};
}
test('All four feedback tones share one stacked viewport, heading, close action and accessible role',()=>{
 const h=harness(['success','info','warning','error'].map(tone=>({id:tone,tone,content:'Nội dung '+tone})));
 const html=h.html();
 for(const tone of ['success','info','warning','error'])assert.match(html,new RegExp('data-tone="'+tone+'"'));
 assert.equal((html.match(/aria-label="Thông báo thao tác"/g)||[]).length,1);
 assert.equal((html.match(/class="close"/g)||[]).length,4);
 assert.equal((html.match(/role="status"/g)||[]).length,2);
 assert.equal((html.match(/role="alert"/g)||[]).length,2);
 assert.match(html,/Chưa thể hoàn tất thao tác/);
});
test('Only success and info expire after exactly 4000ms; error and warning remain',()=>{
 const h=harness(['success','info','warning','error'].map(tone=>({id:tone,tone,content:tone})));
 h.html();const cleanup=h.effects.map(fn=>fn());
 assert.equal(h.timers.length,2);
 assert.deepEqual(h.timers.map(t=>t.delay),[4000,4000]);
 h.timers.forEach(t=>t.fn());
 assert.deepEqual(h.notices.map(n=>n.id),['warning','error']);
 cleanup.forEach(fn=>fn?.());assert.equal(h.cleared.length,2);
});
test('Showing the same notice replaces it; closing one preserves the other notices',()=>{
 const h=harness();h.actions.show('a','Lỗi cũ');h.actions.show('b','Đã lưu',{tone:'success'});h.actions.show('a','Lỗi mới');
 assert.equal(h.notices.length,2);assert.equal(h.notices.find(n=>n.id==='a').content,'Lỗi mới');
 assert.equal(h.notices.find(n=>n.id==='b').tone,'success');
 h.actions.remove('a');assert.deepEqual(Array.from(h.notices,n=>n.id),['b']);
});
test('ActionFeedback is available for both personal and management screens',()=>{
 assert.equal(typeof harness().exports.ActionFeedback,'function');
});

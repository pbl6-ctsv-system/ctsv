import test from 'node:test';
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import {createRequire} from 'node:module';
import vm from 'node:vm';
import React from 'react';
import {renderToStaticMarkup} from 'react-dom/server';
import ts from 'typescript';
import * as sourceModel from '../src/features/mghp/source/model.mjs';

function render(props={}){
 const file=new URL('../src/features/mghp/source/TrainingSourcePanel.tsx',import.meta.url);
 const code=ts.transpileModule(readFileSync(file,'utf8'),{compilerOptions:{module:ts.ModuleKind.CommonJS,jsx:ts.JsxEmit.ReactJSX}}).outputText;
 const module={exports:{}},load=createRequire(file);
 vm.runInNewContext(code,{module,exports:module.exports,require:id=>id==='./model.mjs'?sourceModel:id.endsWith('.css')?{default:{}}:load(id)});
 return renderToStaticMarkup(React.createElement(module.exports.TrainingSourcePanel,{
  source:{program:{id:'71'},issues:['STUDY_STATUS_REQUIRES_VERIFICATION']},
  resolution:{studyingFrom:'2026-12-15',studyingUntil:'2027-01-02',reason:'Căn cứ cũ'},
  showSourceDetails:false,...props,
 }));
}

test('owner assumes enrollment: no study-date inputs or manual verification task remain',()=>{
 const html=render({resolution:null});
 assert.equal((html.match(/type="date"/g)||[]).length,0);
 assert.doesNotMatch(html,/Đang học từ ngày|Đang học đến ngày|Xác minh phần học tập|textarea|Căn cứ xác minh/);
});

test('read-only study verification retains its date pair without showing the removed free-text field',()=>{
 const html=render();
 assert.match(html,/15\/12\/2026/);assert.match(html,/02\/01\/2027/);
 assert.doesNotMatch(html,/input|textarea|Căn cứ cũ|Căn cứ xác minh/);
});

test('viewing source details never exposes editable fields without an edit callback',()=>{
 const html=render({showSourceDetails:true,resolution:null});
 assert.match(html,/Dữ liệu học tập từ Đào tạo/);
 assert.doesNotMatch(html,/input|textarea/);
});

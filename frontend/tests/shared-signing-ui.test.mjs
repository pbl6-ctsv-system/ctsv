import test from 'node:test';
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import {createRequire} from 'node:module';
import vm from 'node:vm';
import React from 'react';
import {renderToStaticMarkup} from 'react-dom/server';
import ts from 'typescript';

const file=new URL('../src/shared/ui/signing/SigningUi.tsx',import.meta.url),load=createRequire(file),module={exports:{}};
const code=ts.transpileModule(readFileSync(file,'utf8'),{compilerOptions:{module:ts.ModuleKind.CommonJS,jsx:ts.JsxEmit.ReactJSX}}).outputText;
vm.runInNewContext(code,{module,exports:module.exports,require:id=>id==='../pdf'?{PdfViewer:p=>React.createElement('div',{'data-file':p.fileId,'data-selectable':p.selectable},p.title)}:id.endsWith('.css')?{default:{}}:load(id)});
const {PdfSigningWorkspace,SigningPanel,SigningProgress,SigningConfirmation}=module.exports;
const render=(Component,props)=>renderToStaticMarkup(React.createElement(Component,props));
for(const count of [2,3])test('progress renders '+count+' caller-defined steps and current role',()=>{
 const html=render(SigningProgress,{steps:Array.from({length:count},(_,i)=>({id:String(i),order:i+1,label:'Vai trò '+i,signer:'signer'+i+'@example.test',description:i===0?'Đã ký':'Chưa ký',state:i===0?'completed':i===1?'current':'waiting'}))});
 assert.equal((html.match(/<li/g)??[]).length,count);assert.equal((html.match(/aria-current="step"/g)??[]).length,1);assert.match(html,/signer1@example.test/);
});
test('workspace renders one PDF and semantic sidebar with caller notices',()=>{
 const html=render(PdfSigningWorkspace,{pdf:{fileId:'42',title:'Bản đã lưu',selectable:false},notice:React.createElement('p',null,'Chỉ đọc'),sidebar:React.createElement(SigningPanel,{title:'Tiến trình ký'},'Đang chờ')});
 assert.match(html,/aria-label="Tài liệu và ký số"/);assert.match(html,/data-file="42"/);assert.match(html,/data-selectable="false"/);assert.match(html,/<aside/);assert.match(html,/Chỉ đọc/);assert.match(html,/<h2>Tiến trình ký/);
});
const confirmation={busy:false,onClose(){},onConfirm(){},children:React.createElement('p',null,'Đúng bản PDF')};
test('confirmation permits modules without an acknowledgment checkbox',()=>{
 const html=render(SigningConfirmation,confirmation);assert.doesNotMatch(html,/checkbox/);assert.doesNotMatch(html,/disabled/);assert.match(html,/Xác nhận ký/);
});
test('required acknowledgment blocks confirm until checked',()=>{
 const props={...confirmation,acknowledgment:{label:'Tôi đồng ý',checked:false,onChange(){}}};
 const html=render(SigningConfirmation,props);assert.match(html,/type="checkbox"/);assert.match(html,/disabled="">Xác nhận ký/);
 assert.doesNotMatch(render(SigningConfirmation,{...props,acknowledgment:{...props.acknowledgment,checked:true}}),/disabled/);
});
test('busy blocks both actions and acknowledgment, and exposes errors',()=>{
 const html=render(SigningConfirmation,{...confirmation,busy:true,error:'Cần đối soát',acknowledgment:{label:'Đồng ý',checked:true,onChange(){}}});
 assert.equal((html.match(/disabled=""/g)??[]).length,3);assert.match(html,/aria-busy="true"/);assert.match(html,/role="alert">Cần đối soát/);
});
test('caller can block confirmation even after acknowledgment',()=>{
 const html=render(SigningConfirmation,{...confirmation,disabled:true,acknowledgment:{label:'Đồng ý',checked:true,onChange(){}}});
 assert.match(html,/disabled="">Xác nhận ký/);assert.doesNotMatch(html,/disabled="">Kiểm tra lại/);
});

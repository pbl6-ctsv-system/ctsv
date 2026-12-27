import test from 'node:test';
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import {createRequire} from 'node:module';
import vm from 'node:vm';
import React from 'react';
import {renderToStaticMarkup} from 'react-dom/server';
import ts from 'typescript';
import * as editor from '../src/features/mghp/configuration/policies/editor-model.mjs';
import * as model from '../src/features/mghp/configuration/policies/model.mjs';

function component(fileName, stubs) {
  const file=new URL('../src/features/mghp/configuration/policies/'+fileName,import.meta.url);
  const code=ts.transpileModule(readFileSync(file,'utf8'),{compilerOptions:{module:ts.ModuleKind.CommonJS,jsx:ts.JsxEmit.ReactJSX}}).outputText;
  const module={exports:{}},load=createRequire(file);
  vm.runInNewContext(code,{module,exports:module.exports,require: id => id.endsWith('/shared/ui/Feedback') ? {ActionFeedback: () => null} : id in stubs?stubs[id]:id.endsWith('.css')?{default:{}}:load(id)});
  return module.exports;
}

function renderEditor(tab, {canManage=true,canEdit=true}={}) {
  let stateIndex=0;
  const react={...React,useState(initial){stateIndex++;return [stateIndex===3?tab:typeof initial==='function'?initial():initial,()=>{}];}};
  const {PolicyVersionEditor}=component('PolicyVersionEditor.tsx',{
    react,'../../api/MghpPermissions':{useMghpCan:()=>canManage},
    '../../../../shared/ui/Alert':{Alert:({children})=>React.createElement('p',null,children)},
    './editor-model.mjs':editor,'./model.mjs':model,
  });
  const content={...editor.newVersionForm({name:'Mẫu'}),rate:'1',criteria:[{code:'C1',name:'Điều kiện một',required:true}],documentGroups:[editor.createPaperGroup('disability',[],{})]};
  return renderToStaticMarkup(React.createElement(PolicyVersionEditor,{root:{code:'M2',name:'Mẫu'},record:{version:1,canEdit,content},initialContent:null,onBack(){},onSave(){}}));
}

test('POL-UI-01 general form keeps inputs without copy/blank selector',()=>{
  const html=renderEditor(0);
  for(const label of ['Tên phiên bản','Mức miễn giảm','Phạm vi áp dụng','Hiệu lực từ ngày','Hiệu lực đến ngày','Căn cứ và nội dung áp dụng'])assert.ok(html.includes(label));
  assert.doesNotMatch(html,/Nội dung ban đầu|Bản trống|Sao chép Bản/);
});

test('POL-UI-01 conditions keep the condition and required checkbox only',()=>{
  const html=renderEditor(1);
  assert.match(html,/Nội dung điều kiện 1/);
  assert.match(html,/Bắt buộc/);
  assert.doesNotMatch(html,/<details|Hướng dẫn chi tiết|Hướng dẫn xét|Hướng dẫn áp dụng|Có điều kiện áp dụng/);
});

test('POL-UI-02 paper row is a single dropdown, retains combined label without nested controls',()=>{
  const html=renderEditor(2);
  assert.equal((html.match(/<select\b/g)??[]).length,1);
  assert.match(html,/khuyết tật hoặc quyết định trợ cấp xã hội/);
  assert.doesNotMatch(html,/<details|type="checkbox"|Thêm nhóm giấy|Số giấy tối thiểu|Giấy tờ xác nhận cho|Thêm giấy vào nhóm/);
});

test('POL-UI-01 rule step retains useful fields without technical and duplicated age inputs',()=>{
  const html=renderEditor(3);
  for(const label of ['Chu kỳ cập nhật minh chứng','Số văn bản áp dụng','Điều khoản','Yêu cầu đại học văn bằng thứ nhất'])assert.ok(html.includes(label));
  assert.doesNotMatch(html,/Mã phiên bản quy tắc|Đường dẫn căn cứ|Hướng dẫn cập nhật minh chứng|Thời hạn hưởng|Tuổi tối thiểu|Tuổi tối đa|Hướng dẫn mốc tuổi|Ưu tiên khi cùng mức/);
});

test('POL-UI-02 review shows papers, not technical groups and minimum counts',()=>{
  const html=renderEditor(4);
  assert.match(html,/Giấy tờ cần nộp/);
  assert.match(html,/1\. Bản sao chứng thực giấy xác nhận khuyết tật hoặc quyết định trợ cấp xã hội/);
  assert.doesNotMatch(html,/Nhóm giấy|cần 1 yêu cầu/);
});

test('POL-DEL-03 missing permission or object capability disables editing',()=>{
  for(const options of [{canManage:false},{canEdit:false}]){
    const html=renderEditor(0,options);
    assert.match(html,/<fieldset disabled/);
    assert.match(html,/<button[^>]*disabled[^>]*>Chỉnh sửa phiên bản/);
  }
});

test('POL-DEL-02 root confirmation describes cascade with exact version count',()=>{
  const {PolicyDialog}=component('PolicyDialog.tsx',{'../../../../shared/ui/Icon':{Icon:()=>null}});
  const html=renderToStaticMarkup(React.createElement(PolicyDialog,{mode:'delete',value:{id:'12',code:'M2',name:'Mẫu',versionCount:3},onClose(){},onSubmit(){}}));
  assert.match(html,/toàn bộ 3 phiên bản/);
  assert.match(html,/>Xóa chính sách</);
  assert.match(html,/không thể hoàn tác/);
});

test('POL-DEL-03 referenced policy keeps separate disabled delete actions, never turns them into retire',()=>{
  let stateIndex=0;
  const policy={id:'12',code:'M2',name:'Chính sách đang dùng',active:true,canEdit:true,canDelete:false,versionCount:1};
  const react={...React,useState(initial){
    stateIndex++;
    const fixture={1:[policy],2:{data:policy,tag:'root-tag'},3:[{id:'13',version:1,name:'Bản đang dùng',rate:'1',canEdit:true,canDelete:false,active:true}]};
    return [stateIndex in fixture?fixture[stateIndex]:typeof initial==='function'?initial():initial,()=>{}];
  }};
  const {PolicyWorkspace}=component('PolicyWorkspace.tsx',{
    react,'../../api/MghpPermissions':{useMghpCan:()=>true},
    '../../../../shared/ui/Icon':{Icon:()=>null},
    '../../../../shared/auth/auth-client.mjs':{ApiError:class ApiError extends Error{}},
    '../../../../shared/api/error-message':{errorMessage:()=>''},
    '../../../../shared/ui/Alert':{Alert:()=>null},
    './PolicyDialog':{PolicyDialog:()=>null},'./PolicyVersionEditor':{PolicyVersionEditor:()=>null},
    './editor-model.mjs':editor,'./model.mjs':model,
  });
  const html=renderToStaticMarkup(React.createElement(PolicyWorkspace,{client:{}}));
  assert.match(html,/<button[^>]*disabled[^>]*>Xóa chính sách</);
  assert.match(html,/<button[^>]*disabled[^>]*>Xóa phiên bản</);
  assert.equal((html.match(/>Ngừng sử dụng<\/button>/g)??[]).length,2);
});

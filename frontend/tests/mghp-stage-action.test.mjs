import test from 'node:test';
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import {createRequire} from 'node:module';
import vm from 'node:vm';
import React from 'react';
import {renderToStaticMarkup} from 'react-dom/server';
import ts from 'typescript';

function renderAction(context, {busy=false,allowed=true,tag='"v1"',semesterId='11',stage='online'}={}){
 const file=new URL('../src/features/mghp/RoundStagePanel.tsx',import.meta.url);
 const code=ts.transpileModule(readFileSync(file,'utf8'),{compilerOptions:{module:ts.ModuleKind.CommonJS,jsx:ts.JsxEmit.ReactJSX}}).outputText;
 let index=0;
 const stubs={react:{...React,useState(initial){index++;return [index===1?context:index===2?tag:index===3?busy:initial,()=>{}];}},
  './api/MghpPermissions':{useMghpCan:()=>allowed},'../../shared/auth/auth-client.mjs':{ApiError:class extends Error{}},
  '../../shared/api/error-message':{errorMessage:String},'../../shared/ui/Alert':{Alert:()=>null},
  './presentation.mjs':{dateTime:String},'./decisions/model.mjs':{decisionWorkspaceUrl:()=>'/decision'}};
 const module={exports:{}},load=createRequire(file);
 vm.runInNewContext(code,{module,exports:module.exports,require: id => id.endsWith('/shared/ui/Feedback') ? {ActionFeedback: () => null} : id in stubs?stubs[id]:id.endsWith('.css')?{default:{}}:load(id)});
 return renderToStaticMarkup(React.createElement(module.exports.RoundStagePanel,{client:{},compact:true,stage,semesterId,
  round:{id:'1',semesterId:'11',name:'Đợt 1',status:'open'},revision:[],onChanged(){},onOpen(){}}));
}
const ready={roundId:'1',semesterId:'11',status:'open',intakeSealed:false,eligibleCount:10,excludedCount:0,blockerCount:0,canSeal:true,hasMore:false,blockers:[]};
test('Compact seal action removes the long panel and is enabled only by the current server preflight',()=>{
 const html=renderAction(ready);
 assert.doesNotMatch(html,/<h3>Chốt hồ sơ online<\/h3>|hồ sơ đủ điều kiện chuyển|Chốt toàn bộ đợt/);
 assert.match(html,/<button[^>]*>Chốt hồ sơ online<\/button>/);
 assert.doesNotMatch(html,/<button[^>]*disabled[^>]*>Chốt hồ sơ online<\/button>/);
});
test('Compact hard-copy seal keeps its own label, readiness and Council next step',()=>{
 const context={...ready,status:'closed',intakeSealed:true,reviewClosedAt:null};
 const html=renderAction(context,{stage:'hard-copy'});
 assert.match(html,/>Chốt bản cứng chuyển Hội đồng<\/button>/);
 assert.doesNotMatch(html,/<button[^>]*disabled[^>]*>Chốt bản cứng chuyển Hội đồng<\/button>/);
 assert.doesNotMatch(html,/<ul|hồ sơ đủ điều kiện chuyển|đóng nhận hồ sơ mới/);
 const sealed=renderAction({...context,canSeal:false,reviewClosedAt:'2026-12-22T10:00:00Z'},{stage:'hard-copy'});
 assert.match(sealed,/<button[^>]*disabled[^>]*>Đã chốt bản cứng<\/button>/);
 assert.match(sealed,/href="\/decision">Đến Hội đồng &amp; quyết định/);
 assert.doesNotMatch(sealed,/Đến đối chiếu bản cứng|Đã chốt hồ sơ online/);
});
test('Hard-copy action is disabled when backend blocks, is loading, lacks permission or has a stale source',()=>{
 for(const [context,options] of [[{...ready,canSeal:false,blockerCount:12},{}],[null,{}],[ready,{busy:true}],[ready,{allowed:false}],[ready,{tag:''}],[{...ready,semesterId:'12'},{}]]){
  assert.match(renderAction(context,{...options,stage:'hard-copy'}),/<button[^>]*disabled[^>]*>Chốt bản cứng chuyển Hội đồng<\/button>/);
 }
});
test('Blocked compact seal keeps its protection and exposes a separate blocker dialog',()=>{
 const html=renderAction({...ready,status:'closed',canSeal:false,blockerCount:1,blockers:[{applicationId:'41',code:'ASSESSMENT_SOURCE_NOT_READY'}]},{stage:'hard-copy'});
 assert.match(html,/<button[^>]*disabled[^>]*>Chốt bản cứng chuyển Hội đồng<\/button>/);
 assert.match(html,/<button[^>]*>Xem vướng mắc \(1\)<\/button>/);
 assert.match(html,/Hoàn thiện hồ sơ trước khi chốt/);
 assert.match(html,/Cần hoàn thiện căn cứ hoặc thời gian hưởng/);
 assert.match(html,/Hồ sơ #41/);
});
test('Seal stays disabled while unresolved, loading, unauthorized, stale or missing ETag',()=>{
 for(const [context,options] of [[{...ready,canSeal:false,blockerCount:8},{}],[null,{}],[ready,{busy:true}],[ready,{allowed:false}],[ready,{tag:''}],[{...ready,roundId:'2'},{}]]){
  assert.match(renderAction(context,options),/<button[^>]*disabled[^>]*>Chốt hồ sơ online<\/button>/);
 }
});

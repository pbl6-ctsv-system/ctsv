import test from 'node:test';
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import {createRequire} from 'node:module';
import vm from 'node:vm';
import React from 'react';
import {renderToStaticMarkup} from 'react-dom/server';
import ts from 'typescript';
import {roundTabs,allowedRoundTabs,roundWorkspaceHref,roundWorkspaceRoute,keepRoundWorkspace,roundRelatedHref,roundLocationMemory} from '../src/features/mghp/round-workspace/model.mjs';

const permissions=['mghp.round.read','mghp.record.read','mghp.decision.read','mghp.signing.read'];
test('six tabs keep independent existing read permissions',()=>{
 assert.equal(roundTabs.length,6);
 assert.equal(allowedRoundTabs(permissions).length,6);
 assert.deepEqual(allowedRoundTabs(['mghp.signing.read']).map(t=>t.view),['signing']);
 assert.deepEqual(allowedRoundTabs(['ctsv.signing.support']),[]);
});
test('round URL carries selected tab and semester, not another tab document parameters',()=>{
 const href=roundWorkspaceHref('staff-applications',{id:'21',semesterId:'31'});
 assert.deepEqual(roundWorkspaceRoute(href),{view:'staff-applications',roundId:'21',semesterId:'31',list:false,error:false});
 assert.equal(roundWorkspaceRoute('/quan-ly/mghp/dot-xet?danh-sach=1').list,true);
 assert.equal(roundWorkspaceRoute('/quan-ly/mghp/dot-xet?buoc=unexpected&dot-xet=21').error,true);
 assert.equal(roundWorkspaceRoute('/quan-ly/mghp/dot-xet?dot-xet=21&dot-xet=22').error,true);
});
test('council and signing URL updates retain the bound workspace and selected round',()=>{
 const current=roundWorkspaceHref('signing',{id:'21',semesterId:'31'});
 const next=keepRoundWorkspace('/quan-ly/mghp/ky-so?van-ban=90',current);
 const q=new URL(next,'https://ctsv.test').searchParams;
 assert.equal(next.split('?')[0],'/quan-ly/mghp/dot-xet');
 assert.equal(q.get('buoc'),'ky-van-ban');assert.equal(q.get('dot-xet'),'21');assert.equal(q.get('van-ban'),'90');
 assert.equal(keepRoundWorkspace('/mghp/hoi-dong-quyet-dinh?phien-ban=4','/quan-ly/mghp/hoi-dong-quyet-dinh'),'/mghp/hoi-dong-quyet-dinh?phien-ban=4');
});
test('account memory restores exact round/tab, survives remount and clears on logout',()=>{
 const values=new Map();const storage={getItem:k=>values.get(k)??null,setItem:(k,v)=>values.set(k,v),removeItem:k=>values.delete(k)};
 let account='A',logout;const client={accountId:()=>account,onSessionEnded:fn=>{logout=fn;}};
 const store=roundLocationMemory(client,storage),location={view:'staff-applications',roundId:'21',semesterId:'31'};
 store.set(location);assert.deepEqual(store.get(permissions),location);
 assert.deepEqual(roundLocationMemory({accountId:()=>account},storage).get(permissions),location);
 account='B';assert.equal(store.get(permissions),null);
 account='A';assert.equal(store.get(['mghp.signing.read']),null);
 store.set(location);account=null;logout();account='A';assert.equal(store.get(permissions),null);
});
test('stale, malformed and unavailable storage never produce navigation',()=>{
 const store=roundLocationMemory({accountId:()=>null},null);store.set({view:'signing',roundId:'1',semesterId:'2'});
 assert.equal(store.get(permissions),null);
 assert.equal(roundWorkspaceRoute('/quan-ly/mghp/dot-xet?dot-xet=abc').error,true);
 assert.throws(()=>roundWorkspaceHref('unknown',{id:'1',semesterId:'2'}));
});
test('dossier and document links retain the current round while unrelated links keep their meaning',()=>{
 const round={id:'21',semesterId:'31'};
 const href=roundRelatedHref('/mghp/danh-gia?ho-so=90',round);
 const query=new URL(href,'https://ctsv.test').searchParams;
 assert.equal(query.get('buoc'),'ban-cung');assert.equal(query.get('ho-so'),'90');assert.equal(query.get('dot-xet'),'21');
 assert.equal(roundRelatedHref('/api/ctsv/files/9',round),null);
 assert.equal(roundRelatedHref('/quan-ly/mghp/truy-linh',round),null);
 assert.equal(roundRelatedHref('/mghp/danh-gia?dot-xet=22',round),null);
});
test('bound information panel waits for its round instead of exposing a second list or create action',()=>{
 const file=new URL('../src/features/mghp/configuration/ConfigurationWorkspace.tsx',import.meta.url);
 const code=ts.transpileModule(readFileSync(file,'utf8'),{compilerOptions:{module:ts.ModuleKind.CommonJS,jsx:ts.JsxEmit.ReactJSX}}).outputText;
 const module={exports:{}},load=createRequire(file);
 const stubs={
  '../api/MghpPermissions':{useMghpCan:()=>true},
  '../continuation/ContinuationPicker':{ContinuationPicker:()=>null},
  '../filters/RoundFilterBar':{RoundFilterBar:()=>null},
  './RoundTimelinePanel':{PlannedFields:()=>null,RoundTimelinePanel:()=>null},
  './RoundPolicySelection':{RoundPolicySelection:()=>null},
  './StudentRoundDetails':{StudentRoundDetails:()=>null},
  '../../../shared/ui/Button':{Button:({children})=>React.createElement('button',null,children)},
  '../../../shared/ui/Alert':{Alert:({children})=>React.createElement('p',null,children)},
  '../../../shared/ui/Icon':{Icon:()=>null},
  '../../../shared/auth/auth-client.mjs':{ApiError:class extends Error{}},
  '../../../shared/ui/Feedback':{ActionFeedback:()=>null},
 };
 vm.runInNewContext(code,{module,exports:module.exports,require:key=>stubs[key]??(key.endsWith('.css')?{default:{}}:load(key))});
 const html=renderToStaticMarkup(React.createElement(module.exports.ConfigurationWorkspace,{client:{},mode:'rounds',manager:true,roundId:'21',embedded:true}));
 assert.match(html,/Đang đọc thông tin đợt/);
 assert.doesNotMatch(html,/Tạo đợt xét|<table|Xem đợt/);
});

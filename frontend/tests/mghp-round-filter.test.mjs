import test from 'node:test';import assert from 'node:assert/strict';
import {filterOptions,changeFilter,loadRoundOptions} from '../src/features/mghp/filters/model.mjs';
import * as filterModel from '../src/features/mghp/filters/model.mjs';
import {RoundWorkspaceContext} from '../src/features/mghp/round-workspace/context.mjs';
import {readFileSync} from 'node:fs';import {createRequire} from 'node:module';import vm from 'node:vm';
import React from 'react';import {renderToStaticMarkup} from 'react-dom/server';import ts from 'typescript';
const rounds=[{id:'1',semesterId:'11',semesterName:'Kỳ 1',academicYear:'2025-2026'},{id:'2',semesterId:'12',semesterName:'Kỳ 1',academicYear:'2026-2027'},{id:'3',semesterId:'13',semesterName:'Kỳ 2',academicYear:'2026-2027'},{id:'4',semesterId:'14',semesterName:'Chưa có năm',academicYear:null}];
test('YEAR-01: năm và học kỳ giới hạn đúng đợt, có nhóm chưa xác định',()=>{const r=filterOptions(rounds,{academicYear:'2026-2027',semesterId:'12',roundId:''});assert.deepEqual(r.rounds.map(r=>r.id),['2']);assert.deepEqual(r.semesters.map(r=>r.id),['12','13']);assert.ok(r.years.includes('__unassigned__'));});
test('YEAR-03: đổi năm xóa học kỳ/đợt, đổi học kỳ xóa đợt',()=>{const current={academicYear:'2025-2026',semesterId:'11',roundId:'1'};assert.deepEqual(changeFilter(rounds,current,'academicYear','2026-2027'),{academicYear:'2026-2027',semesterId:'',roundId:''});assert.deepEqual(changeFilter(rounds,current,'semesterId','13'),{academicYear:'2026-2027',semesterId:'13',roundId:''});});
test('YEAR-03: chọn thẳng đợt hoặc mở deep link suy đúng cha',()=>{assert.deepEqual(changeFilter(rounds,{academicYear:'',semesterId:'',roundId:''},'roundId','3'),{academicYear:'2026-2027',semesterId:'13',roundId:'3'});assert.deepEqual(filterOptions(rounds,{academicYear:'',semesterId:'12',roundId:'2'}).years,['2026-2027','2025-2026','__unassigned__']);});
test('YEAR-01: đọc đủ nhiều trang, không bỏ đợt ngoài trang 100',async()=>{const calls=[];const result=await loadRoundOptions({request:async url=>{calls.push(url);const page=Number(new URL(url,'https://test').searchParams.get('page'));return {json:async()=>({items:page?[rounds[1]]:[rounds[0]],totalElements:2,hasMore:page===0})};}},'signing');assert.equal(result.length,2);assert.equal(calls.length,2);assert.ok(calls[1].includes('scope=signing'));});
test('YEAR-01: dừng báo lỗi nếu trang rỗng khi server báo còn dữ liệu',async()=>{await assert.rejects(()=>loadRoundOptions({request:async()=>({json:async()=>({items:[],totalElements:2,hasMore:true})})}),'Chưa tải đủ');});

// Owner correction 27/11: one dropdown, not three fields in one frame.
function renderFilter(props={},bound=null){
 const file=new URL('../src/features/mghp/filters/RoundFilterBar.tsx',import.meta.url);
 const source=ts.transpileModule(readFileSync(file,'utf8'),{compilerOptions:{module:ts.ModuleKind.CommonJS,jsx:ts.JsxEmit.ReactJSX}}).outputText;
 const module={exports:{}},load=createRequire(file);
 vm.runInNewContext(source,{module,exports:module.exports,require:id=>id.endsWith('.css')?{default:{}}:load(id)});
 return renderToStaticMarkup(React.createElement(RoundWorkspaceContext.Provider,{value:bound},React.createElement(module.exports.RoundFilterBar,{client:{},value:{academicYear:'',semesterId:'',roundId:''},onChange(){},items:rounds,...props})));
}
test('ROUND-PICK-01: one enabled dropdown before selecting any semester',()=>{
 const html=renderFilter({requireRound:true});assert.equal((html.match(/<select\b/g)??[]).length,1);assert.match(html,/aria-label="Chọn đợt xét"/);assert.doesNotMatch(html,/<select[^>]*disabled/);
});
test('bound round hides repeated list filters but preserves round fields in business forms',()=>{
 const bound={id:'2',semesterId:'12',name:'Đợt 2'};
 assert.doesNotMatch(renderFilter({},bound),/<select\b/);
 assert.match(renderFilter({syncSelection:false},bound),/<select\b/);
});
test('ROUND-PICK-02: every option shows year – semester – round, including other semesters/years',()=>{
 const items=[{...rounds[0],name:'Đợt 1'},{...rounds[1],name:'Đợt 2'},{...rounds[2],name:'Đợt 3'}];
 const html=renderFilter({items,value:{academicYear:'2025-2026',semesterId:'11',roundId:'1'}});
 assert.match(html,/2025–2026 — Kỳ 1 — Đợt 1/);assert.match(html,/2026–2027 — Kỳ 1 — Đợt 2/);assert.match(html,/2026–2027 — Kỳ 2 — Đợt 3/);
});
test('ROUND-PICK-03: one choice supplies the exact round, semester and year; clear resets all',()=>{
 assert.deepEqual(filterModel.selectRoundFilter(rounds,'3'),{academicYear:'2026-2027',semesterId:'13',roundId:'3'});
 assert.deepEqual(filterModel.selectRoundFilter(rounds,''),{academicYear:'',semesterId:'',roundId:''});
 assert.throws(()=>filterModel.selectRoundFilter(rounds,'99'),/đợt xét/i);
});
test('ROUND-PICK-04: missing year stays explicit and is never invented',()=>{
 assert.equal(filterModel.roundOptionLabel({...rounds[3],name:'Đợt cũ'}),'Chưa xác định năm học — Chưa có năm — Đợt cũ');
 assert.equal(filterModel.selectRoundFilter(rounds,'4').academicYear,'__unassigned__');
});

test('ROUND-DEFAULT: selects the single public round and supplies its semester',async()=>{
 const client={request:async()=>({json:async()=>({items:[{...rounds[0],status:'closed'},{...rounds[2],status:'open'}],hasMore:false})})};
 assert.equal(typeof filterModel.loadOpenRoundFilter,'function');
 assert.deepEqual(await filterModel.loadOpenRoundFilter(client),{academicYear:'2026-2027',semesterId:'13',roundId:'3'});
});
test('ROUND-DEFAULT: does not guess a default when no public round or several public rounds exist',async()=>{
 assert.equal(typeof filterModel.loadOpenRoundFilter,'function');
 for(const items of [[],[{...rounds[0],status:'closed'}],[{...rounds[0],status:'open'},{...rounds[1],status:'open'}]]){
  const client={request:async()=>({json:async()=>({items,hasMore:false})})};
  assert.deepEqual(await filterModel.loadOpenRoundFilter(client),{academicYear:'',semesterId:'',roundId:''});
 }
});

test('HARD-COPY-DEFAULT: the sole processing round remains selected after intake closes',async()=>{
 assert.equal(typeof filterModel.loadReviewRoundFilter,'function');
 const client={request:async()=>({json:async()=>({items:[{...rounds[0],status:'completed'},{...rounds[1],status:'closed'},{...rounds[2],status:'draft'}],hasMore:false})})};
 assert.deepEqual(await filterModel.loadReviewRoundFilter(client),{academicYear:'2026-2027',semesterId:'12',roundId:'2'});
});

test('HARD-COPY-DEFAULT: does not pick arbitrarily across multiple processing rounds',async()=>{
 assert.equal(typeof filterModel.loadReviewRoundFilter,'function');
 for(const items of [[],[{...rounds[0],status:'completed'}],[{...rounds[0],status:'closed'},{...rounds[1],status:'open'}]]){
  const client={request:async()=>({json:async()=>({items,hasMore:false})})};
  assert.deepEqual(await filterModel.loadReviewRoundFilter(client),{academicYear:'',semesterId:'',roundId:''});
 }
});

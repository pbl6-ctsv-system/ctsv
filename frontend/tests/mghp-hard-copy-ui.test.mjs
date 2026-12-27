import test from 'node:test';
import assert from 'node:assert/strict';
import {readFileSync} from 'node:fs';
import {createRequire} from 'node:module';
import vm from 'node:vm';
import React from 'react';
import {renderToStaticMarkup} from 'react-dom/server';
import ts from 'typescript';
import * as hardCopy from '../src/features/mghp/review/hard-copy-model.mjs';
import * as review from '../src/features/mghp/intake/review-model.mjs';
import * as model from '../src/features/mghp/review/model.mjs';

function render(periods=[],withPaper=false){
 const file=new URL('../src/features/mghp/review/HardCopyAssessment.tsx',import.meta.url);
 const code=ts.transpileModule(readFileSync(file,'utf8'),{compilerOptions:{module:ts.ModuleKind.CommonJS,jsx:ts.JsxEmit.ReactJSX}}).outputText;
 const module={exports:{}},load=createRequire(file);
 const stubs={'../../../shared/ui/pdf':{PdfViewer:()=>null},'../source/TrainingSourcePanel':{TrainingSourcePanel:({showSourceDetails=true})=>showSourceDetails?React.createElement('h3',null,'Dữ liệu học tập từ Đào tạo'):null},
  '../intake/review-model.mjs':review,'./model.mjs':model,'./hard-copy-model.mjs':hardCopy};
 vm.runInNewContext(code,{module,exports:module.exports,require:id=>id in stubs?stubs[id]:id.endsWith('.css')?{default:{}}:load(id)});
 return renderToStaticMarkup(React.createElement(module.exports.HardCopyAssessment,{client:{},form:{applicationId:'a',submissionId:'s',semesterId:'1',criteria:[],evidence:[],eligiblePeriods:periods,trainingSource:{},timeEvidence:null},
  policy:{documentGroups:[],criteria:[]},source:{submittedVersions:[{id:'s'}],onlineChecklist:null},documents:withPaper?[{id:'d',submissionId:'s',requirementId:'r',fileId:'f',checks:[]}]:[],preview:null,term:null,process:null,busy:false,error:'',onChange(){},onPreview(){},onSave(){},onConclude(){}}));
}
test('Hard-copy form shows manual benefit date inputs without proposal or time-basis textarea',()=>{
 const html=render();
 assert.match(html,/Từ ngày hưởng<input type="date"/);assert.match(html,/Đến ngày hưởng<input type="date"/);
 assert.doesNotMatch(html,/Đề xuất.*thời gian hưởng|Căn cứ thời gian hưởng|Dữ liệu học tập từ Đào tạo|Học kỳ:|Diện xét:|Đã kiểm điều kiện tại V1|Khoảng gợi ý/);
 assert.match(html,/Duyệt bản cứng/);assert.match(html,/Từ chối bản cứng/);assert.match(html,/Lưu để làm tiếp/);
});
test('Hard-copy form does not expose the removed five individual verification actions',()=>{
 const html=render([],true);
 assert.match(html,/Thời gian giấy chứng minh/);
 assert.doesNotMatch(html,/Kiểm bản cứng của giấy này|Đã nhận bản cứng|Hình thức và thẩm quyền phù hợp|Nội dung đúng yêu cầu|Hiệu lực giấy phù hợp|Đúng người được chứng minh/);
});
test('Previously saved multiple intervals remain visible for editing rather than being silently collapsed',()=>{
 const html=render([{from:'2026-09-01',to:'2026-09-30',evidence:'A'},{from:'2026-11-01',to:'2026-11-30',evidence:'B'}]);
 for(const value of ['2026-09-01','2026-09-30','2026-11-01','2026-11-30'])assert.ok(html.includes(value));
 assert.equal((html.match(/Từ ngày hưởng<input/g)||[]).length,2);
});

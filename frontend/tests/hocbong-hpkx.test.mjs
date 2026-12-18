import test from 'node:test';
import assert from 'node:assert/strict';
import {readResult,listResults} from '../src/features/hocbong/api/runs.ts';
import {previewSelection} from '../src/features/hocbong/api/ban-xuat.ts';
import {isTuitionEvidence} from '../src/features/hocbong/api/tuition-evidence.mjs';
import {rowDecision} from '../src/features/hocbong/api/council-draft.mjs';
import {row as councilRow} from '../src/features/hocbong/api/council-wire.mjs';
import {round} from './fixtures/hocbong-grouped.mjs';
import {rev,run,summary,results,detail} from './fixtures/hocbong-runs.mjs';
const fake=body=>({request:async()=>Response.json(body,{headers:{ETag:'"'+rev+'"'}})});
const tuition={rowId:null,actualPaid:null,tuitionDue:null,issues:['MISSING_TUITION']};
const result={...detail.result,tuition:'0',automaticAmount:null};
const missing={...detail,result,sourceBasis:{...detail.sourceBasis,tuitionId:null,tuition},amountBasis:{...detail.amountBasis,formula:'TUITION_DUE',tuition:null,unrounded:null,rounded:null,stage:'AMOUNT_UNAVAILABLE'}};
test('HPKX eligible NULL amount keeps identity/classification/rank in list and evidence',async()=>{
 const body={...results,items:[result,results.items[1]],groups:[{...summary,totalAmount:null,remaining:null}]};
 assert.deepEqual(await listResults(fake(body),round.id,run.id),body);
 const got=await readResult(fake(missing),round.id,run.id,result.id,rev);assert.equal(got.result.displayOrder,1);assert.equal(got.result.level,'B');assert.equal(got.amountBasis.rounded,null);
 for(const patch of [{rounded:'0'},{tuition:'10'},{stage:'UNKNOWN'}])await assert.rejects(()=>readResult(fake({...missing,amountBasis:{...missing.amountBasis,...patch}}),round.id,run.id,result.id,rev));
 await assert.rejects(()=>readResult(fake({...missing,amountBasis:null,sourceBasis:{}}),round.id,run.id,result.id,rev));
});
test('HPKX NULL/zero/negative due evidence is distinct; malformed or missing reasons are rejected',()=>{
 assert(isTuitionEvidence(tuition));
 for(const [due,code] of [[null,'NULL_DUE_TUITION'],['0','ZERO_DUE_TUITION'],['-1','NEGATIVE_DUE_TUITION']])assert(isTuitionEvidence({rowId:'1',actualPaid:null,tuitionDue:due,issues:['NULL_PAID_TUITION',code]}));
 assert(!isTuitionEvidence({...tuition,issues:[]}));assert(!isTuitionEvidence({...tuition,actualPaid:'0'}));assert(!isTuitionEvidence({...tuition,issues:{}}));
});
test('HPKX selection may retain unknown money while totals stay NULL',async()=>{
 const body={runId:run.id,resultHash:rev,resultIds:[result.id],groups:[{...summary,totalAmount:null,remaining:null}],selectedCount:1,totalAmount:null};
 assert.deepEqual(await previewSelection(fake(body),round.id,run.id,{resultHash:rev,selection:{mode:'all'}}),body);
 await assert.rejects(()=>previewSelection(fake({...body,groups:[{...body.groups[0],remaining:'0'}]}),round.id,run.id,{resultHash:rev,selection:{mode:'all'}}));
});
test('HPKX Council keeps NULL automatic evidence without manufacturing final grant money',()=>{
 const row={resultId:result.id,studentId:result.studentId,semesterId:'1',autoResult:result,decision:'KHONG_CAP',finalAmount:'0',reason:null};
 assert(councilRow(row));assert.equal(rowDecision(row,{mode:'all'},[]).finalAmount,null);
 const granted=rowDecision(row,{mode:'all'},[{resultId:row.resultId,finalAmount:'123',reason:'Theo biên bản'}]);assert.equal(granted.finalAmount,'123');assert.equal(granted.autoResult.automaticAmount,null);
});

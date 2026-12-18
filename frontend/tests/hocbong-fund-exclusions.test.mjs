import test from 'node:test';
import assert from 'node:assert/strict';
import {previewFund,readFundVersion,confirmFund} from '../src/features/hocbong/api/funds.ts';
import {group,round} from './fixtures/hocbong-grouped.mjs';
import {preview,version,fund,roundTag} from './fixtures/hocbong-funds.mjs';
const excluded=[{studentId:'9007199254740993',mssv:'SYN-MISSING',reasons:['MISSING_TUITION']}];
const client=(body,etag='"saved"')=>({request:async()=>Response.json(body,{headers:{ETag:etag}})});
test('fund preview validates exclusions without losing bigint identities',async()=>{
 const value={...preview,excludedStudents:excluded};assert.deepEqual(await previewFund(client(value),round,group,roundTag),value);
 for(const bad of [[{...excluded[0],studentId:9007199254740993}],[...excluded,...excluded],[{...excluded[0],reasons:[]}],[{...excluded[0],reasons:['UNKNOWN']}],[{...excluded[0],reasons:['MISSING_TUITION','MISSING_TUITION']}]])
  await assert.rejects(()=>previewFund(client({...value,excludedStudents:bad}),round,group,roundTag));
});
test('history preserves old basis and reads saved policy/exclusions without current-source replacement',async()=>{
 const old=await readFundVersion(client(version),round,group,fund.rootId,version.id);assert.equal(Object.hasOwn(old.basis,'excludedStudents'),false);
 const current={...version,basis:{...version.basis,formatVersion:2,financialPolicy:'VALID_STUDENTS_ONLY_V1',excludedStudents:excluded}};
 assert.deepEqual((await readFundVersion(client(current),round,group,fund.rootId,version.id)).basis.excludedStudents,excluded);
 await assert.rejects(()=>readFundVersion(client({...current,basis:{...current.basis,financialPolicy:'UNKNOWN'}}),round,group,fund.rootId,version.id));
});
test('confirmation must return the same exclusions that were previewed',async()=>{
 const quote={...preview,excludedStudents:excluded};
 const current={...version,basis:{...version.basis,formatVersion:2,financialPolicy:'VALID_STUDENTS_ONLY_V1',excludedStudents:excluded}};
 const saved={fund:{...fund,current},changed:true,fundEtag:'"saved"'};
 await confirmFund(client(saved),round,group,quote);
 await assert.rejects(()=>confirmFund(client({...saved,fund:{...fund,current:{...current,basis:{...current.basis,excludedStudents:[]}}}}),round,group,quote));
});

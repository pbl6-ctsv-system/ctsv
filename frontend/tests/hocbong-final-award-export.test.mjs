import test from 'node:test';
import assert from 'node:assert/strict';
import {downloadFinalAwards,readFinalAwardsStatus} from '../src/features/hocbong/api/final-award-export.ts';
const type='application/vnd.openxmlformats-officedocument.spreadsheetml.sheet',name='2025-2026_HKII_Dot1_Nhóm CNTT.xlsx';
const response=(headers={},body='PK-test')=>new Response(body,{headers:{'Content-Type':type,'Content-Disposition':"attachment; filename*=UTF-8''"+encodeURIComponent(name),...headers}});
test('safe GET pins exact Council revision and optional group, never name/page/POST',async()=>{
 const calls=[];const client={request:async(path,options)=>{calls.push({path,options});return response();}};
 const a=await downloadFinalAwards(client,'1','2','3','4');assert.equal(a.filename,name);assert(a.blob.size>0);assert(calls[0].path.endsWith('/hoi-dong/3/danh-sach-nhan-hoc-bong.xlsx?groupId=4'));assert.equal(calls[0].options.method,undefined);assert.equal(calls[0].options.headers.Accept,type);
 await downloadFinalAwards(client,'1','2','3');assert(!calls[1].path.includes('?'));
});
test('fails closed for unsafe filename, wrong media, empty file and bad references',async()=>{
 for(const h of [{'Content-Type':'application/json'},{'Content-Disposition':"attachment; filename*=UTF-8''..%2Fsecret.xlsx"},{'Content-Disposition':"attachment; filename*=UTF-8''evil%0d%0a.xlsx"},{'Content-Disposition':'inline'},{'Content-Disposition':"attachment; filename*=UTF-8''bad%ZZ.xlsx"}])await assert.rejects(()=>downloadFinalAwards({request:async()=>response(h)},'1','2','3'));
 await assert.rejects(()=>downloadFinalAwards({request:async()=>response({},'')},'1','2','3'));
 await assert.rejects(()=>downloadFinalAwards({request:async()=>{throw Error('Must not call');}},'0','2','3'));
});

test('status preflight uses read endpoint and rejects cross-revision confirmation',async()=>{
 const calls=[],client={request:async(path,options)=>{calls.push({path,options});return Response.json({roundId:'1',runId:'2',revisionId:'3',confirmed:true});}};
 assert.equal(await readFinalAwardsStatus(client,'1','2','3'),true);assert(calls[0].path.endsWith('/hoi-dong/3/danh-sach-nhan-hoc-bong'));assert(!calls[0].path.includes('kiem-tra'));
 await assert.rejects(()=>readFinalAwardsStatus({request:async()=>Response.json({roundId:'1',runId:'2',revisionId:'4',confirmed:true})},'1','2','3'));
});

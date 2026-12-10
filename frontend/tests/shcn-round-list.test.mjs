import test from 'node:test';
import assert from 'node:assert/strict';
import {isRoundCreationBlocked,readRoundSemester,unavailableRoundSemester} from '../src/features/shcn/model/round-list.mjs';
const semester={ma:'2610',coDotDangMo:false};
test('create guard combines selected semester flag and matching editable rows',()=>{
 assert(!isRoundCreationBlocked(semester,[{maHocKy:'2510',trangThai:'NHAP'}]));
 assert(isRoundCreationBlocked({...semester,coDotDangMo:true},[]));
 for(const trangThai of ['NHAP','BI_TRA_LAI','CHO_PHO_PHONG_DUYET_KY'])assert(isRoundCreationBlocked(semester,[{maHocKy:'2610',trangThai}]));
 assert(!isRoundCreationBlocked(semester,[{maHocKy:'2610',trangThai:'DA_PHAT_HANH'}]));
 assert(isRoundCreationBlocked(null,[{maHocKy:'2510',trangThai:'BI_TRA_LAI'}]));
 assert(!isRoundCreationBlocked(null,[]));
});
test('open semesters are unavailable in create picker',()=>{
 assert.equal(unavailableRoundSemester({...semester,coDotDangMo:true}),'Học kỳ đã có đợt đang mở');assert.equal(unavailableRoundSemester(semester),null);
});
test('default semester follows server latest-first order and all remains a deliberate selection',async()=>{
 const load=async()=>({items:[semester,{ma:'2510'}],size:25,totalElements:2});
 assert.equal((await readRoundSemester(load,undefined)).ma,'2610');assert.equal(await readRoundSemester(load,null),null);
});
test('refresh selected semester follows pages and exact code, retaining abort signal',async()=>{
 const signal=new AbortController().signal,calls=[];
 const result=await readRoundSemester(async(q,page,s)=>{calls.push({q,page,s});return {items:page?[{...semester,coDotDangMo:false}]:[{ma:'26101'}],size:1,totalElements:2};},'2610',signal);
 assert.equal(result.ma,'2610');assert.equal(calls.length,2);assert(calls.every(c=>c.q==='2610'&&c.s===signal));
});
test('aborted lookup does not issue a request',async()=>{const controller=new AbortController();controller.abort();let calls=0;await assert.rejects(readRoundSemester(async()=>{calls++;},'2610',controller.signal),{name:'AbortError'});assert.equal(calls,0);});
test('missing selected semester is an error rather than an invented unlocked flag',async()=>{await assert.rejects(readRoundSemester(async()=>({items:[],size:25,totalElements:0}),'2610'),/Học kỳ đang chọn/);});

import test from 'node:test';
import assert from 'node:assert/strict';
import {classPage, readOnlyPage, createLookupCache} from '../src/features/shcn/model/assignment-page.mjs';
import {saveBody} from '../src/features/shcn/model/draft.mjs';

const classes=Array.from({length:65},(_,i)=>({id:String(i+1),maLop:`L${String(i+1).padStart(3,'0')}`,tenLop:`Lớp ${i+1}`,coTheChon:true}));
test('65 classes use 25/25/15 pages and changing pages never narrows the draft saved to the server',()=>{
 const rows=[{maLop:'L001',maGiaoVien:'GV1',ghiChu:'Trang một'},{maLop:'L026',maGiaoVien:'GV2',ghiChu:'Trang hai'}];
 assert.deepEqual([0,1,2].map(p=>classPage(classes,rows,'',p,false).items.length),[25,25,15]);
 assert.equal(classPage(classes,rows,'',1,false).items[0].maLop,'L026');
 const body=saveBody({version:'AAAAAAAAAAA=',cacPhanCong:rows,lyDoDieuChinh:null});
 assert.equal(body.cacPhanCong.length,2);
 assert.deepEqual(body.cacPhanCong.map(r=>r.ghiChu),['Trang một','Trang hai']);
});
test('local search, missing filter and shrinking results use the same bounded pagination without dropping an invalid class',()=>{
 const rows=classes.slice(0,64).map(c=>({maLop:c.maLop}));
 const result=classPage(classes,rows,'',2,true);
 assert.equal(result.page,0);assert.equal(result.totalElements,1);assert.equal(result.items[0].maLop,'L065');
 assert.equal(classPage(classes,[],'l001',0,false).totalElements,1);
 const invalid={id:'66',maLop:'OLD',tenLop:'Lớp cần rà soát',coTheChon:false};
 assert.equal(classPage([...classes,invalid],[],'OLD',0,false).items[0],invalid);
 assert.deepEqual([0,1,2].map(p=>readOnlyPage(classes,p).items.length),[25,25,15]);
});
test('lecturer candidates load lazily and reuse completed results only inside their own cache scope',async()=>{
 let calls=0;const fetch=async(q,page)=>{calls++;return {items:[q],page,size:25,totalElements:1};};
 const a=createLookupCache(fetch),b=createLookupCache(fetch);assert.equal(calls,0);
 await a.load('',0,new AbortController().signal);await a.load('',0,new AbortController().signal);assert.equal(calls,1);
 await a.load('Tên khác',0,new AbortController().signal);await a.load('',1,new AbortController().signal);assert.equal(calls,3);
 await b.load('',0,new AbortController().signal);assert.equal(calls,4);
 a.clear();await a.load('',0,new AbortController().signal);assert.equal(calls,5);
});
test('aborted or invalidated candidate requests never populate the next lookup session',async()=>{
 let finish,calls=0;const cache=createLookupCache(async()=>{calls++;return await new Promise(resolve=>{finish=resolve;});});
 const controller=new AbortController();const first=cache.load('',0,controller.signal);controller.abort();
 finish({items:[],page:0,size:25,totalElements:0});await assert.rejects(first,{name:'AbortError'});
 const next=cache.load('',0,new AbortController().signal);cache.clear();finish({items:[],page:0,size:25,totalElements:0});await next;
 const last=cache.load('',0,new AbortController().signal);finish({items:[],page:0,size:25,totalElements:0});await last;
 assert.equal(calls,3);
});

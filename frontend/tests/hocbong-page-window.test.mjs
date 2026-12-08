import test from 'node:test';import assert from 'node:assert/strict';
import {pageWindow} from '../src/features/hocbong/components/page-window.mjs';
test('HBUI-P01 first/middle/last use three adjacent page numbers',()=>{
 assert.deepEqual(pageWindow(0,320,20).pages,[1,2,3]);
 assert.deepEqual(pageWindow(5,320,20).pages,[5,6,7]);
 assert.deepEqual(pageWindow(15,320,20).pages,[14,15,16]);
 assert.equal(pageWindow(0,320,20).hasBefore,false);assert.equal(pageWindow(0,320,20).hasAfter,true);
 assert.equal(pageWindow(15,320,20).hasBefore,true);assert.equal(pageWindow(15,320,20).hasAfter,false);
});
test('HBUI-P02 zero/one/two pages do not invent ellipses',()=>{
 assert.deepEqual(pageWindow(0,0,20).pages,[1]);assert.deepEqual(pageWindow(0,1,20).pages,[1]);assert.deepEqual(pageWindow(0,21,20).pages,[1,2]);
 assert.equal(pageWindow(0,0,20).hasAfter,false);assert.equal(pageWindow(0,21,20).lastPage,1);
});
test('HBUI-P03 query ceiling cannot produce a fake reachable last page',()=>{
 const p=pageWindow(4999,200000,20);assert.deepEqual(p.pages,[4999,5000,5001]);assert.equal(p.limited,true);assert.equal(p.lastPage,9999);assert.equal(p.hasAfter,true);
 assert.equal(pageWindow(5000,100020,20).limited,false);
});
test('HBUI-P04 invalid metadata is rejected; a shrinking dataset still offers valid pages',()=>{
 for(const args of [[-1,10,20],[0,-1,20],[0,10,0],[0,1.1,20],[NaN,10,20],[5001,200000,20]])assert.throws(()=>pageWindow(...args));
 assert.deepEqual(pageWindow(15,20,20).pages,[1]);
});

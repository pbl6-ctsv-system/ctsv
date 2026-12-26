import test from 'node:test';
import assert from 'node:assert/strict';
import {compareDecimal,nextOrder,orderRows} from '../src/features/hocbong/components/table-order.mjs';

test('exact signed decimal money sorts without floating point loss',()=>{
 const values=['9007199254740993.01','0','-9007199254740993.02','9007199254740993.001','-0.01'];
 assert.deepEqual([...values].sort(compareDecimal),['-9007199254740993.02','-0.01','0','9007199254740993.001','9007199254740993.01']);
 assert.equal(compareDecimal('000.000','-0'),0);
 assert.equal(compareDecimal('10.1','10.1000'),0);
 assert.throws(()=>compareDecimal('1,000','2'),TypeError);
});
test('missing values stay last in both directions and ties retain snapshot order',()=>{
 const rows=[{id:'a',n:null},{id:'b',n:'20'},{id:'c',n:'20.00'},{id:'d',n:'-1'},{id:'e'}];
 const before=structuredClone(rows),sort=direction=>orderRows(rows,{key:'n',direction},r=>r.n,compareDecimal).map(r=>r.id);
 assert.deepEqual(sort('asc'),['d','b','c','a','e']);
 assert.deepEqual(sort('desc'),['b','c','d','a','e']);
 assert.deepEqual(rows,before);
 assert.strictEqual(orderRows(rows,null,r=>r.n),rows);
});
test('three header actions restore original order and changing columns starts ascending',()=>{
 const ascending=nextOrder(null,'money'),descending=nextOrder(ascending,'money');
 assert.deepEqual(ascending,{key:'money',direction:'asc'});
 assert.deepEqual(descending,{key:'money',direction:'desc'});
 assert.equal(nextOrder(descending,'money'),null);
 assert.deepEqual(nextOrder(descending,'status'),{key:'status',direction:'asc'});
});
test('sorting the complete read view before pagination preserves application identity',()=>{
 const rows=Array.from({length:25},(_,i)=>({applicationId:String(i+1),amount:String(25-i)}));
 const sorted=orderRows(rows,{key:'amount',direction:'asc'},r=>r.amount,compareDecimal);
 assert.equal(sorted.slice(0,20)[0].applicationId,'25');
 assert.equal(sorted.slice(20)[0].applicationId,'5');
 assert.equal(rows[0].applicationId,'1');
});
